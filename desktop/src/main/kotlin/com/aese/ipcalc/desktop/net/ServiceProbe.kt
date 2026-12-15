package com.aese.ipcalc.desktop.net

import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Análisis de un equipo al estilo nmap, sin permisos especiales:
 * puertos TCP abiertos, qué servicio responde en cada uno (leyendo su saludo/banner)
 * y una deducción del tipo de equipo y sistema operativo.
 */
object ServiceProbe {

    /** Puertos que se revisan y qué suele haber en cada uno. */
    val PORTS: Map<Int, String> = linkedMapOf(
        21 to "FTP (archivos)", 22 to "SSH (consola remota)", 23 to "Telnet (consola sin cifrar)",
        25 to "SMTP (correo)", 53 to "DNS", 80 to "Web (HTTP)", 81 to "Web alternativa", 88 to "Kerberos",
        102 to "Siemens S7 (PLC)", 110 to "POP3 (correo)", 111 to "RPC (Unix)", 123 to "NTP", 135 to "RPC de Windows",
        139 to "NetBIOS (carpetas compartidas)", 143 to "IMAP (correo)", 161 to "SNMP", 389 to "LDAP",
        443 to "Web segura (HTTPS)", 445 to "Carpetas compartidas de Windows (SMB)", 465 to "SMTP seguro",
        502 to "Modbus TCP (PLC/industrial)", 515 to "Impresión LPD", 548 to "AFP (Mac)", 554 to "RTSP (vídeo de cámara)",
        587 to "SMTP envío", 631 to "Impresión IPP", 873 to "Rsync", 993 to "IMAP seguro", 995 to "POP3 seguro",
        1080 to "Proxy SOCKS", 1433 to "SQL Server", 1723 to "VPN PPTP", 1883 to "MQTT (IoT)", 1900 to "UPnP",
        2000 to "Cisco SCCP", 2049 to "NFS", 2323 to "Telnet alternativo", 3000 to "Web de desarrollo / Grafana",
        3306 to "MySQL", 3389 to "Escritorio remoto de Windows (RDP)", 3689 to "iTunes/DAAP", 4840 to "OPC UA (industrial)",
        5000 to "Web / Synology / UPnP", 5001 to "Synology (HTTPS)", 5060 to "SIP (telefonía IP)", 5357 to "WSD (Windows)",
        5432 to "PostgreSQL", 5555 to "ADB (Android)", 5900 to "VNC (escritorio remoto)", 6379 to "Redis",
        6668 to "Tuya (enchufes inteligentes)", 7547 to "TR-069 (gestión del proveedor)", 8000 to "Web / Hikvision",
        8008 to "Chromecast", 8009 to "Chromecast", 8080 to "Web alternativa / proxy", 8081 to "Web alternativa",
        8086 to "InfluxDB", 8123 to "Home Assistant", 8443 to "Web segura alternativa", 8554 to "RTSP alternativo",
        8883 to "MQTT seguro", 8888 to "Web alternativa", 9000 to "Web / Portainer", 9100 to "Impresión directa (RAW/JetDirect)",
        9999 to "Web alternativa", 10000 to "Webmin", 20000 to "DNP3 (industrial)", 37777 to "Dahua (cámaras/DVR)",
        44818 to "EtherNet/IP (Allen-Bradley)", 47808 to "BACnet", 49152 to "UPnP / Windows", 62078 to "iPhone (sincronización)",
    )

    data class PortInfo(val port: Int, val service: String, val banner: String?)

    data class Report(
        val host: String,
        val open: List<PortInfo>,
        val ttl: Int?,
        val deviceType: String,
        val os: String,
        val reasons: List<String>,
    )

