package com.aese.ipcalc.ui

import com.aese.ipcalc.core.t

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.core.Ipv4
import com.aese.ipcalc.scan.Device
import com.aese.ipcalc.scan.LanScanner
import com.aese.ipcalc.scan.NetworkController

@Composable
fun ScannerScreen(vm: NetworkController, onOpenPorts: (String) -> Unit, onCalc: (String) -> Unit) {
    LaunchedEffect(Unit) { vm.refreshLocal() }
    var range by rememberSaveable { mutableStateOf("") }
    var sweep by rememberSaveable { mutableStateOf(true) }
    var discovery by rememberSaveable { mutableStateOf(true) }
    var timeout by rememberSaveable { mutableStateOf("1000") }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val devices = vm.sortedDevices()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            val l = vm.local
            SectionCard(t("Mi red", "My network")) {
                if (l == null) {
                    Hint(t("Sin información de red", "No network information"))
                } else {
                    ResultRow(t("Conexión", "Connection"), listOfNotNull(l.transport, l.interfaceName).joinToString(" · "), mono = false)
                    l.ipv4?.let {
                        ResultRow(t("IP local", "Local IP"), it.toString())
                        ResultRow(t("Red", "Network"), it.cidr())
                        ResultRow(t("Máscara", "Mask"), Ipv4.format(it.mask))
                    } ?: Hint(t("Sin dirección IPv4", "No IPv4 address"))
                    l.gateway?.let { ResultRow(t("Puerta de enlace", "Gateway"), it) }
                    if (l.dns.isNotEmpty()) ResultRow("DNS", l.dns.joinToString(", "))
                    l.ipv6.take(3).forEach { ResultRow("IPv6", it) }
                    l.ipv4?.let { n ->
                        TextButton(onClick = { onCalc(n.toString()) }) { Text(t("Abrir en la calculadora", "Open in calculator")) }
                    }
                }
            }
        }
        item {
            SectionCard(t("Escanear", "Scan")) {
                val target = vm.local?.ipv4?.let { LanScanner.targetRange(it).cidr() } ?: "—"
                InputField(
                    range, { range = it }, t("Rango (vacío = mi red: $target)", "Range (empty = my network: $target)"),
                    placeholder = "192.168.0.0/24",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = sweep, onClick = { sweep = !sweep }, label = { Text(t("Barrido ping/TCP", "Ping/TCP sweep")) })
                    FilterChip(selected = discovery, onClick = { discovery = !discovery }, label = { Text("Multicast") })
                }
                InputField(timeout, { timeout = it.filter(Char::isDigit).take(5) }, t("Tiempo de espera (ms)", "Timeout (ms)"), numeric = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (vm.scanRunning) {
                        OutlinedButton(onClick = { vm.stopScan() }) { Text(t("Detener", "Stop")) }
                    } else {
                        Button(
                            onClick = { vm.startScan(range, timeout.toIntOrNull()?.coerceIn(100, 10000) ?: 1000, sweep, discovery) },
                            enabled = sweep || discovery,
                        ) { Text(t("Iniciar escaneo", "Start scan")) }
                    }
                    TextButton(onClick = { showHelp = !showHelp }) { Text(t("¿Otra red?", "Another network?")) }
                }
                if (vm.scanRunning) LinearProgressIndicator(progress = { vm.scanProgress }, modifier = Modifier.fillMaxWidth())
                if (vm.scanPhase.isNotEmpty()) Hint(vm.scanPhase)
                vm.scanError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (showHelp) OtherNetworkHelp()
            }
        }
        if (devices.isNotEmpty()) {
            item { Text(t("${devices.size} equipos", "${devices.size} devices"), style = MaterialTheme.typography.titleMedium) }
        }
        items(devices, key = { it.ip }) { d -> DeviceCard(d, onOpenPorts) }
    }
}

@Composable
private fun DeviceCard(d: Device, onOpenPorts: (String) -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .clickable { onOpenPorts(d.ip) },
        colors = CardDefaults.cardColors(
            containerColor = if (!d.inLocalSubnet) MaterialTheme.colorScheme.tertiaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                when {
                    d.isGateway -> Icons.Filled.Router
                    d.isSelf -> Icons.Filled.PhoneAndroid
                    else -> Icons.Filled.Computer
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d.ip, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    if (d.isGateway) Text(t("  puerta de enlace", "  gateway"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    if (!d.inLocalSubnet && !d.isSelf) Text(t("  otra subred", "  other subnet"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                }
                d.hostname?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                val macLine = listOfNotNull(d.mac, d.vendor).joinToString(" · ")
                if (macLine.isNotEmpty()) MonoText(macLine)
                d.details.take(3).forEach { Hint(it) }
                Hint(d.sources.joinToString(" + "))
            }
            d.latencyMs?.let { if (!d.isSelf) Text("${"%.0f".format(it)} ms", style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
private fun OtherNetworkHelp() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("Buscar un equipo con IP de otra red", "Find a device with an IP from another network"), fontWeight = FontWeight.SemiBold)
        Hint(
            t("Android no permite enviar ARP ni barrer redes ajenas sin root, así que no se pueden recorrer ", "Android does not allow sending ARP or sweeping other networks without root, so not every ") +
                t("todas las redes posibles. Pero si el equipo está conectado físicamente a la misma Wi-Fi o switch, ", "possible network can be scanned. But if the device is physically on the same Wi-Fi or switch, ") +
                t("hay tres caminos:", "there are three ways:")
        )
        Hint(
            t("1. Multicast: deja activada la opción \"Multicast\". mDNS, UPnP, WS-Discovery y NetBIOS llegan a todo ", "1. Multicast: keep the \"Multicast\" option on. mDNS, UPnP, WS-Discovery and NetBIOS reach the whole ") +
                t("el segmento y la respuesta muestra la IP real del equipo, aunque sea de otra red (sale marcado \"otra subred\"). ", "segment and the reply shows the device's real IP, even from another network (marked \"other subnet\"). ") +
                t("Funciona con impresoras, cámaras ONVIF, Chromecast, NAS, PCs Windows, etc.", "Works with printers, ONVIF cameras, Chromecast, NAS, Windows PCs, etc.")
        )
        Hint(
            t("2. IPs de fábrica: en la pestaña Herramientas, \"IPs por defecto\" prueba las direcciones habituales ", "2. Factory IPs: in the Tools tab, \"Default IPs\" tries the usual addresses ") +
                "(192.168.0.1, 192.168.1.1, 192.168.1.64, 10.0.0.1, 192.168.100.1…)."
        )
        Hint(
            t("3. IP estática en el móvil: si sospechas el rango (p. ej. 192.168.0.x), ve a Ajustes > Wi-Fi > tu red > ", "3. Static IP on the phone: if you suspect the range (e.g. 192.168.0.x), go to Settings > Wi-Fi > your network > ") +
                t("Avanzado/Configuración IP > Estática, y pon por ejemplo IP 192.168.0.250, puerta de enlace 192.168.0.1, ", "Advanced/IP settings > Static, and set for example IP 192.168.0.250, gateway 192.168.0.1, ") +
                t("prefijo 24. Vuelve aquí y escanea. Recuerda volver a DHCP al terminar. En redes con cable usa un ", "prefix 24. Come back and scan. Remember to switch back to DHCP when done. On wired networks use a ") +
                t("adaptador USB-Ethernet o un PC.", "USB-Ethernet adapter or a PC.")
        )
    }
}
