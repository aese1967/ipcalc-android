package com.aese.ipcalc.desktop.l2

import com.aese.ipcalc.core.t

/**
 * Algo que se vio en el cable: una MAC y lo que se aprendió de ella.
 * Solo se generan observaciones de tramas que no atraviesan routers (ARP, broadcast,
 * multicast, LLDP, CDP, DHCP), así la MAC es siempre la del propio equipo y no la del router.
 */
data class Observation(
    val mac: String,
    val protocol: String,
    val ipv4: String? = null,
    val ipv6: String? = null,
    val name: String? = null,
    val detail: String? = null,
    val vlan: Int? = null,
    /** IP por la que pregunta en ARP: suele ser su puerta de enlace, revela su subred. */
    val asksFor: String? = null,
    val isReply: Boolean = false,
)

/** Lectura y construcción de tramas Ethernet. Sin dependencias, para poder probarlo. */
object Frames {
    const val CDP_MAC = "01:00:0c:cc:cc:cc"
    private const val MAX_TEXT = 120

    fun u8(b: ByteArray, off: Int) = b[off].toInt() and 0xff
    fun u16(b: ByteArray, off: Int) = (u8(b, off) shl 8) or u8(b, off + 1)
    fun i32(b: ByteArray, off: Int) = (u8(b, off) shl 24) or (u8(b, off + 1) shl 16) or (u8(b, off + 2) shl 8) or u8(b, off + 3)

    fun mac(b: ByteArray, off: Int) = (0 until 6).joinToString(":") { "%02x".format(u8(b, off + it)) }
    fun ip4(b: ByteArray, off: Int) = "${u8(b, off)}.${u8(b, off + 1)}.${u8(b, off + 2)}.${u8(b, off + 3)}"
    fun ip4(v: Int) = "${v ushr 24}.${(v ushr 16) and 0xff}.${(v ushr 8) and 0xff}.${v and 0xff}"

    fun parseIp4(s: String): Int? {
        val p = s.trim().split('.')
        if (p.size != 4) return null
        var v = 0
        for (x in p) {
            val n = x.toIntOrNull() ?: return null
            if (n !in 0..255 || x.isEmpty() || x.length > 3) return null
            v = (v shl 8) or n
        }
        return v
    }

    fun macBytes(s: String): ByteArray = s.split(':', '-').map { it.toInt(16).toByte() }.toByteArray()

    fun ip6(b: ByteArray, off: Int): String {
        val g = IntArray(8) { u16(b, off + it * 2) }
        // RFC 5952: comprimir la secuencia de ceros más larga (mínimo 2 grupos)
        var bestStart = -1; var bestLen = 0; var i = 0
        while (i < 8) {
            if (g[i] == 0) {
                var j = i
                while (j < 8 && g[j] == 0) j++
                if (j - i > bestLen && j - i >= 2) { bestStart = i; bestLen = j - i }
                i = j
            } else i++
        }
        if (bestStart < 0) return g.joinToString(":") { Integer.toHexString(it) }
        val left = g.take(bestStart).joinToString(":") { Integer.toHexString(it) }
        val right = g.drop(bestStart + bestLen).joinToString(":") { Integer.toHexString(it) }
        return "$left::$right"
    }

    private fun isGroup(b: ByteArray, off: Int) = (u8(b, off) and 1) == 1

    private fun text(b: ByteArray, off: Int, len: Int): String =
        String(b, off, len, Charsets.UTF_8).filter { it >= ' ' }.trim().take(MAX_TEXT)

