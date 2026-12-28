package com.aese.ipcalc.desktop.serial

import com.aese.ipcalc.core.t

import com.fazecast.jSerialComm.SerialPort
import java.io.Closeable

/** Acceso a los puertos COM con jSerialComm: listar, abrir, terminal, autobaudio, lazo y Modbus RTU. */
object SerialIo {

    data class PortEntry(
        val name: String,
        val description: String,
        val chip: String?,
        val vid: Int,
        val pid: Int,
        val manufacturer: String?,
        val serial: String?,
    ) {
        /** "COM3 · USB-SERIAL CH340 (adaptador CH340)" */
        val title: String get() = buildString {
            append(name)
            if (description.isNotBlank() && description != name) append(" · ").append(description)
            chip?.takeIf { !description.contains(it.substringBefore(' '), ignoreCase = true) }?.let { append(" (").append(it).append(")") }
        }
    }

    enum class Parity(private val es: String, private val en: String, val code: Int) {
        NONE("Ninguna (N)", "None (N)", SerialPort.NO_PARITY), EVEN("Par (E)", "Even (E)", SerialPort.EVEN_PARITY),
        ODD("Impar (O)", "Odd (O)", SerialPort.ODD_PARITY), MARK("Marca (M)", "Mark (M)", SerialPort.MARK_PARITY),
        SPACE("Espacio (S)", "Space (S)", SerialPort.SPACE_PARITY);

        val title: String get() = t(es, en)
    }

    enum class StopBits(private val label: String, val code: Int) {
        ONE("1", SerialPort.ONE_STOP_BIT), ONE_HALF("1,5", SerialPort.ONE_POINT_FIVE_STOP_BITS), TWO("2", SerialPort.TWO_STOP_BITS);

        val title: String get() = if (this == ONE_HALF) t("1,5", "1.5") else label
    }

    enum class Flow(private val label: String, val code: Int) {
        NONE("", SerialPort.FLOW_CONTROL_DISABLED),
        RTS_CTS("Hardware (RTS/CTS)", SerialPort.FLOW_CONTROL_RTS_ENABLED or SerialPort.FLOW_CONTROL_CTS_ENABLED),
        XON_XOFF("Software (XON/XOFF)", SerialPort.FLOW_CONTROL_XONXOFF_IN_ENABLED or SerialPort.FLOW_CONTROL_XONXOFF_OUT_ENABLED);

        val title: String get() = if (this == NONE) t("Ninguno", "None") else label
    }

    data class Settings(
        val baud: Int = 9600,
        val dataBits: Int = 8,
        val parity: Parity = Parity.NONE,
        val stopBits: StopBits = StopBits.ONE,
        val flow: Flow = Flow.NONE,
    ) {
        /** "9600 8N1" */
        val short: String get() = "$baud $dataBits${parity.title.last { it.isUpperCase() }}${stopBits.title}"
    }

    data class Signals(val cts: Boolean, val dsr: Boolean, val dcd: Boolean, val ri: Boolean)

    /** Nombre del chip del adaptador USB-serie según su VID/PID. */
    fun chipName(vid: Int, pid: Int): String? = when (vid) {
        0x0403 -> "FTDI"
        0x067B -> "Prolific PL2303"
        0x1A86 -> if (pid == 0x7523 || pid == 0x5523) "CH340" else "WCH CH34x"
        0x10C4 -> "Silicon Labs CP210x"
        0x2341, 0x2A03 -> "Arduino"
        0x0483 -> "STMicroelectronics (STM32)"
        0x303A -> "Espressif (ESP32)"
        0x239A -> "Adafruit"
        0x04D8 -> "Microchip"
        0x1366 -> "SEGGER J-Link"
        0x0D28 -> "micro:bit / mbed"
        else -> null
    }

