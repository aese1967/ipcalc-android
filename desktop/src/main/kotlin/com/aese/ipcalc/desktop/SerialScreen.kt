package com.aese.ipcalc.desktop

import com.aese.ipcalc.core.t

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aese.ipcalc.desktop.serial.SerialCore
import com.aese.ipcalc.desktop.serial.SerialIo
import com.aese.ipcalc.ui.Hint
import com.aese.ipcalc.ui.InputField
import com.aese.ipcalc.ui.LocalNotify
import com.aese.ipcalc.ui.MonoText
import com.aese.ipcalc.ui.SectionCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Estado de la pestaña "Puerto serie". Vive mientras la ventana esté abierta. */
class SerialController(private val scope: CoroutineScope) {

    enum class Dir { RX, TX, INFO }
    class Entry(val time: LocalTime, val dir: Dir, val bytes: ByteArray, val info: String? = null)

    // ---------- puertos ----------
    val ports = mutableStateListOf<SerialIo.PortEntry>()
    val newPorts = mutableStateListOf<String>()
    var selected by mutableStateOf<String?>(null)
    var listError by mutableStateOf<String?>(null)
        private set
    private var known: Set<String>? = null
    private var pollJob: Job? = null

    fun startPolling() {
        if (Demo.on) return
        if (pollJob != null) return
        pollJob = scope.launch {
            while (isActive) {
                refresh()
                delay(2000)
            }
        }
    }

    suspend fun refresh() {
        val list = runCatching { withContext(Dispatchers.IO) { SerialIo.list() } }
            .onFailure { listError = t("No se pudo leer la lista de puertos: ${it.message}", "Could not read the port list: ${it.message}") }
            .getOrNull() ?: return
        listError = null
        val names = list.map { it.name }.toSet()
        val before = known
        if (before != null) {
            (names - before).forEach { if (it !in newPorts) newPorts += it }
            newPorts.removeAll { it !in names }
            (before - names).forEach { gone ->
                if (gone == connectedName) info(t("El puerto $gone desapareció (se desconectó el adaptador).", "Port $gone disappeared (the adapter was unplugged)."))
            }
            if (selected == null) (names - before).firstOrNull()?.let { selected = it }
        }
        known = names
        if (list != ports.toList()) { ports.clear(); ports.addAll(list) }
        if (selected == null || selected !in names) selected = if (connectedName != null) connectedName else list.firstOrNull()?.name
    }

    // ---------- configuración ----------
    var settings by mutableStateOf(SerialIo.Settings())

    // ---------- terminal ----------
    val log = mutableStateListOf<Entry>()
    var hexView by mutableStateOf(false)
    var showTime by mutableStateOf(true)
    var lineEnd by mutableStateOf(SerialCore.LineEnd.CRLF)
    var sendHex by mutableStateOf(false)
    var rxBytes by mutableStateOf(0L)
        internal set
    var txBytes by mutableStateOf(0L)
        internal set
    var connectedName by mutableStateOf<String?>(null)
        internal set
    var connectError by mutableStateOf<String?>(null)
        private set
    var signals by mutableStateOf<SerialIo.Signals?>(null)
        internal set
    var dtr by mutableStateOf(false)
        internal set
    var rts by mutableStateOf(false)
        internal set
    private var conn: SerialIo.Connection? = null
    private var signalJob: Job? = null

    val connected: Boolean get() = connectedName != null

    private fun add(e: Entry) {
        log.add(e)
        if (log.size > 5000) log.removeRange(0, log.size - 4000)
    }

    fun info(text: String) = add(Entry(LocalTime.now(), Dir.INFO, ByteArray(0), text))

