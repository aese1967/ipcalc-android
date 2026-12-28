package com.aese.ipcalc.desktop.conn

import com.aese.ipcalc.core.t

/** Lógica pura de la pestaña Conexiones (tipo TCPView): leer las tablas de Windows, estados y cambios. */
object ConnCore {

    data class Conn(
        val proto: String,          // TCP, TCPv6, UDP, UDPv6
        val localIp: String,
        val localPort: Int,
        val remoteIp: String?,      // null en UDP
        val remotePort: Int?,
        val state: Int?,            // estado TCP (MIB_TCP_STATE); null en UDP
        val pid: Int,
    ) {
        val key: String get() = "$proto|$localIp|$localPort|$remoteIp|$remotePort|$pid"
        val isTcp: Boolean get() = proto.startsWith("TCP")
        val isV6: Boolean get() = proto.endsWith("v6")
        val listening: Boolean get() = if (isTcp) state == LISTEN else true
        val established: Boolean get() = state == ESTABLISHED
    }

    const val LISTEN = 2
    const val ESTABLISHED = 5
    const val TIME_WAIT = 11
    const val DELETE_TCB = 12

    fun stateName(state: Int?): String = when (state) {
        null -> ""
        1 -> t("Cerrada", "Closed")
        2 -> t("Escuchando", "Listening")
        3 -> t("Conectando (SYN enviado)", "SYN sent")
        4 -> t("Conectando (SYN recibido)", "SYN received")
        5 -> t("Establecida", "Established")
        6 -> "FIN_WAIT_1"
        7 -> "FIN_WAIT_2"
        8 -> t("Esperando cierre", "Close wait")
        9 -> t("Cerrando", "Closing")
        10 -> "LAST_ACK"
        11 -> t("Terminando (TIME_WAIT)", "Time wait")
        12 -> "DELETE_TCB"
        else -> "?$state"
    }

