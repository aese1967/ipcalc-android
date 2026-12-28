package com.aese.ipcalc.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aese.ipcalc.core.t
import com.aese.ipcalc.desktop.conn.ConnCore
import com.aese.ipcalc.desktop.conn.ConnTable
import com.aese.ipcalc.desktop.l2.TempIp
import com.aese.ipcalc.desktop.net.NetTools
import com.aese.ipcalc.ui.Hint
import com.aese.ipcalc.ui.InputField
import com.aese.ipcalc.ui.LocalNotify
import com.aese.ipcalc.ui.MonoText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.Executors

/** Estado de la pestaña "Conexiones" (tipo TCPView). Solo se actualiza mientras la pestaña está abierta. */
class ConnectionsController(private val scope: CoroutineScope) {

    val rows = mutableStateListOf<ConnCore.Row>()
    var error by mutableStateOf<String?>(null)
        private set
    var paused by mutableStateOf(false)
    var showUdp by mutableStateOf(true)
    var showNames by mutableStateOf(true)
    var busy by mutableStateOf(false)
        private set

    /** IP remota → nombre (DNS inverso). */
    val names = mutableStateMapOf<String, String>()
    /** IP remota → empresa y ubicación (solo cuando el usuario lo pide). */
    val owners = mutableStateMapOf<String, String>()

    private val tracker = ConnCore.Tracker()
    private var job: Job? = null
    private val dnsPool = Executors.newFixedThreadPool(4) { r -> Thread(r, "rdns").apply { isDaemon = true } }
    private val dnsAsked = HashSet<String>()

    fun start() {
        if (Demo.on) return
        if (job != null) return
        job = scope.launch {
            while (isActive) {
                if (!paused) refresh()
                delay(1000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private suspend fun refresh() {
        val list = runCatching { withContext(Dispatchers.IO) { ConnTable.all(showUdp) } }
            .onFailure { error = t("No se pudieron leer las conexiones: ", "Could not read connections: ") + it.message }
            .getOrNull() ?: return
        error = null
        val r = tracker.update(list, System.currentTimeMillis())
        withContext(Dispatchers.IO) {
            ConnTable.forgetDead(r.map { it.conn.pid }.toSet())
            r.forEach { ConnTable.process(it.conn.pid) }
        }
        rows.clear(); rows.addAll(r)
        if (showNames) list.mapNotNull { it.remoteIp }.filter { ConnCore.isPublic(it) || it.startsWith("192.168.") || it.startsWith("10.") }
            .distinct().forEach { ip -> resolve(ip) }
    }

    private fun resolve(ip: String) {
        if (!dnsAsked.add(ip)) return
        dnsPool.execute {
            val n = runCatching { java.net.InetAddress.getByName(ip).canonicalHostName }.getOrNull()
            if (n != null && n != ip) scope.launch { names[ip] = n }
        }
    }

    fun lookupOwner(ip: String) {
        owners[ip] = t("Consultando…", "Looking up…")
        scope.launch {
            owners[ip] = runCatching { withContext(Dispatchers.IO) { NetTools.ipOwner(ip) } }
                .map { listOfNotNull(it.provider, it.place).joinToString(" · ").ifBlank { t("Sin datos", "No data") } }
                .getOrElse { t("No se pudo consultar (¿sin internet?)", "Lookup failed (no internet?)") }
        }
    }

    /** Corta una conexión TCP IPv4 (pide permiso de administrador). */
    fun closeConnection(c: ConnCore.Conn, notify: (String) -> Unit) {
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { TempIp.runPs(ConnCore.closeScript(c), elevated = true).getOrThrow() } }
                .onSuccess { notify(t("Conexión cerrada", "Connection closed")) }
                .onFailure { notify(t("No se pudo cerrar: ", "Could not close: ") + it.message) }
            busy = false
        }
    }

    /** Termina el programa. Si es de otro usuario o del sistema, pide permiso de administrador. */
    fun killProcess(pid: Int, name: String, notify: (String) -> Unit) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val h = ProcessHandle.of(pid.toLong()).orElse(null)
                    val done = h != null && runCatching { h.destroyForcibly() }.getOrDefault(false) &&
                        runCatching { h.onExit().get(3, java.util.concurrent.TimeUnit.SECONDS); true }.getOrDefault(!h.isAlive)
                    if (!done) TempIp.runPs("Stop-Process -Id $pid -Force", elevated = true).getOrThrow()
                }
            }
            result.onSuccess { notify(t("Se terminó $name", "$name was terminated")) }
                .onFailure { notify(t("No se pudo terminar $name: ", "Could not terminate $name: ") + it.message) }
            busy = false
        }
    }

    fun exportCsv(f: File, shown: List<ConnCore.Row>) {
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val head = listOf(
            t("Programa", "Process"), "PID", t("Ruta", "Path"), t("Protocolo", "Protocol"), t("IP local", "Local IP"), t("Puerto local", "Local port"),
            t("IP remota", "Remote IP"), t("Puerto remoto", "Remote port"), t("Nombre remoto", "Remote name"), t("Empresa / ubicación", "Owner / location"), t("Estado", "State"),
        )
        val sb = StringBuilder("\uFEFF" + head.joinToString(";") + "\r\n")
        shown.forEach { r ->
            val c = r.conn
            val p = ConnTable.cached(c.pid)
            sb.append(listOf(
                p.name, c.pid.toString(), p.path ?: "", c.proto, c.localIp, c.localPort.toString(), c.remoteIp ?: "", c.remotePort?.toString() ?: "",
                c.remoteIp?.let { names[it] } ?: "", c.remoteIp?.let { owners[it] } ?: "", ConnCore.stateName(c.state),
            ).joinToString(";") { q(it) }).append("\r\n")
        }
        f.writeText(sb.toString(), Charsets.UTF_8)
    }

    fun dispose() { stop(); dnsPool.shutdownNow() }
}

