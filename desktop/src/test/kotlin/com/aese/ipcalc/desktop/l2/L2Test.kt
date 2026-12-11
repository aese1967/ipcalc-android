package com.aese.ipcalc.desktop.l2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class L2Test {
    private val devMac = "00:11:22:33:44:55"
    private val bcast = "ff:ff:ff:ff:ff:ff"

    private class B {
        val o = ByteArrayOutputStream()
        fun u8(v: Int) = apply { o.write(v and 0xff) }
        fun u16(v: Int) = apply { u8(v shr 8); u8(v) }
        fun u32(v: Int) = apply { u16(v ushr 16); u16(v) }
        fun mac(s: String) = apply { Frames.macBytes(s).forEach { u8(it.toInt()) } }
        fun ip(s: String) = apply { u32(Frames.parseIp4(s)!!) }
        fun bytes(b: ByteArray) = apply { o.write(b) }
        fun str(s: String) = apply { o.write(s.toByteArray()) }
        fun zeros(n: Int) = apply { repeat(n) { u8(0) } }
        fun build(): ByteArray = o.toByteArray()
        val size get() = o.size()
    }

    private fun eth(dst: String, src: String, type: Int) = B().mac(dst).mac(src).u16(type)

    private fun udpIp(dstMac: String, src: String, dst: String, sport: Int, dport: Int, payload: ByteArray): ByteArray =
        eth(dstMac, devMac, 0x0800)
            .u8(0x45).u8(0).u16(20 + 8 + payload.size).u32(0).u8(64).u8(17).u16(0).ip(src).ip(dst)
            .u16(sport).u16(dport).u16(8 + payload.size).u16(0).bytes(payload).build()

    @Test
    fun arpRequestRevealsIpAndGateway() {
        val f = Frames.arpRequest(Frames.macBytes(devMac), Frames.parseIp4("192.168.0.10")!!, Frames.parseIp4("192.168.0.1")!!)
        val o = Frames.parse(f).single()
        assertEquals(devMac, o.mac)
        assertEquals("192.168.0.10", o.ipv4)
        assertEquals("192.168.0.1", o.asksFor)
        assertEquals(60, f.size)
    }

    @Test
    fun arpProbeHasNoIp() {
        val f = Frames.arpRequest(Frames.macBytes(devMac), 0, Frames.parseIp4("172.16.10.50")!!)
        val o = Frames.parse(f).single()
        assertNull(o.ipv4)
        assertTrue(o.detail!!.contains("172.16.10.50"))
    }

    @Test
    fun arpReplyAndVlan() {
        val f = eth("aa:bb:cc:dd:ee:ff", devMac, 0x8100).u16(0x0014).u16(0x0806)
            .u16(1).u16(0x0800).u8(6).u8(4).u16(2).mac(devMac).ip("172.16.10.50").mac("aa:bb:cc:dd:ee:ff").ip("192.168.1.5").zeros(18).build()
        val o = Frames.parse(f).single()
        assertEquals("172.16.10.50", o.ipv4)
        assertEquals(20, o.vlan)
        assertTrue(o.isReply)
        assertNull(o.asksFor)
    }

    @Test
    fun unicastIpIsIgnoredButBroadcastCounts() {
        val p = ByteArray(10)
        assertTrue(Frames.parse(udpIp("aa:bb:cc:dd:ee:ff", "10.1.1.1", "192.168.1.5", 1000, 2000, p)).isEmpty())
        val o = Frames.parse(udpIp(bcast, "10.1.1.7", "255.255.255.255", 1000, 6000, p)).single()
        assertEquals("10.1.1.7", o.ipv4)
    }

    private fun nbEncode(name: String): ByteArray {
        val n = name.padEnd(15).take(15) + "\u0000"
        val out = ByteArray(34)
        out[0] = 0x20
        n.forEachIndexed { i, c -> out[1 + i * 2] = ('A'.code + (c.code shr 4)).toByte(); out[2 + i * 2] = ('A'.code + (c.code and 15)).toByte() }
        return out
    }

    @Test
    fun netbiosDatagramName() {
        val dg = B().u8(0x11).u8(0x02).u16(1).ip("192.168.0.20").u16(138).u16(100).u16(0).bytes(nbEncode("OFICINA-PC")).bytes(nbEncode("WORKGROUP")).build()
        val o = Frames.parse(udpIp(bcast, "192.168.0.20", "192.168.0.255", 138, 138, dg)).single()
        assertEquals("NetBIOS", o.protocol)
        assertEquals("OFICINA-PC", o.name)
    }

    @Test
    fun dhcpDiscoverWithHostname() {
        val b = B().u8(1).u8(1).u8(6).u8(0).u32(0x1234).u16(0).u16(0x8000).zeros(16).mac(devMac).zeros(10).zeros(192).u32(0x63825363)
            .u8(53).u8(1).u8(1).u8(50).u8(4).ip("172.16.10.50").u8(12).u8(6).str("camara").u8(255).build()
        val o = Frames.parse(udpIp(bcast, "0.0.0.0", "255.255.255.255", 68, 67, b)).single()
        assertEquals(devMac, o.mac)
        assertEquals("camara", o.name)
        assertNull(o.ipv4)
        assertTrue(o.detail!!.contains("172.16.10.50"))
    }

    @Test
    fun dhcpServerOffer() {
        val b = B().u8(2).u8(1).u8(6).u8(0).u32(0x1234).u16(0).u16(0).zeros(4).ip("10.0.0.77").zeros(8).mac("aa:aa:aa:aa:aa:aa").zeros(10).zeros(192).u32(0x63825363)
            .u8(53).u8(1).u8(5).u8(54).u8(4).ip("10.0.0.1").u8(1).u8(4).ip("255.255.255.0").u8(3).u8(4).ip("10.0.0.1").u8(255).build()
        val obs = Frames.parse(udpIp(bcast, "10.0.0.1", "255.255.255.255", 67, 68, b))
        assertEquals(2, obs.size)
        assertEquals("10.0.0.1", obs[0].ipv4)
        assertTrue(obs[0].detail!!.contains("255.255.255.0"))
        assertEquals("10.0.0.77", obs[1].ipv4)
    }

    @Test
    fun lldp() {
        fun tlv(t: Int, v: ByteArray) = B().u16((t shl 9) or v.size).bytes(v).build()
        val f = eth("01:80:c2:00:00:0e", devMac, 0x88cc)
            .bytes(tlv(1, B().u8(4).mac(devMac).build()))
            .bytes(tlv(2, B().u8(5).str("Gi1/0/7").build()))
            .bytes(tlv(3, B().u16(120).build()))
            .bytes(tlv(5, "SW-PISO2".toByteArray()))
            .bytes(tlv(8, B().u8(5).u8(1).ip("10.10.0.2").u8(2).u32(0).u8(0).build()))
            .u16(0).build()
        val o = Frames.parse(f).single()
        assertEquals("SW-PISO2", o.name)
        assertEquals("10.10.0.2", o.ipv4)
        assertTrue(o.detail!!.contains("Gi1/0/7"))
    }

    @Test
    fun cdp() {
        fun tlv(t: Int, v: ByteArray) = B().u16(t).u16(v.size + 4).bytes(v).build()
        val addr = B().u32(1).u8(1).u8(1).u8(0xCC).u16(4).ip("172.20.1.1").build()
        val body = B().u8(2).u8(180).u16(0).bytes(tlv(1, "router-cisco".toByteArray())).bytes(tlv(2, addr)).bytes(tlv(0x000a, B().u16(30).build())).build()
        val llc = B().u8(0xAA).u8(0xAA).u8(3).u8(0).u8(0).u8(0x0C).u16(0x2000).bytes(body).build()
        val f = B().mac(Frames.CDP_MAC).mac(devMac).u16(llc.size).bytes(llc).build()
        val o = Frames.parse(f).single()
        assertEquals("router-cisco", o.name)
        assertEquals("172.20.1.1", o.ipv4)
        assertTrue(o.detail!!.contains("VLAN nativa 30"))
    }

    @Test
    fun mdnsResponseName() {
        val dns = B().u16(0).u16(0x8400).u16(0).u16(1).u16(0).u16(0)
            .u8(9).str("impresora").u8(5).str("local").u8(0).u16(1).u16(0x8001).u32(120).u16(4).ip("192.168.0.30").build()
        val o = Frames.parse(udpIp("01:00:5e:00:00:fb", "192.168.0.30", "224.0.0.251", 5353, 5353, dns)).single()
        assertEquals("mDNS", o.protocol)
        assertEquals("impresora.local", o.name)
    }

    @Test
    fun ipv6Compression() {
        val b = B().u16(0xfe80).zeros(6).u16(0x0211).u16(0x22ff).u16(0xfe33).u16(0x4455).build()
        assertEquals("fe80::211:22ff:fe33:4455", Frames.ip6(b, 0))
    }

    @Test
    fun garbageNeverThrows() {
        val r = Random(1)
        repeat(20000) {
            val f = ByteArray(r.nextInt(0, 400)).also { r.nextBytes(it) }
            if (f.size > 13 && r.nextBoolean()) { f[12] = listOf(0x08, 0x86, 0x88, 0x81, 0x00).random(r).toByte(); f[13] = listOf(0x00, 0x06, 0xdd, 0xcc).random(r).toByte() }
            Frames.parse(f)
        }
    }

    @Test
    fun targets() {
        val q = Targets.quick()
        assertEquals(65536L, q[0].size)
        assertEquals(4096L * Targets.GATEWAY_OCTETS.size, q[1].size)
        assertEquals(listOf("172.16.0.1", "172.16.0.2"), q[1].addresses().take(2).map { Frames.ip4(it) }.toList())
        val last = q[1].addresses().last()
        assertEquals("172.31.255.254", Frames.ip4(last))

        val p = Targets.parse("10.20.0.0/16, 192.168.5.10-192.168.5.13 172.16.10.50").getOrThrow()
        assertEquals(65536L + 4 + 1, p.sumOf { it.size })
        assertEquals(listOf("192.168.5.10", "192.168.5.11", "192.168.5.12", "192.168.5.13"),
            p.drop(1).dropLast(1).flatMap { it.addresses().toList() }.map { Frames.ip4(it) })
        assertTrue(Targets.parse("hola").isFailure)
        assertTrue(Targets.parse("10.0.0.0/4").isFailure)
    }

    @Test
    fun inventory() {
        val inv = Inventory(setOf("aa:aa:aa:aa:aa:aa"))
        inv.add(Observation("00:00:00:00:00:01", "ARP", ipv4 = "172.16.10.50", asksFor = "172.16.0.1"))
        inv.add(Observation("00:00:00:00:00:01", "mDNS", ipv4 = "172.16.10.50", name = "cam"))
        inv.add(Observation("00:00:00:00:00:02", "ARP", ipv4 = "192.168.0.10"))
        inv.add(Observation("00:00:00:00:00:03", "ARP", ipv4 = "192.168.0.10"))
        inv.add(Observation("aa:aa:aa:aa:aa:aa", "ARP", ipv4 = "192.168.1.5"))
        val s = inv.snapshot()
        assertTrue(s.first().isSelf)
        assertEquals(4, s.size)
        assertEquals(listOf("ARP", "mDNS"), s.first { it.mac.endsWith("01") }.protocols)
        assertEquals(setOf("172.16.10.0", "172.16.0.0", "192.168.0.0"), inv.hintedSubnets().map { Frames.ip4(it) }.toSet())
        assertEquals(2, inv.conflicts()["192.168.0.10"]!!.size)
    }

    @Test
    fun pickFreeIp() {
        val used = setOf(Frames.parseIp4("172.16.10.250")!!)
        assertEquals("172.16.10.249", TempIp.pickFree("172.16.10.50", used))
        assertNotNull(TempIp.pickFree("192.168.0.1", emptySet()))
    }
}