    fun connect() {
        val name = selected ?: return
        disconnect()
        connectError = null
        scope.launch {
            var me: SerialIo.Connection? = null
            runCatching {
                withContext(Dispatchers.IO) {
                    SerialIo.Connection(
                        name, settings,
                        onData = { b -> scope.launch { rxBytes += b.size; add(Entry(LocalTime.now(), Dir.RX, b)) } },
                        onClosed = { err -> scope.launch { if (conn != null && conn === me) closedByPort(err) } },
                    ).also { me = it }
                }
            }.onSuccess { c ->
                conn = c; connectedName = name; dtr = c.dtr; rts = c.rts
                info(t("Conectado a $name con ${settings.short}", "Connected to $name at ${settings.short}") + if (settings.flow != SerialIo.Flow.NONE) t(" · control de flujo ${settings.flow.title}", " · flow control ${settings.flow.title}") else "")
                signalJob = scope.launch {
                    while (isActive && conn === c) {
                        signals = withContext(Dispatchers.IO) { runCatching { c.signals() }.getOrNull() }
                        delay(300)
                    }
                }
            }.onFailure { connectError = it.message }
        }
    }

    private fun closedByPort(err: String?) {
        conn = null; connectedName = null; signals = null; signalJob?.cancel()
        info(err ?: t("Desconectado", "Disconnected"))
    }

    fun disconnect() {
        val c = conn ?: return
        conn = null; connectedName = null; signals = null; signalJob?.cancel()
        scope.launch(Dispatchers.IO) { c.close() }
        info(t("Desconectado de ${c.name}", "Disconnected from ${c.name}"))
    }

    /** Devuelve un mensaje de error o null si se envió. */
    fun send(text: String): String? {
        val c = conn ?: return t("Primero conéctate a un puerto.", "Connect to a port first.")
        val bytes = if (sendHex) {
            try { SerialCore.parseHex(text) } catch (e: IllegalArgumentException) { return e.message }
        } else text.toByteArray(Charsets.ISO_8859_1) + lineEnd.bytes
        if (bytes.isEmpty()) return null
        scope.launch {
            val ok = withContext(Dispatchers.IO) { c.write(bytes) }
            if (ok) { txBytes += bytes.size; add(Entry(LocalTime.now(), Dir.TX, bytes)) } else info(t("No se pudo enviar", "Could not send"))
        }
        return null
    }

    fun changeDtr(on: Boolean) { conn?.let { it.setDtr(on); dtr = on } }
    fun changeRts(on: Boolean) { conn?.let { it.setRts(on); rts = on } }
    fun sendBreak() { conn?.let { c -> scope.launch(Dispatchers.IO) { c.sendBreak() }; info(t("BREAK enviado", "BREAK sent")) } }

    fun clear() { log.clear(); rxBytes = 0; txBytes = 0 }

    fun render(e: Entry): String {
        val ts = if (showTime) e.time.format(TIME) + "  " else ""
        return when (e.dir) {
            Dir.INFO -> "$ts— ${e.info}"
            Dir.RX -> ts + "← " + (if (hexView) SerialCore.toHex(e.bytes) else SerialCore.toPrintable(e.bytes).trimEnd('\r', '\n'))
            Dir.TX -> ts + "→ " + (if (hexView) SerialCore.toHex(e.bytes) else SerialCore.toPrintable(e.bytes).trimEnd('\r', '\n'))
        }
    }

    fun saveLog(f: File) {
        f.writeText(log.joinToString("\r\n") { render(it) }, Charsets.UTF_8)
    }

    /** Las herramientas necesitan el puerto libre: se desconecta la terminal si estaba usándolo. */
    private fun freePort(name: String) { if (connectedName == name) disconnect() }

    // ---------- autobaudio ----------
    var autoRunning by mutableStateOf(false)
        private set
    var autoStatus by mutableStateOf("")
        private set
    var autoFraction by mutableStateOf(0f)
        private set
    var autoResult by mutableStateOf<Int?>(null)
        private set
    private var autoCancel = false