    /** Interpreta una trama. Nunca lanza excepción: si está mal formada devuelve lista vacía. */
    fun parse(f: ByteArray): List<Observation> {
        if (f.size < 14) return emptyList()
        if (isGroup(f, 6)) return emptyList() // origen multicast: inválido
        val dst = mac(f, 0)
        val src = mac(f, 6)
        var off = 12
        var type = u16(f, off)
        var vlan: Int? = null
        while ((type == 0x8100 || type == 0x88a8) && f.size >= off + 6) {
            vlan = u16(f, off + 2) and 0x0fff
            off += 4
            type = u16(f, off)
        }
        val p = off + 2
        return try {
            when {
                type == 0x0806 -> arp(f, p, vlan)
                type == 0x0800 -> ipv4(f, p, src, isGroup(f, 0), vlan)
                type == 0x86dd -> if (isGroup(f, 0)) ipv6(f, p, src, vlan) else emptyList()
                type == 0x88cc -> lldp(f, p, src, vlan)
                type <= 1500 && dst == CDP_MAC -> cdp(f, p, src, vlan)
                else -> emptyList()
            }
        } catch (e: IndexOutOfBoundsException) {
            emptyList()
        }
    }

    // ---------- ARP ----------
    private fun arp(f: ByteArray, p: Int, vlan: Int?): List<Observation> {
        if (u16(f, p + 2) != 0x0800 || u8(f, p + 4) != 6 || u8(f, p + 5) != 4) return emptyList()
        val op = u16(f, p + 6)
        val sha = mac(f, p + 8)
        val spa = i32(f, p + 14)
        val tpa = i32(f, p + 24)
        if (isGroup(f, p + 8) || sha == "00:00:00:00:00:00") return emptyList()
        if (spa == 0) {
            // Sondeo ARP (RFC 5227): el equipo comprueba si una IP está libre antes de usarla
            return if (op == 1 && tpa != 0) listOf(
                Observation(sha, "ARP sondeo", detail = t("Comprobó si ${ip4(tpa)} está libre (va a usar esa IP)", "Checked whether ${ip4(tpa)} is free (it is about to use that IP)"), vlan = vlan)
            ) else emptyList()
        }
        val proto = when {
            op == 2 -> "ARP"
            spa == tpa -> "ARP gratuito"
            else -> "ARP"
        }
        return listOf(
            Observation(
                sha, proto, ipv4 = ip4(spa), vlan = vlan,
                asksFor = if (op == 1 && spa != tpa) ip4(tpa) else null,
                isReply = op == 2,
            )
        )
    }

    // ---------- IPv4 ----------
    private fun ipv4(f: ByteArray, p: Int, src: String, groupDst: Boolean, vlan: Int?): List<Observation> {
        if (u8(f, p) shr 4 != 4) return emptyList()
        val ihl = (u8(f, p) and 0x0f) * 4
        val proto = u8(f, p + 9)
        val srcIp = i32(f, p + 12)
        val dstIp = i32(f, p + 16)
        val l4 = p + ihl
        val isUdp = proto == 17 && f.size >= l4 + 8
        val sport = if (isUdp) u16(f, l4) else -1
        val dport = if (isUdp) u16(f, l4 + 2) else -1
        val payload = l4 + 8

        if (isUdp && (sport == 67 || sport == 68) && (dport == 67 || dport == 68)) {
            return dhcp(f, payload, src, srcIp, vlan)
        }
        // Una trama unicast puede venir reenviada por un router (la MAC sería la del router): se ignora
        if (!groupDst || srcIp == 0) return emptyList()

        var name: String? = null
        val what = when {
            proto == 2 -> "IGMP"
            !isUdp -> if (dstIp == -1 || (dstIp and 0xff) == 0xff) "Broadcast IPv4" else "Multicast IPv4"
            dport == 5353 || sport == 5353 -> { name = Dns.hostFromMdns(f, payload, srcIp); "mDNS" }
            dport == 1900 -> "SSDP/UPnP"
            dport == 3702 -> "WS-Discovery"
            dport == 137 -> "NetBIOS"
            dport == 138 -> { name = netbiosDatagramName(f, payload); "NetBIOS" }
            dport == 5355 -> "LLMNR"
            else -> "Broadcast UDP $dport"
        }
        return listOf(Observation(src, what, ipv4 = ip4(srcIp), name = name, vlan = vlan))
    }

