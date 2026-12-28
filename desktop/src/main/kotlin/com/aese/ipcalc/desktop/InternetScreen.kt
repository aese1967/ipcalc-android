package com.aese.ipcalc.desktop

import com.aese.ipcalc.core.t

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.desktop.net.Diag
import com.aese.ipcalc.desktop.net.NetTools
import com.aese.ipcalc.ui.Hint
import com.aese.ipcalc.ui.InputField
import com.aese.ipcalc.ui.MonoText
import com.aese.ipcalc.ui.ResultRow
import com.aese.ipcalc.ui.SectionCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Estado de la pestaña "Internet". Vive mientras la ventana esté abierta. */
class InternetController(private val scope: CoroutineScope, private val gateway: () -> String?) {

    fun gatewayIp(): String? = runCatching { gateway() }.getOrNull()

    // ---------- IP pública ----------
    var publicIp by mutableStateOf<NetTools.PublicIp?>(null)
        internal set
    var publicBusy by mutableStateOf(false)
        private set
    var publicError by mutableStateOf<String?>(null)
        private set

    fun loadPublicIp() {
        if (publicBusy) return
        publicBusy = true; publicError = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { NetTools.publicIp() } }
                .onSuccess { publicIp = it }
                .onFailure { publicError = t("Sin conexión a internet o servicio no disponible (${it.message})", "No internet connection or service unavailable (${it.message})") }
            publicBusy = false
        }
    }

    // ---------- DNS ----------
    var dnsResult by mutableStateOf<NetTools.DnsResult?>(null)
        internal set
    var dnsError by mutableStateOf<String?>(null)
        private set

    fun lookup(name: String) {
        dnsError = null; dnsResult = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { NetTools.dns(name) } }
                .onSuccess { dnsResult = it }
                .onFailure { dnsError = t("No se pudo resolver \"$name\": el dominio no existe o no hay DNS disponible.", "Could not resolve \"$name\": the domain does not exist or no DNS is available.") }
        }
    }

    // ---------- velocidad ----------
    var speedRunning by mutableStateOf(false)
        private set
    var speedPhase by mutableStateOf("")
        internal set
    var speedFraction by mutableStateOf(0f)
        private set
    var latencyMs by mutableStateOf<Double?>(null)
        internal set
    var downMbps by mutableStateOf<Double?>(null)
        internal set
    var upMbps by mutableStateOf<Double?>(null)
        internal set
    var speedError by mutableStateOf<String?>(null)
        private set
    private var speedJob: Job? = null

    fun startSpeed() {
        if (speedRunning) return
        speedRunning = true; speedError = null; latencyMs = null; downMbps = null; upMbps = null
        speedJob = scope.launch {
            try {
                speedPhase = t("Midiendo latencia…", "Measuring latency…"); speedFraction = 0f
                latencyMs = withContext(Dispatchers.IO) { NetTools.latency() }
                speedPhase = t("Midiendo descarga…", "Measuring download…")
                downMbps = withContext(Dispatchers.IO) {
                    NetTools.throughput(false, cancelled = { !speedRunning }) { m, f -> downMbps = m; speedFraction = f / 2 }
                }
                speedPhase = t("Midiendo subida…", "Measuring upload…")
                upMbps = withContext(Dispatchers.IO) {
                    NetTools.throughput(true, streams = 3, cancelled = { !speedRunning }) { m, f -> upMbps = m; speedFraction = 0.5f + f / 2 }
                }
                speedPhase = t("Prueba terminada", "Test finished")
            } catch (e: kotlinx.coroutines.CancellationException) {
                speedPhase = t("Detenida", "Stopped")
            } catch (e: Exception) {
                speedError = e.message ?: e.toString(); speedPhase = ""
            } finally {
                speedRunning = false; speedFraction = 1f
            }
        }
    }

    fun stopSpeed() { speedRunning = false; speedJob?.cancel() }

    // ---------- ping continuo ----------
    /** Muestras: tiempo en ms, o null si se perdió el paquete. */
    val samples = mutableStateListOf<Double?>()
    var pingHost by mutableStateOf("")
        internal set
    var pinging by mutableStateOf(false)
        private set
    private var pingProc: Process? = null

    fun startPing(host: String) {
        stopPing()
        val h = host.trim().ifEmpty { return }
        samples.clear(); pingHost = h; pinging = true
        pingProc = NetTools.stream(NetTools.continuousPingCmd(h), onLine = { line ->
            Diag.parsePingLine(line)?.let { ev ->
                scope.launch {
                    samples.add((ev as? Diag.PingEvent.Reply)?.ms)
                    if (samples.size > 3600) samples.removeAt(0)
                }
            }
        }, onEnd = { scope.launch { pinging = false } })
    }

    fun stopPing() {
        pingProc?.let { p -> p.descendants().forEach { it.destroy() }; p.destroy() }
        pingProc = null
        pinging = false
    }

    // ---------- traceroute ----------
    val hops = mutableStateListOf<Diag.Hop>()
    var traceHost by mutableStateOf("")
        internal set
    var tracing by mutableStateOf(false)
        private set
    var traceTargetIp by mutableStateOf<String?>(null)
        internal set
    private var traceProc: Process? = null

    fun startTrace(host: String) {
        stopTrace()
        val h = host.trim().ifEmpty { return }
        hops.clear(); traceHost = h; tracing = true; traceTargetIp = null
        scope.launch {
            traceTargetIp = withContext(Dispatchers.IO) { runCatching { java.net.InetAddress.getByName(h).hostAddress }.getOrNull() }
        }
        traceProc = NetTools.stream(NetTools.tracerouteCmd(h), onLine = { line ->
            Diag.parseHop(line)?.let { hop -> scope.launch { hops.add(hop) } }
        }, onEnd = { scope.launch { tracing = false } })
    }

    fun stopTrace() {
        traceProc?.destroy(); traceProc = null; tracing = false
    }

    fun dispose() { stopPing(); stopTrace(); stopSpeed() }
}