    fun autobaud() {
        val name = selected ?: return
        freePort(name)
        autoRunning = true; autoResult = null; autoCancel = false; autoStatus = t("Preparando…", "Preparing…")
        scope.launch {
            try {
                delay(300)
                val (best, samples) = withContext(Dispatchers.IO) {
                    SerialIo.autobaud(name, isCancelled = { autoCancel }) { baud, i, total ->
                        scope.launch { autoStatus = t("Escuchando a $baud baudios…", "Listening at $baud baud…"); autoFraction = i.toFloat() / total }
                    }
                }
                autoResult = best?.first
                autoStatus = when {
                    autoCancel -> t("Cancelado", "Cancelled")
                    best != null -> t("Velocidad detectada: ${best.first} baudios (${(best.second * 100).toInt()}% de texto legible).", "Detected speed: ${best.first} baud (${(best.second * 100).toInt()}% readable text).") +
                        t(" Ya quedó elegida en la configuración.", " It is already selected in the settings.")
                    samples.values.all { it.isEmpty() } -> t("No llegó ningún dato. El equipo tiene que estar enviando algo mientras se escucha ", "No data arrived. The device must be sending something while listening ") +
                        t("(enciéndelo o reinícialo durante la prueba). Revisa también el cable (TX↔RX cruzados).", "(power it on or restart it during the test). Also check the cable (TX↔RX crossed).")
                    else -> t("Llegaron datos, pero en ninguna velocidad parecen texto. Puede ser un protocolo binario (Modbus…) ", "Data arrived, but it does not look like text at any speed. It may be a binary protocol (Modbus…) ") +
                        t("o usar otra paridad/bits: prueba manualmente con 8E1 o 7E1.", "or use different parity/bits: try 8E1 or 7E1 manually.")
                }
                best?.let { settings = settings.copy(baud = it.first) }
            } catch (e: Exception) {
                autoStatus = e.message ?: e.toString()
            } finally {
                autoRunning = false; autoFraction = 1f
            }
        }
    }

    fun cancelAutobaud() { autoCancel = true }

    // ---------- prueba de lazo ----------
    var loopRunning by mutableStateOf(false)
        private set
    var loopResult by mutableStateOf<SerialIo.LoopResult?>(null)
        private set
    var loopError by mutableStateOf<String?>(null)
        private set

    fun loopback() {
        val name = selected ?: return
        freePort(name)
        loopRunning = true; loopResult = null; loopError = null
        scope.launch {
            delay(300)
            runCatching { withContext(Dispatchers.IO) { SerialIo.loopback(name, settings.baud) } }
                .onSuccess { loopResult = it }.onFailure { loopError = it.message }
            loopRunning = false
        }
    }

    // ---------- Modbus RTU ----------
    var mbRunning by mutableStateOf(false)
        private set
    var mbStatus by mutableStateOf("")
        private set
    var mbFraction by mutableStateOf(0f)
        private set
    var mbValues by mutableStateOf<Pair<Int, List<Int>>?>(null)
        private set
    var mbFrames by mutableStateOf("")
        private set
    var mbScanning by mutableStateOf(false)
        private set
    val mbFound = mutableStateListOf<String>()
    private var mbCancel = false

    fun modbusRead(slave: Int, function: Int, start: Int, count: Int, timeoutMs: Long) {
        val name = selected ?: return
        freePort(name)
        mbRunning = true; mbValues = null; mbStatus = t("Consultando…", "Querying…"); mbFrames = ""
        scope.launch {
            try {
                delay(200)
                val req = SerialCore.readRequest(slave, function, start, count)
                val (frame, reply) = withContext(Dispatchers.IO) {
                    SerialIo.withPort(name, settings) { SerialIo.modbusRead(it, slave, function, start, count, timeoutMs) }
                }
                mbFrames = t("Enviado:  ", "Sent:     ") + SerialCore.toHex(req) + "\n" + t("Recibido: ", "Received: ") + (if (frame.isEmpty()) t("(nada)", "(nothing)") else SerialCore.toHex(frame))
                when (reply) {
                    is SerialCore.Reply.Registers -> { mbValues = start to reply.values; mbStatus = t("✔ El esclavo $slave respondió ${reply.values.size} registros.", "✔ Slave $slave returned ${reply.values.size} registers.") }
                    is SerialCore.Reply.Exception -> mbStatus = t("El esclavo $slave respondió con error: ${reply.meaning} (excepción ${reply.code}). El equipo existe y se comunica bien.", "Slave $slave answered with an error: ${reply.meaning} (exception ${reply.code}). The device exists and communicates fine.")
                    is SerialCore.Reply.Invalid -> mbStatus = "✖ ${reply.why}." + if (frame.isEmpty()) t(" Revisa número de esclavo, velocidad, paridad y los cables A/B (RS-485).", " Check the slave number, speed, parity and the A/B wires (RS-485).") else ""
                }
            } catch (e: Exception) {
                mbStatus = e.message ?: e.toString()
            } finally {
                mbRunning = false
            }
        }
    }

