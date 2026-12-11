package com.aese.ipcalc.desktop.l2

/** Un equipo visto en la red, identificado por su MAC. Inmutable: es lo que muestra la pantalla. */
data class Host(
    val mac: String,
    val ipv4: List<String>,
    val ipv6: List<String>,
    val names: List<String>,
    val protocols: List<String>,
    val details: List<String>,
    val vlans: List<Int>,
    /** IPs por las que preguntó en ARP (pistas de su puerta de enlace). */
    val asksFor: List<String>,
    val firstSeen: Long,
    val lastSeen: Long,
    val packets: Int,
    val isSelf: Boolean,
) {
    val mainIp: String? get() = ipv4.firstOrNull()
    val sortKey: Long get() = mainIp?.let { Frames.parseIp4(it)?.toLong()?.and(0xffffffffL) } ?: Long.MAX_VALUE
    /** Muchas IPs en una MAC = un router que responde por otros (proxy ARP). */
    val looksLikeProxyArp: Boolean get() = ipv4.size > 16
}

/** Junta las observaciones por MAC. Seguro entre hilos. */
class Inventory(selfMacs: Set<String> = emptySet()) {
    @Volatile
    var selfMacs: Set<String> = selfMacs.map { it.lowercase() }.toSet()

    private class Rec(val mac: String, val first: Long) {
        val ipv4 = LinkedHashSet<String>()
        val ipv6 = LinkedHashSet<String>()
        val names = LinkedHashSet<String>()
        val protocols = LinkedHashSet<String>()
        val details = LinkedHashSet<String>()
        val vlans = LinkedHashSet<Int>()
        val asks = LinkedHashSet<String>()
        var last = first
        var packets = 0
    }

    private val recs = LinkedHashMap<String, Rec>()
    private var version = 0L

    /** Versión que cambia con cada novedad, para refrescar la pantalla solo cuando hace falta. */
    val changeCount: Long @Synchronized get() = version

    @Synchronized
    fun add(o: Observation, now: Long = System.currentTimeMillis()): Boolean {
        val r = recs.getOrPut(o.mac) { version++; Rec(o.mac, now) }
        r.last = now
        r.packets++
        var changed = false
        fun <T> put(set: MutableSet<T>, v: T?, max: Int = 4096) {
            if (v != null && set.size < max && set.add(v)) changed = true
        }
        // 0.0.0.0, 255.255.255.255 o multicast no son IPs de un equipo
        val ip = o.ipv4?.takeIf { Frames.parseIp4(it)?.let { v -> v != 0 && v != -1 && (v ushr 28) != 0xE } == true }
        put(r.ipv4, ip)
        put(r.ipv6, o.ipv6, 16)
        put(r.names, o.name?.takeIf { it.isNotBlank() }, 8)
        put(r.protocols, o.protocol, 24)
        put(r.details, o.detail, 12)
        put(r.vlans, o.vlan, 8)
        put(r.asks, o.asksFor, 16)
        if (changed) version++
        return changed
    }

    @Synchronized
    fun clear() {
        recs.clear(); version++
    }

    @Synchronized
    fun snapshot(): List<Host> = recs.values.map { r ->
        Host(
            r.mac, r.ipv4.toList(), r.ipv6.toList(), r.names.toList(), r.protocols.toList(), r.details.toList(),
            r.vlans.toList(), r.asks.toList(), r.first, r.last, r.packets, r.mac in selfMacs,
        )
    }.sortedWith(compareBy<Host>({ !it.isSelf }, { it.sortKey }, { it.mac }))

    @Synchronized
    fun knownIps(): Set<Int> = recs.values.flatMap { it.ipv4 }.mapNotNull { Frames.parseIp4(it) }.toSet()

    /**
     * Redes /24 donde hay indicios de equipos: sus IPs y las IPs por las que preguntan.
     * Se usan para un segundo barrido completo de esas redes.
     */
    @Synchronized
    fun hintedSubnets(): Set<Int> = recs.values.filter { it.mac !in selfMacs && it.ipv4.size <= 16 }
        .flatMap { it.ipv4 + it.asks }
        .mapNotNull { Frames.parseIp4(it) }
        .filter { Targets.isUsable(it) }
        .map { it and 0xffffff00.toInt() }
        .toSet()

    /** IPs que usan dos o más equipos a la vez (conflicto de IP). */
    @Synchronized
    fun conflicts(): Map<String, List<String>> {
        val m = HashMap<String, MutableList<String>>()
        recs.values.filter { it.ipv4.size <= 16 }.forEach { r -> r.ipv4.forEach { m.getOrPut(it) { mutableListOf() } += r.mac } }
        return m.filterValues { it.size > 1 }
    }
}
