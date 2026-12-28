package com.aese.ipcalc.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aese.ipcalc.desktop.conn.ConnCore
import com.aese.ipcalc.desktop.conn.ConnTable
import com.aese.ipcalc.desktop.l2.CaptureDevice
import com.aese.ipcalc.desktop.l2.Host
import com.aese.ipcalc.desktop.net.Diag
import com.aese.ipcalc.desktop.net.NetTools
import com.aese.ipcalc.desktop.serial.SerialIo
import com.aese.ipcalc.scan.NetworkController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.time.LocalTime

/**
 * Genera capturas de pantalla para la web con datos de ejemplo (no toca la red ni los puertos).
 * Uso: gradlew :desktop:screenshots  → docs/screenshots/
 */
object Screenshots {

    private data class Shot(val name: String, val tab: Int, val theme: AppTheme, val height: Int = H)

    private const val W = 1280
    private const val H = 860
    private const val SCALE = 1.5f

    @JvmStatic
    fun main(args: Array<String>) {
        Demo.on = true
        val out = File(args.firstOrNull() ?: "build/screenshots").apply { mkdirs() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val platform = DesktopPlatform()
        val controller = NetworkController(platform, scope)
        val deep = DeepScanController(scope) { null }
        val internet = InternetController(scope) { "192.168.1.1" }
        val serial = SerialController(scope)
        val connections = ConnectionsController(scope)
        fillDeep(deep)
        fillInternet(internet)
        fillSerial(serial)
        fillConnections(connections)

        val dark = AppTheme.values().first { it.isDark }
        val shots = listOf(
            Shot("01-buscar-equipos", 0, AppTheme.LIGHT, 1750),
            Shot("02-internet", 1, AppTheme.LIGHT, 1900),
            Shot("03-conexiones", 2, AppTheme.LIGHT, 1000),
            Shot("04-calculadora-ipv4", 3, AppTheme.LIGHT),
            Shot("05-subredes", 5, AppTheme.LIGHT),
            Shot("06-puerto-serie", 8, AppTheme.LIGHT, 1250),
            Shot("07-ayuda", 9, AppTheme.LIGHT),
            Shot("08-buscar-tema-oscuro", 0, dark, 1750),
            Shot("09-conexiones-tema-oscuro", 2, dark, 1000),
        )
        for (english in listOf(false, true)) {
            LangState.set(english)
            val lang = if (english) "en" else "es"
            deep.phase = com.aese.ipcalc.core.t("Búsqueda terminada", "Search finished")
            internet.speedPhase = com.aese.ipcalc.core.t("Prueba terminada", "Test finished")
            for ((name, tab, theme, height) in shots) {
                ThemeState.current = theme
                val file = File(out, "$lang/$name.png").apply { parentFile.mkdirs() }
                runCatching { render(file, tab, height, controller, deep, internet, serial, connections) }
                    .onFailure { System.err.println("Falló $name ($lang): $it"); it.printStackTrace() }
            }
        }
        ThemeState.current = AppTheme.LIGHT
        println("Capturas en ${out.absolutePath}")
        System.exit(0)
    }

    private fun render(
        file: File, tab: Int, height: Int, controller: NetworkController, deep: DeepScanController,
        internet: InternetController, serial: SerialController, connections: ConnectionsController,
    ) {
        val tabState = mutableStateOf(tab)
        val scene = ImageComposeScene(
            width = (W * SCALE).toInt(), height = (height * SCALE).toInt(), density = Density(SCALE),
        ) {
            WindowFrame {
                PingScoutTabs(controller, deep, internet, serial, connections, tabState)
            }
        }
        try {
            var t = 0L
            repeat(30) { scene.render(t); t += 50_000_000L; Thread.sleep(40) }
            val img = scene.render(t + 2_000_000_000L)
            file.writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("✔ ${file.path}")
        } finally {
            scene.close()
        }
    }

    /** Marco de ventana estilo Windows 11 (barra de título) alrededor del contenido. */
    @Composable
    private fun WindowFrame(content: @Composable () -> Unit) {
        val theme = ThemeState.current
        MaterialTheme(colorScheme = theme.scheme) {
            CompositionLocalProvider(LocalAppTheme provides theme) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    val bar = if (theme.isDark) Color(0xFF202020) else Color(0xFFF3F3F3)
                    val fg = if (theme.isDark) Color(0xFFE6E6E6) else Color(0xFF1B1B1B)
                    Row(
                        Modifier.fillMaxWidth().height(32.dp).background(bar).padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(hqPainter("icon.png"), null, Modifier.size(16.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("$APP_NAME  ·  v$APP_VERSION", color = fg, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        listOf("—", "☐", "✕").forEach { g ->
                            Box(Modifier.width(46.dp).fillMaxHeight32(), contentAlignment = Alignment.Center) {
                                Text(g, color = fg, fontSize = 12.sp)
                            }
                        }
                    }
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        }
    }

    private fun Modifier.fillMaxHeight32() = this.height(32.dp)

    // ---------------- datos de ejemplo ----------------

    private fun host(
        mac: String, ip: String, name: String?, protocols: List<String>, details: List<String> = emptyList(),
        self: Boolean = false, v6: String? = null, packets: Int = 40,
    ): Host {
        val now = System.currentTimeMillis()
        return Host(
            mac = mac, ipv4 = listOf(ip), ipv6 = listOfNotNull(v6), names = listOfNotNull(name),
            protocols = protocols, details = details, vlans = emptyList(), asksFor = emptyList(),
            firstSeen = now - 90_000, lastSeen = now - 2_000, packets = packets, isSelf = self,
        )
    }

    private fun fillDeep(vm: DeepScanController) {
        val nic = CaptureDevice("\\Device\\NPF_{DEMO}", "Intel(R) Ethernet Connection I219-V", "192.168.1.34", 24, "3c:52:82:4a:10:7e", false, true)
        vm.devices = listOf(nic)
        vm.selected = nic
        vm.npcapOk = true
        vm.npcapVersion = "Npcap 1.80"
        vm.gateway = "192.168.1.1"
        vm.phase = com.aese.ipcalc.core.t("Búsqueda terminada", "Search finished")
        vm.hosts = listOf(
            host("3c:52:82:4a:10:7e", "192.168.1.34", "OFICINA-PC", listOf("ARP"), self = true),
            host("f4:f2:6d:11:22:33", "192.168.1.1", "router.local", listOf("ARP", "Servidor DHCP", "DNS")),
            host("00:11:32:aa:bb:cc", "192.168.1.10", "nas-oficina", listOf("ARP", "mDNS", "SMB"), listOf("Synology DiskStation")),
            host("ac:de:48:00:11:22", "192.168.1.21", "HP-LaserJet-M404", listOf("ARP", "mDNS", "SSDP"), listOf("Impresora")),
            host("b8:27:eb:12:34:56", "192.168.1.40", "raspberrypi", listOf("ARP", "mDNS")),
            host("00:0c:29:3e:5f:01", "10.0.0.15", "camara-entrada", listOf("ARP", "ONVIF"), listOf("Cámara IP")),
            host("d8:3a:dd:77:88:99", "192.168.1.52", "Living-TV", listOf("ARP", "SSDP"), listOf("Smart TV")),
        )
        vm.stats = ""
        runCatching { DeviceNames.set("00:11:32:aa:bb:cc", "NAS de la oficina") }
    }

    private fun fillInternet(vm: InternetController) {
        vm.publicIp = NetTools.PublicIp("186.52.34.120", "AS6057 Administracion Nacional de Telecomunicaciones", "Montevideo, UY")
        vm.latencyMs = 12.4
        vm.downMbps = 287.6
        vm.upMbps = 94.3
        vm.speedPhase = com.aese.ipcalc.core.t("Prueba terminada", "Test finished")
        vm.pingHost = "8.8.8.8"
        val rnd = java.util.Random(7)
        repeat(60) { i -> vm.samples.add(if (i == 37) null else 14.0 + rnd.nextGaussian() * 2.5 + (if (i in 20..24) 18.0 else 0.0)) }
        vm.traceHost = "google.com"
        vm.traceTargetIp = "142.250.79.46"
        listOf(
            "192.168.1.1" to 1.1, "10.20.0.1" to 6.8, "200.40.16.1" to 8.2, "200.40.255.9" to 9.0,
            "72.14.218.133" to 21.5, "142.250.79.46" to 22.3,
        ).forEachIndexed { i, (ip, ms) -> vm.hops.add(Diag.Hop(i + 1, listOf(ms, ms + 0.4, ms - 0.3), ip)) }
        vm.dnsResult = NetTools.DnsResult("google.com", listOf("142.250.79.46", "2800:3f0:4002:80a::200e"), "eze10s01-in-f14.1e100.net", 18)
    }

    private fun fillSerial(vm: SerialController) {
        vm.ports.add(SerialIo.PortEntry("COM3", "USB-SERIAL CH340", "adaptador CH340", 0x1a86, 0x7523, "wch.cn", null))
        vm.ports.add(SerialIo.PortEntry("COM5", "Prolific USB-to-Serial Comm Port", "PL2303", 0x067b, 0x2303, "Prolific", null))
        vm.selected = "COM3"
        vm.connectedName = "COM3"
        vm.settings = vm.settings.copy(baud = 9600)
        vm.dtr = true; vm.rts = true
        vm.signals = SerialIo.Signals(cts = true, dsr = true, dcd = false, ri = false)
        val t0 = LocalTime.of(10, 41, 5)
        fun e(s: Int, d: SerialController.Dir, text: String, info: String? = null) =
            vm.log.add(SerialController.Entry(t0.plusSeconds(s.toLong()), d, text.toByteArray(), info))
        e(0, SerialController.Dir.INFO, "", com.aese.ipcalc.core.t("Conectado a COM3 · 9600 8N1", "Connected to COM3 · 9600 8N1"))
        e(1, SerialController.Dir.TX, "AT\r\n")
        e(1, SerialController.Dir.RX, "OK\r\n")
        e(3, SerialController.Dir.TX, "ATI\r\n")
        e(3, SerialController.Dir.RX, "Quectel EC25\r\nRevision: EC25EFAR06A07M4G\r\nOK\r\n")
        e(6, SerialController.Dir.TX, "AT+CSQ\r\n")
        e(6, SerialController.Dir.RX, "+CSQ: 24,99\r\nOK\r\n")
        e(9, SerialController.Dir.TX, "AT+COPS?\r\n")
        e(9, SerialController.Dir.RX, "+COPS: 0,0,\"Antel\",7\r\nOK\r\n")
        vm.txBytes = 31; vm.rxBytes = 98
    }

    private fun fillConnections(vm: ConnectionsController) {
        val pf = "C:\\Program Files"
        listOf(
            ConnTable.ProcInfo(4120, "chrome.exe", "$pf\\Google\\Chrome\\Application\\chrome.exe"),
            ConnTable.ProcInfo(5232, "msedge.exe", "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe"),
            ConnTable.ProcInfo(2876, "svchost.exe", "C:\\Windows\\System32\\svchost.exe"),
            ConnTable.ProcInfo(1044, "lsass.exe", "C:\\Windows\\System32\\lsass.exe"),
            ConnTable.ProcInfo(4, "System", null),
            ConnTable.ProcInfo(6610, "OneDrive.exe", "C:\\Windows\\explorer.exe"),
            ConnTable.ProcInfo(7712, "Teams.exe", "C:\\Windows\\explorer.exe"),
        ).forEach { ConnTable.putDemo(it) }
        val c = listOf(
            ConnCore.Conn("TCP", "192.168.1.34", 52144, "142.250.79.46", 443, ConnCore.ESTABLISHED, 4120),
            ConnCore.Conn("TCP", "192.168.1.34", 52150, "172.217.30.10", 443, ConnCore.ESTABLISHED, 4120),
            ConnCore.Conn("TCP", "192.168.1.34", 52161, "151.101.1.69", 443, ConnCore.ESTABLISHED, 4120),
            ConnCore.Conn("TCP", "192.168.1.34", 52201, "13.107.42.14", 443, ConnCore.ESTABLISHED, 6610),
            ConnCore.Conn("TCP", "192.168.1.34", 52233, "52.113.194.132", 443, ConnCore.ESTABLISHED, 7712),
            ConnCore.Conn("TCP", "192.168.1.34", 52240, "204.79.197.200", 443, ConnCore.ESTABLISHED, 5232),
            ConnCore.Conn("TCP", "192.168.1.34", 52012, "192.168.1.10", 445, ConnCore.ESTABLISHED, 4),
            ConnCore.Conn("TCP", "0.0.0.0", 135, "0.0.0.0", 0, ConnCore.LISTEN, 2876),
            ConnCore.Conn("TCP", "0.0.0.0", 445, "0.0.0.0", 0, ConnCore.LISTEN, 4),
            ConnCore.Conn("TCP", "0.0.0.0", 49664, "0.0.0.0", 0, ConnCore.LISTEN, 1044),
            ConnCore.Conn("UDP", "0.0.0.0", 5353, null, null, null, 4120),
            ConnCore.Conn("UDP", "192.168.1.34", 137, null, null, null, 4),
        )
        val now = System.currentTimeMillis()
        c.forEachIndexed { i, conn ->
            vm.rows.add(ConnCore.Row(conn, if (i == 5) ConnCore.Change.NEW else ConnCore.Change.NONE, now - 1000))
        }
        vm.rows.add(ConnCore.Row(ConnCore.Conn("TCP", "192.168.1.34", 52099, "35.186.224.25", 443, ConnCore.ESTABLISHED, 4120), ConnCore.Change.CLOSED, now - 500))
        mapOf(
            "142.250.79.46" to "eze10s01-in-f14.1e100.net", "172.217.30.10" to "gru14s32-in-f10.1e100.net",
            "151.101.1.69" to "stackoverflow.com", "13.107.42.14" to "onedrive.live.com",
            "204.79.197.200" to "a-0001.a-msedge.net", "192.168.1.10" to "nas-oficina",
        ).forEach { (k, v) -> vm.names[k] = v }
        vm.owners["142.250.79.46"] = "Google LLC · US"
        vm.owners["13.107.42.14"] = "Microsoft Corporation · US"
    }
}
