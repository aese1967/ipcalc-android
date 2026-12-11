package com.aese.ipcalc.desktop.l2

import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Agrega o quita una IP adicional en la tarjeta de red de Windows para poder entrar
 * a un equipo de otra subred. Pide permiso de administrador (ventana de UAC).
 * Se guarda solo en memoria (ActiveStore): desaparece al reiniciar el PC.
 */
object TempIp {

    /** Elige una IP libre en la /24 del equipo (empezando por .250 hacia abajo). */
    fun pickFree(deviceIp: String, used: Set<Int>): String? {
        val d = Frames.parseIp4(deviceIp) ?: return null
        val base = d and 0xffffff00.toInt()
        val candidates = (250 downTo 200) + (199 downTo 2)
        return candidates.map { base or it }.firstOrNull { it != d && it !in used }?.let { Frames.ip4(it) }
    }

    fun add(localIp: String, newIp: String, prefix: Int = 24): Result<String> {
        requireIp(localIp); requireIp(newIp)
        val mask = Frames.ip4(if (prefix == 0) 0 else -1 shl (32 - prefix))
        val script = """
            ${'$'}ErrorActionPreference = 'Stop'
            ${'$'}idx = (Get-NetIPAddress -AddressFamily IPv4 -IPAddress '$localIp').InterfaceIndex
            try {
                New-NetIPAddress -InterfaceIndex ${'$'}idx -IPAddress '$newIp' -PrefixLength $prefix -PolicyStore ActiveStore | Out-Null
            } catch {
                ${'$'}first = ${'$'}_.Exception.Message
                ${'$'}o = netsh interface ipv4 add address ${'$'}idx $newIp $mask store=active 2>&1
                if (${'$'}LASTEXITCODE -ne 0) { throw "${'$'}first / netsh: ${'$'}o" }
            }
        """.trimIndent()
        return elevated(script).map { "Se agregó $newIp/$prefix a la tarjeta de red" }
    }

    fun remove(ip: String): Result<String> {
        requireIp(ip)
        val script = """
            ${'$'}ErrorActionPreference = 'Stop'
            try {
                Remove-NetIPAddress -IPAddress '$ip' -Confirm:${'$'}false
            } catch {
                ${'$'}idx = (Get-NetIPAddress -AddressFamily IPv4 -IPAddress '$ip').InterfaceIndex
                netsh interface ipv4 delete address ${'$'}idx $ip store=active | Out-Null
            }
        """.trimIndent()
        return elevated(script).map { "Se quitó $ip" }
    }

    private fun requireIp(s: String) = require(Frames.parseIp4(s) != null) { "IP no válida: $s" }

    /** Ejecuta un script de PowerShell como administrador y devuelve su error, si lo hubo. */
    private fun elevated(script: String): Result<Unit> = runCatching {
        val errFile = File.createTempFile("ipcalc-", ".txt").apply { delete() }
        val inner = """
            try {
            $script
            exit 0
            } catch { ${'$'}_.ToString() | Out-File -Encoding utf8 '${errFile.absolutePath}'; exit 1 }
        """.trimIndent()
        val enc = Base64.getEncoder().encodeToString(inner.toByteArray(Charsets.UTF_16LE))
        val outer = "\$p = Start-Process powershell -Verb RunAs -WindowStyle Hidden -Wait -PassThru " +
            "-ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-EncodedCommand','$enc'; exit \$p.ExitCode"
        val proc = ProcessBuilder("powershell", "-NoProfile", "-Command", outer).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        if (!proc.waitFor(120, TimeUnit.SECONDS)) { proc.destroy(); error("Windows no respondió a tiempo") }
        val code = proc.exitValue()
        val err = errFile.takeIf { it.exists() }?.readText(Charsets.UTF_8)?.trim()?.removePrefix("﻿")
        errFile.delete()
        if (code != 0) {
            error(
                when {
                    err != null -> err
                    out.contains("cancel", true) -> "Cancelaste el permiso de administrador"
                    else -> out.trim().ifEmpty { "Código de salida $code" }
                }
            )
        }
    }
}
