package com.aese.ipcalc.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.desktop.l2.Host
import com.aese.ipcalc.desktop.l2.Pcap
import com.aese.ipcalc.scan.NetworkController
import com.aese.ipcalc.ui.AppNav
import com.aese.ipcalc.ui.Hint
import com.aese.ipcalc.ui.InputField
import com.aese.ipcalc.ui.LocalNotify
import com.aese.ipcalc.ui.MonoText
import com.aese.ipcalc.ui.SectionCard
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI

fun openInBrowser(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeepScanScreen(vm: DeepScanController, net: NetworkController, nav: AppNav, onHelp: () -> Unit) {
    var pingTarget by remember { mutableStateOf<String?>(null) }
    pingTarget?.let { PingDialog(net, it) { pingTarget = null } }
    var analyzeTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }
    analyzeTarget?.let { (ip, vendor) -> AnalyzeDialog(ip, vendor) { analyzeTarget = null } }
    LaunchedEffect(Unit) { if (!vm.running) vm.checkNpcap() }
    var mode by rememberSaveable { mutableStateOf(SearchMode.QUICK) }
    var custom by rememberSaveable { mutableStateOf("") }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var pps by rememberSaveable { mutableStateOf("3000") }
    var doubleAsk by rememberSaveable { mutableStateOf(false) }
    var onlyOther by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    val notify = LocalNotify.current

    val shown = vm.hosts.filter { h ->
        (!onlyOther || vm.isOtherSubnet(h)) && (filter.isBlank() || listOf(
            h.ipv4.joinToString(" "), h.mac, h.names.joinToString(" "), Vendors.of(h.mac) ?: "",
        ).any { it.contains(filter.trim(), ignoreCase = true) })
    }
    val otherCount = vm.hosts.count { vm.isOtherSubnet(it) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    hqPainter(if (LocalAppTheme.current.isDark) "logo_dark.png" else "logo_light.png"),
                    contentDescription = "PingScout",
                    modifier = Modifier.height(72.dp),
                    contentScale = ContentScale.Fit,
                )
                Text(
                    "v$APP_VERSION",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, top = 24.dp),
                )
                Spacer(Modifier.weight(1f))
                ThemePicker()
            }
        }

        if (!vm.npcapOk) {
            item { NpcapMissingCard(onRetry = { vm.checkNpcap() }, onHelp = onHelp) }
        } else {
            item {
                SectionCard("1. Tarjeta de red") {
                    DeviceSelector(vm)
                    Hint("Elige la tarjeta (cable o Wi-Fi) que está conectada a la misma red que los equipos que buscas.")
                }
            }
            item {
                SectionCard("2. Tipo de búsqueda") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchMode.entries.forEach { m ->
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.title) }, enabled = !vm.running)
                        }
                    }
                    Hint(mode.description)
                    if (mode == SearchMode.CUSTOM) {
                        InputField(
                            custom, { custom = it }, "Rangos a revisar",
                            placeholder = "10.20.0.0/16, 192.168.50.1-192.168.50.100, 172.16.10.50",
                        )
                    }
                    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Ocultar opciones avanzadas" else "Opciones avanzadas") }
                    if (advanced) {
                        InputField(pps, { pps = it.filter(Char::isDigit).take(5) }, "Velocidad (preguntas por segundo)", numeric = true)
                        Hint("Más rápido termina antes pero carga más la red. En Wi-Fi conviene 1000 o menos.")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = doubleAsk, onCheckedChange = { doubleAsk = it })
                            Text("Preguntar dos veces de forma distinta (más compatible, tarda el doble)")
                        }
                    }
                }
            }
            item {
                SectionCard("3. Buscar") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (vm.running) {
                            Button(
                                onClick = { vm.stop() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.height(52.dp),
                            ) {
                                Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(8.dp)); Text("Detener")
                            }
                        } else {
                            Button(
                                onClick = { vm.start(mode, custom, pps.toIntOrNull()?.coerceIn(100, 20000) ?: 3000, doubleAsk) },
                                colors = ButtonDefaults.buttonColors(containerColor = Palette.Green700, contentColor = androidx.compose.ui.graphics.Color.White),
                                modifier = Modifier.height(52.dp),
                                enabled = vm.selected != null,
                            ) {
                                Icon(Icons.Filled.Search, null); Spacer(Modifier.width(8.dp))
                                Text("Buscar todos los equipos", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                    vm.progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) }
                    if (vm.running && vm.progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    if (vm.phase.isNotEmpty()) Text(vm.phase, style = MaterialTheme.typography.bodyMedium)
                    if (vm.stats.isNotEmpty() && vm.running) Hint(vm.stats)
                    vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        if (vm.networkModified || vm.tempIps.isNotEmpty()) {
            item { TempIpsCard(vm) }
        }

        if (vm.conflicts.isNotEmpty()) {
            item {
                WarningCard(
                    "Conflicto de IP",
                    vm.conflicts.entries.take(5).joinToString("\n") { (ip, macs) -> "$ip la usan ${macs.size} equipos: ${macs.joinToString(", ")}" } +
                        "\nDos equipos con la misma IP fallan de forma intermitente. Cambia la IP de uno de ellos.",
                )
            }
        }

        if (vm.hosts.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${vm.hosts.size} equipos encontrados" + (if (otherCount > 0) " · $otherCount en otra subred" else "") +
                            (if (vm.newDevices.isNotEmpty()) " · ${vm.newDevices.size} NUEVOS" else ""),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = onlyOther, onClick = { onlyOther = !onlyOther }, label = { Text("Solo de otra subred") })
                        OutlinedButton(onClick = {
                            val fd = FileDialog(null as Frame?, "Guardar lista de equipos", FileDialog.SAVE)
                            fd.file = "equipos.csv"
                            fd.isVisible = true
                            if (fd.file != null) {
                                val f = File(fd.directory, fd.file.let { if (it.endsWith(".csv", true)) it else "$it.csv" })
                                runCatching { vm.exportCsv(f) }
                                    .onSuccess { notify("Guardado en ${f.absolutePath}") }
                                    .onFailure { notify("No se pudo guardar: ${it.message}") }
                            }
                        }) { Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text("Guardar lista (Excel)") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = vm.alertsEnabled, onCheckedChange = { vm.alertsEnabled = it })
                        Text("Avisarme cuando aparezca un equipo nuevo", Modifier.weight(1f))
                        if (vm.newDevices.isNotEmpty()) {
                            TextButton(onClick = { vm.markAllKnown(); notify("Todos los equipos de la lista quedan como conocidos") }) {
                                Text("Marcar todos como conocidos")
                            }
                        }
                    }
                    vm.baselineInfo?.let { Hint(it) }
                    InputField(filter, { filter = it }, "Filtrar por IP, nombre, MAC o fabricante")
                }
            }
        }
        items(shown, key = { it.mac }) { h -> HostCard(h, vm, nav, onPing = { ip -> pingTarget = ip }, onAnalyze = { ip, v -> analyzeTarget = ip to v }) }
        if (!vm.running && vm.hosts.isEmpty() && vm.npcapOk && vm.phase.isNotEmpty()) {
            item {
                Hint(
                    "No apareció ningún equipo. Revisa que el cable esté conectado y el equipo encendido, prueba " +
                        "\"A fondo\" o \"Preguntar dos veces\" en las opciones avanzadas, y mira la Ayuda."
                )
            }
        }
    }
}

