package com.aese.ipcalc.desktop.net

import org.junit.Assert.*
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class ServiceProbeTest {
    @Test fun banners() {
        val http = "HTTP/1.1 401 Unauthorized\r\nServer: Hikvision-Webs\r\nWWW-Authenticate: Digest realm=\"IP Camera\"\r\n\r\n<html><title> Login </title>"
        assertEquals("Hikvision-Webs · \"Login\" · realm IP Camera", ServiceProbe.summarizeBanner(http))
        assertEquals("SSH-2.0-OpenSSH_9.2p1 Debian", ServiceProbe.summarizeBanner("\r\nSSH-2.0-OpenSSH_9.2p1 Debian\r\n"))
        assertNull(ServiceProbe.summarizeBanner("  "))
    }

    @Test fun classifyDevices() {
        fun p(vararg ports: Int, banner: String? = null) = ports.map { ServiceProbe.PortInfo(it, "", banner) }
        assertEquals("Impresora", ServiceProbe.classify(p(80, 9100), 255, null).first)
        assertEquals("PC con Windows", ServiceProbe.classify(p(135, 445, 3389), 128, null).first)
        assertEquals("Windows", ServiceProbe.classify(p(135, 445), 128, null).second)
        assertEquals("PLC Siemens", ServiceProbe.classify(p(80, 102), 30, null).first)
        assertTrue(ServiceProbe.classify(p(80, 554), 64, null).first.startsWith("Cámara"))
        assertEquals("Linux", ServiceProbe.classify(p(22, banner = "SSH-2.0-OpenSSH_9 Debian"), 64, null).second)
        assertTrue(ServiceProbe.classify(emptyList(), null, null).first.startsWith("Sin puertos"))
        assertEquals("Windows", ServiceProbe.osFromTtl(127))
    }


    @Test fun bannerFromServer() {
        val server = ServerSocket(0)
        thread(isDaemon = true) { server.accept().use { it.getOutputStream().write("220 Hola FTP\r\n".toByteArray()); it.getOutputStream().flush(); Thread.sleep(300) } }
        assertEquals("220 Hola FTP", ServiceProbe.banner("127.0.0.1", server.localPort, 1000))
        server.close()
        assertFalse(ServiceProbe.isOpen("127.0.0.1", server.localPort, 300))
    }

    @Test fun certificate() {
        assertEquals(
            "TLS: HP LaserJet M404 · HP Inc. · printer.local (emitido por HP Inc. CA)",
            ServiceProbe.certSummary("CN=HP LaserJet M404,O=HP Inc.", "CN=x,O=HP Inc. CA", listOf("printer.local", "HP LaserJet M404")),
        )
    }
}
