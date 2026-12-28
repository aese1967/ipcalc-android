package com.aese.ipcalc.desktop.l2

import com.aese.ipcalc.core.t

import java.io.File
import java.util.Base64
import java.util.Properties
import java.util.concurrent.TimeUnit

/**
 * Agrega IPs extra a la tarjeta de red de Windows para poder entrar a equipos de otra subred,
 * sin perder internet, y deja todo como estaba al terminar.
 *
 * Windows no permite IPs manuales mientras la tarjeta usa DHCP: al agregar una, desactiva el DHCP
 * y se pierden la puerta de enlace y los DNS (sin internet). Por eso, antes de tocar nada, se guarda
 * la configuración en un archivo; si la tarjeta usaba DHCP se fija la misma IP, máscara, puerta de
 * enlace y DNS de forma manual, y al restaurar se vuelve a DHCP. El archivo sobrevive a un cierre
 * inesperado o a un reinicio, así la app puede ofrecer restaurar la próxima vez que se abra.
 */
object TempIp {

    /** Configuración original de la tarjeta, guardada antes del primer cambio. */
    data class Saved(
        val index: Int,
        val alias: String,
        val wasDhcp: Boolean,
        val ip: String,
        val prefix: Int,
        val gateway: String?,
        val dns: List<String>,
        val dnsWasDhcp: Boolean,
        val added: List<String>,
    )

