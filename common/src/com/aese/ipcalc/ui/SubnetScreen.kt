package com.aese.ipcalc.ui

import com.aese.ipcalc.core.t

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.core.Ipv4
import com.aese.ipcalc.core.Ipv4Network
import com.aese.ipcalc.core.Ipv4Parser
import com.aese.ipcalc.core.ParseResult
import com.aese.ipcalc.core.Subnetting
import com.aese.ipcalc.core.Vlsm
import com.aese.ipcalc.core.formatCount

@Composable
fun SubnetScreen() {
    var mode by rememberSaveable { mutableStateOf(0) }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(t("Dividir", "Split"), "VLSM", t("Superred", "Supernet")).forEachIndexed { i, label ->
                SegmentedButton(
                    selected = mode == i,
                    onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                ) { Text(label) }
            }
        }
        when (mode) {
            0 -> SplitTool()
            1 -> VlsmTool()
            else -> SupernetTool()
        }
    }
}

@Composable
private fun SplitTool() {
    var input by rememberSaveable { mutableStateOf("192.168.0.0/24") }
    var byHosts by rememberSaveable { mutableStateOf(false) }
    var value by rememberSaveable { mutableStateOf("26") }
    val parsed = remember(input) { Ipv4Parser.parse(input) }

    InputField(input, { input = it }, t("Red a dividir", "Network to split"), error = (parsed as? ParseResult.Error)?.message)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !byHosts, onClick = { byHosts = false; value = "26" }, label = { Text(t("Por prefijo / nº subredes", "By prefix / no. of subnets")) })
        FilterChip(selected = byHosts, onClick = { byHosts = true; value = "50" }, label = { Text(t("Por hosts", "By hosts")) })
    }
    InputField(
        value, { value = it.filter { c -> c.isDigit() || c == '/' }.take(10) },
        if (byHosts) t("Hosts necesarios por subred", "Hosts needed per subnet") else t("Nuevo prefijo (/26) o nº de subredes (x4)", "New prefix (/26) or no. of subnets (x4)"),
        numeric = !byHosts,
    )
    if (!byHosts) Hint(t("Escribe 26 para usar /26, o x4 para pedir 4 subredes.", "Type 26 to use /26, or x4 to ask for 4 subnets."))
    val net = (parsed as? ParseResult.Ok)?.value ?: return
    val newPrefix: Int? = when {
        byHosts -> value.toLongOrNull()?.let { Subnetting.prefixForHosts(it) }
        value.startsWith("x") -> value.drop(1).toLongOrNull()?.let { Subnetting.prefixForSubnetCount(net, it) }
        else -> value.removePrefix("/").toIntOrNull()
    }
    if (newPrefix == null) {
        Hint(t("Introduce un valor válido", "Enter a valid value"))
        return
    }
    when (val r = Subnetting.split(Ipv4Network(net.network, net.prefix), newPrefix, 1024)) {
        is ParseResult.Error -> Text(r.message, color = MaterialTheme.colorScheme.error)
        is ParseResult.Ok -> {
            val s = r.value
            SectionCard(t("${formatCount(s.subnetCount)} subredes /${s.newPrefix}", "${formatCount(s.subnetCount)} /${s.newPrefix} subnets")) {
                ResultRow(t("Máscara", "Mask"), Ipv4.format(Ipv4.prefixToMask(s.newPrefix)))
                ResultRow(t("Hosts por subred", "Hosts per subnet"), formatCount(s.hostsPerSubnet))
                ResultRow(t("Bits prestados", "Borrowed bits"), (s.newPrefix - net.prefix).toString())
                if (s.truncated) Hint(t("Se muestran las primeras ${s.subnets.size}.", "Showing the first ${s.subnets.size}."))
            }
            s.subnets.forEachIndexed { i, sn -> SubnetRow(i + 1, sn) }
        }
    }
}

@Composable
private fun SubnetRow(index: Int, n: Ipv4Network, title: String? = null, extra: String? = null) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("#$index ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(title ?: n.cidr(), fontWeight = FontWeight.SemiBold)
        }
        if (title != null) MonoText(n.cidr(), size = 13)
        MonoText("Hosts: ${Ipv4.format(n.firstHost)} - ${Ipv4.format(n.lastHost)}")
        MonoText(t("Broadcast: ${Ipv4.format(n.broadcast)} · Máscara: ${Ipv4.format(n.mask)}", "Broadcast: ${Ipv4.format(n.broadcast)} · Mask: ${Ipv4.format(n.mask)}"))
        if (extra != null) Hint(extra)
    }
}

private class VlsmRow(name: String, hosts: String) {
    var name by mutableStateOf(name)
    var hosts by mutableStateOf(hosts)
}

