package com.aese.ipcalc.desktop

import com.aese.ipcalc.core.t

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.desktop.net.ServiceProbe
import com.aese.ipcalc.ui.Hint
import com.aese.ipcalc.ui.MonoText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Resultados de "Analizar equipo" por IP, para mostrarlos también en la tarjeta. */
object Analyses {
    val results = mutableStateMapOf<String, ServiceProbe.Report>()
}

/** Ventana de "Analizar equipo": puertos, servicios, tipo de equipo y sistema probable. */
@Composable
fun AnalyzeDialog(ip: String, vendor: String?, onClose: () -> Unit) {
    var round by remember { mutableStateOf(0) }
    var checked by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(ServiceProbe.PORTS.size) }
    var phase by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(Analyses.results[ip]) }
    val scope = rememberCoroutineScope()

    DisposableEffect(ip, round) {
        var cancelled = false
        if (round > 0 || report == null) {
            running = true; report = null; checked = 0
            scope.launch {
                try {
                    phase = t("Midiendo respuesta (TTL)…", "Measuring response (TTL)…")
                    val ttl = withContext(Dispatchers.IO) { ServiceProbe.pingTtl(ip) }
                    phase = t("Revisando ${ServiceProbe.PORTS.size} puertos…", "Checking ${ServiceProbe.PORTS.size} ports…")
                    val r = withContext(Dispatchers.IO) {
                        ServiceProbe.analyze(ip, ttl, vendor, isCancelled = { cancelled }) { d, tot -> checked = d; total = tot }
                    }
                    if (!cancelled) { Analyses.results[ip] = r; report = r }
                } finally {
                    running = false
                }
            }
        }
        onDispose { cancelled = true }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("Analizar $ip", "Analyze $ip")) },
        text = {
            Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val r = report
                if (running || r == null) {
                    Hint(phase)
                    LinearProgressIndicator(progress = { if (total == 0) 0f else checked.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                    Hint(t("Esto tarda unos segundos. Solo se conecta a los puertos, no cambia nada en el equipo.", "This takes a few seconds. It only connects to the ports and changes nothing on the device."))
                } else {
                    Text(t("Tipo probable: ${r.deviceType}", "Probable type: ${r.deviceType}"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(t("Sistema probable: ${r.os}", "Probable OS: ${r.os}"), fontWeight = FontWeight.SemiBold)
                    if (r.reasons.isNotEmpty()) Hint(t("Por qué: ", "Why: ") + r.reasons.joinToString(", "))
                    Text(
                        if (r.open.isEmpty()) t("No hay puertos abiertos de los ${ServiceProbe.PORTS.size} revisados.", "None of the ${ServiceProbe.PORTS.size} checked ports is open.")
                        else t("Puertos abiertos (${r.open.size}):", "Open ports (${r.open.size}):"),
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        r.open.forEach { p ->
                            Row {
                                MonoText("%5d".format(p.port), Modifier.width(56.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.service, style = MaterialTheme.typography.bodyMedium)
                                    p.banner?.let { MonoText(it, size = 11) }
                                }
                                if (p.port in WEB_PORTS) {
                                    TextButton(onClick = { openInBrowser(webUrl(ip, p.port)) }) { Text(t("Abrir", "Open")) }
                                }
                            }
                        }
                    }
                    Hint(t("Es una estimación (como nmap): un firewall puede ocultar puertos y algunos equipos imitan a otros.", "It is an estimate (like nmap): a firewall can hide ports and some devices imitate others."))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(t("Cerrar", "Close")) } },
        dismissButton = { TextButton(onClick = { round++ }, enabled = !running) { Text(t("Analizar de nuevo", "Analyze again")) } },
    )
}

private val WEB_PORTS = setOf(80, 81, 443, 3000, 5000, 5001, 8000, 8080, 8081, 8123, 8443, 8888, 9000, 9999, 10000)

private fun webUrl(ip: String, port: Int) = when (port) {
    80 -> "http://$ip"
    443 -> "https://$ip"
    5001, 8443 -> "https://$ip:$port"
    else -> "http://$ip:$port"
}

/** "Analizar todos": analiza la lista completa, de a 3 equipos a la vez. */
object BulkAnalysis {
    var running by mutableStateOf(false)
        private set
    var done by mutableStateOf(0)
        private set
    var total by mutableStateOf(0)
        private set
    @Volatile private var cancelled = false

    fun start(scope: kotlinx.coroutines.CoroutineScope, targets: List<Pair<String, String?>>) {
        if (running || targets.isEmpty()) return
        running = true; done = 0; total = targets.size; cancelled = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
                    try {
                        targets.map { (ip, vendor) ->
                            pool.submit {
                                if (!cancelled) {
                                    val ttl = ServiceProbe.pingTtl(ip)
                                    val r = ServiceProbe.analyze(ip, ttl, vendor, isCancelled = { cancelled })
                                    if (!cancelled) scope.launch { Analyses.results[ip] = r }
                                }
                                scope.launch { done++ }
                            }
                        }.forEach { runCatching { it.get() } }
                    } finally {
                        pool.shutdownNow()
                    }
                }
            } finally {
                running = false
            }
        }
    }

    fun cancel() { cancelled = true }
}
