package com.aese.ipcalc.desktop

import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.io.File
import java.util.Properties

/**
 * Equipos ya vistos (por MAC), guardados entre sesiones, para avisar cuando aparece uno nuevo.
 * Archivo: %APPDATA%\PingScout by SouthDevs\equipos-conocidos.properties
 */
object KnownDevices {
    private val file: File by lazy {
        val base = System.getenv("APPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"))
        File(base, "PingScout by SouthDevs").apply { mkdirs() }.resolve("equipos-conocidos.properties")
    }
    private val props = Properties()
    private var loaded = false

    @Synchronized
    private fun ensure() {
        if (loaded) return
        loaded = true
        runCatching { if (file.exists()) file.inputStream().use { props.load(it) } }
    }

    @Synchronized
    fun isEmpty(): Boolean { ensure(); return props.isEmpty }

    @Synchronized
    fun isKnown(mac: String): Boolean { ensure(); return props.containsKey(mac.lowercase()) }

    @Synchronized
    fun count(): Int { ensure(); return props.size }

    /** Guarda los equipos como conocidos. [label] = IP o nombre, para referencia. */
    @Synchronized
    fun addAll(items: Map<String, String>) {
        ensure()
        var changed = false
        items.forEach { (mac, label) ->
            val k = mac.lowercase()
            if (!props.containsKey(k)) { props[k] = label; changed = true }
        }
        if (changed) save()
    }

    @Synchronized
    fun clear() {
        ensure(); props.clear(); save()
    }

    private fun save() {
        runCatching { file.outputStream().use { props.store(it, "PingScout by SouthDevs - equipos conocidos (MAC=IP o nombre)") } }
    }
}

/**
 * Nombres que el usuario le pone a sus equipos ("Impresora oficina"), por MAC.
 * Archivo: %APPDATA%\PingScout by SouthDevs\nombres.properties
 */
object DeviceNames {
    private val file: File by lazy {
        val base = System.getenv("APPDATA")?.let { File(it) } ?: File(System.getProperty("user.home"))
        File(base, "PingScout by SouthDevs").apply { mkdirs() }.resolve("nombres.properties")
    }

    /** MAC (minúsculas) → nombre. Es estado de Compose: la interfaz se actualiza sola. */
    val names = androidx.compose.runtime.mutableStateMapOf<String, String>().apply {
        runCatching {
            if (file.exists()) {
                val p = Properties()
                file.reader(Charsets.UTF_8).use { p.load(it) }
                p.forEach { (k, v) -> put(k.toString(), v.toString()) }
            }
        }
    }

    fun of(mac: String): String? = names[mac.lowercase()]

    fun set(mac: String, name: String) {
        val k = mac.lowercase()
        if (name.isBlank()) names.remove(k) else names[k] = name.trim()
        runCatching {
            val p = Properties()
            names.forEach { (m, n) -> p[m] = n }
            file.writer(Charsets.UTF_8).use { p.store(it, "PingScout by SouthDevs - nombres de equipos (MAC=nombre)") }
        }
    }
}

/** Aviso de Windows (notificación junto al reloj). */
object DesktopNotifier {
    private var icon: TrayIcon? = null

    @Synchronized
    fun notify(title: String, text: String) {
        runCatching {
            if (!SystemTray.isSupported()) return
            val ti = icon ?: run {
                val img = Toolkit.getDefaultToolkit().getImage(DesktopNotifier::class.java.getResource("/icon.png"))
                TrayIcon(img, "PingScout").apply { isImageAutoSize = true; SystemTray.getSystemTray().add(this) }.also { icon = it }
            }
            ti.displayMessage(title, text, TrayIcon.MessageType.INFO)
        }
    }

    fun dispose() {
        runCatching { icon?.let { SystemTray.getSystemTray().remove(it) } }
        icon = null
    }
}