    fun modbusScan(from: Int, to: Int, timeoutMs: Long) {
        val name = selected ?: return
        freePort(name)
        mbRunning = true; mbScanning = true; mbCancel = false; mbFound.clear(); mbValues = null; mbFrames = ""
        scope.launch {
            try {
                delay(200)
                withContext(Dispatchers.IO) {
                    SerialIo.withPort(name, settings) { port ->
                        for (id in from..to) {
                            if (mbCancel) break
                            scope.launch { mbStatus = t("Probando esclavo $id de $to…", "Trying slave $id of $to…"); mbFraction = (id - from).toFloat() / (to - from + 1) }
                            val (fr, r) = SerialIo.modbusRead(port, id, 3, 0, 1, timeoutMs)
                            val text = when (r) {
                                is SerialCore.Reply.Registers -> t("Esclavo $id: responde (registro 0 = ${r.values.first()})", "Slave $id: responds (register 0 = ${r.values.first()})")
                                is SerialCore.Reply.Exception -> t("Esclavo $id: responde (${r.meaning})", "Slave $id: responds (${r.meaning})")
                                is SerialCore.Reply.Invalid -> if (fr.isEmpty()) null else t("Esclavo $id: respuesta dudosa (${r.why})", "Slave $id: doubtful reply (${r.why})")
                            }
                            text?.let { scope.launch { mbFound += it } }
                        }
                    }
                }
                delay(100)
                mbStatus = when {
                    mbCancel -> t("Búsqueda detenida. Encontrados: ${mbFound.size}", "Search stopped. Found: ${mbFound.size}")
                    mbFound.isEmpty() -> t("Ningún esclavo respondió a ${settings.short}. Prueba otra velocidad o paridad (muchos equipos usan 9600 8N1 o 19200 8E1).", "No slave answered at ${settings.short}. Try another speed or parity (many devices use 9600 8N1 or 19200 8E1).")
                    else -> t("Búsqueda terminada: ${mbFound.size} equipo(s) encontrado(s).", "Search finished: ${mbFound.size} device(s) found.")
                }
            } catch (e: Exception) {
                mbStatus = e.message ?: e.toString()
            } finally {
                mbRunning = false; mbScanning = false; mbFraction = 1f
            }
        }
    }

    fun cancelModbus() { mbCancel = true }

    fun dispose() {
        pollJob?.cancel(); autoCancel = true; mbCancel = true
        conn?.let { runCatching { it.close() } }
        conn = null
    }