    fun list(): List<PortEntry> = SerialPort.getCommPorts().map { p ->
        val vid = runCatching { p.vendorID }.getOrDefault(-1)
        val pid = runCatching { p.productID }.getOrDefault(-1)
        PortEntry(
            name = p.systemPortName,
            description = (p.portDescription ?: "").ifBlank { p.descriptivePortName ?: "" },
            chip = chipName(vid, pid),
            vid = vid, pid = pid,
            manufacturer = runCatching { p.manufacturer }.getOrNull()?.takeIf { it.isNotBlank() && it != "Unknown" },
            serial = runCatching { p.serialNumber }.getOrNull()?.takeIf { it.isNotBlank() && it != "Unknown" },
        )
    }.sortedWith(compareBy({ it.name.filter(Char::isLetter) }, { it.name.filter(Char::isDigit).toIntOrNull() ?: 0 }))

    /** Abre el puerto o lanza una excepción con un mensaje entendible. */
    fun openPort(name: String, s: Settings, readTimeoutMs: Int = 100): SerialPort {
        val port = SerialPort.getCommPort(name)
        port.setComPortParameters(s.baud, s.dataBits, s.stopBits.code, s.parity.code)
        port.setFlowControl(s.flow.code)
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, readTimeoutMs, 0)
        if (!port.openPort()) {
            throw IllegalStateException(
                t("No se pudo abrir $name. Puede estar en uso por otro programa (Arduino IDE, PuTTY, otra ventana de PingScout) ", "Could not open $name. It may be in use by another program (Arduino IDE, PuTTY, another PingScout window) ") +
                    t("o el adaptador se desconectó. (error ${port.lastErrorCode})", "or the adapter was unplugged. (error ${port.lastErrorCode})")
            )
        }
        return port
    }

    /** Conexión abierta para la terminal: lee en un hilo propio y entrega mensajes ya agrupados. */
    class Connection(
        val name: String,
        val settings: Settings,
        private val onData: (ByteArray) -> Unit,
        private val onClosed: (String?) -> Unit,
    ) : Closeable {
        private val port = openPort(name, settings)
        @Volatile private var open = true
        private val reader = Thread({ readLoop() }, "serial-$name").apply { isDaemon = true; start() }

        private fun readLoop() {
            val framer = SerialCore.RxFramer()
            val buf = ByteArray(4096)
            var error: String? = null
            while (open) {
                val n = port.readBytes(buf, buf.size)
                when {
                    n > 0 -> framer.feed(buf, n).forEach(onData)
                    n == 0 -> framer.idle()?.let(onData)
                    else -> { if (open) error = t("Se perdió la conexión con $name (¿se desconectó el cable USB?)", "Lost the connection to $name (was the USB cable unplugged?)"); break }
                }
            }
            framer.idle()?.let(onData)
            open = false
            port.closePort()
            onClosed(error)
        }

        fun write(bytes: ByteArray): Boolean = open && port.writeBytes(bytes, bytes.size) == bytes.size

        fun signals() = Signals(port.cts, port.dsr, port.dcd, port.ri)

        fun setDtr(on: Boolean) { if (on) port.setDTR() else port.clearDTR() }
        fun setRts(on: Boolean) { if (on) port.setRTS() else port.clearRTS() }
        val dtr: Boolean get() = port.dtr
        val rts: Boolean get() = port.rts

        fun sendBreak(ms: Long = 250) { port.setBreak(); Thread.sleep(ms); port.clearBreak() }

        override fun close() {
            open = false
            reader.join(1000)
        }
    }

    /**
     * Escucha unos instantes en cada velocidad y elige la que da texto legible.
     * Hace falta que el equipo esté enviando datos (por ejemplo, al encenderlo o con un mensaje periódico).
     */
    fun autobaud(
        name: String,
        bauds: List<Int> = SerialCore.BAUDS.reversed(),
        listenMs: Long = 1200,
        isCancelled: () -> Boolean = { false },
        onProgress: (baud: Int, index: Int, total: Int) -> Unit = { _, _, _ -> },
    ): Pair<Pair<Int, Double>?, Map<Int, ByteArray>> {
        val samples = linkedMapOf<Int, ByteArray>()
        bauds.forEachIndexed { i, baud ->
            if (isCancelled()) return@forEachIndexed
            onProgress(baud, i, bauds.size)
            val port = openPort(name, Settings(baud = baud))
            try {
                port.flushIOBuffers()
                samples[baud] = readFor(port, listenMs)
            } finally {
                port.closePort()
            }
        }
        return SerialCore.bestBaud(samples) to samples
    }

    private fun readFor(port: SerialPort, ms: Long, max: Int = 4096): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1024)
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until && out.size() < max) {
            val n = port.readBytes(buf, buf.size)
            if (n < 0) break
            if (n > 0) out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    data class LoopResult(
        val dataOk: Boolean,
        val sent: Int,
        val received: Int,
        val rtsCts: Boolean?,
        val dtrDsr: Boolean?,
        val detail: String,
    )

    /**
     * Prueba de lazo: con un puente entre los pines 2 y 3 del conector DB9, lo enviado debe volver igual.
     * Si además se puentean 7-8 (RTS-CTS) y 4-6 (DTR-DSR), también se prueban las señales.
     */
    fun loopback(name: String, baud: Int = 9600): LoopResult {
        val port = openPort(name, Settings(baud = baud))
        try {
            port.flushIOBuffers()
            val pattern = ("PingScout-" + (0..255).joinToString("") { "%02X".format(it) }.take(40) + "\r\n").toByteArray() +
                ByteArray(16) { (it * 17).toByte() }
            port.writeBytes(pattern, pattern.size)
            val got = readFor(port, 600 + pattern.size * 11_000L / baud)
            val ok = got.contentEquals(pattern)

            fun follows(set: () -> Unit, clear: () -> Unit, read: () -> Boolean): Boolean? {
                set(); Thread.sleep(60); val on = read()
                clear(); Thread.sleep(60); val off = read()
                return if (on && !off) true else if (!on && !off) null else false
            }
            val rc = follows({ port.setRTS() }, { port.clearRTS() }, { port.cts })
            val dd = follows({ port.setDTR() }, { port.clearDTR() }, { port.dsr || port.dcd })
            val detail = when {
                ok -> t("Todo lo enviado volvió igual: el puerto y el cable funcionan.", "Everything sent came back the same: the port and cable work.")
                got.isEmpty() -> t("No volvió nada. Revisa que el puente entre los pines 2 y 3 esté bien hecho, o el adaptador puede estar dañado.", "Nothing came back. Check the jumper between pins 2 and 3, or the adapter may be damaged.")
                else -> t("Volvieron ${got.size} de ${pattern.size} bytes con diferencias: posible cable defectuoso, ruido o adaptador con problemas.", "${got.size} of ${pattern.size} bytes came back with differences: possibly a faulty cable, noise or a bad adapter.")
            }
            return LoopResult(ok, pattern.size, got.size, rc, dd, detail)
        } finally {
            port.closePort()
        }
    }

    /** Lectura Modbus RTU de registros (función 3 o 4) sobre un puerto ya abierto. */
    fun modbusRead(port: SerialPort, slave: Int, function: Int, start: Int, count: Int, timeoutMs: Long): Pair<ByteArray, SerialCore.Reply> {
        val req = SerialCore.readRequest(slave, function, start, count)
        port.flushIOBuffers()
        Thread.sleep(SerialCore.interFrameMs(port.baudRate))
        port.writeBytes(req, req.size)
        val want = SerialCore.expectedLength(count)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(512)
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            val n = port.readBytes(buf, buf.size)
            if (n < 0) break
            if (n > 0) out.write(buf, 0, n)
            val got = out.toByteArray()
            if (got.size >= want) break
            if (got.size >= 5 && (got[1].toInt() and 0x80) != 0) break
        }
        val frame = out.toByteArray()
        return frame to SerialCore.parseReply(frame, slave, function)
    }

    /** Abre el puerto con [s] para una operación Modbus y lo cierra al terminar. */
    fun <T> withPort(name: String, s: Settings, block: (SerialPort) -> T): T {
        val port = openPort(name, s, readTimeoutMs = 20)
        try { return block(port) } finally { port.closePort() }
    }
}