internal object Palette {
    val Green700 = androidx.compose.ui.graphics.Color(0xFF2E7D32)
}

@Composable
private fun DeviceSelector(vm: DeepScanController) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = !vm.running, modifier = Modifier.fillMaxWidth()) {
            Text(vm.selected?.label ?: "No hay tarjetas de red con IP", Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            vm.devices.forEach { d ->
                DropdownMenuItem(text = { Text(d.label) }, onClick = { vm.selected = d; open = false })
            }
            DropdownMenuItem(text = { Text("Actualizar lista") }, onClick = { open = false; vm.checkNpcap() })
        }
    }
}

@Composable
private fun NpcapMissingCard(onRetry: () -> Unit, onHelp: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text("Falta instalar Npcap (solo una vez)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "Para ver equipos de cualquier red, PingScout necesita escuchar la tarjeta de red directamente. " +
                    "Eso lo hace Npcap, un componente gratuito y seguro (lo usa también Wireshark)."
            )
            Text("1. Pulsa \"Descargar Npcap\" y baja el instalador (\"Npcap … installer\").")
            Text("2. Ábrelo y pulsa Siguiente / Instalar dejando las opciones como vienen.")
            Text("3. Vuelve aquí y pulsa \"Ya lo instalé\".")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { openInBrowser(Pcap.NPCAP_URL) }) { Text("Descargar Npcap") }
                OutlinedButton(onClick = onRetry) { Text("Ya lo instalé") }
                TextButton(onClick = onHelp) { Text("Ayuda") }
            }
            Pcap.loadError?.let { Hint("Detalle: $it") }
        }
    }
}