    /** Nombre del equipo en un datagrama NetBIOS (anuncios del explorador de Windows, puerto 138). */
    internal fun netbiosDatagramName(f: ByteArray, p: Int): String? {
        val type = u8(f, p)
        if (type !in 0x10..0x12 || u8(f, p + 14) != 0x20) return null
        return decodeNetbios(f, p + 15)
    }

    internal fun decodeNetbios(f: ByteArray, off: Int): String? {
        val sb = StringBuilder()
        for (i in 0 until 15) {
            val hi = u8(f, off + i * 2) - 'A'.code
            val lo = u8(f, off + i * 2 + 1) - 'A'.code
            if (hi !in 0..15 || lo !in 0..15) return null
            sb.append(((hi shl 4) or lo).toChar())
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() && it.all { c -> c in ' '..'~' } }
    }

    // ---------- DHCP ----------
    private val dhcpTypes = mapOf(
        1 to "DISCOVER", 2 to "OFFER", 3 to "REQUEST", 4 to "DECLINE", 5 to "ACK", 6 to "NAK", 7 to "RELEASE", 8 to "INFORM",
    )

    private fun dhcp(f: ByteArray, p: Int, src: String, srcIp: Int, vlan: Int?): List<Observation> {
        if (f.size < p + 240 || i32(f, p + 236) != 0x63825363) return emptyList()
        val op = u8(f, p)
        val ciaddr = i32(f, p + 12)
        val yiaddr = i32(f, p + 16)
        val chaddr = mac(f, p + 28)
        val opts = HashMap<Int, ByteArray>()
        var o = p + 240
        while (o < f.size) {
            val code = u8(f, o)
            if (code == 255) break
            if (code == 0) { o++; continue }
            val len = u8(f, o + 1)
            if (o + 2 + len > f.size) break
            opts[code] = f.copyOfRange(o + 2, o + 2 + len)
            o += 2 + len
        }
        val msg = opts[53]?.firstOrNull()?.toInt()?.let { dhcpTypes[it] } ?: "BOOTP"
        fun ipOpt(c: Int) = opts[c]?.takeIf { it.size >= 4 }?.let { ip4(it, 0) }
        fun strOpt(c: Int) = opts[c]?.let { text(it, 0, it.size) }?.takeIf { it.isNotEmpty() }

        return if (op == 1) {
            val ip = if (ciaddr != 0) ip4(ciaddr) else ipOpt(50)
            val vendor = strOpt(60)
            listOf(
                Observation(
                    chaddr, "DHCP", ipv4 = if (ciaddr != 0) ip else null, name = strOpt(12), vlan = vlan,
                    detail = listOfNotNull(
                        "DHCP $msg" + (if (ciaddr == 0 && ip != null) t(" (pide ${ip})", " (asks for ${ip})") else ""),
                        vendor?.let { t("cliente: $it", "client: $it") },
                    ).joinToString(" · "),
                )
            )
        } else {
            val server = ipOpt(54) ?: ip4(srcIp)
            val mask = ipOpt(1)
            val router = ipOpt(3)
            val list = mutableListOf(
                Observation(
                    src, "Servidor DHCP", ipv4 = if (srcIp != 0) ip4(srcIp) else server, vlan = vlan,
                    detail = t("Servidor DHCP: reparte ", "DHCP server: hands out ") + ip4(yiaddr) +
                        (mask?.let { t(" máscara $it", " mask $it") } ?: "") + (router?.let { t(" puerta de enlace $it", " gateway $it") } ?: ""),
                )
            )
            if (msg == "ACK" && yiaddr != 0 && chaddr != src) {
                list += Observation(chaddr, "DHCP", ipv4 = ip4(yiaddr), vlan = vlan, detail = t("Recibió ${ip4(yiaddr)} por DHCP de $server", "Got ${ip4(yiaddr)} by DHCP from $server"))
            }
            list
        }
    }