private fun fmt(v: Double?, digits: Int = 0) = v?.let { "%.${digits}f".format(it) } ?: "—"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InternetScreen(vm: InternetController) {
    var dnsName by rememberSaveable { mutableStateOf("google.com") }
    var pingTarget by rememberSaveable { mutableStateOf("8.8.8.8") }
    var traceTarget by rememberSaveable { mutableStateOf("google.com") }
    val gw = vm.gatewayIp()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ---------- IP pública ----------
        item {
            SectionCard(t("Mi IP pública", "My public IP")) {
                Hint(t("La dirección con la que sales a internet (la que ven las páginas web). No es la de tu PC en la red local.", "The address you use on the internet (the one websites see). It is not your PC's address on the local network."))
                vm.publicIp?.let { p ->
                    ResultRow(t("IP pública", "Public IP"), p.ip)
                    p.provider?.let { ResultRow(t("Proveedor", "Provider"), it, mono = false) }
                    p.place?.let { ResultRow(t("Ubicación aproximada", "Approximate location"), it, mono = false) }
                }
                vm.publicError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = { vm.loadPublicIp() }, enabled = !vm.publicBusy) {
                    Text(if (vm.publicIp == null) t("Ver mi IP pública", "Show my public IP") else t("Actualizar", "Refresh"))
                }
            }
        }

        // ---------- velocidad ----------
        item {
            SectionCard(t("Velocidad de internet", "Internet speed")) {
                Hint(t("Mide cuánto tarda en responder internet (latencia) y la velocidad de descarga y subida. Dura unos 20 segundos y usa los servidores de Cloudflare.", "Measures how long the internet takes to respond (latency) and the download and upload speed. Takes about 20 seconds and uses Cloudflare's servers."))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    BigNumber(t("Latencia", "Latency"), fmt(vm.latencyMs), "ms")
                    BigNumber(t("Descarga", "Download"), fmt(vm.downMbps, 1), "Mbps")
                    BigNumber(t("Subida", "Upload"), fmt(vm.upMbps, 1), "Mbps")
                }
                if (vm.speedRunning) LinearProgressIndicator(progress = { vm.speedFraction }, modifier = Modifier.fillMaxWidth())
                if (vm.speedPhase.isNotEmpty()) Hint(vm.speedPhase)
                vm.speedError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (vm.speedRunning) OutlinedButton(onClick = { vm.stopSpeed() }) { Text(t("Detener", "Stop")) }
                else Button(onClick = { vm.startSpeed() }) { Text(t("Medir velocidad", "Measure speed")) }
            }
        }

        // ---------- ping continuo ----------
        item {
            SectionCard(t("Ping continuo (cortes y pérdida de paquetes)", "Continuous ping (drops and packet loss)")) {
                Hint(t("Hace un ping por segundo y dibuja el tiempo de respuesta. Las barras rojas son paquetes perdidos: si aparecen a menudo, la conexión se corta.", "Pings once per second and plots the response time. Red bars are lost packets: if they show up often, the connection is dropping."))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    gw?.let { g -> AssistChip(onClick = { pingTarget = g }, label = { Text(t("Mi router ($g)", "My router ($g)")) }) }
                    AssistChip(onClick = { pingTarget = "8.8.8.8" }, label = { Text("Google 8.8.8.8") })
                    AssistChip(onClick = { pingTarget = "1.1.1.1" }, label = { Text("Cloudflare 1.1.1.1") })
                    AssistChip(onClick = { pingTarget = "google.com" }, label = { Text("google.com") })
                }
                InputField(pingTarget, { pingTarget = it }, t("Equipo o sitio", "Device or site"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.pinging) OutlinedButton(onClick = { vm.stopPing() }) { Text(t("Detener", "Stop")) }
                    else Button(onClick = { vm.startPing(pingTarget) }) { Text(t("Empezar", "Start")) }
                }
                val samples = vm.samples.toList()
                if (samples.isNotEmpty()) {
                    val s = Diag.stats(samples)
                    Text(
                        t("${vm.pingHost}: ${s.sent} enviados · ${s.received} recibidos · ", "${vm.pingHost}: ${s.sent} sent · ${s.received} received · ") +
                            t("${fmt(s.lossPercent, 1)}% perdidos", "${fmt(s.lossPercent, 1)}% lost"),
                        fontWeight = FontWeight.SemiBold,
                        color = if (s.lossPercent > 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Hint(t("Mín ${fmt(s.min)} ms · Media ${fmt(s.avg)} ms · Máx ${fmt(s.max)} ms · Variación (jitter) ${fmt(s.jitter)} ms", "Min ${fmt(s.min)} ms · Avg ${fmt(s.avg)} ms · Max ${fmt(s.max)} ms · Jitter ${fmt(s.jitter)} ms"))
                    PingChart(samples.takeLast(120))
                    Hint(verdict(s))
                }
            }
        }

        // ---------- traceroute ----------
        item {
            SectionCard(t("Traceroute (camino hasta un sitio)", "Traceroute (path to a site)")) {
                Hint(t("Muestra por qué routers pasa tu conexión hasta llegar al destino y en cuál se corta. Puede tardar hasta un minuto.", "Shows which routers your connection goes through to reach the destination and where it breaks. Can take up to a minute."))
                InputField(traceTarget, { traceTarget = it }, t("Sitio o IP de destino", "Destination site or IP"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.tracing) OutlinedButton(onClick = { vm.stopTrace() }) { Text(t("Detener", "Stop")) }
                    else Button(onClick = { vm.startTrace(traceTarget) }) { Text(t("Trazar ruta", "Trace route")) }
                }
                if (vm.tracing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val hops = vm.hops.toList()
                hops.forEach { h ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonoText("%2d".format(h.number), Modifier.width(28.dp))
                        MonoText(h.ip ?: t("sin respuesta", "no response"), Modifier.weight(1f))
                        MonoText(if (h.noReply) "* * *" else "${fmt(h.avgMs)} ms")
                    }
                }
                if (!vm.tracing && hops.isNotEmpty()) {
                    val reached = vm.traceTargetIp != null && hops.any { it.ip == vm.traceTargetIp }
                    val cut = Diag.cutAfter(hops, reached)
                    when {
                        reached -> Text(t("✔ Llegó al destino en ${hops.last { it.ip == vm.traceTargetIp }.number} saltos.", "✔ Reached the destination in ${hops.last { it.ip == vm.traceTargetIp }.number} hops."), color = Palette.Green700, fontWeight = FontWeight.SemiBold)
                        cut != null -> Text(
                            t("La conexión deja de responder después del salto ${cut.number} (${cut.ip ?: "?"}). ", "The connection stops responding after hop ${cut.number} (${cut.ip ?: "?"}). ") +
                                t("El problema suele estar en el siguiente equipo de la ruta.", "The problem is usually at the next device on the route."),
                            color = MaterialTheme.colorScheme.error,
                        )
                        else -> Hint(t("Algunos routers no responden al traceroute aunque funcionen bien (salen como * * *). Es normal.", "Some routers do not answer traceroute even when they work fine (shown as * * *). This is normal."))
                    }
                }
            }
        }

        // ---------- DNS ----------
        item {
            SectionCard(t("Consulta DNS", "DNS lookup")) {
                Hint(t("Averigua qué IP tiene un dominio (por ejemplo google.com), o qué nombre tiene una IP. Usa los DNS configurados en tu PC.", "Finds the IP of a domain (for example google.com), or the name of an IP. Uses the DNS servers configured on your PC."))
                InputField(dnsName, { dnsName = it }, t("Dominio o IP", "Domain or IP"), onDone = { vm.lookup(dnsName) })
                Button(onClick = { vm.lookup(dnsName) }) { Text(t("Consultar", "Look up")) }
                vm.dnsResult?.let { r ->
                    r.addresses.forEach { ResultRow(if (it.contains(':')) "IPv6" else "IPv4", it) }
                    r.reverse?.let { ResultRow(t("Nombre", "Name"), it) }
                    Hint(t("Respondido en ${r.ms} ms", "Answered in ${r.ms} ms"))
                }
                vm.dnsError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun verdict(s: Diag.PingStats): String = when {
    s.sent < 5 -> t("Midiendo…", "Measuring…")
    s.lossPercent >= 10 -> t("Conexión mala: se pierden muchos paquetes (cortes frecuentes).", "Bad connection: many packets are lost (frequent drops).")
    s.lossPercent > 1 -> t("Hay pérdidas ocasionales: puede haber microcortes.", "Occasional losses: there may be micro-drops.")
    (s.avg ?: 0.0) > 150 -> t("Sin cortes, pero la respuesta es lenta (latencia alta).", "No drops, but responses are slow (high latency).")
    (s.jitter ?: 0.0) > 30 -> t("Sin cortes, pero la latencia varía mucho (malo para llamadas y juegos).", "No drops, but latency varies a lot (bad for calls and games).")
    else -> t("Conexión estable.", "Stable connection.")
}

@Composable
private fun BigNumber(label: String, value: String, unit: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(" $unit", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Gráfico del ping: línea con el tiempo de respuesta y barras rojas en los paquetes perdidos. */
@Composable
private fun PingChart(samples: List<Double?>) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val lost = MaterialTheme.colorScheme.error
    val max = (samples.filterNotNull().maxOrNull() ?: 10.0).coerceAtLeast(10.0) * 1.15
    Column {
        Canvas(Modifier.fillMaxWidth().height(140.dp)) {
            val n = 120
            val stepX = size.width / (n - 1)
            for (i in 0..3) {
                val y = size.height * i / 4
                drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            val offset = n - samples.size
            val path = Path()
            var started = false
            samples.forEachIndexed { i, v ->
                val x = (offset + i) * stepX
                if (v == null) {
                    drawLine(lost.copy(alpha = 0.8f), Offset(x, 0f), Offset(x, size.height), strokeWidth = stepX.coerceAtLeast(2f))
                    started = false
                } else {
                    val y = size.height - (v / max * size.height).toFloat()
                    if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
                }
            }
            drawPath(path, line, style = Stroke(width = 2.5f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Hint(t("hace 2 min", "2 min ago"))
            Hint(t("máx. del gráfico ", "chart max ") + "%.0f".format(max) + " ms")
            Hint(t("ahora", "now"))
        }
    }
}
