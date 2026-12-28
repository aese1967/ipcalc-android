package com.aese.ipcalc.ui

import com.aese.ipcalc.core.t

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aese.ipcalc.core.Ipv4
import com.aese.ipcalc.core.Ipv4Network
import com.aese.ipcalc.core.Ipv4Parser
import com.aese.ipcalc.core.ParseResult
import com.aese.ipcalc.core.formatCount

@Composable
fun Ipv4Screen(initial: String?) {
    var input by rememberSaveable { mutableStateOf(initial ?: "192.168.1.10/24") }
    val parsed = remember(input) { Ipv4Parser.parse(input) }
    var showMasks by rememberSaveable { mutableStateOf(false) }
    var showClasses by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InputField(
            value = input,
            onChange = { input = it },
            label = t("Dirección IPv4 y máscara", "IPv4 address and mask"),
            placeholder = "10.0.0.1/22 · 10.0.0.1 255.255.252.0 · 10.0.0.1/0.0.3.255",
            error = (parsed as? ParseResult.Error)?.message,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("192.168.1.10/24", "10.0.0.1/8", "172.16.5.4/20", "100.64.1.1/10").forEach { ex ->
                AssistChip(onClick = { input = ex }, label = { Text(ex, fontSize = 11.sp) })
            }
        }
        Hint(t("Acepta prefijo CIDR, máscara decimal, máscara wildcard o solo la IP (máscara de clase). Toca un resultado para copiarlo.", "Accepts CIDR prefix, dotted mask, wildcard mask or just the IP (classful mask). Tap a result to copy it."))

        if (parsed is ParseResult.Ok) {
            val n = parsed.value
            parsed.note?.let { Hint(it) }
            Ipv4Results(n)
            BinaryCard(n)
        }

        SectionCard(t("Tabla de máscaras", "Mask table")) {
            TextButton(onClick = { showMasks = !showMasks }) { Text(if (showMasks) t("Ocultar", "Hide") else t("Mostrar /0 a /32", "Show /0 to /32")) }
            if (showMasks) MaskTable()
        }
        SectionCard(t("Clases de direcciones", "Address classes")) {
            TextButton(onClick = { showClasses = !showClasses }) { Text(if (showClasses) t("Ocultar", "Hide") else t("Mostrar", "Show")) }
            if (showClasses) ClassTable()
        }
    }
}

@Composable
fun Ipv4Results(n: Ipv4Network) {
    SectionCard(t("Resultado", "Result")) {
        ResultRow(t("Dirección", "Address"), Ipv4.format(n.address))
        ResultRow(t("Prefijo CIDR", "CIDR prefix"), "/${n.prefix}")
        ResultRow(t("Máscara", "Mask"), Ipv4.format(n.mask))
        ResultRow("Wildcard", Ipv4.format(n.wildcard))
        ResultRow(t("Red", "Network"), n.cidr())
        ResultRow("Broadcast", Ipv4.format(n.broadcast))
        ResultRow(t("Primer host", "First host"), Ipv4.format(n.firstHost))
        ResultRow(t("Último host", "Last host"), Ipv4.format(n.lastHost))
        ResultRow(t("Rango de hosts", "Host range"), "${Ipv4.format(n.firstHost)} - ${Ipv4.format(n.lastHost)}")
        ResultRow(t("Hosts utilizables", "Usable hosts"), formatCount(n.usableHosts))
        ResultRow(t("Total direcciones", "Total addresses"), formatCount(n.totalAddresses))
        ResultRow(t("Clase", "Class"), Ipv4.ipClass(n.address).toString())
        ResultRow(t("Tipo", "Type"), Ipv4.addressType(n.address), mono = false)
        ResultRow("Hexadecimal", Ipv4.toHex(n.address))
        ResultRow(t("Entero", "Integer"), n.address.toString())
        ResultRow(t("PTR inverso", "Reverse PTR"), Ipv4.reversePointer(n.address))
        if (n.prefix == 31) Hint(t("/31: enlace punto a punto, ambas direcciones son utilizables (RFC 3021).", "/31: point-to-point link, both addresses are usable (RFC 3021)."))
        if (n.prefix == 32) Hint(t("/32: ruta a un único host.", "/32: route to a single host."))
    }
}