    // ---------- IPv6 ----------
    private fun ipv6(f: ByteArray, p: Int, src: String, vlan: Int?): List<Observation> {
        if (u8(f, p) shr 4 != 6) return emptyList()
        val next = u8(f, p + 6)
        val zero = (0 until 16).all { f[p + 8 + it].toInt() == 0 }
        if (zero) return emptyList()
        val addr = ip6(f, p + 8)
        val what = when {
            next == 58 -> "IPv6 (NDP/ICMPv6)"
            next == 17 && u16(f, p + 42) == 5353 -> "mDNS (IPv6)"
            next == 17 && u16(f, p + 42) == 3702 -> "WS-Discovery (IPv6)"
            next == 17 && u16(f, p + 42) == 1900 -> "SSDP (IPv6)"
            next == 17 && u16(f, p + 42) == 5355 -> "LLMNR (IPv6)"
            else -> "IPv6 multicast"
        }
        return listOf(Observation(src, what, ipv6 = addr, vlan = vlan))
    }

    // ---------- LLDP ----------
    private fun lldp(f: ByteArray, p: Int, src: String, vlan: Int?): List<Observation> {
        var o = p
        var name: String? = null
        var ip: String? = null
        var ip6: String? = null
        val details = mutableListOf<String>()
        while (o + 2 <= f.size) {
            val h = u16(f, o)
            val type = h shr 9
            val len = h and 0x1ff
            val v = o + 2
            if (type == 0 || v + len > f.size) break
            when (type) {
                2 -> if (len > 1) {
                    val sub = u8(f, v)
                    val port = if (sub == 3 && len == 7) mac(f, v + 1) else text(f, v + 1, len - 1)
                    if (port.isNotEmpty()) details += t("LLDP: puerto $port", "LLDP: port $port")
                }
                4 -> text(f, v, len).takeIf { it.isNotEmpty() }?.let { details += t("Descripción de puerto: $it", "Port description: $it") }
                5 -> name = text(f, v, len).takeIf { it.isNotEmpty() }
                6 -> text(f, v, len).takeIf { it.isNotEmpty() }?.let { details += t("Sistema: ${it.take(80)}", "System: ${it.take(80)}") }
                8 -> if (len >= 6) {
                    val alen = u8(f, v) // incluye el subtipo
                    val sub = u8(f, v + 1)
                    if (sub == 1 && alen == 5) ip = ip4(f, v + 2)
                    if (sub == 2 && alen == 17) ip6 = ip6(f, v + 2)
                }
            }
            o = v + len
        }
        return listOf(Observation(src, "LLDP", ipv4 = ip, ipv6 = ip6, name = name, detail = details.joinToString(" · ").ifEmpty { null }, vlan = vlan))
    }

    // ---------- CDP (Cisco) ----------
    private fun cdp(f: ByteArray, p: Int, src: String, vlan: Int?): List<Observation> {
        // LLC/SNAP: AA AA 03 00 00 0C 20 00
        if (u16(f, p) != 0xAAAA || u8(f, p + 2) != 3 || u16(f, p + 6) != 0x2000) return emptyList()
        var o = p + 8 + 4
        var name: String? = null
        val ips = mutableListOf<String>()
        val details = mutableListOf<String>()
        var native: Int? = null
        while (o + 4 <= f.size) {
            val type = u16(f, o)
            val len = u16(f, o + 2)
            if (len < 4 || o + len > f.size) break
            val v = o + 4
            val vl = len - 4
            when (type) {
                0x0001 -> name = text(f, v, vl)
                0x0002, 0x0016 -> {
                    val n = i32(f, v)
                    var a = v + 4
                    repeat(n.coerceAtMost(16)) {
                        val pl = u8(f, a + 1)
                        val alen = u16(f, a + 2 + pl)
                        if (u8(f, a) == 1 && pl == 1 && u8(f, a + 2) == 0xCC && alen == 4) ips += ip4(f, a + 4 + pl)
                        a += 4 + pl + alen
                    }
                }
                0x0003 -> details += t("CDP: puerto ${text(f, v, vl)}", "CDP: port ${text(f, v, vl)}")
                0x0006 -> details += t("Modelo: ${text(f, v, vl)}", "Model: ${text(f, v, vl)}")
                0x000a -> if (vl >= 2) native = u16(f, v)
            }
            o += len
        }
        native?.let { details += t("VLAN nativa $it", "Native VLAN $it") }
        val d = details.joinToString(" · ").ifEmpty { null }
        val distinct = ips.distinct()
        if (distinct.isEmpty()) return listOf(Observation(src, "CDP", name = name, detail = d, vlan = vlan))
        return distinct.map { Observation(src, "CDP", ipv4 = it, name = name, detail = d, vlan = vlan) }
    }

