package com.aese.ipcalc.desktop.net

import com.aese.ipcalc.core.t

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
    val PORTS: Map<Int, String> get() = linkedMapOf(
        21 to t("FTP (archivos)", "FTP (files)"), 22 to t("SSH (consola remota)", "SSH (remote console)"), 23 to t("Telnet (consola sin cifrar)", "Telnet (unencrypted console)"),
        25 to t("SMTP (correo)", "SMTP (mail)"), 53 to "DNS", 80 to "Web (HTTP)", 81 to t("Web alternativa", "Alternate web"), 88 to "Kerberos",
        102 to "Siemens S7 (PLC)", 110 to t("POP3 (correo)", "POP3 (mail)"), 111 to "RPC (Unix)", 123 to "NTP", 135 to t("RPC de Windows", "Windows RPC"),
        139 to t("NetBIOS (carpetas compartidas)", "NetBIOS (shared folders)"), 143 to t("IMAP (correo)", "IMAP (mail)"), 161 to "SNMP", 389 to "LDAP",
        443 to t("Web segura (HTTPS)", "Secure web (HTTPS)"), 445 to t("Carpetas compartidas de Windows (SMB)", "Windows shared folders (SMB)"), 465 to t("SMTP seguro", "Secure SMTP"),
        502 to "Modbus TCP (PLC/industrial)", 515 to t("Impresión LPD", "LPD printing"), 548 to "AFP (Mac)", 554 to t("RTSP (vídeo de cámara)", "RTSP (camera video)"),
        587 to t("SMTP envío", "SMTP submission"), 631 to t("Impresión IPP", "IPP printing"), 873 to "Rsync", 993 to t("IMAP seguro", "Secure IMAP"), 995 to t("POP3 seguro", "Secure POP3"),
        1080 to "Proxy SOCKS", 1433 to "SQL Server", 1723 to "VPN PPTP", 1883 to "MQTT (IoT)", 1900 to "UPnP",
        2000 to "Cisco SCCP", 2049 to "NFS", 2323 to t("Telnet alternativo", "Alternate Telnet"), 3000 to t("Web de desarrollo / Grafana", "Development web / Grafana"),
        3306 to "MySQL", 3389 to t("Escritorio remoto de Windows (RDP)", "Windows Remote Desktop (RDP)"), 3689 to "iTunes/DAAP", 4840 to "OPC UA (industrial)",
        5000 to "Web / Synology / UPnP", 5001 to "Synology (HTTPS)", 5060 to t("SIP (telefonía IP)", "SIP (IP telephony)"), 5357 to "WSD (Windows)",
        5432 to "PostgreSQL", 5555 to "ADB (Android)", 5900 to t("VNC (escritorio remoto)", "VNC (remote desktop)"), 6379 to "Redis",
        6668 to t("Tuya (enchufes inteligentes)", "Tuya (smart plugs)"), 7547 to t("TR-069 (gestión del proveedor)", "TR-069 (ISP management)"), 8000 to "Web / Hikvision",
        8008 to "Chromecast", 8009 to "Chromecast", 8080 to t("Web alternativa / proxy", "Alternate web / proxy"), 8081 to t("Web alternativa", "Alternate web"),
        8086 to "InfluxDB", 8123 to "Home Assistant", 8443 to t("Web segura alternativa", "Alternate secure web"), 8554 to t("RTSP alternativo", "Alternate RTSP"),
        8883 to t("MQTT seguro", "Secure MQTT"), 8888 to t("Web alternativa", "Alternate web"), 9000 to "Web / Portainer", 9100 to t("Impresión directa (RAW/JetDirect)", "Direct printing (RAW/JetDirect)"),
        9999 to t("Web alternativa", "Alternate web"), 10000 to "Webmin", 20000 to "DNP3 (industrial)", 37777 to t("Dahua (cámaras/DVR)", "Dahua (cameras/DVR)"),
        44818 to "EtherNet/IP (Allen-Bradley)", 47808 to "BACnet", 49152 to "UPnP / Windows", 62078 to t("iPhone (sincronización)", "iPhone (sync)"),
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

    /** Puertos que hablan TLS: ahí se lee el certificado (suele traer marca y modelo) y luego la página. */
    val TLS_PORTS = setOf(443, 465, 636, 993, 995, 5001, 8443, 8883)

    /** Lee el saludo del servicio; para web envía una petición GET y extrae servidor y título. */
    fun banner(host: String, port: Int, timeoutMs: Int = 1500): String? =
        if (port in TLS_PORTS) tlsBanner(host, port, timeoutMs) else plainBanner(host, port, timeoutMs)

    /** Acepta cualquier certificado: solo se quiere leerlo, no confiar en él. */
    private val trustAll: javax.net.ssl.SSLSocketFactory by lazy {
        val tm = object : javax.net.ssl.X509TrustManager {
            override fun checkClientTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<java.security.cert.X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), java.security.SecureRandom()) }.socketFactory
    }

    /** "CN=printer.local, O=HP" → partes legibles. */
    fun certSummary(subject: String, issuer: String?, sans: List<String>): String {
        fun field(dn: String, k: String) = Regex("(?:^|,\\s*)$k=([^,]+)").find(dn)?.groupValues?.get(1)?.trim()
        val parts = listOfNotNull(field(subject, "CN"), field(subject, "O"), field(subject, "OU")).toMutableList()
        sans.filter { it !in parts }.take(2).forEach { parts += it }
        val iss = issuer?.let { field(it, "O") ?: field(it, "CN") }
        return "TLS: " + parts.distinct().joinToString(" · ").ifEmpty { "?" } + (iss?.takeIf { it !in parts }?.let { " (" + com.aese.ipcalc.core.t("emitido por ", "issued by ") + it + ")" } ?: "")
    }

    private fun tlsBanner(host: String, port: Int, timeoutMs: Int): String? = try {
        Socket().use { raw ->
            raw.connect(InetSocketAddress(host, port), timeoutMs)
            raw.soTimeout = timeoutMs
            (trustAll.createSocket(raw, host, port, true) as javax.net.ssl.SSLSocket).use { s ->
                s.startHandshake()
                val cert = s.session.peerCertificates.firstOrNull() as? java.security.cert.X509Certificate
                val certText = cert?.let { c ->
                    val sans = runCatching { c.subjectAlternativeNames?.mapNotNull { it.getOrNull(1)?.toString() } }.getOrNull() ?: emptyList()
                    certSummary(c.subjectX500Principal.name, c.issuerX500Principal.name, sans)
                }
                val page = if (port == 443 || port == 5001 || port == 8443) runCatching {
                    s.getOutputStream().write("GET / HTTP/1.0\r\nHost: $host\r\nUser-Agent: PingScout\r\n\r\n".toByteArray())
                    summarizeBanner(readAll(s, timeoutMs))
                }.getOrNull() else null
                listOfNotNull(page, certText).joinToString(" · ").take(160).ifEmpty { null }
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun readAll(s: Socket, timeoutMs: Int): String {
        val buf = ByteArray(4096)
        val sb = StringBuilder()
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until && sb.length < 8192) {
            val n = try { s.getInputStream().read(buf) } catch (e: java.net.SocketTimeoutException) { break }
            if (n <= 0) break
            sb.append(String(buf, 0, n, Charsets.ISO_8859_1))
        }
        return sb.toString()
    }

    private fun plainBanner(host: String, port: Int, timeoutMs: Int): String? = try {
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
        ttl <= 64 -> t("Linux / Android / macOS / iPhone / equipo embebido", "Linux / Android / macOS / iPhone / embedded device")
        ttl <= 128 -> "Windows"
        else -> t("Equipo de red (router, switch, Cisco…) o impresora", "Network gear (router, switch, Cisco…) or printer")
    }

    /** Deduce el tipo de equipo con los puertos abiertos, los saludos, el fabricante y el TTL. */
    fun classify(open: List<PortInfo>, ttl: Int?, vendor: String?): Triple<String, String, List<String>> {
        val p = open.map { it.port }.toSet()
        val text = (open.mapNotNull { it.banner } + listOfNotNull(vendor)).joinToString(" ").lowercase()
        val reasons = mutableListOf<String>()
        fun has(vararg w: String) = w.any { text.contains(it) }

        val type = when {
            102 in p -> "PLC Siemens".also { reasons += t("puerto 102 (S7)", "port 102 (S7)") }
            44818 in p -> "PLC Allen-Bradley / Rockwell".also { reasons += t("puerto 44818 (EtherNet/IP)", "port 44818 (EtherNet/IP)") }
            502 in p -> t("Equipo industrial / PLC (Modbus TCP)", "Industrial device / PLC (Modbus TCP)").also { reasons += t("puerto 502 (Modbus)", "port 502 (Modbus)") }
            4840 in p || 20000 in p || 47808 in p -> t("Equipo industrial / automatización", "Industrial / automation device").also { reasons += t("protocolo industrial", "industrial protocol") }
            9100 in p || 631 in p || 515 in p || has("printer", "laserjet", "epson", "brother", "kyocera", "ricoh") ->
                t("Impresora", "Printer").also { reasons += t("puertos de impresión", "printing ports") }
            554 in p || 8554 in p || 37777 in p || has("hikvision", "dahua", "ipcam", "dvr", "nvr", "webcam") ->
                t("Cámara IP / grabador (DVR/NVR)", "IP camera / recorder (DVR/NVR)").also { reasons += t("vídeo RTSP o marca de cámaras", "RTSP video or camera brand") }
            has("synology", "qnap", "diskstation") || (5000 in p && 5001 in p) -> t("NAS (almacenamiento en red)", "NAS (network storage)").also { reasons += "Synology/QNAP" }
            8008 in p || 8009 in p -> t("Chromecast / Google TV / altavoz", "Chromecast / Google TV / speaker").also { reasons += t("puertos de Chromecast", "Chromecast ports") }
            62078 in p -> "iPhone / iPad".also { reasons += t("puerto 62078", "port 62078") }
            5555 in p -> t("Android (depuración ADB activa)", "Android (ADB debugging on)").also { reasons += t("puerto 5555", "port 5555") }
            8123 in p -> "Home Assistant".also { reasons += t("puerto 8123", "port 8123") }
            6668 in p || has("espressif", "tuya", "sonoff", "shelly") -> t("Dispositivo inteligente (enchufe, luz, sensor)", "Smart device (plug, light, sensor)").also { reasons += "Tuya/Espressif" }
            1883 in p || 8883 in p -> t("Servidor o dispositivo IoT (MQTT)", "IoT server or device (MQTT)").also { reasons += "MQTT" }
            3389 in p || (445 in p && 135 in p) -> t("PC con Windows", "Windows PC").also { reasons += t("RDP/SMB/RPC de Windows", "Windows RDP/SMB/RPC") }
            5060 in p -> t("Teléfono IP / centralita", "IP phone / PBX").also { reasons += "SIP" }
            7547 in p || has("router", "gateway", "mikrotik", "routeros", "tp-link", "fritz", "huawei", "zte", "openwrt") ->
                t("Router / punto de acceso", "Router / access point").also { reasons += t("gestión de proveedor o marca de routers", "ISP management or router brand") }
            53 in p && (80 in p || 443 in p) -> "Router (DNS + web)".also { reasons += t("DNS y página web", "DNS and web page") }
            22 in p && p.size <= 3 -> t("Servidor o equipo Linux", "Linux server or device").also { reasons += t("solo SSH", "SSH only") }
            80 in p || 443 in p || 8080 in p -> t("Equipo con página web de configuración", "Device with a configuration web page").also { reasons += "web" }
            p.isEmpty() -> t("Sin puertos abiertos (firewall o móvil)", "No open ports (firewall or phone)").also { reasons += t("no respondió en ningún puerto", "did not answer on any port") }
            else -> t("Equipo genérico", "Generic device")
        }
        val os = when {
            3389 in p || 445 in p && 135 in p -> "Windows"
            has("microsoft-iis", "windows") -> "Windows"
            has("ubuntu", "debian", "raspbian", "openssh", "linux", "nginx", "lighttpd", "busybox") -> "Linux"
            has("routeros", "mikrotik") -> "MikroTik RouterOS"
            62078 in p -> "iOS"
            5555 in p -> "Android"
            else -> osFromTtl(ttl) ?: t("Desconocido", "Unknown")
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
            bannerPool.submit<PortInfo> { PortInfo(port, PORTS[port] ?: t("Desconocido", "Unknown"), if (isCancelled()) null else banner(host, port)) }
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