@Composable
private fun BinaryCard(n: Ipv4Network) {
    SectionCard(t("Representación binaria", "Binary representation")) {
        val rows = listOf(
            t("Dirección", "Address") to n.address, t("Máscara", "Mask") to n.mask, "Wildcard" to n.wildcard,
            t("Red", "Network") to n.network, "Broadcast" to n.broadcast,
        )
        rows.forEach { (label, v) ->
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BinaryLine(Ipv4.toBinary(v), n.prefix)
        }
        Hint(t("En negrita: bits de red (los primeros ${n.prefix}).", "In bold: network bits (the first ${n.prefix})."))
    }
}

@Composable
private fun BinaryLine(bin: String, prefix: Int) {
    // bin = "xxxxxxxx.xxxxxxxx.xxxxxxxx.xxxxxxxx"
    val netColor = MaterialTheme.colorScheme.primary
    val hostColor = MaterialTheme.colorScheme.onSurface
    val text = androidx.compose.ui.text.buildAnnotatedString {
        var bit = 0
        for (c in bin) {
            if (c == '.') {
                append('.')
                continue
            }
            val isNet = bit < prefix
            pushStyle(
                androidx.compose.ui.text.SpanStyle(
                    fontWeight = if (isNet) FontWeight.Bold else FontWeight.Normal,
                    color = if (isNet) netColor else hostColor,
                )
            )
            append(c)
            pop()
            bit++
        }
    }
    Text(text, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
}

@Composable
private fun MaskTable() {
    Row(Modifier.fillMaxWidth()) {
        listOf("CIDR" to 0.15f, t("Máscara", "Mask") to 0.33f, "Wildcard" to 0.30f, "Hosts" to 0.22f).forEach { (h, w) ->
            Text(h, Modifier.weight(w), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
    for (p in 0..32) {
        val n = Ipv4Network(0L, p)
        Row(Modifier.fillMaxWidth()) {
            MonoText("/$p", Modifier.weight(0.15f), 11)
            MonoText(Ipv4.format(n.mask), Modifier.weight(0.33f), 11)
            MonoText(Ipv4.format(n.wildcard), Modifier.weight(0.30f), 11)
            MonoText(n.usableHosts.toString(), Modifier.weight(0.22f), 11)
        }
    }
}

@Composable
private fun ClassTable() {
    val rows = listOf(
        listOf("A", "0.0.0.0 - 127.255.255.255", "/8", t("Redes grandes", "Large networks")),
        listOf("B", "128.0.0.0 - 191.255.255.255", "/16", t("Redes medianas", "Medium networks")),
        listOf("C", "192.0.0.0 - 223.255.255.255", "/24", t("Redes pequeñas", "Small networks")),
        listOf("D", "224.0.0.0 - 239.255.255.255", "-", "Multicast"),
        listOf("E", "240.0.0.0 - 255.255.255.255", "-", "Experimental"),
    )
    rows.forEach { r ->
        Column(Modifier.padding(vertical = 4.dp)) {
            Text(t("Clase ${r[0]} · máscara ${r[2]} · ${r[3]}", "Class ${r[0]} · mask ${r[2]} · ${r[3]}"), fontWeight = FontWeight.Medium)
            MonoText(r[1])
        }
    }
    Hint(t("Privadas (RFC 1918): 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16. CGNAT: 100.64.0.0/10. Enlace local: 169.254.0.0/16.", "Private (RFC 1918): 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16. CGNAT: 100.64.0.0/10. Link-local: 169.254.0.0/16."))
}
