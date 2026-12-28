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
import androidx.compose.runtime.rememberCoroutineScope
import com.aese.ipcalc.core.t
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
    runCatching { if (url.startsWith("mailto:")) Desktop.getDesktop().mail(URI(url)) else Desktop.getDesktop().browse(URI(url)) }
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
            h.ipv4.joinToString(" "), h.mac, h.names.joinToString(" "), Vendors.of(h.mac) ?: "", DeviceNames.of(h.mac) ?: "",
            h.ipv4.firstNotNullOfOrNull { Analyses.results[it] }?.deviceType ?: "",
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
                LanguagePicker()
                ThemePicker()
            }
        }

        if (!vm.npcapOk) {
            item { NpcapMissingCard(onRetry = { vm.checkNpcap() }, onHelp = onHelp) }
        } else {
            item {
                SectionCard(t("1. Tarjeta de red", "1. Network adapter")) {
                    DeviceSelector(vm)
                    Hint(t("Elige la tarjeta (cable o Wi-Fi) que está conectada a la misma red que los equipos que buscas.", "Choose the adapter (cable or Wi-Fi) that is connected to the same network as the devices you are looking for."))
                }
            }
            item {
                SectionCard(t("2. Tipo de búsqueda", "2. Search type")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchMode.entries.forEach { m ->
                            FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.title) }, enabled = !vm.running)
                        }
                    }
                    Hint(mode.description)
                    if (mode == SearchMode.CUSTOM) {
                        InputField(
                            custom, { custom = it }, t("Rangos a revisar", "Ranges to check"),
                            placeholder = "10.20.0.0/16, 192.168.50.1-192.168.50.100, 172.16.10.50",
                        )
                    }
                    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) t("Ocultar opciones avanzadas", "Hide advanced options") else t("Opciones avanzadas", "Advanced options")) }
                    if (advanced) {
                        InputField(pps, { pps = it.filter(Char::isDigit).take(5) }, t("Velocidad (preguntas por segundo)", "Speed (requests per second)"), numeric = true)
                        Hint(t("Más rápido termina antes pero carga más la red. En Wi-Fi conviene 1000 o menos.", "Faster finishes sooner but loads the network more. On Wi-Fi use 1000 or less."))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = doubleAsk, onCheckedChange = { doubleAsk = it })
                            Text(t("Preguntar dos veces de forma distinta (más compatible, tarda el doble)", "Ask twice in different ways (more compatible, takes twice as long)"))
                        }
                    }
                }
            }
            item {
                SectionCard(t("3. Buscar", "3. Search")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (vm.running) {
                            Button(
                                onClick = { vm.stop() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.height(52.dp),
                            ) {
                                Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(8.dp)); Text(t("Detener", "Stop"))
                            }
                        } else {
                            Button(
                                onClick = { vm.start(mode, custom, pps.toIntOrNull()?.coerceIn(100, 20000) ?: 3000, doubleAsk) },
                                colors = ButtonDefaults.buttonColors(containerColor = Palette.Green700, contentColor = androidx.compose.ui.graphics.Color.White),
                                modifier = Modifier.height(52.dp),
                                enabled = vm.selected != null,
                            ) {
                                Icon(Icons.Filled.Search, null); Spacer(Modifier.width(8.dp))
                                Text(t("Buscar todos los equipos", "Find all devices"), style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(t("Al final, escuchar durante:", "At the end, keep listening for:"), style = MaterialTheme.typography.bodyMedium)
                        ListenChoice(vm)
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
                    t("Conflicto de IP", "IP conflict"),
                    vm.conflicts.entries.take(5).joinToString("\n") { (ip, macs) -> "$ip " + t("la usan ${macs.size} equipos: ", "is used by ${macs.size} devices: ") + macs.joinToString(", ") } +
                        t("\nDos equipos con la misma IP fallan de forma intermitente. Cambia la IP de uno de ellos.", "\nTwo devices with the same IP fail intermittently. Change the IP of one of them."),
                )
            }
        }

        if (vm.hosts.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        t("${vm.hosts.size} equipos encontrados", "${vm.hosts.size} devices found") + (if (otherCount > 0) t(" · $otherCount en otra subred", " · $otherCount on another subnet") else "") +
                            (if (vm.newDevices.isNotEmpty()) t(" · ${vm.newDevices.size} NUEVOS", " · ${vm.newDevices.size} NEW") else ""),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = onlyOther, onClick = { onlyOther = !onlyOther }, label = { Text(t("Solo de otra subred", "Only other subnets")) })
                        OutlinedButton(onClick = {
                            val fd = FileDialog(null as Frame?, t("Guardar lista de equipos", "Save device list"), FileDialog.SAVE)
                            fd.file = t("equipos.csv", "devices.csv")
                            fd.isVisible = true
                            if (fd.file != null) {
                                val f = File(fd.directory, fd.file.let { if (it.endsWith(".csv", true)) it else "$it.csv" })
                                runCatching { vm.exportCsv(f) }
                                    .onSuccess { notify(t("Guardado en ${f.absolutePath}", "Saved to ${f.absolutePath}")) }
                                    .onFailure { notify(t("No se pudo guardar: ${it.message}", "Could not save: ${it.message}")) }
                            }
                        }) { Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text(t("Guardar lista (Excel)", "Save list (Excel)")) }
                        val scope = rememberCoroutineScope()
                        if (BulkAnalysis.running) {
                            OutlinedButton(onClick = { BulkAnalysis.cancel() }) {
                                Text(t("Analizando ${BulkAnalysis.done}/${BulkAnalysis.total}… Detener", "Analyzing ${BulkAnalysis.done}/${BulkAnalysis.total}… Stop"))
                            }
                        } else {
                            OutlinedButton(onClick = {
                                BulkAnalysis.start(scope, shown.filter { !it.isSelf }.mapNotNull { h ->
                                    (h.ipv4.firstOrNull { !vm.isLocal(it) } ?: h.mainIp)?.let { it to Vendors.of(h.mac) }
                                })
                            }) { Text(t("Analizar todos", "Analyze all")) }
                        }
                    }
                    if (BulkAnalysis.running) LinearProgressIndicator(
                        progress = { if (BulkAnalysis.total == 0) 0f else BulkAnalysis.done.toFloat() / BulkAnalysis.total }, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = vm.alertsEnabled, onCheckedChange = { vm.alertsEnabled = it })
                        Text(t("Avisarme cuando aparezca un equipo nuevo", "Notify me when a new device appears"), Modifier.weight(1f))
                        if (vm.newDevices.isNotEmpty()) {
                            TextButton(onClick = { vm.markAllKnown(); notify(t("Todos los equipos de la lista quedan como conocidos", "All devices in the list are now known")) }) {
                                Text(t("Marcar todos como conocidos", "Mark all as known"))
                            }
                        }
                    }
                    vm.baselineInfo?.let { Hint(it) }
                    InputField(filter, { filter = it }, t("Filtrar por IP, nombre, MAC o fabricante", "Filter by IP, name, MAC or vendor"))
                }
            }
        }
        items(shown, key = { it.mac }) { h -> HostCard(h, vm, nav, onPing = { ip -> pingTarget = ip }, onAnalyze = { ip, v -> analyzeTarget = ip to v }) }
        if (!vm.running && vm.hosts.isEmpty() && vm.npcapOk && vm.phase.isNotEmpty()) {
            item {
                Hint(
                    t("No apareció ningún equipo. Revisa que el cable esté conectado y el equipo encendido, prueba ", "No device appeared. Check that the cable is connected and the device is on, try ") +
                        t("\"A fondo\" o \"Preguntar dos veces\" en las opciones avanzadas, y mira la Ayuda.", "\"Thorough\" or \"Ask twice\" in the advanced options, and see Help.")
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
            Text(vm.selected?.label ?: t("No hay tarjetas de red con IP", "No network adapters with an IP"), Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            vm.devices.forEach { d ->
                DropdownMenuItem(text = { Text(d.label) }, onClick = { vm.selected = d; open = false })
            }
            DropdownMenuItem(text = { Text(t("Actualizar lista", "Refresh list")) }, onClick = { open = false; vm.checkNpcap() })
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
                Text(t("Falta instalar Npcap (solo una vez)", "Npcap must be installed (only once)"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                t("Para ver equipos de cualquier red, PingScout necesita escuchar la tarjeta de red directamente. ", "To see devices from any network, PingScout needs to listen to the network adapter directly. ") +
                    t("Eso lo hace Npcap, un componente gratuito y seguro (lo usa también Wireshark).", "That is done by Npcap, a free and safe component (Wireshark uses it too).")
            )
            Text(t("1. Pulsa \"Descargar Npcap\" y baja el instalador (\"Npcap … installer\").", "1. Press \"Download Npcap\" and get the installer (\"Npcap … installer\")."))
            Text(t("2. Ábrelo y pulsa Siguiente / Instalar dejando las opciones como vienen.", "2. Open it and press Next / Install, leaving the default options."))
            Text(t("3. Vuelve aquí y pulsa \"Ya lo instalé\".", "3. Come back here and press \"I installed it\"."))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { openInBrowser(Pcap.NPCAP_URL) }) { Text(t("Descargar Npcap", "Download Npcap")) }
                OutlinedButton(onClick = onRetry) { Text(t("Ya lo instalé", "I installed it")) }
                TextButton(onClick = onHelp) { Text(t("Ayuda", "Help")) }
            }
            Pcap.loadError?.let { Hint(t("Detalle: $it", "Detail: $it")) }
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
            Text(t("Tu red está modificada por PingScout", "Your network was modified by PingScout"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val ips = vm.tempIps.filter { it.ip.isNotBlank() }
            if (ips.isNotEmpty()) {
                Text(t("IPs extra en este PC: ", "Extra IPs on this PC: ") + ips.joinToString(", ") { if (it.forHost.isBlank()) it.ip else t("${it.ip} (para ${it.forHost})", "${it.ip} (for ${it.forHost})") })
            }
            Hint(
                t("Sigues con internet. Cuando termines, pulsa \"Restaurar mi red\" para dejar la tarjeta como estaba ", "You still have internet. When you finish, press \"Restore my network\" to put the adapter back as it was ") +
                    t("(se hace solo al cerrar PingScout). Windows pedirá permiso de administrador.", "(it happens automatically when PingScout closes). Windows will ask for administrator permission.")
            )
            Button(onClick = { vm.restoreNetwork(notify) }, enabled = !vm.tempBusy) { Text(t("Restaurar mi red", "Restore my network")) }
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
    val myName = DeviceNames.of(h.mac)
    var renaming by remember { mutableStateOf(false) }
    if (renaming) RenameDialog(h.mac, myName ?: "") { renaming = false }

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
                myName?.let { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
                FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            h.ipv4.isEmpty() -> t("IP desconocida", "Unknown IP")
                            h.looksLikeProxyArp -> t("${h.ipv4.size} IPs (responde por otros)", "${h.ipv4.size} IPs (answers for others)")
                            else -> h.ipv4.take(4).joinToString("  ·  ")
                        },
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                    )
                    if (h.mac in vm.newDevices) Badge(t("NUEVO", "NEW"), MaterialTheme.colorScheme.error)
                    if (h.isSelf) Badge(t("ESTE EQUIPO (tu PC)", "THIS PC (yours)"), MaterialTheme.colorScheme.primary)
                    else if (other) Badge(t("OTRA SUBRED", "OTHER SUBNET"), MaterialTheme.colorScheme.tertiary)
                    else if (h.ipv4.isNotEmpty()) Badge(t("mi red", "my network"), MaterialTheme.colorScheme.primary)
                    if (isMyGateway) Badge(t("TU PUERTA DE ENLACE (router)", "YOUR GATEWAY (router)"), MaterialTheme.colorScheme.secondary)
                    else if (isRouter) Badge("router", MaterialTheme.colorScheme.secondary)
                }
                h.names.takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), style = MaterialTheme.typography.bodyMedium) }
                Text(
                    vendor ?: t("Fabricante desconocido", "Unknown vendor"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (vendor != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (vendor != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MonoText(h.mac.uppercase())
                ip?.let { Analyses.results[it] }?.let { r ->
                    Text(
                        t("Tipo probable: ${r.deviceType} · ${r.os}", "Probable type: ${r.deviceType} · ${r.os}") +
                            (if (r.open.isNotEmpty()) t(" · puertos ", " · ports ") + r.open.joinToString(", ") { it.port.toString() } else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                    )
                }
                if (h.vlans.isNotEmpty()) Hint("VLAN ${h.vlans.joinToString(", ")}")
                if (h.ipv4.isEmpty() && h.ipv6.isNotEmpty()) Hint("IPv6: ${h.ipv6.first()}")
                if (other) {
                    val gw = h.asksFor.firstOrNull()
                    Hint(
                        t("Su red probable: ${subnetOf(ip)}", "Its probable network: ${subnetOf(ip)}") + (gw?.let { t(" · su puerta de enlace parece ser $it", " · its gateway seems to be $it") } ?: "")
                    )
                }
                h.details.take(3).forEach { Hint(it) }
                Hint(t("Detectado por: ", "Detected by: ") + h.protocols.joinToString(", ") { protocolLabel(it) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (ip != null) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(ip)); notify(t("Copiado: $ip", "Copied: $ip"))
                        }) { Text(t("Copiar IP", "Copy IP")) }
                        TextButton(onClick = { openInBrowser("http://$ip") }) { Text(t("Abrir en navegador", "Open in browser")) }
                        TextButton(onClick = { nav.openPorts(ip) }) { Text(t("Ver puertos", "View ports")) }
                        TextButton(onClick = { onPing(ip) }) { Text(t("Hacer ping", "Ping")) }
                        TextButton(onClick = { onAnalyze(ip, vendor) }) { Text(t("Analizar equipo", "Analyze device")) }
                    }
                    TextButton(onClick = { renaming = true }) { Text(if (myName == null) t("Ponerle nombre", "Give it a name") else t("Cambiar nombre", "Rename")) }
                    if (!h.isSelf && other && ip != null && vm.canAddTempIp()) {
                        if (hasTemp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CheckCircle, null, tint = Palette.Green700, modifier = Modifier.size(18.dp))
                                Text(t(" Accesible desde este PC", " Reachable from this PC"), style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Button(onClick = { vm.addTempIp(h, notify) }, enabled = !vm.tempBusy) { Text(t("Conectarme a este equipo", "Connect me to this device")) }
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

/** Ventana para ponerle un nombre propio a un equipo (se recuerda por su MAC). */
@Composable
private fun RenameDialog(mac: String, current: String, onClose: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("Nombre del equipo", "Device name")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InputField(name, { name = it.take(60) }, t("Por ejemplo: Impresora oficina", "For example: Office printer"),
                    onDone = { DeviceNames.set(mac, name); onClose() })
                Hint(t("Se recuerda por la MAC ${mac.uppercase()}, aunque cambie de IP. Déjalo vacío para quitarlo.",
                    "It is remembered by the MAC ${mac.uppercase()}, even if the IP changes. Leave it empty to remove it."))
            }
        },
        confirmButton = { TextButton(onClick = { DeviceNames.set(mac, name); onClose() }) { Text(t("Guardar", "Save")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("Cancelar", "Cancel")) } },
    )
}

/** Selector de cuánto dura el paso 3 (escuchar). */
@Composable
private fun ListenChoice(vm: DeepScanController) {
    var open by remember { mutableStateOf(false) }
    fun label(m: Int) = if (m == 0) t("hasta que pulse Detener", "until I press Stop") else "$m min"
    Box {
        OutlinedButton(onClick = { open = true }) { Text(label(vm.listenMinutes)); Icon(Icons.Filled.ArrowDropDown, null) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(1, 2, 5, 10, 15, 30, 60, 0).forEach { m ->
                DropdownMenuItem(text = { Text(label(m)) }, onClick = { vm.changeListenMinutes(m); open = false })
            }
        }
    }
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
        title = { Text(t("Ping a $ip", "Ping $ip")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    net.pingRunning && !ok -> Hint(t("Enviando 4 paquetes…", "Sending 4 packets…"))
                    ok -> Text(t("✔ El equipo responde", "✔ The device responds"), color = Palette.Green700, fontWeight = FontWeight.Bold)
                    else -> Text(
                        t("✖ No respondió. Puede estar apagado, bloquear el ping (firewall) o estar en otra subred: ", "✖ No response. It may be off, block ping (firewall) or be on another subnet: ") +
                            t("en ese caso usa \"Conectarme a este equipo\" y vuelve a probar.", "in that case use \"Connect me to this device\" and try again."),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    lines.forEach { MonoText(it) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(t("Cerrar", "Close")) } },
        dismissButton = {
            TextButton(onClick = { round++ }, enabled = !net.pingRunning) { Text(t("Repetir", "Repeat")) }
        },
    )
}