@Composable
private fun VlsmTool() {
    var base by rememberSaveable { mutableStateOf("192.168.10.0/24") }
    val rows = remember {
        mutableStateListOf(VlsmRow(t("Ventas", "Sales"), "100"), VlsmRow(t("Oficina", "Office"), "50"), VlsmRow(t("WiFi invitados", "Guest WiFi"), "20"), VlsmRow(t("Enlace WAN", "WAN link"), "2"))
    }
    var result by remember { mutableStateOf<ParseResult<Vlsm.Plan>?>(null) }
    val parsed = remember(base) { Ipv4Parser.parse(base) }

    InputField(base, { base = it }, t("Red base", "Base network"), error = (parsed as? ParseResult.Error)?.message)
    Text(t("Subredes necesarias", "Required subnets"), style = MaterialTheme.typography.titleSmall)
    rows.forEachIndexed { i, row ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(row.name, { row.name = it }, Modifier.weight(0.55f), label = { Text(t("Nombre", "Name")) }, singleLine = true)
            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                row.hosts, { row.hosts = it.filter(Char::isDigit).take(9) }, Modifier.weight(0.35f),
                label = { Text("Hosts") }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            )
            IconButton(onClick = { rows.removeAt(i) }) { Icon(Icons.Filled.Delete, t("Eliminar", "Delete")) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { rows.add(VlsmRow(t("Subred ${rows.size + 1}", "Subnet ${rows.size + 1}"), "10")) }) {
            Icon(Icons.Filled.Add, null); Text(t(" Añadir", " Add"))
        }
        Button(onClick = {
            val net = (parsed as? ParseResult.Ok)?.value
            result = if (net == null) ParseResult.Error(t("Red base no válida", "Invalid base network")) else Vlsm.plan(
                net,
                rows.map { Vlsm.Request(it.name.ifBlank { t("Subred", "Subnet") }, it.hosts.toLongOrNull() ?: 0) },
            )
        }) { Text(t("Calcular VLSM", "Calculate VLSM")) }
    }

    when (val r = result) {
        null -> Hint(t("Las subredes se asignan de mayor a menor para aprovechar el espacio.", "Subnets are assigned from largest to smallest to make the best use of space."))
        is ParseResult.Error -> Text(r.message, color = MaterialTheme.colorScheme.error)
        is ParseResult.Ok -> {
            val plan = r.value
            SectionCard(t("Plan para ${plan.base.cidr()}", "Plan for ${plan.base.cidr()}")) {
                ResultRow(t("Direcciones usadas", "Addresses used"), t("${formatCount(plan.usedAddresses)} de ${formatCount(plan.totalAddresses)}", "${formatCount(plan.usedAddresses)} of ${formatCount(plan.totalAddresses)}"))
                LinearProgressIndicator(progress = { (plan.usagePercent / 100).toFloat() }, modifier = Modifier.fillMaxWidth())
                Hint(t("Uso: ", "Usage: ") + "%.1f".format(plan.usagePercent) + " %")
            }
            plan.allocations.forEachIndexed { i, a ->
                SubnetRow(
                    i + 1, a.subnet, title = a.name,
                    extra = t("Pedidos ${a.hostsRequested} · disponibles ${a.hostsAvailable} · sobran ${a.wasted}", "Requested ${a.hostsRequested} · available ${a.hostsAvailable} · spare ${a.wasted}"),
                )
            }
            if (plan.freeBlocks.isNotEmpty()) {
                SectionCard(t("Espacio libre", "Free space")) {
                    plan.freeBlocks.forEach { MonoText(it.cidr(), size = 13) }
                }
            }
        }
    }
}

@Composable
private fun SupernetTool() {
    var text by rememberSaveable { mutableStateOf("192.168.0.0/24\n192.168.1.0/24\n192.168.2.0/24\n192.168.3.0/24") }
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth(),
        label = { Text(t("Redes (una por línea)", "Networks (one per line)")) }, minLines = 4,
    )
    val nets = text.lines().filter { it.isNotBlank() }.map { Ipv4Parser.parse(it) }
    val bad = nets.indexOfFirst { it is ParseResult.Error }
    if (bad >= 0) {
        Text(t("Línea ${bad + 1}: ${(nets[bad] as ParseResult.Error).message}", "Line ${bad + 1}: ${(nets[bad] as ParseResult.Error).message}"), color = MaterialTheme.colorScheme.error)
        return
    }
    val list = nets.map { (it as ParseResult.Ok).value }
    val sup = Subnetting.summarize(list) ?: return
    SectionCard(t("Superred mínima", "Smallest supernet")) {
        ResultRow(t("Superred", "Supernet"), sup.cidr())
        ResultRow(t("Máscara", "Mask"), Ipv4.format(sup.mask))
        ResultRow("Wildcard", Ipv4.format(sup.wildcard))
        ResultRow(t("Rango", "Range"), "${Ipv4.format(sup.network)} - ${Ipv4.format(sup.broadcast)}")
        val covered = list.sumOf { it.totalAddresses }
        if (covered < sup.totalAddresses) {
            Hint(t("Atención: la superred incluye ${formatCount(sup.totalAddresses - covered)} direcciones que no están en la lista (o hay solapes).", "Warning: the supernet includes ${formatCount(sup.totalAddresses - covered)} addresses that are not in the list (or there are overlaps)."))
        } else {
            Hint(t("Las redes se agregan exactamente en una sola ruta.", "The networks aggregate exactly into a single route."))
        }
    }
}