@Composable
private fun WarningCard(title: String, text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(title, fontWeight = FontWeight.Bold)
            }
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun TempIpsCard(vm: DeepScanController) {
    val notify = LocalNotify.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Tu red está modificada por PingScout", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val ips = vm.tempIps.filter { it.ip.isNotBlank() }
            if (ips.isNotEmpty()) {
                Text("IPs extra en este PC: " + ips.joinToString(", ") { if (it.forHost.isBlank()) it.ip else "${it.ip} (para ${it.forHost})" })
            }
            Hint(
                "Sigues con internet. Cuando termines, pulsa \"Restaurar mi red\" para dejar la tarjeta como estaba " +
                    "(se hace solo al cerrar PingScout). Windows pedirá permiso de administrador."
            )
            Button(onClick = { vm.restoreNetwork(notify) }, enabled = !vm.tempBusy) { Text("Restaurar mi red") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HostCard(h: Host, vm: DeepScanController, nav: AppNav, onPing: (String) -> Unit, onAnalyze: (String, String?) -> Unit) {
    val other = vm.isOtherSubnet(h)
    val clipboard = LocalClipboardManager.current
    val notify = LocalNotify.current
    val vendor = Vendors.of(h.mac)
    val ip = h.ipv4.firstOrNull { !vm.isLocal(it) } ?: h.mainIp
    val isRouter = vm.isRouter(h, vm.hosts)
    val isMyGateway = vm.gateway?.let { it in h.ipv4 } == true
    val hasTemp = ip != null && vm.tempIps.any { it.forHost == ip }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (other) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                if (isRouter) Icons.Filled.Router else Icons.Filled.Computer, null,
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            h.ipv4.isEmpty() -> "IP desconocida"
                            h.looksLikeProxyArp -> "${h.ipv4.size} IPs (responde por otros)"
                            else -> h.ipv4.take(4).joinToString("  ·  ")
                        },
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                    )
                    if (h.mac in vm.newDevices) Badge("NUEVO", MaterialTheme.colorScheme.error)
                    if (h.isSelf) Badge("ESTE EQUIPO (tu PC)", MaterialTheme.colorScheme.primary)
                    else if (other) Badge("OTRA SUBRED", MaterialTheme.colorScheme.tertiary)
                    else if (h.ipv4.isNotEmpty()) Badge("mi red", MaterialTheme.colorScheme.primary)
                    if (isMyGateway) Badge("TU PUERTA DE ENLACE (router)", MaterialTheme.colorScheme.secondary)
                    else if (isRouter) Badge("router", MaterialTheme.colorScheme.secondary)
                }
                h.names.takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), style = MaterialTheme.typography.bodyMedium) }
                Text(
                    vendor ?: "Fabricante desconocido",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (vendor != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (vendor != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MonoText(h.mac.uppercase())
                ip?.let { Analyses.results[it] }?.let { r ->
                    Text(
                        "Tipo probable: ${r.deviceType} · ${r.os}" +
                            (if (r.open.isNotEmpty()) " · puertos " + r.open.joinToString(", ") { it.port.toString() } else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                    )
                }
                if (h.vlans.isNotEmpty()) Hint("VLAN ${h.vlans.joinToString(", ")}")
                if (h.ipv4.isEmpty() && h.ipv6.isNotEmpty()) Hint("IPv6: ${h.ipv6.first()}")
                if (other) {
                    val gw = h.asksFor.firstOrNull()
                    Hint(
                        "Su red probable: ${subnetOf(ip)}" + (gw?.let { " · su puerta de enlace parece ser $it" } ?: "")
                    )
                }
                h.details.take(3).forEach { Hint(it) }
                Hint("Detectado por: " + h.protocols.joinToString(", "))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ip != null) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(ip)); notify("Copiado: $ip")
                        }) { Text("Copiar IP") }
                        TextButton(onClick = { openInBrowser("http://$ip") }) { Text("Abrir en navegador") }
                        TextButton(onClick = { nav.openPorts(ip) }) { Text("Ver puertos") }
                        TextButton(onClick = { onPing(ip) }) { Text("Hacer ping") }
                        TextButton(onClick = { onAnalyze(ip, vendor) }) { Text("Analizar equipo") }
                    }
                    if (!h.isSelf && other && ip != null && vm.canAddTempIp()) {
                        if (hasTemp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CheckCircle, null, tint = Palette.Green700, modifier = Modifier.size(18.dp))
                                Text(" Accesible desde este PC", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Button(onClick = { vm.addTempIp(h, notify) }, enabled = !vm.tempBusy) { Text("Conectarme a este equipo") }
                        }
                    }
                }
            }
        }
    }
}

private fun subnetOf(ip: String?): String {
    val v = ip?.let { com.aese.ipcalc.desktop.l2.Frames.parseIp4(it) } ?: return "?"
    return com.aese.ipcalc.desktop.l2.Frames.ip4(v and 0xffffff00.toInt()) + "/24"
}

@Composable
private fun Badge(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Bold,
    )
}

/** Ventana con el resultado de un ping de 4 paquetes, en vivo. */
@Composable
private fun PingDialog(net: NetworkController, ip: String, onClose: () -> Unit) {
    var round by remember { mutableStateOf(0) }
    DisposableEffect(ip, round) {
        net.stopPing()
        net.ping(ip, 4)
        onDispose { net.stopPing() }
    }
    val lines = net.pingLines.toList()
    val ok = lines.any { it.contains("TTL=", ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ping a $ip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    net.pingRunning && !ok -> Hint("Enviando 4 paquetes…")
                    ok -> Text("✔ El equipo responde", color = Palette.Green700, fontWeight = FontWeight.Bold)
                    else -> Text(
                        "✖ No respondió. Puede estar apagado, bloquear el ping (firewall) o estar en otra subred: " +
                            "en ese caso usa \"Conectarme a este equipo\" y vuelve a probar.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    lines.forEach { MonoText(it) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Cerrar") } },
        dismissButton = {
            TextButton(onClick = { round++ }, enabled = !net.pingRunning) { Text("Repetir") }
        },
    )
}
