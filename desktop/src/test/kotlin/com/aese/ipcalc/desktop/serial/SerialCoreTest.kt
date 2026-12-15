package com.aese.ipcalc.desktop.serial

import org.junit.Assert.*
import org.junit.Test

class SerialCoreTest {
    @Test fun hex() {
        assertArrayEquals(byteArrayOf(1, 3, 10, -1), SerialCore.parseHex("01 03 0a FF"))
        assertArrayEquals(byteArrayOf(1, 3), SerialCore.parseHex("0x01,0x03"))
        assertEquals("01 03 0A FF", SerialCore.toHex(byteArrayOf(1, 3, 10, -1)))
        assertThrows(IllegalArgumentException::class.java) { SerialCore.parseHex("0G") }
        assertThrows(IllegalArgumentException::class.java) { SerialCore.parseHex("123") }
        assertEquals("A[00]\r\n", SerialCore.toPrintable(byteArrayOf(65, 0, 13, 10)))
    }

    @Test fun crcKnownFrame() {
        // Ejemplo clásico: esclavo 1, FC3, desde 0, 10 registros → CRC C5 CD
        val req = SerialCore.readRequest(1, 3, 0, 10)
        assertEquals("01 03 00 00 00 0A C5 CD", SerialCore.toHex(req))
        assertTrue(SerialCore.checkCrc(req))
        req[6] = 0
        assertFalse(SerialCore.checkCrc(req))
    }

    @Test fun parse() {
        val ok = SerialCore.withCrc(byteArrayOf(1, 3, 4, 0, 10, 1, 0))
        val r = SerialCore.parseReply(ok, 1, 3) as SerialCore.Reply.Registers
        assertEquals(listOf(10, 256), r.values)
        val ex = SerialCore.withCrc(byteArrayOf(1, 0x83.toByte(), 2))
        assertEquals(2, (SerialCore.parseReply(ex, 1, 3) as SerialCore.Reply.Exception).code)
        assertTrue(SerialCore.parseReply(byteArrayOf(), 1, 3) is SerialCore.Reply.Invalid)
        assertTrue(SerialCore.parseReply(ok, 2, 3) is SerialCore.Reply.Invalid)
        assertEquals(9, SerialCore.expectedLength(2))
    }

    @Test fun autobaud() {
        val text = "Hola mundo 123\r\n".toByteArray()
        val noise = ByteArray(20) { (0x80 + it).toByte() }
        assertEquals(9600, SerialCore.bestBaud(mapOf(4800 to noise, 9600 to text, 19200 to noise))!!.first)
        assertNull(SerialCore.bestBaud(mapOf(9600 to noise)))
        assertEquals(4L, SerialCore.interFrameMs(9600))
        assertEquals(2L, SerialCore.interFrameMs(115200))
    }

    @Test fun framer() {
        val f = SerialCore.RxFramer(maxLen = 8)
        val out = f.feed("ab\ncd".toByteArray())
        assertEquals(listOf("ab\n"), out.map { String(it) })
        assertEquals("cd", String(f.idle()!!))
        assertNull(f.idle())
        assertEquals(listOf("01234567"), f.feed("0123456789".toByteArray()).map { String(it) })
    }
}
