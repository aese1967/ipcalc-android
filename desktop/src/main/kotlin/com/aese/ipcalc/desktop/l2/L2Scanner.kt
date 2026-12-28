package com.aese.ipcalc.desktop.l2

import com.aese.ipcalc.core.t

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport

/**
 * Escucha la tarjeta en capa 2 y envía preguntas ARP.
 * Mientras está abierto, todo lo que se ve entra en [inventory].
 */
class L2Scanner(
    val device: CaptureDevice,
    private val inventory: Inventory,
    promisc: Boolean = true,
) : AutoCloseable {

    private val myMac: ByteArray = Frames.macBytes(
        device.mac ?: throw PcapException(t("No se pudo leer la dirección MAC de la tarjeta \"${device.description}\"", "Could not read the MAC address of the adapter \"${device.description}\""))
    )
    private val myMacText = Frames.mac(myMac, 0)
    private val myIp: Int = device.ipv4?.let { Frames.parseIp4(it) } ?: 0

    private val rx: Pcap.Handle = try {
        Pcap.open(device.name, Pcap.FILTER, promisc)
    } catch (e: PcapException) {
        // Algunas tarjetas Wi-Fi no admiten el modo promiscuo
        if (promisc) Pcap.open(device.name, Pcap.FILTER, false) else throw e
    }
    private val tx: Pcap.Handle = try {
        Pcap.open(device.name, null, false)
    } catch (e: Exception) {
        rx.close(); throw e
    }

    @Volatile private var running = true
    @Volatile var captureError: String? = null
        private set
    val frames = AtomicLong()
    val sent = AtomicLong()

    private val thread = Thread({ loop() }, "PingScout-captura").apply { isDaemon = true; start() }

    private fun loop() {
        var errors = 0
        try {
            while (running) {
                val f = try {
                    rx.next()
                } catch (e: Exception) {
                    if (++errors > 20) { captureError = e.message; break }
                    Thread.sleep(50); null
                }
                if (f == null) { Thread.sleep(4); continue }
                frames.incrementAndGet()
                // Las tramas que envía este mismo PC no interesan
                if (f.size >= 12 && Frames.mac(f, 6) == myMacText) continue
                for (o in Frames.parse(f)) if (o.mac != myMacText) inventory.add(o)
            }
        } finally {
            rx.close()
        }
    }

    enum class Sender { OWN_IP, PROBE }

    /**
     * Pregunta "¿quién tiene X?" a cada dirección de [blocks] a [pps] tramas por segundo.
     * Con [Sender.OWN_IP] la pregunta lleva la IP del PC; con [Sender.PROBE] lleva 0.0.0.0
     * (sondeo RFC 5227), que responden incluso equipos que ignoran preguntas de otra subred.
     */
    fun sweep(
        blocks: List<Block>,
        pps: Int,
        senders: List<Sender>,
        isCancelled: () -> Boolean,
        onProgress: (done: Long, total: Long) -> Unit,
    ) {
        val total = blocks.sumOf { it.size } * senders.size
        val rate = pps.coerceIn(50, 50_000).toDouble()
        val start = System.nanoTime()
        var n = 0L
        onProgress(0, total)
        for (b in blocks) {
            for (ip in b.addresses()) {
                for (s in senders) {
                    n++
                    if (ip == myIp || !Targets.isUsable(ip)) continue
                    val from = if (s == Sender.OWN_IP) myIp else 0
                    tx.send(Frames.arpRequest(myMac, from, ip))
                    sent.incrementAndGet()
                    if (n % 32 == 0L) {
                        if (isCancelled() || !running) return
                        onProgress(n, total)
                        val due = start + (n * 1_000_000_000.0 / rate).toLong()
                        val wait = due - System.nanoTime()
                        if (wait > 0) LockSupport.parkNanos(wait)
                    }
                }
            }
        }
        onProgress(total, total)
    }

    override fun close() {
        running = false
        thread.join(2000)
        tx.close()
    }
}
