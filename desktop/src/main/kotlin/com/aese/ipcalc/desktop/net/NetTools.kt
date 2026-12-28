package com.aese.ipcalc.desktop.net

import com.aese.ipcalc.core.t

import com.aese.ipcalc.scan.OS
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** Herramientas de internet: IP pública, DNS, velocidad, ping continuo y traceroute. */
object NetTools {
    private const val UA = "PingScout"

    private fun get(url: String, timeoutMs: Int = 8000): String {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    data class PublicIp(val ip: String, val provider: String?, val place: String?)

    fun publicIp(): PublicIp {
        val info = runCatching { get("https://ipinfo.io/json") }.getOrNull()
        val ip = info?.let { Diag.jsonField(it, "ip") }
            ?: Diag.jsonField(get("https://api.ipify.org?format=json"), "ip")
            ?: error(t("No se pudo obtener la IP pública", "Could not get the public IP"))
        val org = info?.let { Diag.jsonField(it, "org") }?.replace(Regex("^AS\\d+\\s+"), "")
        val place = info?.let { listOfNotNull(Diag.jsonField(it, "city"), Diag.jsonField(it, "region"), Diag.jsonField(it, "country")).filter { s -> s.isNotBlank() }.distinct().joinToString(", ") }
        return PublicIp(ip, org, place?.ifBlank { null })
    }

    /** Empresa y ubicación de una IP pública (ipinfo.io). Solo se llama cuando el usuario lo pide. */
    fun ipOwner(ip: String): PublicIp {
        val info = get("https://ipinfo.io/$ip/json")
        val org = Diag.jsonField(info, "org")?.replace(Regex("^AS\\d+\\s+"), "")
        val place = listOfNotNull(Diag.jsonField(info, "city"), Diag.jsonField(info, "region"), Diag.jsonField(info, "country"))
            .filter { it.isNotBlank() }.distinct().joinToString(", ")
        return PublicIp(ip, org ?: Diag.jsonField(info, "hostname"), place.ifBlank { null })
    }

    data class DnsResult(val query: String, val addresses: List<String>, val reverse: String?, val ms: Long)

    fun dns(name: String): DnsResult {
        val q = name.trim().removePrefix("http://").removePrefix("https://").substringBefore('/')
        require(q.isNotEmpty()) { t("Escribe un dominio, por ejemplo google.com", "Enter a domain, for example google.com") }
        val t0 = System.nanoTime()
        val addrs = InetAddress.getAllByName(q).map { it.hostAddress.substringBefore('%') }.distinct()
        val ms = (System.nanoTime() - t0) / 1_000_000
        val isIp = q.all { it.isDigit() || it == '.' } || q.contains(':')
        val rev = if (isIp) runCatching { InetAddress.getByName(q).canonicalHostName }.getOrNull()?.takeIf { it != q } else null
        return DnsResult(q, addrs, rev, ms)
    }

    // ---------- velocidad (servidores de Cloudflare) ----------

    data class SpeedProgress(val phase: String, val mbps: Double?, val fraction: Float)

    private const val CF = "https://speed.cloudflare.com"

    /** Latencia HTTP media (ms) a Cloudflare. */
    fun latency(samples: Int = 6): Double {
        val times = (1..samples).map {
            val t0 = System.nanoTime()
            val c = URI("$CF/__down?bytes=0").toURL().openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 5000; c.setRequestProperty("User-Agent", UA)
            c.inputStream.use { s -> s.readBytes() }
            (System.nanoTime() - t0) / 1e6
        }.sorted()
        return times.drop(1).dropLast(1).ifEmpty { times }.average()
    }

    /**
     * Descarga (o sube, si [upload]) durante [seconds] segundos con varias conexiones a la vez.
     * Devuelve Mbps. [cancelled] corta antes de tiempo.
     */
    fun throughput(upload: Boolean, seconds: Double = 8.0, streams: Int = 4, cancelled: () -> Boolean, onMbps: (Double, Float) -> Unit): Double {
        val bytes = AtomicLong()
        val stop = AtomicBoolean(false)
        val errors = AtomicLong()
        val start = System.nanoTime()
        val workers = (1..streams).map {
            thread(isDaemon = true) {
                val buf = ByteArray(64 * 1024)
                while (!stop.get()) {
                    try {
                        if (upload) {
                            val size = 8 shl 20
                            val c = URI("$CF/__up").toURL().openConnection() as HttpURLConnection
                            c.doOutput = true; c.requestMethod = "POST"
                            c.connectTimeout = 8000; c.readTimeout = 15000
                            c.setRequestProperty("User-Agent", UA)
                            c.setRequestProperty("Content-Type", "application/octet-stream")
                            c.setFixedLengthStreamingMode(size)
                            c.outputStream.use { out ->
                                var sent = 0
                                while (sent < size && !stop.get()) {
                                    val n = minOf(buf.size, size - sent)
                                    out.write(buf, 0, n); sent += n; bytes.addAndGet(n.toLong())
                                }
                            }
                            if (!stop.get()) c.inputStream.use { s -> s.readBytes() }
                        } else {
                            val c = URI("$CF/__down?bytes=50000000").toURL().openConnection() as HttpURLConnection
                            c.connectTimeout = 8000; c.readTimeout = 15000; c.setRequestProperty("User-Agent", UA)
                            c.inputStream.use { s: InputStream ->
                                while (!stop.get()) {
                                    val n = s.read(buf)
                                    if (n < 0) break
                                    bytes.addAndGet(n.toLong())
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (errors.incrementAndGet() > 20) break
                        Thread.sleep(200)
                    }
                }
            }
        }
        var mbps = 0.0
        while (true) {
            Thread.sleep(250)
            val el = (System.nanoTime() - start) / 1e9
            mbps = bytes.get() * 8 / el / 1e6
            onMbps(mbps, (el / seconds).toFloat().coerceAtMost(1f))
            if (el >= seconds || cancelled() || workers.none { it.isAlive }) break
        }
        stop.set(true)
        if (bytes.get() == 0L) error(t("No se pudo conectar con el servidor de prueba (speed.cloudflare.com)", "Could not connect to the test server (speed.cloudflare.com)"))
        return mbps
    }

    // ---------- procesos (ping continuo, traceroute) ----------

    /** Lanza un comando y entrega cada línea. Devuelve el proceso para poder pararlo. */
    fun stream(cmd: List<String>, onLine: (String) -> Unit, onEnd: () -> Unit): Process {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        thread(isDaemon = true) {
            runCatching {
                p.inputStream.bufferedReader(OS.consoleCharset).useLines { lines -> lines.forEach(onLine) }
            }
            onEnd()
        }
        return p
    }

    fun continuousPingCmd(host: String): List<String> =
        if (OS.isWindows) listOf("ping", "-t", "-w", "2000", host) else listOf("ping", "-W", "2", host)

    fun tracerouteCmd(host: String): List<String> =
        if (OS.isWindows) listOf("tracert", "-d", "-w", "1000", "-h", "30", host)
        else listOf("traceroute", "-n", "-w", "1", "-m", "30", host)
}
