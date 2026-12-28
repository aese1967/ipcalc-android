package com.aese.ipcalc.desktop

import androidx.compose.runtime.getValue
import com.aese.ipcalc.core.t
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aese.ipcalc.desktop.l2.Block
import com.aese.ipcalc.desktop.l2.CaptureDevice
import com.aese.ipcalc.desktop.l2.Frames
import com.aese.ipcalc.desktop.l2.Host
import com.aese.ipcalc.desktop.l2.Inventory
import com.aese.ipcalc.desktop.l2.L2Scanner
import com.aese.ipcalc.desktop.l2.Pcap
import com.aese.ipcalc.desktop.l2.Targets
import com.aese.ipcalc.desktop.l2.TempIp
import com.aese.ipcalc.scan.OS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread

enum class SearchMode(private val es: String, private val en: String, private val dEs: String, private val dEn: String) {
    QUICK("Rápida", "Quick",
        "Unos 2 minutos. Revisa las redes más usadas (192.168.x.x completas, 10.0.x.x y las direcciones típicas de 10.x y 172.16-31.x).",
        "About 2 minutes. Checks the most common networks (all of 192.168.x.x, 10.0.x.x and the typical addresses of 10.x and 172.16-31.x)."),
    DEEP("A fondo", "Thorough", "Unos 8 minutos. Además recorre entera la red 172.16.0.0/12.", "About 8 minutes. Also sweeps the whole 172.16.0.0/12 network."),
    LISTEN("Solo escuchar", "Listen only",
        "No envía nada: solo anota los equipos que hablan en la red. Sirve si no quieres generar tráfico.",
        "Sends nothing: it only records the devices that talk on the network. Use it if you don't want to generate traffic."),
    CUSTOM("Mis rangos", "My ranges", "Indicas tú qué direcciones revisar, por ejemplo 10.20.0.0/16.", "You choose which addresses to check, for example 10.20.0.0/16.");

    val title: String get() = t(es, en)
    val description: String get() = t(dEs, dEn)
}

data class TempIpEntry(val ip: String, val forHost: String)

/** Estado de la pestaña "Buscar equipos". Vive mientras la ventana esté abierta. */
class DeepScanController(private val scope: CoroutineScope, private val readLocal: () -> com.aese.ipcalc.scan.LocalNetwork?) {

    /** Puerta de enlace real del PC (ruta por defecto). Solo ella se marca como router. */
    var gateway by mutableStateOf<String?>(null)
        internal set

    var npcapOk by mutableStateOf(false)
        internal set
    var npcapVersion by mutableStateOf<String?>(null)
        internal set
    var devices by mutableStateOf<List<CaptureDevice>>(emptyList())
        internal set
    var selected by mutableStateOf<CaptureDevice?>(null)

    var hosts by mutableStateOf<List<Host>>(emptyList())
        internal set
    var conflicts by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set
    var running by mutableStateOf(false)
        internal set
    var phase by mutableStateOf("")
        internal set
    /** null = sin barra de progreso (escuchando). */
    var progress by mutableStateOf<Float?>(null)
        internal set
    var error by mutableStateOf<String?>(null)
    var stats by mutableStateOf("")
        internal set

    /** Minutos que dura el paso 3 (escuchar) antes de terminar solo; 0 = hasta pulsar Detener. */
    var listenMinutes by mutableStateOf(appPrefs?.getInt("listenMinutes", 5) ?: 5)
        private set

    fun changeListenMinutes(m: Int) {
        listenMinutes = m
        runCatching { appPrefs?.putInt("listenMinutes", m); appPrefs?.flush() }
    }

    val tempIps = mutableStateListOf<TempIpEntry>()
    var tempBusy by mutableStateOf(false)
        private set

    private val inventory = Inventory()
    private var job: Job? = null
    @Volatile private var scanner: L2Scanner? = null

