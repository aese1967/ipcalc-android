package com.aese.ipcalc.desktop

import com.aese.ipcalc.core.t

import com.aese.ipcalc.scan.Oui

/**
 * Fabricante a partir de la MAC. Usa la base completa de Wireshark (manuf.txt, se descarga
 * al compilar) y, si no está, la tabla corta de la app.
 */
object Vendors {
    private val table: Map<Int, String> by lazy {
        val m = HashMap<Int, String>(60_000)
        runCatching {
            Vendors::class.java.getResourceAsStream("/manuf.txt")?.bufferedReader()?.useLines { lines ->
                lines.forEach { line ->
                    if (line.isEmpty() || line[0] == '#') return@forEach
                    val cols = line.split('\t')
                    if (cols.size < 2) return@forEach
                    val prefix = cols[0].trim()
                    if (prefix.length != 8 || prefix.contains('/')) return@forEach
                    val key = prefix.replace(":", "").replace("-", "").toIntOrNull(16) ?: return@forEach
                    val name = (cols.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() } ?: cols[1].trim())
                    m[key] = pretty(name)
                }
            }
        }
        m
    }

    private val suffix = Regex(
        "[,.\\s]+(co|corp|corporation|inc|incorporated|ltd|limited|llc|gmbh|ag|sa|s\\.a|bv|b\\.v|oy|ab|plc|pte|pty|srl|technologies|technology|" +
            "electronics|electronic|communications|communication|international|industrial|holdings|group)\\.?$",
        RegexOption.IGNORE_CASE,
    )

    /** "Espressif Inc." → "Espressif (ESP32 · Sonoff, Tuya…)", "TP-LINK TECHNOLOGIES CO.,LTD." → "TP-LINK". */
    internal fun pretty(raw: String): String {
        var n = raw.trim()
        repeat(6) { n = n.replace(suffix, "").trim().trimEnd(',', '.').trim() }
        if (n.isEmpty()) n = raw.trim()
        if (n.startsWith("Espressif", true)) return "Espressif (ESP32/ESP8266 · Sonoff, Tuya…)"
        return n.take(40)
    }

    fun of(mac: String?): String? {
        if (mac == null || mac.length < 8) return null
        val first = mac.substring(0, 2).toIntOrNull(16) ?: return null
        if (first and 0x02 != 0) return t("MAC aleatoria (móvil o PC con privacidad activada)", "Random MAC (phone or PC with privacy enabled)")
        val key = mac.substring(0, 8).replace(":", "").replace("-", "").toIntOrNull(16)
        return key?.let { table[it] } ?: Oui.vendor(mac)
    }
}
