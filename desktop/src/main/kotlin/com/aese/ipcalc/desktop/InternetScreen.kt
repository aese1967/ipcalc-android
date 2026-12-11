package com.aese.ipcalc.desktop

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
        private set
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
                .onFailure { publicError = "Sin conexión a internet o servicio no disponible (${it.message})" }
            publicBusy = false
        }
    }

    // ---------- DNS ----------
    var dnsResult by mutableStateOf<NetTools.DnsResult?>(null)
        private set
    var dnsError by mutableStateOf<String?>(null)
        private set

    fun lookup(name: String) {
        dnsError = null; dnsResult = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { NetTools.dns(name) } }
                .onSuccess { dnsResult = it }
                .onFailure { dnsError = "No se pudo resolver \"$name\": el dominio no existe o no hay DNS disponible." }
        }
    }

    // ---------- velocidad ----------
    var speedRunning by mutableStateOf(false)
        private set
    var speedPhase by mutableStateOf("")
        private set
    var speedFraction by mutableStateOf(0f)
        private set
    var latencyMs by mutableStateOf<Double?>(null)
        private set
    var downMbps by mutableStateOf<Double?>(null)
        private set
    var upMbps by mutableStateOf<Double?>(null)
        private set
    var speedError by mutableStateOf<String?>(null)
        private set
    private var speedJob: Job? = null

    fun startSpeed() {
        if (speedRunning) return
        speedRunning = true; speedError = null; latencyMs = null; downMbps = null; upMbps = null
        speedJob = scope.launch {
            try {
                speedPhase = "Midiendo latencia…"; speedFraction = 0f
                latencyMs = withContext(Dispatchers.IO) { NetTools.latency() }
                speedPhase = "Midiendo descarga…"
                downMbps = withContext(Dispatchers.IO) {
                    NetTools.throughput(false, cancelled = { !speedRunning }) { m, f -> downMbps = m; speedFraction = f / 2 }
                }
                speedPhase = "Midiendo subida…"
                upMbps = withContext(Dispatchers.IO) {
                    NetTools.throughput(true, streams = 3, cancelled = { !speedRunning }) { m, f -> upMbps = m; speedFraction = 0.5f + f / 2 }
                }
                speedPhase = "Prueba terminada"
            } catch (e: kotlinx.coroutines.CancellationException) {
                speedPhase = "Detenida"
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
        private set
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
        private set
    var tracing by mutableStateOf(false)
        private set
    var traceTargetIp by mutableStateOf<String?>(null)
        private set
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
            SectionCard("Mi IP pública") {
                Hint("La dirección con la que sales a internet (la que ven las páginas web). No es la de tu PC en la red local.")
                vm.publicIp?.let { p ->
                    ResultRow("IP pública", p.ip)
                    p.provider?.let { ResultRow("Proveedor", it, mono = false) }
                    p.place?.let { ResultRow("Ubicación aproximada", it, mono = false) }
                }
                vm.publicError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = { vm.loadPublicIp() }, enabled = !vm.publicBusy) {
                    Text(if (vm.publicIp == null) "Ver mi IP pública" else "Actualizar")
                }
            }
        }

        // ---------- velocidad ----------
        item {
            SectionCard("Velocidad de internet") {
                Hint("Mide cuánto tarda en responder internet (latencia) y la velocidad de descarga y subida. Dura unos 20 segundos y usa los servidores de Cloudflare.")
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    BigNumber("Latencia", fmt(vm.latencyMs), "ms")
                    BigNumber("Descarga", fmt(vm.downMbps, 1), "Mbps")
                    BigNumber("Subida", fmt(vm.upMbps, 1), "Mbps")
                }
                if (vm.speedRunning) LinearProgressIndicator(progress = { vm.speedFraction }, modifier = Modifier.fillMaxWidth())
                if (vm.speedPhase.isNotEmpty()) Hint(vm.speedPhase)
                vm.speedError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (vm.speedRunning) OutlinedButton(onClick = { vm.stopSpeed() }) { Text("Detener") }
                else Button(onClick = { vm.startSpeed() }) { Text("Medir velocidad") }
            }
        }

        // ---------- ping continuo ----------
        item {
            SectionCard("Ping continuo (cortes y pérdida de paquetes)") {
                Hint("Hace un ping por segundo y dibuja el tiempo de respuesta. Las barras rojas son paquetes perdidos: si aparecen a menudo, la conexión se corta.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    gw?.let { g -> AssistChip(onClick = { pingTarget = g }, label = { Text("Mi router ($g)") }) }
                    AssistChip(onClick = { pingTarget = "8.8.8.8" }, label = { Text("Google 8.8.8.8") })
                    AssistChip(onClick = { pingTarget = "1.1.1.1" }, label = { Text("Cloudflare 1.1.1.1") })
                    AssistChip(onClick = { pingTarget = "google.com" }, label = { Text("google.com") })
                }
                InputField(pingTarget, { pingTarget = it }, "Equipo o sitio")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.pinging) OutlinedButton(onClick = { vm.stopPing() }) { Text("Detener") }
                    else Button(onClick = { vm.startPing(pingTarget) }) { Text("Empezar") }
                }
                val samples = vm.samples.toList()
                if (samples.isNotEmpty()) {
                    val s = Diag.stats(samples)
                    Text(
                        "${vm.pingHost}: ${s.sent} enviados · ${s.received} recibidos · " +
                            "${fmt(s.lossPercent, 1)}% perdidos",
                        fontWeight = FontWeight.SemiBold,
                        color = if (s.lossPercent > 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Hint("Mín ${fmt(s.min)} ms · Media ${fmt(s.avg)} ms · Máx ${fmt(s.max)} ms · Variación (jitter) ${fmt(s.jitter)} ms")
                    PingChart(samples.takeLast(120))
                    Hint(verdict(s))
                }
            }
        }

        // ---------- traceroute ----------
        item {
            SectionCard("Traceroute (camino hasta un sitio)") {
                Hint("Muestra por qué routers pasa tu conexión hasta llegar al destino y en cuál se corta. Puede tardar hasta un minuto.")
                InputField(traceTarget, { traceTarget = it }, "Sitio o IP de destino")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.tracing) OutlinedButton(onClick = { vm.stopTrace() }) { Text("Detener") }
                    else Button(onClick = { vm.startTrace(traceTarget) }) { Text("Trazar ruta") }
                }
                if (vm.tracing) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                val hops = vm.hops.toList()
                hops.forEach { h ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonoText("%2d".format(h.number), Modifier.width(28.dp))
                        MonoText(h.ip ?: "sin respuesta", Modifier.weight(1f))
                        MonoText(if (h.noReply) "* * *" else "${fmt(h.avgMs)} ms")
                    }
                }
                if (!vm.tracing && hops.isNotEmpty()) {
                    val reached = vm.traceTargetIp != null && hops.any { it.ip == vm.traceTargetIp }
                    val cut = Diag.cutAfter(hops, reached)
                    when {
                        reached -> Text("✔ Llegó al destino en ${hops.last { it.ip == vm.traceTargetIp }.number} saltos.", color = Palette.Green700, fontWeight = FontWeight.SemiBold)
                        cut != null -> Text(
                            "La conexión deja de responder después del salto ${cut.number} (${cut.ip ?: "?"}). " +
                                "El problema suele estar en el siguiente equipo de la ruta.",
                            color = MaterialTheme.colorScheme.error,
                        )
                        else -> Hint("Algunos routers no responden al traceroute aunque funcionen bien (salen como * * *). Es normal.")
                    }
                }
            }
        }

        // ---------- DNS ----------
        item {
            SectionCard("Consulta DNS") {
                Hint("Averigua qué IP tiene un dominio (por ejemplo google.com), o qué nombre tiene una IP. Usa los DNS configurados en tu PC.")
                InputField(dnsName, { dnsName = it }, "Dominio o IP", onDone = { vm.lookup(dnsName) })
                Button(onClick = { vm.lookup(dnsName) }) { Text("Consultar") }
                vm.dnsResult?.let { r ->
                    r.addresses.forEach { ResultRow(if (it.contains(':')) "IPv6" else "IPv4", it) }
                    r.reverse?.let { ResultRow("Nombre", it) }
                    Hint("Respondido en ${r.ms} ms")
                }
                vm.dnsError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun verdict(s: Diag.PingStats): String = when {
    s.sent < 5 -> "Midiendo…"
    s.lossPercent >= 10 -> "Conexión mala: se pierden muchos paquetes (cortes frecuentes)."
    s.lossPercent > 1 -> "Hay pérdidas ocasionales: puede haber microcortes."
    (s.avg ?: 0.0) > 150 -> "Sin cortes, pero la respuesta es lenta (latencia alta)."
    (s.jitter ?: 0.0) > 30 -> "Sin cortes, pero la latencia varía mucho (malo para llamadas y juegos)."
    else -> "Conexión estable."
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
            Hint("hace 2 min")
            Hint("máx. del gráfico ${"%.0f".format(max)} ms")
            Hint("ahora")
        }
    }
}