    fun checkNpcap() {
        if (Demo.on) return
        npcapOk = Pcap.reload()
        npcapVersion = Pcap.version()
        if (!npcapOk) { devices = emptyList(); selected = null; return }
        val list = runCatching { Pcap.devices() }.onFailure { error = it.message }.getOrDefault(emptyList())
            .filter { !it.isLoopback && it.ipv4 != null && !it.ipv4.startsWith("127.") }
        devices = list
        val local = runCatching { readLocal() }.getOrNull()
        gateway = local?.gateway
        val pref = local?.ipv4?.let { com.aese.ipcalc.core.Ipv4.format(it.address) }
        if (selected == null || list.none { it.name == selected?.name }) {
            selected = list.firstOrNull { it.ipv4 == pref } ?: list.firstOrNull { it.isUp } ?: list.firstOrNull()
        }
    }

    /** Red de la tarjeta elegida (dirección de red, prefijo). */
    private fun localNet(): Pair<Int, Int>? {
        val d = selected ?: return null
        val ip = d.ipv4?.let { Frames.parseIp4(it) } ?: return null
        val pre = (d.prefix ?: 24).coerceIn(0, 32)
        val mask = if (pre == 0) 0 else -1 shl (32 - pre)
        return (ip and mask) to pre
    }

    fun isLocal(ip: String): Boolean {
        val (net, pre) = localNet() ?: return false
        val v = Frames.parseIp4(ip) ?: return false
        val mask = if (pre == 0) 0 else -1 shl (32 - pre)
        return (v and mask) == net
    }

    /**
     * Router solo si es la puerta de enlace del PC, reparte IPs (DHCP), responde por otros
     * (proxy ARP) o al menos 3 equipos distintos lo buscan como su salida.
     * Que un equipo pregunte por otro (por ejemplo el PC por el móvil) no lo convierte en router.
     */
    fun isRouter(h: Host, all: List<Host>): Boolean {
        if (h.isSelf) return false
        val gw = gateway
        if (gw != null && gw in h.ipv4) return true
        if (h.protocols.contains("Servidor DHCP") || h.looksLikeProxyArp) return true
        val askers = all.count { o -> o.mac != h.mac && !o.isSelf && o.asksFor.any { it in h.ipv4 } }
        return askers >= 3
    }

    fun isOtherSubnet(h: Host): Boolean = h.ipv4.any { !isLocal(it) }