    private fun u32(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    /** Los puertos vienen en orden de red en los 2 primeros bytes del DWORD. */
    private fun port(b: ByteArray, o: Int) = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun ip4(b: ByteArray, o: Int) = "${b[o].toInt() and 0xFF}.${b[o + 1].toInt() and 0xFF}.${b[o + 2].toInt() and 0xFF}.${b[o + 3].toInt() and 0xFF}"

    fun ip6(b: ByteArray, o: Int): String {
        val a = java.net.InetAddress.getByAddress(b.copyOfRange(o, o + 16))
        return (a.hostAddress ?: "").substringBefore('%')
    }

    private inline fun rows(b: ByteArray, size: Int, f: (Int) -> Conn): List<Conn> {
        if (b.size < 4) return emptyList()
        val n = u32(b, 0)
        val max = (b.size - 4) / size
        return (0 until minOf(n, max)).map { f(4 + it * size) }
    }

    /** MIB_TCPTABLE_OWNER_PID: estado, IP local, puerto local, IP remota, puerto remoto, PID (24 bytes por fila). */
    fun parseTcp4(b: ByteArray) = rows(b, 24) { o ->
        val st = u32(b, o)
        Conn("TCP", ip4(b, o + 4), port(b, o + 8), ip4(b, o + 12), if (st == LISTEN) 0 else port(b, o + 16), st, u32(b, o + 20))
    }

    /** MIB_TCP6TABLE_OWNER_PID (56 bytes por fila). */
    fun parseTcp6(b: ByteArray) = rows(b, 56) { o ->
        val st = u32(b, o + 48)
        Conn("TCPv6", ip6(b, o), port(b, o + 20), ip6(b, o + 24), if (st == LISTEN) 0 else port(b, o + 44), st, u32(b, o + 52))
    }

    /** MIB_UDPTABLE_OWNER_PID (12 bytes por fila). */
    fun parseUdp4(b: ByteArray) = rows(b, 12) { o -> Conn("UDP", ip4(b, o), port(b, o + 4), null, null, null, u32(b, o + 8)) }

    /** MIB_UDP6TABLE_OWNER_PID (28 bytes por fila). */
    fun parseUdp6(b: ByteArray) = rows(b, 28) { o -> Conn("UDPv6", ip6(b, o), port(b, o + 20), null, null, null, u32(b, o + 24)) }

    /** true si la IP es de internet (no local, privada, loopback ni multicast). */
    fun isPublic(ip: String?): Boolean {
        if (ip.isNullOrBlank()) return false
        if (ip.contains(':')) {
            val l = ip.lowercase()
            return !(l == "::" || l == "::1" || l.startsWith("fe8") || l.startsWith("fe9") || l.startsWith("fea") || l.startsWith("feb") ||
                l.startsWith("fc") || l.startsWith("fd") || l.startsWith("ff") || l.startsWith("::ffff:10.") || l.startsWith("::ffff:192.168.") || l.startsWith("::ffff:127."))
        }
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return !(p[0] == 0 || p[0] == 10 || p[0] == 127 || p[0] >= 224 ||
            (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) || (p[0] == 169 && p[1] == 254) || (p[0] == 100 && p[1] in 64..127))
    }

    enum class Change { NONE, NEW, CLOSED }

    data class Row(val conn: Conn, val change: Change, val since: Long)

    /**
     * Recuerda la lista anterior para marcar, como TCPView, las conexiones nuevas (verde) y las cerradas (rojo)
     * durante [highlightMs].
     */
    class Tracker(private val highlightMs: Long = 3000) {
        private val firstSeen = HashMap<String, Long>()
        private val closed = LinkedHashMap<String, Pair<Conn, Long>>()
        private var initialized = false

        fun update(current: List<Conn>, now: Long): List<Row> {
            val keys = current.associateBy { it.key }
            // cerradas: estaban y ya no están
            firstSeen.keys.filter { it !in keys }.forEach { k ->
                closed[k] = (closedConn(k) ?: return@forEach) to now
            }
            closed.entries.removeIf { now - it.value.second > highlightMs || it.key in keys }
            val rows = current.map { c ->
                val first = firstSeen.getOrPut(c.key) { if (initialized) now else 0L }
                Row(c, if (first != 0L && now - first <= highlightMs) Change.NEW else Change.NONE, first)
            }
            lastConns = keys
            initialized = true
            firstSeen.keys.removeIf { it !in keys }
            return rows + closed.values.map { Row(it.first, Change.CLOSED, it.second) }
        }

        private var lastConns: Map<String, Conn> = emptyMap()
        private fun closedConn(k: String) = lastConns[k]
    }

    /**
     * Script de PowerShell (se ejecuta como administrador) que corta una conexión TCP IPv4 con SetTcpEntry,
     * igual que "Close Connection" de TCPView.
     */
    fun closeScript(c: Conn): String {
        require(c.proto == "TCP" && c.remoteIp != null && c.remotePort != null) { "Solo TCP IPv4" }
        return """
            ${'$'}src = @'
            using System; using System.Net; using System.Runtime.InteropServices;
            public static class PsTcp {
              [StructLayout(LayoutKind.Sequential)] public struct ROW { public uint s, la, lp, ra, rp; }
              [DllImport("iphlpapi.dll")] public static extern uint SetTcpEntry(ref ROW r);
              static uint P(int p) { return (uint)IPAddress.HostToNetworkOrder((short)p) & 0xFFFF; }
              static uint A(string ip) { return BitConverter.ToUInt32(IPAddress.Parse(ip).GetAddressBytes(), 0); }
              public static uint Close(string la, int lp, string ra, int rp) {
                ROW r = new ROW(); r.s = 12; r.la = A(la); r.lp = P(lp); r.ra = A(ra); r.rp = P(rp);
                return SetTcpEntry(ref r);
              }
            }
            '@
            Add-Type -TypeDefinition ${'$'}src
            ${'$'}rc = [PsTcp]::Close('${c.localIp}', ${c.localPort}, '${c.remoteIp}', ${c.remotePort})
            if (${'$'}rc -ne 0) { throw "SetTcpEntry error ${'$'}rc" }
        """.trimIndent()
    }
}
