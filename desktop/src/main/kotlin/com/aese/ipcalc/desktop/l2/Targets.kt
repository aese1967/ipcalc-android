package com.aese.ipcalc.desktop.l2

import com.aese.ipcalc.core.t

/** Un bloque de direcciones a preguntar por ARP. [step] = cada cuántas /24 y [lastOctets] = qué hosts. */
data class Block(val label: String, val start: Int, val prefix: Int, val lastOctets: IntArray? = null) {
    val size: Long get() {
        val n = 1L shl (32 - prefix)
        return if (lastOctets == null) n else (n / 256).coerceAtLeast(1) * lastOctets.size
    }

    fun addresses(): Sequence<Int> {
        val n = 1L shl (32 - prefix)
        return if (lastOctets == null) {
            (0 until n).asSequence().map { start + it.toInt() }
        } else {
            (0 until (n / 256).coerceAtLeast(1)).asSequence().flatMap { s ->
                lastOctets.asSequence().map { o -> (start + (s * 256).toInt()) or o }
            }
        }
    }

    override fun equals(other: Any?) = other is Block && other.start == start && other.prefix == prefix &&
        (other.lastOctets?.toList() == lastOctets?.toList())
    override fun hashCode() = start * 31 + prefix
}

object Targets {
    /** Direcciones típicas de routers y equipos de fábrica dentro de cada /24. */
    val GATEWAY_OCTETS = intArrayOf(1, 2, 10, 20, 50, 64, 100, 108, 110, 200, 250, 253, 254)

    private fun net(s: String) = Frames.parseIp4(s)!!

    /** Barrido rápido recomendado: ~180.000 preguntas, unos 1-2 minutos. */
    fun quick(): List<Block> = listOf(
        Block("192.168.0.0/16 completa", net("192.168.0.0"), 16),
        Block(t("172.16.0.0/12 (direcciones típicas)", "172.16.0.0/12 (typical addresses)"), net("172.16.0.0"), 12, GATEWAY_OCTETS),
        Block("10.0.0.0/16 completa", net("10.0.0.0"), 16),
        Block(t("10.0.0.0/8 (direcciones típicas)", "10.0.0.0/8 (typical addresses)"), net("10.0.0.0"), 8, intArrayOf(1, 254)),
        Block(t("169.254.0.0/16 (APIPA, direcciones típicas)", "169.254.0.0/16 (APIPA, typical addresses)"), net("169.254.0.0"), 16, intArrayOf(1, 100, 254)),
    )

    /** Barrido a fondo: todas las direcciones privadas de 172.16/12 además del rápido. */
    fun deep(): List<Block> = quick() + listOf(
        Block("172.16.0.0/12 completa", net("172.16.0.0"), 12),
        Block(t("10.0.0.0/8 (más direcciones típicas)", "10.0.0.0/8 (more typical addresses)"), net("10.0.0.0"), 8, GATEWAY_OCTETS),
    )

    fun isUsable(ip: Int): Boolean {
        val a = ip ushr 24
        return ip != 0 && ip != -1 && a != 127 && a != 0 && (a and 0xF0) != 0xE0 && (a and 0xF0) != 0xF0
    }

    /**
     * Rangos escritos a mano, separados por comas, espacios o líneas:
     * `10.20.0.0/16`, `192.168.5.10-192.168.5.40`, `172.16.10.50`.
     */
    fun parse(text: String): Result<List<Block>> {
        val out = mutableListOf<Block>()
        for (raw in text.split(',', ';', ' ', '\n', '\t').map { it.trim() }.filter { it.isNotEmpty() }) {
            when {
                raw.contains('/') -> {
                    val ip = Frames.parseIp4(raw.substringBefore('/'))
                    val pre = raw.substringAfter('/').toIntOrNull()
                    if (ip == null || pre == null || pre !in 8..32) return Result.failure(IllegalArgumentException(t("Rango no válido: $raw (usa de /8 a /32)", "Invalid range: $raw (use /8 to /32)")))
                    val mask = if (pre == 0) 0 else (-1 shl (32 - pre))
                    out += Block(raw, ip and mask, pre)
                }
                raw.contains('-') -> {
                    val a = Frames.parseIp4(raw.substringBefore('-'))
                    val b = Frames.parseIp4(raw.substringAfter('-'))
                    if (a == null || b == null) return Result.failure(IllegalArgumentException(t("Rango no válido: $raw", "Invalid range: $raw")))
                    var lo = a.toLong() and 0xffffffffL
                    val hi = b.toLong() and 0xffffffffL
                    if (hi < lo || hi - lo > (1L shl 24)) return Result.failure(IllegalArgumentException(t("Rango no válido: $raw", "Invalid range: $raw")))
                    // Se descompone en bloques CIDR
                    while (lo <= hi) {
                        var size = 32
                        while (size > 8) {
                            val blk = 1L shl (33 - size)
                            if (lo % blk != 0L || lo + blk - 1 > hi) break
                            size--
                        }
                        out += Block(raw, lo.toInt(), size)
                        lo += 1L shl (32 - size)
                    }
                }
                else -> {
                    val ip = Frames.parseIp4(raw) ?: return Result.failure(IllegalArgumentException(t("Dirección no válida: $raw", "Invalid address: $raw")))
                    out += Block(raw, ip, 32)
                }
            }
        }
        return Result.success(out)
    }
}