    fun start(mode: SearchMode, custom: String, pps: Int, doubleAsk: Boolean) {
        if (running) return
        error = null
        val dev = selected ?: run { error = t("Elige la tarjeta de red conectada a los equipos.", "Choose the network adapter connected to the devices."); return }
        val chosen: List<Block> = when (mode) {
            SearchMode.QUICK -> Targets.quick()
            SearchMode.DEEP -> Targets.deep()
            SearchMode.LISTEN -> emptyList()
            SearchMode.CUSTOM -> Targets.parse(custom).getOrElse { error = it.message; return }
                .also { if (it.isEmpty()) { error = t("Escribe al menos un rango, por ejemplo 10.20.0.0/16", "Enter at least one range, for example 10.20.0.0/16"); return } }
        }
        // La red propia siempre se revisa primero (hasta /20 para no tardar)
        val own = localNet()?.let { (net, pre) -> Block(t("Mi red", "My network"), net, pre.coerceAtLeast(20)) }
        val blocks = if (mode == SearchMode.LISTEN) emptyList() else listOfNotNull(own) + chosen
        val senders = if (doubleAsk) listOf(L2Scanner.Sender.OWN_IP, L2Scanner.Sender.PROBE) else listOf(L2Scanner.Sender.OWN_IP)

        inventory.clear()
        hosts = listOfNotNull(selfHost())
        newDevices = emptySet()
        baseline = KnownDevices.isEmpty()
        baselineInfo = if (baseline) t("Primera búsqueda: los equipos que aparezcan ahora se guardarán como conocidos. ", "First search: the devices that appear now will be saved as known. ") +
            t("En las próximas búsquedas te avisaré de los que sean nuevos.", "In the next searches I will tell you which ones are new.") else null
        conflicts = emptyMap()
        running = true
        progress = if (blocks.isEmpty()) null else 0f
        phase = t("Preparando la tarjeta de red…", "Preparing the network adapter…")
        job = scope.launch {
            var lastVersion = -1L
            val refresher = launch {
                while (isActive) {
                    val v = inventory.changeCount
                    if (v != lastVersion) { lastVersion = v; refresh() }
                    scanner?.let { s ->
                        stats = t("${s.sent.get()} preguntas enviadas · ${s.frames.get()} mensajes escuchados", "${s.sent.get()} requests sent · ${s.frames.get()} messages heard")
                        s.captureError?.let { error = t("La captura se detuvo: $it", "Capture stopped: $it") }
                    }
                    delay(400)
                }
            }
            try {
                inventory.selfMacs = Pcap.ownMacs()
                val s = withContext(Dispatchers.IO) { L2Scanner(dev, inventory) }
                scanner = s
                val swept = HashSet<Int>() // redes /24 ya recorridas completas
                fun markSwept(b: Block) {
                    if (b.lastOctets == null && b.prefix <= 24 && b.size <= 1 shl 16) {
                        b.addresses().filter { it and 0xff == 0 }.forEach { swept += it }
                    }
                }
                if (blocks.isNotEmpty()) {
                    val total = blocks.sumOf { it.size } * senders.size
                    phase = "%,d".format(total).let { n -> t("Paso 1 de 3 · Preguntando \"¿quién tiene esta IP?\" a $n direcciones…", "Step 1 of 3 · Asking \"who has this IP?\" to $n addresses…") }
                    withContext(Dispatchers.IO) {
                        s.sweep(blocks, pps, senders, { !isActive }) { d, tot -> progress = if (tot == 0L) 1f else d.toFloat() / tot }
                    }
                    blocks.forEach(::markSwept)
                    delay(1500)
                }
                // Paso 2: recorrer completas las redes donde apareció alguien (vecinos silenciosos)
                suspend fun followUp(): Int {
                    val pending = (inventory.hintedSubnets() - swept).take(64)
                    if (pending.isEmpty()) return 0
                    val bl = pending.map { Block(Frames.ip4(it) + "/24", it, 24) }
                    swept += pending
                    phase = t("Paso 2 de 3 · Revisando a fondo ${bl.size} red(es) donde apareció algún equipo: ", "Step 2 of 3 · Fully checking ${bl.size} network(s) where a device showed up: ") +
                        bl.take(4).joinToString(", ") { it.label } + if (bl.size > 4) "…" else ""
                    progress = 0f
                    withContext(Dispatchers.IO) {
                        s.sweep(bl, pps, listOf(L2Scanner.Sender.OWN_IP, L2Scanner.Sender.PROBE), { !isActive }) { d, tot ->
                            progress = if (tot == 0L) 1f else d.toFloat() / tot
                        }
                    }
                    delay(1500)
                    return bl.size
                }
                if (mode != SearchMode.LISTEN) followUp()
                val listenStart = System.currentTimeMillis()
                while (isActive) {
                    val limit = listenMinutes
                    val elapsed = System.currentTimeMillis() - listenStart
                    if (limit > 0 && elapsed >= limit * 60_000L) break
                    progress = if (limit > 0) elapsed.toFloat() / (limit * 60_000L) else null
                    val left = if (limit > 0) ((limit * 60_000L - elapsed + 59_999) / 60_000).toInt() else 0
                    phase = t("Paso 3 de 3 · Escuchando la red. Los equipos que se enciendan o hablen aparecerán solos. ",
                        "Step 3 of 3 · Listening to the network. Devices that power on or talk will appear by themselves. ") +
                        if (limit > 0) t("Termina sola en $left min (o pulsa \"Detener\").", "Stops by itself in $left min (or press \"Stop\").")
                        else t("Pulsa \"Detener\" cuando quieras.", "Press \"Stop\" whenever you want.")
                    delay(if (limit > 0) minOf(8000L, limit * 60_000L - elapsed).coerceAtLeast(500) else 8000L)
                    if (mode != SearchMode.LISTEN) followUp()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // detenido por el usuario
            } catch (e: Throwable) {
                error = e.message ?: e.toString()
            } finally {
                refresher.cancel()
                if (baseline) {
                    // Primera vez: todo lo encontrado pasa a ser "conocido"
                    KnownDevices.addAll(inventory.snapshot().filter { !it.isSelf }.associate { it.mac to (it.mainIp ?: "") })
                    baseline = false
                }
                scanner?.let { s -> thread(isDaemon = true) { runCatching { s.close() } } }
                scanner = null
                refresh()
                running = false
                progress = null
                val n = hosts.size
                phase = if (error == null) t("Búsqueda terminada: $n equipo(s) encontrados.", "Search finished: $n device(s) found.") else ""
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    private val localHostName: String? by lazy {
        runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Este mismo PC. No aparece en la captura (sus propias tramas se descartan y nadie le
     * responde a sí mismo), así que se agrega a mano al principio de la lista.
     */
    private fun selfHost(): Host? {
        val d = selected ?: return null
        val ip = d.ipv4 ?: return null
        val extra = tempIps.map { it.ip }.filter { it.isNotBlank() }
        return Host(
            mac = d.mac ?: "este-equipo", ipv4 = listOf(ip), ipv6 = emptyList(),
            names = listOfNotNull(localHostName), protocols = listOf("Este equipo"),
            details = listOfNotNull(
                t("Tarjeta: ${d.description.ifBlank { d.name }}", "Adapter: ${d.description.ifBlank { d.name }}"),
                extra.takeIf { it.isNotEmpty() }?.let { t("IPs extra agregadas por PingScout: ", "Extra IPs added by PingScout: ") + it.joinToString(", ") },
            ),
            vlans = emptyList(), asksFor = emptyList(), firstSeen = 0, lastSeen = 0, packets = 0, isSelf = true,
        )
    }

    // ---------- equipos nuevos ----------
    /** MACs que no estaban en la lista de equipos conocidos. */
    var newDevices by mutableStateOf<Set<String>>(emptySet())
        private set
    var alertsEnabled by mutableStateOf(true)
    /** Mensaje de la primera búsqueda (cuando aún no hay equipos conocidos). */
    var baselineInfo by mutableStateOf<String?>(null)
        private set
    private var baseline = false

    private fun checkNew(list: List<Host>) {
        val others = list.filter { !it.isSelf }
        if (baseline) return
        val fresh = others.filter { it.mac !in newDevices && !KnownDevices.isKnown(it.mac) }
        if (fresh.isEmpty()) return
        newDevices = newDevices + fresh.map { it.mac }
        if (alertsEnabled) {
            val names = fresh.take(3).joinToString(", ") { h -> h.mainIp ?: h.mac }
            DesktopNotifier.notify(
                if (fresh.size == 1) t("Equipo nuevo en tu red", "New device on your network") else t("${fresh.size} equipos nuevos en tu red", "${fresh.size} new devices on your network"),
                names + (Vendors.of(fresh.first().mac)?.let { " · $it" } ?: "") + if (fresh.size > 3) "…" else "",
            )
        }
    }

    fun markAllKnown() {
        KnownDevices.addAll(hosts.filter { !it.isSelf }.associate { it.mac to (it.mainIp ?: it.names.firstOrNull() ?: "") })
        newDevices = emptySet()
    }

    private fun refresh() {
        val self = selfHost()
        hosts = listOfNotNull(self) + inventory.snapshot().filter { !it.isSelf && it.mac != self?.mac }
        conflicts = inventory.conflicts()
        checkNew(hosts)
    }

    // ---------- IP temporal para entrar a un equipo de otra subred ----------

    fun canAddTempIp(): Boolean = OS.isWindows

    /** true si PingScout cambió la configuración de red (también tras un cierre inesperado o un reinicio). */
    var networkModified by mutableStateOf(OS.isWindows && TempIp.saved() != null)
        private set

    init {
        if (OS.isWindows) TempIp.saved()?.added?.forEach { tempIps += TempIpEntry(it, "") }
    }

    fun addTempIp(host: Host, onDone: (String) -> Unit) {
        val target = host.ipv4.firstOrNull { !isLocal(it) } ?: return
        val local = TempIp.saved()?.ip ?: selected?.ipv4 ?: return
        val used = inventory.knownIps() + tempIps.mapNotNull { Frames.parseIp4(it.ip) }
        val free = TempIp.pickFree(target, used) ?: return
        tempBusy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { TempIp.add(local, free, 24) }
            tempBusy = false
            networkModified = TempIp.saved() != null
            r.onSuccess {
                tempIps += TempIpEntry(free, target)
                onDone(t("Listo: tu PC ahora también tiene la IP $free y sigue con internet. Ya puedes entrar a $target.", "Done: your PC now also has the IP $free and still has internet. You can now open $target."))
            }.onFailure { onDone(t("No se pudo agregar la IP: ${it.message}", "Could not add the IP: ${it.message}")) }
        }
    }

    /** Quita las IPs extra y vuelve a la configuración original (DHCP si lo usaba). */
    fun restoreNetwork(onDone: (String) -> Unit) {
        tempBusy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { TempIp.restore() }
            tempBusy = false
            networkModified = TempIp.saved() != null
            r.onSuccess { tempIps.clear(); onDone(it) }
                .onFailure { onDone(t("No se pudo restaurar: ${it.message}. Hazlo a mano: Configuración › Red e Internet › tu conexión › Asignación de IP › Automático (DHCP).", "Could not restore: ${it.message}. Do it by hand: Settings › Network & Internet › your connection › IP assignment › Automatic (DHCP).")) }
        }
    }

    /** Para cerrar la app: restaura bloqueando (pide UAC). */
    fun restoreBlocking(): Result<String> = TempIp.restore().also { networkModified = TempIp.saved() != null }

    // ---------- exportar ----------

    fun exportCsv(file: File) {
        val head = listOf(
            "IP", t("Mi nombre", "My name"), t("Otra subred", "Other subnet"), t("Nuevo", "New"), "MAC", t("Fabricante", "Vendor"),
            t("Tipo probable", "Probable type"), t("Sistema probable", "Probable OS"), t("Puertos abiertos", "Open ports"),
            t("Nombre en la red", "Network name"), "IPv6", "VLAN", t("Protocolos", "Protocols"), t("Pregunta por", "Asks for"), t("Detalles", "Details"),
        )
        val yes = t("sí", "yes"); val no = "no"
        val sb = StringBuilder("\uFEFF" + head.joinToString(";") + "\r\n")
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        hosts.forEach { h ->
            val a = h.ipv4.firstNotNullOfOrNull { Analyses.results[it] }
            sb.append(listOf(
                h.ipv4.joinToString(" "), DeviceNames.of(h.mac) ?: "", if (isOtherSubnet(h)) yes else no, if (h.mac in newDevices) yes else no,
                h.mac, Vendors.of(h.mac) ?: "",
                a?.deviceType ?: "", a?.os ?: "", a?.open?.joinToString(" ") { it.port.toString() } ?: "",
                h.names.joinToString(" "), h.ipv6.joinToString(" "), h.vlans.joinToString(" "),
                h.protocols.joinToString(" ") { protocolLabel(it) }, h.asksFor.take(5).joinToString(" "), h.details.joinToString(" | "),
            ).joinToString(";") { q(it) }).append("\r\n")
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
    }

    fun dispose() {
        job?.cancel()
        scanner?.close()
    }
}

/** Nombre visible de un protocolo de detección (los nombres internos están en español). */
fun protocolLabel(p: String): String = when (p) {
    "Servidor DHCP" -> t("Servidor DHCP", "DHCP server")
    "ARP sondeo" -> t("ARP sondeo", "ARP probe")
    "ARP gratuito" -> t("ARP gratuito", "Gratuitous ARP")
    "Este equipo" -> t("Este equipo", "This PC")
    else -> p
}