    // ---------- construcción ----------
    /** Petición ARP "¿quién tiene [target]?" (60 bytes, broadcast). [senderIp] = 0 → sondeo RFC 5227. */
    fun arpRequest(srcMac: ByteArray, senderIp: Int, targetIp: Int): ByteArray {
        val b = ByteArray(60)
        for (i in 0..5) b[i] = 0xff.toByte()
        srcMac.copyInto(b, 6)
        b[12] = 0x08; b[13] = 0x06
        b[14] = 0; b[15] = 1; b[16] = 0x08; b[17] = 0; b[18] = 6; b[19] = 4; b[20] = 0; b[21] = 1
        srcMac.copyInto(b, 22)
        putInt(b, 28, senderIp)
        putInt(b, 38, targetIp)
        return b
    }

    fun putInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 24).toByte(); b[off + 1] = (v ushr 16).toByte(); b[off + 2] = (v ushr 8).toByte(); b[off + 3] = v.toByte()
    }
}

/** Lector mínimo de respuestas mDNS: extrae el nombre "equipo.local" de un registro A propio. */
object Dns {
    fun hostFromMdns(f: ByteArray, p: Int, srcIp: Int): String? = try {
        val flags = Frames.u16(f, p + 2)
        if (flags and 0x8000 == 0) null else {
            val qd = Frames.u16(f, p + 4)
            val an = Frames.u16(f, p + 6) + Frames.u16(f, p + 8) + Frames.u16(f, p + 10)
            var o = p + 12
            repeat(qd) { o = skipName(f, o) + 4 }
            var found: String? = null
            for (i in 0 until an) {
                val (name, end) = readName(f, o, p)
                val type = Frames.u16(f, end)
                val rdlen = Frames.u16(f, end + 8)
                val rd = end + 10
                if (type == 1 && rdlen == 4 && Frames.i32(f, rd) == srcIp) { found = name; break }
                o = rd + rdlen
            }
            found?.removeSuffix(".")
        }
    } catch (e: Exception) {
        null
    }

    private fun skipName(f: ByteArray, start: Int): Int {
        var o = start
        while (true) {
            val l = Frames.u8(f, o)
            if (l == 0) return o + 1
            if (l and 0xC0 == 0xC0) return o + 2
            o += l + 1
        }
    }

    private fun readName(f: ByteArray, start: Int, msg: Int): Pair<String, Int> {
        val parts = mutableListOf<String>()
        var o = start
        var end = -1
        var jumps = 0
        while (true) {
            val l = Frames.u8(f, o)
            if (l == 0) { if (end < 0) end = o + 1; break }
            if (l and 0xC0 == 0xC0) {
                if (end < 0) end = o + 2
                o = msg + (((l and 0x3f) shl 8) or Frames.u8(f, o + 1))
                if (++jumps > 20) break
                continue
            }
            parts += String(f, o + 1, l, Charsets.UTF_8)
            o += l + 1
        }
        return parts.joinToString(".") to end
    }
}
