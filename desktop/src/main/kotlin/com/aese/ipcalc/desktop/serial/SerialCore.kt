package com.aese.ipcalc.desktop.serial

import com.aese.ipcalc.core.t

/** Lógica pura del puerto serie (sin hardware): HEX, finales de línea, autobaudio y Modbus RTU. */
object SerialCore {

    val BAUDS = listOf(300, 600, 1200, 2400, 4800, 9600, 14400, 19200, 38400, 57600, 115200, 230400, 460800, 921600)

    enum class LineEnd(private val label: String, val bytes: ByteArray) {
        NONE("", byteArrayOf()),
        CR("CR (\\r)", byteArrayOf(13)),
        LF("LF (\\n)", byteArrayOf(10)),
        CRLF("CR+LF (\\r\\n)", byteArrayOf(13, 10));

        val title: String get() = if (this == NONE) t("Nada", "None") else label
    }

    /** "01 03 0A ff" / "0x01,0x03" / "01030AFF" → bytes. Lanza IllegalArgumentException si no es HEX válido. */
    fun parseHex(text: String): ByteArray {
        val clean = text.replace(Regex("0[xX]"), "").replace(Regex("[\\s,;:-]"), "")
        require(clean.length % 2 == 0) { t("Cantidad impar de dígitos HEX", "Odd number of HEX digits") }
        require(clean.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { t("Hay caracteres que no son HEX (0-9, A-F)", "There are non-HEX characters (0-9, A-F)") }
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun toHex(bytes: ByteArray, from: Int = 0, len: Int = bytes.size - from): String =
        (from until from + len).joinToString(" ") { "%02X".format(bytes[it].toInt() and 0xFF) }

    /** Texto legible: los bytes de control se muestran como [XX], salvo \r \n \t. */
    fun toPrintable(bytes: ByteArray, from: Int = 0, len: Int = bytes.size - from): String = buildString {
        for (i in from until from + len) {
            val b = bytes[i].toInt() and 0xFF
            when {
                b == 10 || b == 13 || b == 9 -> append(b.toChar())
                b in 32..126 || b >= 160 -> append(b.toChar())
                else -> append("[%02X]".format(b))
            }
        }
    }

    /** Proporción (0..1) de bytes que parecen texto: si la velocidad es la correcta suele ser alta. */
    fun textScore(bytes: ByteArray): Double {
        if (bytes.isEmpty()) return 0.0
        val good = bytes.count { val b = it.toInt() and 0xFF; b in 32..126 || b == 10 || b == 13 || b == 9 }
        return good.toDouble() / bytes.size
    }

    /** Elige la mejor velocidad de las muestras (baudios → bytes recibidos). null si nada parece texto. */
    fun bestBaud(samples: Map<Int, ByteArray>, minBytes: Int = 8, minScore: Double = 0.85): Pair<Int, Double>? =
        samples.filter { it.value.size >= minBytes }
            .map { it.key to textScore(it.value) }
            .filter { it.second >= minScore }
            .maxWithOrNull(compareBy<Pair<Int, Double>> { it.second }.thenBy { samples[it.first]!!.size })

    /**
     * Agrupa lo recibido en mensajes: corta en cada salto de línea (\n), cuando hay un silencio
     * ([idle]) o al llegar a [maxLen] bytes. Así el texto se ve por líneas y lo binario por tramas.
     */
    class RxFramer(private val maxLen: Int = 256) {
        private val buf = java.io.ByteArrayOutputStream()

        fun feed(data: ByteArray, n: Int = data.size): List<ByteArray> {
            val out = mutableListOf<ByteArray>()
            for (i in 0 until n) {
                buf.write(data[i].toInt())
                if (data[i] == 10.toByte() || buf.size() >= maxLen) { out += buf.toByteArray(); buf.reset() }
            }
            return out
        }

        fun idle(): ByteArray? = if (buf.size() == 0) null else buf.toByteArray().also { buf.reset() }
    }

    // ---------------- Modbus RTU ----------------

    fun crc16(data: ByteArray, len: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until len) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1 }
        }
        return crc
    }

    fun withCrc(body: ByteArray): ByteArray {
        val c = crc16(body)
        return body + byteArrayOf((c and 0xFF).toByte(), (c ushr 8).toByte())
    }

    fun checkCrc(frame: ByteArray): Boolean {
        if (frame.size < 4) return false
        val c = crc16(frame, frame.size - 2)
        return (frame[frame.size - 2].toInt() and 0xFF) == (c and 0xFF) && (frame[frame.size - 1].toInt() and 0xFF) == (c ushr 8)
    }

    /** Petición de lectura: función 3 (holding) o 4 (input). */
    fun readRequest(slave: Int, function: Int, start: Int, count: Int): ByteArray {
        require(slave in 1..247) { t("Esclavo entre 1 y 247", "Slave between 1 and 247") }
        require(function == 3 || function == 4) { t("Función 3 o 4", "Function 3 or 4") }
        require(start in 0..0xFFFF) { t("Dirección entre 0 y 65535", "Address between 0 and 65535") }
        require(count in 1..125) { t("Cantidad entre 1 y 125", "Count between 1 and 125") }
        return withCrc(byteArrayOf(slave.toByte(), function.toByte(), (start ushr 8).toByte(), start.toByte(), (count ushr 8).toByte(), count.toByte()))
    }

    /** Bytes que debería tener la respuesta correcta a [readRequest]. */
    fun expectedLength(count: Int) = 5 + 2 * count

    sealed class Reply {
        data class Registers(val slave: Int, val values: List<Int>) : Reply()
        data class Exception(val slave: Int, val code: Int, val meaning: String) : Reply()
        data class Invalid(val why: String) : Reply()
    }

    fun exceptionMeaning(code: Int) = when (code) {
        1 -> t("función no soportada", "function not supported")
        2 -> t("dirección de registro no válida", "invalid register address")
        3 -> t("valor no válido", "invalid value")
        4 -> t("falla del equipo esclavo", "slave device failure")
        5 -> t("aceptado, procesando", "acknowledged, processing")
        6 -> t("esclavo ocupado", "slave busy")
        10 -> t("gateway: ruta no disponible", "gateway: path unavailable")
        11 -> t("gateway: el equipo no respondió", "gateway: target did not respond")
        else -> t("código $code", "code $code")
    }

    fun parseReply(frame: ByteArray, slave: Int, function: Int): Reply {
        if (frame.size < 5) return Reply.Invalid(if (frame.isEmpty()) t("sin respuesta", "no response") else t("respuesta muy corta (${frame.size} bytes)", "reply too short (${frame.size} bytes)"))
        if (!checkCrc(frame)) return Reply.Invalid(t("CRC incorrecto (ruido, velocidad o paridad equivocada)", "wrong CRC (noise, wrong speed or parity)"))
        val s = frame[0].toInt() and 0xFF
        val f = frame[1].toInt() and 0xFF
        if (s != slave) return Reply.Invalid(t("respondió el esclavo $s", "slave $s answered"))
        if (f == (function or 0x80)) {
            val code = frame[2].toInt() and 0xFF
            return Reply.Exception(s, code, exceptionMeaning(code))
        }
        if (f != function) return Reply.Invalid(t("función inesperada $f", "unexpected function $f"))
        val n = frame[2].toInt() and 0xFF
        if (frame.size != 5 + n || n % 2 != 0) return Reply.Invalid(t("largo inconsistente", "inconsistent length"))
        val values = (0 until n / 2).map { ((frame[3 + 2 * it].toInt() and 0xFF) shl 8) or (frame[4 + 2 * it].toInt() and 0xFF) }
        return Reply.Registers(s, values)
    }

    /** Silencio entre tramas Modbus (3,5 caracteres; mínimo 2 ms), en milisegundos. */
    fun interFrameMs(baud: Int): Long = maxOf(2L, (35_000L * 11 / baud + 9) / 10)
}