    companion object {
        private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SerialScreen(vm: SerialController) {
    LaunchedEffect(Unit) { vm.startPolling() }
    val notify = LocalNotify.current
    val busy = vm.autoRunning || vm.loopRunning || vm.mbRunning

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ---------- puertos ----------
        item {
            SectionCard(t("1. Elige el puerto COM", "1. Choose the COM port")) {
                Hint(t("Conecta el adaptador USB-serie o el equipo. La lista se actualiza sola: el puerto que aparece al enchufarlo es el tuyo.", "Plug in the USB-serial adapter or the device. The list updates by itself: the port that appears when you plug it in is yours."))
                vm.listError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (vm.ports.isEmpty()) {
                    Text(t("No se encontró ningún puerto serie.", "No serial port was found."), fontWeight = FontWeight.SemiBold)
                    Hint(
                        t("Si conectaste un adaptador y no aparece, falta su controlador: busca \"driver CH340\", \"driver PL2303\" ", "If you plugged in an adapter and it does not appear, its driver is missing: search for \"CH340 driver\", \"PL2303 driver\" ") +
                            t("o \"driver FTDI\" según el chip (lo dice el Administrador de dispositivos de Windows, en \"Otros dispositivos\").", "or \"FTDI driver\" depending on the chip (Windows Device Manager shows it under \"Other devices\").")
                    )
                }
                vm.ports.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !vm.connected && !busy) { vm.selected = p.name },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = vm.selected == p.name, onClick = { vm.selected = p.name }, enabled = !vm.connected && !busy)
                        Icon(Icons.Filled.Usb, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(p.title, fontWeight = FontWeight.SemiBold)
                                if (p.name in vm.newPorts) Text(t("RECIÉN CONECTADO", "JUST PLUGGED IN"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                if (p.name == vm.connectedName) Text(t("CONECTADO", "CONNECTED"), color = Palette.Green700, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                            val extra = listOfNotNull(
                                p.manufacturer,
                                if (p.vid >= 0) "VID %04X PID %04X".format(p.vid, p.pid) else null,
                                p.serial?.let { t("N.º serie $it", "Serial no. $it") },
                            )
                            if (extra.isNotEmpty()) Hint(extra.joinToString(" · "))
                        }
                    }
                }
            }
        }

        // ---------- configuración ----------
        item {
            SectionCard(t("2. Configura y conéctate", "2. Configure and connect")) {
                Hint(t("Usa los mismos valores que el equipo (vienen en su manual). Lo más común es 9600 8N1. Si no los sabes, prueba \"Detectar velocidad\" más abajo.", "Use the same values as the device (they are in its manual). The most common is 9600 8N1. If you don't know them, try \"Detect speed\" below."))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "9600 8N1" to SerialIo.Settings(9600),
                        "19200 8N1" to SerialIo.Settings(19200),
                        "115200 8N1" to SerialIo.Settings(115200),
                        "9600 8E1 (Modbus)" to SerialIo.Settings(9600, parity = SerialIo.Parity.EVEN),
                        "19200 8E1 (Modbus)" to SerialIo.Settings(19200, parity = SerialIo.Parity.EVEN),
                        "9600 7E1" to SerialIo.Settings(9600, 7, SerialIo.Parity.EVEN),
                    ).forEach { (label, s) ->
                        FilterChip(selected = vm.settings == s, onClick = { vm.settings = s }, enabled = !vm.connected, label = { Text(label) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Choice(t("Velocidad (baudios)", "Speed (baud)"), vm.settings.baud.toString(), SerialCore.BAUDS.map { it.toString() }, !vm.connected) {
                        vm.settings = vm.settings.copy(baud = it.toInt())
                    }
                    Choice(t("Bits de datos", "Data bits"), vm.settings.dataBits.toString(), listOf("8", "7", "6", "5"), !vm.connected) {
                        vm.settings = vm.settings.copy(dataBits = it.toInt())
                    }
                    Choice(t("Paridad", "Parity"), vm.settings.parity.title, SerialIo.Parity.entries.map { it.title }, !vm.connected) { v ->
                        vm.settings = vm.settings.copy(parity = SerialIo.Parity.entries.first { it.title == v })
                    }
                    Choice(t("Bits de parada", "Stop bits"), vm.settings.stopBits.title, SerialIo.StopBits.entries.map { it.title }, !vm.connected) { v ->
                        vm.settings = vm.settings.copy(stopBits = SerialIo.StopBits.entries.first { it.title == v })
                    }
                    Choice(t("Control de flujo", "Flow control"), vm.settings.flow.title, SerialIo.Flow.entries.map { it.title }, !vm.connected) { v ->
                        vm.settings = vm.settings.copy(flow = SerialIo.Flow.entries.first { it.title == v })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (vm.connected) {
                        OutlinedButton(onClick = { vm.disconnect() }) { Text(t("Desconectar", "Disconnect")) }
                        Text(t("Conectado a ${vm.connectedName} · ${vm.settings.short}", "Connected to ${vm.connectedName} · ${vm.settings.short}"), color = Palette.Green700, fontWeight = FontWeight.SemiBold)
                    } else {
                        Button(onClick = { vm.connect() }, enabled = vm.selected != null && !busy) { Text(t("Conectar a ", "Connect to ") + (vm.selected ?: "…")) }
                    }
                }
                vm.connectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }

        // ---------- terminal ----------
        item { TerminalCard(vm, notify) }

        // ---------- autobaudio ----------
        item {
            SectionCard(t("Detectar velocidad automáticamente", "Detect speed automatically")) {
                Hint(
                    t("Escucha el puerto en cada velocidad (de 921600 a 300 baudios) y elige la que muestra texto legible. ", "Listens to the port at each speed (from 921600 down to 300 baud) and picks the one that shows readable text. ") +
                        t("Funciona si el equipo está enviando mensajes: enciéndelo o reinícialo mientras se prueba. Tarda unos 20 segundos.", "It works if the device is sending messages: power it on or restart it during the test. Takes about 20 seconds.")
                )
                if (vm.autoRunning) {
                    LinearProgressIndicator(progress = { vm.autoFraction }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { vm.cancelAutobaud() }) { Text(t("Detener", "Stop")) }
                } else {
                    Button(onClick = { vm.autobaud() }, enabled = vm.selected != null && !busy) { Text(t("Detectar velocidad", "Detect speed")) }
                }
                if (vm.autoStatus.isNotEmpty()) Text(
                    vm.autoStatus,
                    color = if (vm.autoResult != null) Palette.Green700 else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (vm.autoResult != null) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }

        // ---------- lazo ----------
        item {
            SectionCard(t("Probar cable y adaptador (prueba de lazo)", "Test cable and adapter (loopback test)")) {
                Hint(
                    t("Une con un cable o clip los pines 2 y 3 del conector DB9 del adaptador (RX y TX) y pulsa Probar: ", "Join pins 2 and 3 of the adapter's DB9 connector (RX and TX) with a wire or clip and press Test: ") +
                        t("lo que se envía debe volver igual. Opcional: une también 7-8 (RTS-CTS) y 4-6 (DTR-DSR) para probar las señales.", "whatever is sent must come back the same. Optional: also join 7-8 (RTS-CTS) and 4-6 (DTR-DSR) to test the signals.")
                )
                Button(onClick = { vm.loopback() }, enabled = vm.selected != null && !busy) { Text(if (vm.loopRunning) t("Probando…", "Testing…") else t("Probar ", "Test ") + (vm.selected ?: "")) }
                vm.loopResult?.let { r ->
                    Text(
                        (if (r.dataOk) "✔ " else "✖ ") + r.detail,
                        color = if (r.dataOk) Palette.Green700 else MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                    )
                    Hint(t("Enviados ${r.sent} bytes · recibidos ${r.received}", "Sent ${r.sent} bytes · received ${r.received}"))
                    Hint("RTS→CTS: " + loopSignal(r.rtsCts) + " · DTR→DSR: " + loopSignal(r.dtrDsr))
                }
                vm.loopError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }

        // ---------- Modbus ----------
        item { ModbusCard(vm, busy) }
    }
}

private fun loopSignal(v: Boolean?) = when (v) {
    true -> t("funciona", "works")
    false -> t("no sigue al cambio (revisa el puente)", "does not follow the change (check the jumper)")
    null -> t("sin puente (no se probó)", "no jumper (not tested)")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TerminalCard(vm: SerialController, notify: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var sendError by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val entries = vm.log.toList()
    LaunchedEffect(entries.size) { if (entries.isNotEmpty()) listState.scrollToItem(entries.size - 1) }

    SectionCard("3. Terminal") {
        Hint(t("Lo que llega del equipo aparece con ← y lo que envías con →. Los bytes no imprimibles se muestran como [XX].", "What the device sends appears with ← and what you send with →. Non-printable bytes are shown as [XX]."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = !vm.hexView, onClick = { vm.hexView = false }, label = { Text(t("Ver texto", "Text view")) })
            FilterChip(selected = vm.hexView, onClick = { vm.hexView = true }, label = { Text(t("Ver HEX", "HEX view")) })
            FilterChip(selected = vm.showTime, onClick = { vm.showTime = !vm.showTime }, label = { Text(t("Mostrar hora", "Show time")) })
            AssistChip(onClick = { vm.clear() }, label = { Text(t("Limpiar", "Clear")) })
            AssistChip(onClick = {
                val fd = FileDialog(null as Frame?, t("Guardar registro", "Save log"), FileDialog.SAVE)
                fd.file = t("registro-serie.txt", "serial-log.txt")
                fd.isVisible = true
                if (fd.file != null) {
                    val f = File(fd.directory, fd.file.let { if (it.contains('.')) it else "$it.txt" })
                    runCatching { vm.saveLog(f) }
                        .onSuccess { notify(t("Guardado en ${f.absolutePath}", "Saved to ${f.absolutePath}")) }
                        .onFailure { notify(t("No se pudo guardar: ${it.message}", "Could not save: ${it.message}")) }
                }
            }, label = { Text(t("Guardar registro", "Save log")) })
        }
        Box(
            Modifier.fillMaxWidth().height(300.dp)
                .background(Color(0xFF0A2540), RoundedCornerShape(8.dp))
                .padding(8.dp)
        ) {
            if (entries.isEmpty()) {
                Text(
                    if (vm.connected) t("Esperando datos…", "Waiting for data…") else t("Conéctate a un puerto para ver lo que envía el equipo.", "Connect to a port to see what the device sends."),
                    color = Color(0xFF9FB3C8), fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                )
            }
            SelectionContainer {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(entries) { e ->
                        Text(
                            vm.render(e),
                            color = when (e.dir) {
                                SerialController.Dir.RX -> Color(0xFF00D084)
                                SerialController.Dir.TX -> Color(0xFF6CB4FF)
                                SerialController.Dir.INFO -> Color(0xFF9FB3C8)
                            },
                            fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                        )
                    }
                }
            }
        }
        Hint(t("Recibidos ${vm.rxBytes} bytes · enviados ${vm.txBytes} bytes", "Received ${vm.rxBytes} bytes · sent ${vm.txBytes} bytes"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                InputField(
                    input, { input = it; sendError = null },
                    if (vm.sendHex) t("Bytes en HEX (ej.: 01 03 00 00 00 0A C5 CD)", "HEX bytes (e.g. 01 03 00 00 00 0A C5 CD)") else t("Texto a enviar", "Text to send"),
                    error = sendError,
                    onDone = { sendError = vm.send(input); if (sendError == null && !vm.sendHex) input = "" },
                )
            }
            Button(onClick = { sendError = vm.send(input); if (sendError == null && !vm.sendHex) input = "" }, enabled = vm.connected) { Text(t("Enviar", "Send")) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.sendHex, onCheckedChange = { vm.sendHex = it })
                Text(t("Enviar como HEX", "Send as HEX"))
            }
            if (!vm.sendHex) Choice(t("Al final agregar", "Append at the end"), vm.lineEnd.title, SerialCore.LineEnd.entries.map { it.title }, true) { v ->
                vm.lineEnd = SerialCore.LineEnd.entries.first { it.title == v }
            }
        }
        if (vm.connected) {
            Text(t("Señales del puerto", "Port signals"), fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val s = vm.signals
                Led("CTS", s?.cts); Led("DSR", s?.dsr); Led("DCD", s?.dcd); Led("RI", s?.ri)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("DTR "); Switch(checked = vm.dtr, onCheckedChange = { vm.changeDtr(it) }) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("RTS "); Switch(checked = vm.rts, onCheckedChange = { vm.changeRts(it) }) }
                TextButton(onClick = { vm.sendBreak() }) { Text(t("Enviar BREAK", "Send BREAK")) }
            }
            Hint(t("Verde = señal activa. Muchos Arduino y ESP32 se reinician al cambiar DTR o RTS.", "Green = active signal. Many Arduino and ESP32 boards reset when DTR or RTS changes."))
        }
    }
}

@Composable
private fun Led(label: String, on: Boolean?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(12.dp)
                .background(if (on == true) Color(0xFF00D084) else Color.Transparent, CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModbusCard(vm: SerialController, busy: Boolean) {
    var slave by rememberSaveable { mutableStateOf("1") }
    var function by rememberSaveable { mutableStateOf(3) }
    var start by rememberSaveable { mutableStateOf("0") }
    var count by rememberSaveable { mutableStateOf("10") }
    var timeout by rememberSaveable { mutableStateOf("500") }
    var from by rememberSaveable { mutableStateOf("1") }
    var to by rememberSaveable { mutableStateOf("247") }

    SectionCard(t("Modbus RTU (PLC, variadores, medidores)", "Modbus RTU (PLCs, drives, meters)")) {
        Hint(
            t("Lee registros de equipos industriales por RS-485/RS-232 con el puerto y la configuración elegidos arriba ", "Reads registers from industrial devices over RS-485/RS-232 with the port and settings chosen above ") +
                t("(Modbus suele usar 9600 o 19200, 8E1 u 8N1). La terminal se desconecta sola mientras se usa.", "(Modbus usually uses 9600 or 19200, 8E1 or 8N1). The terminal disconnects by itself while it is used.")
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.width(110.dp)) { InputField(slave, { slave = it.filter(Char::isDigit) }, t("Esclavo (ID)", "Slave (ID)"), numeric = true) }
            Box(Modifier.width(130.dp)) { InputField(start, { start = it.filter(Char::isDigit) }, t("Primer registro", "First register"), numeric = true) }
            Box(Modifier.width(110.dp)) { InputField(count, { count = it.filter(Char::isDigit) }, t("Cantidad", "Count"), numeric = true) }
            Box(Modifier.width(130.dp)) { InputField(timeout, { timeout = it.filter(Char::isDigit) }, t("Espera (ms)", "Timeout (ms)"), numeric = true) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = function == 3, onClick = { function = 3 }, label = { Text("03 · Holding registers") })
            FilterChip(selected = function == 4, onClick = { function = 4 }, label = { Text("04 · Input registers") })
        }
        val err = runCatching {
            SerialCore.readRequest(slave.toInt(), function, start.toInt(), count.toInt()); null
        }.getOrElse { (it as? IllegalArgumentException)?.message ?: t("Completa los números", "Fill in the numbers") }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Button(
            onClick = { vm.modbusRead(slave.toInt(), function, start.toInt(), count.toInt(), timeout.toLongOrNull() ?: 500) },
            enabled = err == null && vm.selected != null && !busy,
        ) { Text(t("Leer registros", "Read registers")) }

        Spacer(Modifier.height(4.dp))
        Text(t("Buscar esclavos conectados", "Find connected slaves"), fontWeight = FontWeight.SemiBold)
        Hint(t("Pregunta a cada número de esclavo si existe. Con espera de 150 ms, revisar del 1 al 247 tarda menos de un minuto.", "Asks every slave number whether it exists. With a 150 ms timeout, checking 1 to 247 takes less than a minute."))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.width(100.dp)) { InputField(from, { from = it.filter(Char::isDigit) }, t("Desde", "From"), numeric = true) }
            Box(Modifier.width(100.dp)) { InputField(to, { to = it.filter(Char::isDigit) }, t("Hasta", "To"), numeric = true) }
        }
        val f = from.toIntOrNull() ?: 0
        val toN = to.toIntOrNull() ?: 0
        val rangeOk = f in 1..247 && toN in f..247
        if (vm.mbScanning) {
            LinearProgressIndicator(progress = { vm.mbFraction }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { vm.cancelModbus() }) { Text(t("Detener búsqueda", "Stop search")) }
        } else {
            OutlinedButton(
                onClick = { vm.modbusScan(f, toN, minOf(timeout.toLongOrNull() ?: 150, 150)) },
                enabled = rangeOk && vm.selected != null && !busy,
            ) { Text(t("Buscar esclavos", "Find slaves")) }
        }

        if (vm.mbStatus.isNotEmpty()) Text(vm.mbStatus, fontWeight = FontWeight.SemiBold)
        vm.mbFound.toList().forEach { Text("✔ $it", color = Palette.Green700) }
        vm.mbValues?.let { (first, values) ->
            Column(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)).padding(8.dp)) {
                Row { MonoText(t("Registro", "Register"), Modifier.width(90.dp)); MonoText("Decimal", Modifier.width(90.dp)); MonoText(t("Con signo", "Signed"), Modifier.width(90.dp)); MonoText("HEX") }
                values.forEachIndexed { i, v ->
                    Row {
                        MonoText((first + i).toString(), Modifier.width(90.dp))
                        MonoText(v.toString(), Modifier.width(90.dp))
                        MonoText(v.toShort().toString(), Modifier.width(90.dp))
                        MonoText("%04X".format(v))
                    }
                }
            }
        }
        if (vm.mbFrames.isNotEmpty()) MonoText(vm.mbFrames, size = 11)
    }
}

/** Selector compacto: etiqueta + botón con menú desplegable. */
@Composable
private fun Choice(label: String, value: String, options: List<String>, enabled: Boolean, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled) {
                Text(value)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false }) }
            }
        }
    }
}