    private val stateFile: File by lazy {
        val base = System.getenv("APPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"))
        File(base, "PingScout by SouthDevs").apply { mkdirs() }.resolve("red-original.properties")
    }

    fun saved(): Saved? = runCatching {
        if (!stateFile.exists()) return null
        val p = Properties().apply { stateFile.inputStream().use { load(it) } }
        Saved(
            p.getProperty("index").toInt(),
            p.getProperty("alias", ""),
            p.getProperty("wasDhcp").toBoolean(),
            p.getProperty("ip"),
            p.getProperty("prefix").toInt(),
            p.getProperty("gateway")?.takeIf { it.isNotBlank() },
            p.getProperty("dns", "").split(' ').filter { it.isNotBlank() },
            p.getProperty("dnsWasDhcp", "true").toBoolean(),
            p.getProperty("added", "").split(' ').filter { it.isNotBlank() },
        )
    }.getOrNull()

    private fun save(s: Saved) {
        val p = Properties()
        p["index"] = s.index.toString(); p["alias"] = s.alias; p["wasDhcp"] = s.wasDhcp.toString()
        p["ip"] = s.ip; p["prefix"] = s.prefix.toString(); p["gateway"] = s.gateway ?: ""
        p["dns"] = s.dns.joinToString(" "); p["dnsWasDhcp"] = s.dnsWasDhcp.toString(); p["added"] = s.added.joinToString(" ")
        stateFile.outputStream().use { p.store(it, "PingScout by SouthDevs - configuracion de red original") }
    }

    /** Elige una IP libre en la /24 del equipo (empezando por .250 hacia abajo). */
    fun pickFree(deviceIp: String, used: Set<Int>): String? {
        val d = Frames.parseIp4(deviceIp) ?: return null
        val base = d and 0xffffff00.toInt()
        val candidates = (250 downTo 200) + (199 downTo 2)
        return candidates.map { base or it }.firstOrNull { it != d && it !in used }?.let { Frames.ip4(it) }
    }

    /** Lee (sin permisos de administrador) cómo está configurada la tarjeta que tiene [localIp]. */
    private fun readCurrent(localIp: String): Saved {
        val script = """
            ${'$'}a = Get-NetIPAddress -AddressFamily IPv4 -IPAddress '$localIp' -ErrorAction Stop | Select-Object -First 1
            ${'$'}i = ${'$'}a.InterfaceIndex
            ${'$'}if = Get-NetIPInterface -InterfaceIndex ${'$'}i -AddressFamily IPv4
            ${'$'}gw = (Get-NetRoute -InterfaceIndex ${'$'}i -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Sort-Object RouteMetric | Select-Object -First 1).NextHop
            ${'$'}dns = (Get-DnsClientServerAddress -InterfaceIndex ${'$'}i -AddressFamily IPv4).ServerAddresses -join ' '
            ${'$'}reg = Get-ItemProperty "HKLM:\SYSTEM\CurrentControlSet\Services\Tcpip\Parameters\Interfaces\${'$'}((Get-NetAdapter -InterfaceIndex ${'$'}i -ErrorAction SilentlyContinue).InterfaceGuid)" -ErrorAction SilentlyContinue
            ${'$'}dnsDhcp = [string]::IsNullOrWhiteSpace(${'$'}reg.NameServer)
            "index=${'$'}i"
            "alias=${'$'}(${'$'}a.InterfaceAlias)"
            "dhcp=${'$'}(${'$'}if.Dhcp)"
            "prefix=${'$'}(${'$'}a.PrefixLength)"
            "gateway=${'$'}gw"
            "dns=${'$'}dns"
            "dnsdhcp=${'$'}dnsDhcp"
        """.trimIndent()
        val out = runPs(script, elevated = false).getOrThrow()
        val m = out.lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it).trim() to l.substring(it + 1).trim() } }.toMap()
        return Saved(
            index = m["index"]?.toIntOrNull() ?: error(t("No se encontró la tarjeta con la IP $localIp", "No adapter was found with the IP $localIp")),
            alias = m["alias"] ?: "",
            wasDhcp = m["dhcp"].equals("Enabled", true),
            ip = localIp,
            prefix = m["prefix"]?.toIntOrNull() ?: 24,
            gateway = m["gateway"]?.takeIf { Frames.parseIp4(it) != null && it != "0.0.0.0" },
            dns = m["dns"].orEmpty().split(' ').filter { Frames.parseIp4(it) != null },
            dnsWasDhcp = m["dnsdhcp"]?.equals("True", true) ?: true,
            added = emptyList(),
        )
    }

    fun add(localIp: String, newIp: String, prefix: Int = 24): Result<String> = runCatching {
        requireIp(localIp); requireIp(newIp)
        val first = saved() == null
        val s = saved() ?: readCurrent(localIp).also { save(it) }
        val sb = StringBuilder("${'$'}ErrorActionPreference = 'Stop'\n${'$'}i = ${s.index}\n")
        if (first && s.wasDhcp) {
            // Fijar la configuración actual a mano para no perder internet al desactivarse el DHCP
            sb.append(
                """
                Set-NetIPInterface -InterfaceIndex ${'$'}i -Dhcp Disabled
                Get-NetIPAddress -InterfaceIndex ${'$'}i -AddressFamily IPv4 -ErrorAction SilentlyContinue | Remove-NetIPAddress -Confirm:${'$'}false -ErrorAction SilentlyContinue
                Get-NetRoute -InterfaceIndex ${'$'}i -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Remove-NetRoute -Confirm:${'$'}false -ErrorAction SilentlyContinue
                New-NetIPAddress -InterfaceIndex ${'$'}i -IPAddress '${s.ip}' -PrefixLength ${s.prefix}${s.gateway?.let { " -DefaultGateway '$it'" } ?: ""} | Out-Null
                """.trimIndent() + "\n"
            )
            if (s.dns.isNotEmpty()) sb.append("Set-DnsClientServerAddress -InterfaceIndex \$i -ServerAddresses ${s.dns.joinToString(",") { "'$it'" }}\n")
        }
        sb.append("New-NetIPAddress -InterfaceIndex \$i -IPAddress '$newIp' -PrefixLength $prefix | Out-Null\n")
        // Comprobación final: la puerta de enlace tiene que seguir ahí
        s.gateway?.let {
            sb.append(
                "if (-not (Get-NetRoute -InterfaceIndex \$i -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue)) " +
                    "{ New-NetRoute -InterfaceIndex \$i -DestinationPrefix '0.0.0.0/0' -NextHop '$it' | Out-Null }\n"
            )
        }
        runPs(sb.toString(), elevated = true).getOrElse { e ->
            if (first) runCatching { stateFile.delete() }
            throw e
        }
        save(s.copy(added = (s.added + newIp).distinct()))
        t("Se agregó $newIp a tu tarjeta de red sin quitar tu IP ${s.ip}", "$newIp was added to your network adapter without removing your IP ${s.ip}")
    }

    /** Quita las IPs extra y deja la tarjeta como estaba (vuelve a DHCP si lo usaba). */
    fun restore(): Result<String> = runCatching {
        val s = saved() ?: return@runCatching t("Tu red ya estaba como al principio", "Your network was already as it was at the start")
        val sb = StringBuilder("${'$'}i = ${s.index}\n")
        s.added.forEach { sb.append("Remove-NetIPAddress -InterfaceIndex \$i -IPAddress '$it' -Confirm:\$false -ErrorAction SilentlyContinue\n") }
        if (s.wasDhcp) {
            sb.append(
                """
                Get-NetIPAddress -InterfaceIndex ${'$'}i -AddressFamily IPv4 -ErrorAction SilentlyContinue | Remove-NetIPAddress -Confirm:${'$'}false -ErrorAction SilentlyContinue
                Get-NetRoute -InterfaceIndex ${'$'}i -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Remove-NetRoute -Confirm:${'$'}false -ErrorAction SilentlyContinue
                Set-NetIPInterface -InterfaceIndex ${'$'}i -Dhcp Enabled -ErrorAction Stop
                """.trimIndent() + "\n"
            )
            if (s.dnsWasDhcp) sb.append("Set-DnsClientServerAddress -InterfaceIndex \$i -ResetServerAddresses\n")
            sb.append("ipconfig /renew \"${s.alias.replace("\"", "")}\" | Out-Null\n")
        }
        runPs(sb.toString(), elevated = true).getOrThrow()
        stateFile.delete()
        if (s.wasDhcp) t("Tu red volvió a DHCP (automático) como estaba", "Your network is back on DHCP (automatic) as it was") else t("Se quitaron las IPs extra", "The extra IPs were removed")
    }

    private fun requireIp(s: String) = require(Frames.parseIp4(s) != null) { t("IP no válida: $s", "Invalid IP: $s") }

    /** Ejecuta PowerShell; con [elevated] pide permiso de administrador (UAC). Devuelve la salida. */
    internal fun runPs(script: String, elevated: Boolean): Result<String> = runCatching {
        if (!elevated) {
            val enc = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
            val proc = ProcessBuilder("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-EncodedCommand", enc)
                .redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            if (!proc.waitFor(60, TimeUnit.SECONDS)) { proc.destroy(); error(t("Windows no respondió a tiempo", "Windows did not respond in time")) }
            if (proc.exitValue() != 0) error(out.trim().ifEmpty { t("Error al leer la configuración de red", "Error reading the network settings") })
            return@runCatching out
        }
        val errFile = File.createTempFile("ipcalc-", ".txt").apply { delete() }
        val inner = "try {\n$script\nexit 0\n} catch { \$_.ToString() | Out-File -Encoding utf8 '${errFile.absolutePath}'; exit 1 }"
        val enc = Base64.getEncoder().encodeToString(inner.toByteArray(Charsets.UTF_16LE))
        val outer = "\$p = Start-Process powershell -Verb RunAs -WindowStyle Hidden -Wait -PassThru " +
            "-ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-EncodedCommand','$enc'; exit \$p.ExitCode"
        val proc = ProcessBuilder("powershell", "-NoProfile", "-Command", outer).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        if (!proc.waitFor(180, TimeUnit.SECONDS)) { proc.destroy(); error(t("Windows no respondió a tiempo", "Windows did not respond in time")) }
        val code = proc.exitValue()
        val err = errFile.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim()?.removePrefix("﻿")
        errFile.delete()
        if (code != 0) {
            error(
                when {
                    err != null -> err
                    out.contains("cancel", true) -> t("Cancelaste el permiso de administrador", "You cancelled the administrator prompt")
                    else -> out.trim().ifEmpty { t("Código de salida $code", "Exit code $code") }
                }
            )
        }
        out
    }
}
