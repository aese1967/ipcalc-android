package com.aese.ipcalc.desktop.conn

import org.junit.Assert.*
import org.junit.Test

class ConnCoreTest {
    private fun le(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    private fun portDw(p: Int) = byteArrayOf((p shr 8).toByte(), p.toByte(), 0, 0)
    private fun ip(a: Int, b: Int, c: Int, d: Int) = byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())

    @Test fun tcp4() {
        val row1 = le(5) + ip(192, 168, 1, 10) + portDw(51515) + ip(142, 250, 79, 46) + portDw(443) + le(4321)
        val row2 = le(2) + ip(0, 0, 0, 0) + portDw(135) + ip(0, 0, 0, 0) + portDw(9999) + le(1000)
        val c = ConnCore.parseTcp4(le(2) + row1 + row2)
        assertEquals(2, c.size)
        assertEquals(ConnCore.Conn("TCP", "192.168.1.10", 51515, "142.250.79.46", 443, 5, 4321), c[0])
        assertEquals(0, c[1].remotePort)
        assertTrue(c[1].listening)
        // tabla truncada: no debe romperse
        assertEquals(1, ConnCore.parseTcp4(le(2) + row1).size)
    }

    @Test fun tcp6AndUdp() {
        val lo = ByteArray(16).also { it[15] = 1 }
        val row = lo + le(0) + portDw(5357) + ByteArray(16) + le(0) + portDw(0) + le(2) + le(4)
        val c = ConnCore.parseTcp6(le(1) + row).single()
        assertEquals("0:0:0:0:0:0:0:1", c.localIp)
        assertEquals(5357, c.localPort)
        assertEquals(4, c.pid)
        val u = ConnCore.parseUdp4(le(1) + ip(0, 0, 0, 0) + portDw(5353) + le(77)).single()
        assertEquals(5353, u.localPort); assertEquals(77, u.pid); assertNull(u.remoteIp)
        val u6 = ConnCore.parseUdp6(le(1) + lo + le(0) + portDw(1900) + le(8)).single()
        assertEquals(1900, u6.localPort); assertEquals(8, u6.pid)
    }

    @Test fun publicIps() {
        assertTrue(ConnCore.isPublic("142.250.79.46"))
        assertFalse(ConnCore.isPublic("192.168.0.5"))
        assertFalse(ConnCore.isPublic("172.20.1.1"))
        assertFalse(ConnCore.isPublic("127.0.0.1"))
        assertFalse(ConnCore.isPublic("0.0.0.0"))
        assertFalse(ConnCore.isPublic("::1"))
        assertFalse(ConnCore.isPublic("fe80::1"))
        assertTrue(ConnCore.isPublic("2800:3f0:4002:80a::200e"))
    }

    @Test fun tracker() {
        val a = ConnCore.Conn("TCP", "1.1.1.1", 1, "2.2.2.2", 2, 5, 10)
        val b = a.copy(localPort = 3)
        val tr = ConnCore.Tracker(3000)
        assertTrue(tr.update(listOf(a), 0).all { it.change == ConnCore.Change.NONE })   // primera vez nada es "nuevo"
        val r1 = tr.update(listOf(a, b), 1000)
        assertEquals(ConnCore.Change.NEW, r1.first { it.conn == b }.change)
        val r2 = tr.update(listOf(b), 2000)
        assertEquals(ConnCore.Change.CLOSED, r2.first { it.conn == a }.change)
        val r3 = tr.update(listOf(b), 6000)
        assertEquals(listOf(b), r3.map { it.conn })
        assertEquals(ConnCore.Change.NONE, r3.single().change)
    }

    @Test fun script() {
        val s = ConnCore.closeScript(ConnCore.Conn("TCP", "192.168.1.10", 51515, "142.250.79.46", 443, 5, 1))
        assertTrue(s.contains("[PsTcp]::Close('192.168.1.10', 51515, '142.250.79.46', 443)"))
        assertTrue(s.contains("\$src = @'"))
    }
}