    fun isOpen(host: String, port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs); true }
    } catch (e: Exception) {
        false
    }

    /** Lee el saludo del servicio; para web envía una petición HEAD y extrae servidor y título. */
    fun banner(host: String, port: Int, timeoutMs: Int = 1500): String? = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            val web = port in setOf(80, 81, 3000, 5000, 8000, 8008, 8080, 8081, 8123, 8888, 9000, 9999, 10000)
            if (web) {
                s.getOutputStream().write("GET / HTTP/1.0\r\nHost: $host\r\nUser-Agent: PingScout\r\n\r\n".toByteArray())
            } else if (port == 554 || port == 8554) {
                s.getOutputStream().write("OPTIONS * RTSP/1.0\r\nCSeq: 1\r\n\r\n".toByteArray())
            }
            val buf = ByteArray(4096)
            val sb = StringBuilder()
            val until = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < until && sb.length < 8192) {
                val n = try { s.getInputStream().read(buf) } catch (e: java.net.SocketTimeoutException) { break }
                if (n <= 0) break
                sb.append(String(buf, 0, n, Charsets.ISO_8859_1))
                if (!web) break
            }
            summarizeBanner(sb.toString())
        }
    } catch (e: Exception) {
        null
    }

    /** Deja del saludo lo que sirve: "Server: ...", título de la página o la primera línea. */
    fun summarizeBanner(raw: String): String? {
        if (raw.isBlank()) return null
        val parts = mutableListOf<String>()
        if (raw.startsWith("HTTP/") || raw.startsWith("RTSP/")) {
            Regex("(?im)^server:\\s*(.+)$").find(raw)?.groupValues?.get(1)?.trim()?.let { parts += it }
            Regex("(?is)<title[^>]*>(.*?)</title>").find(raw)?.groupValues?.get(1)
                ?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += "\"$it\"" }
            Regex("(?im)^www-authenticate:\\s*\\w+\\s+realm=\"?([^\"\\r\\n]+)").find(raw)?.groupValues?.get(1)?.let { parts += "realm $it" }
            if (parts.isEmpty()) parts += raw.lineSequence().first().trim()
        } else {
            parts += raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        }
        return parts.joinToString(" · ").filter { it >= ' ' }.take(120)
    }

    /** Sistema probable según el TTL de la respuesta al ping (los equipos parten de 64, 128 o 255). */
    fun osFromTtl(ttl: Int?): String? = when {
        ttl == null -> null
        ttl <= 64 -> "Linux / Android / macOS / iPhone / equipo embebido"
        ttl <= 128 -> "Windows"
        else -> "Equipo de red (router, switch, Cisco…) o impresora"
    }

    /** Deduce el tipo de equipo con los puertos abiertos, los saludos, el fabricante y el TTL. */
    fun classify(open: List<PortInfo>, ttl: Int?, vendor: String?): Triple<String, String, List<String>> {
        val p = open.map { it.port }.toSet()
        val text = (open.mapNotNull { it.banner } + listOfNotNull(vendor)).joinToString(" ").lowercase()
        val reasons = mutableListOf<String>()
        fun has(vararg w: String) = w.any { text.contains(it) }

        val type = when {
            102 in p -> "PLC Siemens".also { reasons += "puerto 102 (S7)" }
            44818 in p -> "PLC Allen-Bradley / Rockwell".also { reasons += "puerto 44818 (EtherNet/IP)" }
            502 in p -> "Equipo industrial / PLC (Modbus TCP)".also { reasons += "puerto 502 (Modbus)" }
            4840 in p || 20000 in p || 47808 in p -> "Equipo industrial / automatización".also { reasons += "protocolo industrial" }
            9100 in p || 631 in p || 515 in p || has("printer", "laserjet", "epson", "brother", "kyocera", "ricoh") ->
                "Impresora".also { reasons += "puertos de impresión" }
            554 in p || 8554 in p || 37777 in p || has("hikvision", "dahua", "ipcam", "dvr", "nvr", "webcam") ->
                "Cámara IP / grabador (DVR/NVR)".also { reasons += "vídeo RTSP o marca de cámaras" }
            has("synology", "qnap", "diskstation") || (5000 in p && 5001 in p) -> "NAS (almacenamiento en red)".also { reasons += "Synology/QNAP" }
            8008 in p || 8009 in p -> "Chromecast / Google TV / altavoz".also { reasons += "puertos de Chromecast" }
            62078 in p -> "iPhone / iPad".also { reasons += "puerto 62078" }
            5555 in p -> "Android (depuración ADB activa)".also { reasons += "puerto 5555" }
            8123 in p -> "Home Assistant".also { reasons += "puerto 8123" }
            6668 in p || has("espressif", "tuya", "sonoff", "shelly") -> "Dispositivo inteligente (enchufe, luz, sensor)".also { reasons += "Tuya/Espressif" }
            1883 in p || 8883 in p -> "Servidor o dispositivo IoT (MQTT)".also { reasons += "MQTT" }
            3389 in p || (445 in p && 135 in p) -> "PC con Windows".also { reasons += "RDP/SMB/RPC de Windows" }
            5060 in p -> "Teléfono IP / centralita".also { reasons += "SIP" }
            7547 in p || has("router", "gateway", "mikrotik", "routeros", "tp-link", "fritz", "huawei", "zte", "openwrt") ->
                "Router / punto de acceso".also { reasons += "gestión de proveedor o marca de routers" }
            53 in p && (80 in p || 443 in p) -> "Router (DNS + web)".also { reasons += "DNS y página web" }
            22 in p && p.size <= 3 -> "Servidor o equipo Linux".also { reasons += "solo SSH" }
            80 in p || 443 in p || 8080 in p -> "Equipo con página web de configuración".also { reasons += "web" }
            p.isEmpty() -> "Sin puertos abiertos (firewall o móvil)".also { reasons += "no respondió en ningún puerto" }
            else -> "Equipo genérico"
        }
        val os = when {
            3389 in p || 445 in p && 135 in p -> "Windows"
            has("microsoft-iis", "windows") -> "Windows"
            has("ubuntu", "debian", "raspbian", "openssh", "linux", "nginx", "lighttpd", "busybox") -> "Linux"
            has("routeros", "mikrotik") -> "MikroTik RouterOS"
            62078 in p -> "iOS"
            5555 in p -> "Android"
            else -> osFromTtl(ttl) ?: "Desconocido"
        }
        ttl?.let { reasons += "TTL $it" }
        return Triple(type, os, reasons)
    }

    /**
     * Revisa todos los [PORTS] en paralelo y lee el saludo de los abiertos.
     * [onProgress] recibe (revisados, total).
     */
    fun analyze(
        host: String,
        ttl: Int?,
        vendor: String?,
        timeoutMs: Int = 700,
        isCancelled: () -> Boolean = { false },
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): Report {
        val pool = Executors.newFixedThreadPool(48)
        val total = PORTS.size
        val done = java.util.concurrent.atomic.AtomicInteger()
        val openPorts = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        try {
            PORTS.keys.forEach { port ->
                pool.execute {
                    if (!isCancelled() && isOpen(host, port, timeoutMs)) openPorts += port
                    onProgress(done.incrementAndGet(), total)
                }
            }
            pool.shutdown()
            pool.awaitTermination(2, TimeUnit.MINUTES)
        } finally {
            pool.shutdownNow()
        }
        val bannerPool = Executors.newFixedThreadPool(8)
        val infos = openPorts.sorted().map { port ->
            bannerPool.submit<PortInfo> { PortInfo(port, PORTS[port] ?: "Desconocido", if (isCancelled()) null else banner(host, port)) }
        }.map { it.get() }
        bannerPool.shutdownNow()
        val (type, os, reasons) = classify(infos, ttl, vendor)
        return Report(host, infos, ttl, type, os, reasons)
    }

    /** TTL de la respuesta al ping del sistema (null si no responde). */
    fun pingTtl(host: String): Int? = runCatching {
        val cmd = if (com.aese.ipcalc.scan.OS.isWindows) listOf("ping", "-n", "1", "-w", "1500", host) else listOf("ping", "-c", "1", "-W", "2", host)
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader(com.aese.ipcalc.scan.OS.consoleCharset).readText()
        p.waitFor(5, TimeUnit.SECONDS)
        Regex("ttl[=:](\\d+)", RegexOption.IGNORE_CASE).find(out)?.groupValues?.get(1)?.toInt()
    }.getOrNull()
}
