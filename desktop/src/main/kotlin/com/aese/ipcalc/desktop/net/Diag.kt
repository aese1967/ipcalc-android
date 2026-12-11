package com.aese.ipcalc.desktop.net

/** Lectura de la salida de ping y tracert, sin depender del idioma de Windows. */
object Diag {
    sealed class PingEvent {
        data class Reply(val ms: Double) : PingEvent()
        object Lost : PingEvent()
    }

    private val ttl = Regex("ttl[=:]", RegexOption.IGNORE_CASE)
    private val time = Regex("[=<]\\s*([0-9]+(?:[.,][0-9]+)?)\\s*ms", RegexOption.IGNORE_CASE)
    private val lossWords = listOf(
        "agotado", "timed out", "inaccesible", "unreachable", "error", "falló", "failed",
        "general failure", "expir", "no se pudo", "could not",
    )

    /** Una línea de `ping`: respuesta con su tiempo, paquete perdido, o null si no es una respuesta. */
    fun parsePingLine(line: String): PingEvent? {
        val l = line.trim()
        if (l.isEmpty()) return null
        if (ttl.containsMatchIn(l)) {
            val ms = time.find(l)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: 0.0
            return PingEvent.Reply(ms)
        }
        // Las líneas de estadísticas ("perdidos = 0", "Lost = 0") no son pérdidas
        if (l.contains("=") && (l.contains("perdidos", true) || l.contains("lost", true))) return null
        return if (lossWords.any { l.contains(it, ignoreCase = true) }) PingEvent.Lost else null
    }

    data class Hop(val number: Int, val times: List<Double?>, val ip: String?) {
        val noReply: Boolean get() = times.all { it == null }
        val avgMs: Double? get() = times.filterNotNull().takeIf { it.isNotEmpty() }?.average()
    }

    private val hopLine = Regex("^\\s*(\\d{1,2})\\s+(.*)$")
    private val hopTime = Regex("(<?\\d+(?:[.,]\\d+)?)\\s*ms|\\*", RegexOption.IGNORE_CASE)
    private val ipv4 = Regex("(\\d{1,3}(?:\\.\\d{1,3}){3})")

    /** Una línea de `tracert`/`traceroute`: número de salto, tiempos (null = *) e IP. */
    fun parseHop(line: String): Hop? {
        val m = hopLine.find(line) ?: return null
        val rest = m.groupValues[2]
        val times = hopTime.findAll(rest).take(3).map {
            if (it.value == "*") null else it.groupValues[1].removePrefix("<").replace(',', '.').toDoubleOrNull()
        }.toList()
        if (times.isEmpty()) return null
        return Hop(m.groupValues[1].toInt(), times, ipv4.findAll(rest).lastOrNull()?.value)
    }

    /** Dónde se corta un traceroute: último salto que respondió, si después solo hay silencio. */
    fun cutAfter(hops: List<Hop>, reachedTarget: Boolean): Hop? {
        if (reachedTarget || hops.isEmpty()) return null
        val tail = hops.takeLastWhile { it.noReply }
        if (tail.size < 3) return null
        return hops.dropLast(tail.size).lastOrNull()
    }

    data class PingStats(val sent: Int, val received: Int, val min: Double?, val avg: Double?, val max: Double?, val jitter: Double?) {
        val lossPercent: Double get() = if (sent == 0) 0.0 else (sent - received) * 100.0 / sent
    }

    fun stats(samples: List<Double?>): PingStats {
        val ok = samples.filterNotNull()
        val jitter = if (ok.size < 2) null else ok.zipWithNext { a, b -> kotlin.math.abs(a - b) }.average()
        return PingStats(samples.size, ok.size, ok.minOrNull(), ok.takeIf { it.isNotEmpty() }?.average(), ok.maxOrNull(), jitter)
    }

    /** Extrae "clave":"valor" de un JSON plano (ipify, ipinfo) sin librerías. */
    fun jsonField(json: String, key: String): String? =
        Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)
}
