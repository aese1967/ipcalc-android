package com.aese.ipcalc.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VendorsTest {
    @Test
    fun prettyNames() {
        assertEquals("TP-LINK", Vendors.pretty("TP-LINK TECHNOLOGIES CO.,LTD."))
        assertEquals("Xiaomi", Vendors.pretty("Xiaomi Communications Co Ltd"))
        assertEquals("Hangzhou Hikvision Digital", Vendors.pretty("Hangzhou Hikvision Digital Technology Co.,Ltd."))
        assertTrue(Vendors.pretty("Espressif Inc.").startsWith("Espressif"))
        assertEquals("Cisco Systems", Vendors.pretty("Cisco Systems, Inc"))
    }

    @Test
    fun randomMac() {
        assertTrue(Vendors.of("9E:17:C2:99:90:37")!!.contains("aleatoria"))
    }

    /** En CI se descarga la base de Wireshark antes de las pruebas: tiene que estar dentro de la app. */
    @Test
    fun bundledDatabase() {
        if (System.getenv("CI") == null) return
        assertTrue("falta manuf.txt", Vendors::class.java.getResource("/manuf.txt") != null)
        assertTrue(Vendors.of("28:6C:07:00:00:01")!!.contains("Xiaomi", ignoreCase = true))
        assertTrue(Vendors.of("24:0A:C4:00:00:01")!!.contains("Espressif", ignoreCase = true))
        assertTrue(Vendors.of("50:C7:BF:00:00:01")!!.contains("TP-LINK", ignoreCase = true))
    }
}
