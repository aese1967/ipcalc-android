package com.aese.ipcalc.desktop.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagTest {
    @Test
    fun pingSpanishAndEnglish() {
        assertEquals(Diag.PingEvent.Reply(15.0), Diag.parsePingLine("Respuesta desde 8.8.8.8: bytes=32 tiempo=15ms TTL=117"))
        assertEquals(Diag.PingEvent.Reply(1.0), Diag.parsePingLine("Respuesta desde 192.168.1.1: bytes=32 tiempo<1m TTL=64".replace("<1m", "<1ms")))
        assertEquals(Diag.PingEvent.Reply(15.2), Diag.parsePingLine("64 bytes from 8.8.8.8: icmp_seq=1 ttl=117 time=15.2 ms"))
        assertEquals(Diag.PingEvent.Lost, Diag.parsePingLine("Tiempo de espera agotado para esta solicitud."))
        assertEquals(Diag.PingEvent.Lost, Diag.parsePingLine("Request timed out."))
        assertEquals(Diag.PingEvent.Lost, Diag.parsePingLine("Respuesta desde 192.168.1.83: Host de destino inaccesible."))
        assertNull(Diag.parsePingLine("Haciendo ping a 8.8.8.8 con 32 bytes de datos:"))
        assertNull(Diag.parsePingLine("    Paquetes: enviados = 4, recibidos = 4, perdidos = 0"))
        assertNull(Diag.parsePingLine("    Packets: Sent = 4, Received = 4, Lost = 0 (0% loss),"))
    }

    @Test
    fun tracert() {
        val lines = listOf(
            "Traza a la dirección dns.google [8.8.8.8]",
            "sobre un máximo de 30 saltos:",
            "  1    <1 ms    <1 ms    <1 ms  192.168.1.1",
            "  2     5 ms     4 ms     6 ms  10.20.0.1",
            "  3     *        *        *     Tiempo de espera agotado para esta solicitud.",
            "  4     *        *        *     Tiempo de espera agotado para esta solicitud.",
            "  5     *        *        *     Tiempo de espera agotado para esta solicitud.",
            " 1  192.168.0.1  0.512 ms  0.4 ms  0.3 ms",
        )
        val hops = lines.mapNotNull { Diag.parseHop(it) }
        assertEquals(6, hops.size)
        assertEquals("192.168.1.1", hops[0].ip)
        assertEquals(listOf(1.0, 1.0, 1.0), hops[0].times)
        assertTrue(hops[2].noReply)
        assertEquals("192.168.0.1", hops[5].ip)
        assertEquals(0.512, hops[5].times[0]!!, 0.0001)
        assertEquals("10.20.0.1", Diag.cutAfter(hops.take(5), reachedTarget = false)?.ip)
        assertNull(Diag.cutAfter(hops.take(5), reachedTarget = true))
    }

    @Test
    fun statsAndJson() {
        val s = Diag.stats(listOf(10.0, null, 20.0, 30.0))
        assertEquals(25.0, s.lossPercent, 0.001)
        assertEquals(20.0, s.avg!!, 0.001)
        assertEquals(10.0, s.jitter!!, 0.001)
        assertEquals("1.2.3.4", Diag.jsonField("{\"ip\": \"1.2.3.4\", \"org\":\"AS1 Ejemplo\"}", "ip"))
        assertEquals("AS1 Ejemplo", Diag.jsonField("{\"ip\": \"1.2.3.4\", \"org\":\"AS1 Ejemplo\"}", "org"))
    }
}