private enum class ConnFilter { ALL, ESTABLISHED, LISTENING, INTERNET }

private val iconCache = HashMap<String, ImageBitmap?>()

/** Icono del programa, como en el Explorador de Windows. */
private fun processIcon(path: String?): ImageBitmap? {
    if (path == null) return null
    return iconCache.getOrPut(path) {
        runCatching {
            val icon = javax.swing.filechooser.FileSystemView.getFileSystemView().getSystemIcon(File(path)) ?: return@runCatching null
            val img = BufferedImage(icon.iconWidth, icon.iconHeight, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics(); icon.paintIcon(null, g, 0, 0); g.dispose()
            img.toComposeImageBitmap()
        }.getOrNull()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionsScreen(vm: ConnectionsController) {
    DisposableEffect(Unit) { vm.start(); onDispose { vm.stop() } }
    val notify = LocalNotify.current
    var filter by rememberSaveable { mutableStateOf(ConnFilter.ALL) }
    var search by rememberSaveable { mutableStateOf("") }
    var analyze by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    analyze?.let { ip -> AnalyzeDialog(ip, null) { analyze = null } }
    confirm?.let { (text, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(t("¿Seguro?", "Are you sure?")) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { action(); confirm = null }) { Text(t("Sí, continuar", "Yes, continue")) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(t("Cancelar", "Cancel")) } },
        )
    }

    val all = vm.rows.toList()
    val q = search.trim()
    val shown = all.filter { r ->
        val c = r.conn
        when (filter) {
            ConnFilter.ALL -> true
            ConnFilter.ESTABLISHED -> c.established
            ConnFilter.LISTENING -> c.listening
            ConnFilter.INTERNET -> ConnCore.isPublic(c.remoteIp)
        } && (q.isEmpty() || listOf(
            ConnTable.cached(c.pid).name, c.pid.toString(), c.localIp, c.localPort.toString(), c.remoteIp ?: "", c.remotePort?.toString() ?: "",
            c.remoteIp?.let { vm.names[it] } ?: "", ConnCore.stateName(c.state),
        ).any { it.contains(q, ignoreCase = true) })
    }.distinctBy { it.conn.key }.sortedWith(compareBy({ ConnTable.cached(it.conn.pid).name.lowercase() }, { it.conn.pid }, { it.conn.proto }, { it.conn.localPort }))

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(
            t(
                "Todas las conexiones de red de este PC y qué programa usa cada una, como TCPView. Se actualiza cada segundo: " +
                    "en verde las que se acaban de abrir y en rojo las que se cerraron.",
                "Every network connection on this PC and which program owns it, like TCPView. Refreshes every second: " +
                    "new connections in green, closed ones in red.",
            )
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(
                ConnFilter.ALL to t("Todas", "All"),
                ConnFilter.ESTABLISHED to t("Establecidas", "Established"),
                ConnFilter.LISTENING to t("Escuchando (servidores)", "Listening (servers)"),
                ConnFilter.INTERNET to t("Hacia internet", "To the internet"),
            ).forEach { (f, label) -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(label) }) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.showUdp, onCheckedChange = { vm.showUdp = it }); Text("UDP")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.showNames, onCheckedChange = { vm.showNames = it }); Text(t("Nombres", "Names"))
            }
            OutlinedButton(onClick = { vm.paused = !vm.paused }) {
                Icon(if (vm.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, null); Spacer(Modifier.width(4.dp))
                Text(if (vm.paused) t("Seguir", "Resume") else t("Pausar", "Pause"))
            }
            OutlinedButton(onClick = {
                val fd = FileDialog(null as Frame?, t("Guardar conexiones", "Save connections"), FileDialog.SAVE)
                fd.file = t("conexiones.csv", "connections.csv")
                fd.isVisible = true
                if (fd.file != null) {
                    val f = File(fd.directory, fd.file.let { if (it.endsWith(".csv", true)) it else "$it.csv" })
                    runCatching { vm.exportCsv(f, shown) }
                        .onSuccess { notify(t("Guardado en ", "Saved to ") + f.absolutePath) }
                        .onFailure { notify(t("No se pudo guardar: ", "Could not save: ") + it.message) }
                }
            }) { Icon(Icons.Filled.Download, null); Spacer(Modifier.width(4.dp)); Text(t("Guardar (Excel)", "Save (Excel)")) }
        }
        InputField(search, { search = it }, t("Buscar programa, IP, puerto o estado", "Search program, IP, port or state"))
        vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Hint(
            t("${shown.size} de ${all.size} conexiones · ${all.map { it.conn.pid }.distinct().size} programas",
                "${shown.size} of ${all.size} connections · ${all.map { it.conn.pid }.distinct().size} programs")
        )

        // encabezado
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 4.dp)) {
            HeaderCell(t("Programa", "Process"), Modifier.weight(2.2f))
            HeaderCell(t("Prot.", "Proto"), Modifier.width(56.dp))
            HeaderCell(t("Local", "Local"), Modifier.weight(2f))
            HeaderCell(t("Remota", "Remote"), Modifier.weight(3f))
            HeaderCell(t("Estado", "State"), Modifier.weight(1.4f))
            Spacer(Modifier.width(40.dp))
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(shown, key = { it.conn.key + it.change }) { r ->
                ConnRow(
                    r, vm,
                    onAnalyze = { analyze = it },
                    onClose = { c ->
                        confirm = t(
                            "Se cortará la conexión de ${ConnTable.cached(c.pid).name} con ${c.remoteIp}:${c.remotePort}. " +
                                "Windows pedirá permiso de administrador.",
                            "The connection from ${ConnTable.cached(c.pid).name} to ${c.remoteIp}:${c.remotePort} will be cut. " +
                                "Windows will ask for administrator permission.",
                        ) to { vm.closeConnection(c, notify) }
                    },
                    onKill = { pid, name ->
                        confirm = t(
                            "Se terminará $name (PID $pid) sin guardar lo que tenga abierto. Si es un programa del sistema, Windows puede volverse inestable.",
                            "$name (PID $pid) will be terminated without saving its work. Killing a system program can make Windows unstable.",
                        ) to { vm.killProcess(pid, name, notify) }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
}

private fun hostPort(ip: String, port: Int?) = when {
    port == null -> ip
    ip.contains(':') -> "[$ip]:$port"
    else -> "$ip:$port"
}

@Composable
private fun ConnRow(
    r: ConnCore.Row,
    vm: ConnectionsController,
    onAnalyze: (String) -> Unit,
    onClose: (ConnCore.Conn) -> Unit,
    onKill: (Int, String) -> Unit,
) {
    val c = r.conn
    val p = ConnTable.cached(c.pid)
    val clipboard = LocalClipboardManager.current
    val notify = LocalNotify.current
    var menu by remember { mutableStateOf(false) }
    val bg = when (r.change) {
        ConnCore.Change.NEW -> Color(0x5500D084)
        ConnCore.Change.CLOSED -> Color(0x55E53935)
        ConnCore.Change.NONE -> Color.Transparent
    }
    Row(
        Modifier.fillMaxWidth().background(bg).clickable { menu = true }.padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(2.2f), verticalAlignment = Alignment.CenterVertically) {
            val icon = remember(p.path) { processIcon(p.path) }
            if (icon != null) Image(icon, null, Modifier.size(16.dp)) else Spacer(Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Column {
                Text(p.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("PID ${c.pid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        MonoText(c.proto, Modifier.width(56.dp))
        MonoText(hostPort(c.localIp, c.localPort), Modifier.weight(2f))
        Column(Modifier.weight(3f)) {
            val rip = c.remoteIp
            if (rip == null || (c.state == ConnCore.LISTEN)) MonoText(if (c.isTcp) "—" else "*")
            else {
                MonoText(hostPort(rip, c.remotePort))
                vm.names[rip]?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                vm.owners[rip]?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        Text(
            if (r.change == ConnCore.Change.CLOSED) t("Cerrada", "Closed") else ConnCore.stateName(c.state),
            Modifier.weight(1.4f), style = MaterialTheme.typography.bodySmall,
            color = if (c.established) Palette.Green700 else MaterialTheme.colorScheme.onSurface,
        )
        Box(Modifier.width(40.dp)) {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, t("Acciones", "Actions")) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val rip = c.remoteIp?.takeIf { c.state != ConnCore.LISTEN && it != "0.0.0.0" && it != "0:0:0:0:0:0:0:0" }
                if (rip != null) {
                    DropdownMenuItem(text = { Text(t("Copiar IP remota", "Copy remote IP")) }, onClick = {
                        clipboard.setText(AnnotatedString(rip)); notify(t("Copiado: ", "Copied: ") + rip); menu = false
                    })
                    DropdownMenuItem(text = { Text(t("Analizar equipo remoto", "Analyze remote device")) }, onClick = { onAnalyze(rip); menu = false })
                    if (ConnCore.isPublic(rip)) DropdownMenuItem(
                        text = { Text(t("¿De quién es esta IP? (país y empresa)", "Who owns this IP? (country and company)")) },
                        onClick = { vm.lookupOwner(rip); menu = false },
                    )
                }
                if (c.proto == "TCP" && rip != null && r.change != ConnCore.Change.CLOSED && c.state != ConnCore.TIME_WAIT) {
                    DropdownMenuItem(text = { Text(t("Cerrar conexión…", "Close connection…")) }, enabled = !vm.busy, onClick = { onClose(c); menu = false })
                }
                if (c.pid > 4) {
                    DropdownMenuItem(text = { Text(t("Terminar programa…", "End process…")) }, enabled = !vm.busy, onClick = { onKill(c.pid, p.name); menu = false })
                }
                p.path?.let { path ->
                    DropdownMenuItem(text = { Text(t("Abrir ubicación del programa", "Open file location")) }, onClick = {
                        runCatching { ProcessBuilder("explorer.exe", "/select,$path").start() }; menu = false
                    })
                }
                DropdownMenuItem(text = { Text(t("Copiar fila", "Copy row")) }, onClick = {
                    clipboard.setText(AnnotatedString("${p.name} (PID ${c.pid})  ${c.proto}  ${hostPort(c.localIp, c.localPort)}  ->  ${c.remoteIp?.let { hostPort(it, c.remotePort) } ?: "*"}  ${ConnCore.stateName(c.state)}"))
                    menu = false
                })
            }
        }
    }
}
