package com.aese.ipcalc.desktop.l2

import com.aese.ipcalc.core.t

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Funciones de wpcap.dll (Npcap) / libpcap usadas por la app. */
@Suppress("FunctionName")
interface PcapLib : Library {
    fun pcap_lib_version(): String
    fun pcap_findalldevs(alldevs: PointerByReference, errbuf: ByteArray): Int
    fun pcap_freealldevs(alldevs: Pointer)
    fun pcap_create(source: String, errbuf: ByteArray): Pointer?
    fun pcap_set_snaplen(p: Pointer, snaplen: Int): Int
    fun pcap_set_promisc(p: Pointer, promisc: Int): Int
    fun pcap_set_timeout(p: Pointer, ms: Int): Int
    fun pcap_set_immediate_mode(p: Pointer, on: Int): Int
    fun pcap_set_buffer_size(p: Pointer, size: Int): Int
    fun pcap_activate(p: Pointer): Int
    fun pcap_setnonblock(p: Pointer, nonblock: Int, errbuf: ByteArray): Int
    fun pcap_compile(p: Pointer, fp: Pointer, str: String, optimize: Int, netmask: Int): Int
    fun pcap_setfilter(p: Pointer, fp: Pointer): Int
    fun pcap_freecode(fp: Pointer)
    fun pcap_next_ex(p: Pointer, header: PointerByReference, data: PointerByReference): Int
    fun pcap_sendpacket(p: Pointer, buf: ByteArray, size: Int): Int
    fun pcap_geterr(p: Pointer): String
    fun pcap_statustostr(error: Int): String
    fun pcap_close(p: Pointer)
}

@Suppress("FunctionName")
private interface Kernel32Dll : Library {
    fun SetDllDirectoryW(path: WString): Boolean
}

/** Una tarjeta de red tal como la ve Npcap. */
data class CaptureDevice(
    val name: String,
    val description: String,
    val ipv4: String?,
    val prefix: Int?,
    val mac: String?,
    val isLoopback: Boolean,
    val isUp: Boolean,
) {
    val label: String get() = buildString {
        append(description.ifBlank { name })
        if (ipv4 != null) append(" — $ipv4/${prefix ?: 24}")
    }
}

class PcapException(msg: String) : Exception(msg)

object Pcap {
    const val NPCAP_URL = "https://npcap.com/#download"

    /** Tramas que interesan: ARP, broadcast, multicast (mDNS, LLDP, CDP…) y DHCP. */
    const val FILTER = "arp or rarp or ether broadcast or ether multicast or (udp and (port 67 or port 68))"

    @Volatile
    private var loaded = false
    @Volatile
    private var cached: PcapLib? = null

    private val lib: PcapLib?
        @Synchronized get() {
            if (!loaded) { cached = load(); loaded = true }
            return cached
        }

    /** Vuelve a buscar Npcap (por si se acaba de instalar). */
    @Synchronized
    fun reload(): Boolean {
        if (cached == null) loaded = false
        return lib != null
    }

    @Volatile
    var loadError: String? = null
        private set

    val isAvailable: Boolean get() = lib != null

    private fun load(): PcapLib? {
        val names = mutableListOf<String>()
        if (Platform.isWindows()) {
            val dir = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\Npcap")
            // wpcap.dll necesita Packet.dll de la misma carpeta
            runCatching { Native.load("kernel32", Kernel32Dll::class.java).SetDllDirectoryW(WString(dir.absolutePath)) }
            if (File(dir, "wpcap.dll").exists()) names += File(dir, "wpcap.dll").absolutePath
            names += "wpcap"
        } else {
            names += listOf("pcap", "libpcap.so.1", "libpcap.so.0.8")
        }
        var last: Throwable? = null
        for (n in names) {
            try {
                val l = Native.load(n, PcapLib::class.java)
                l.pcap_lib_version()
                return l
            } catch (t: Throwable) {
                last = t
            }
        }
        loadError = if (Platform.isWindows()) t("Npcap no está instalado", "Npcap is not installed") else t("libpcap no está instalado (${last?.message})", "libpcap is not installed (${last?.message})")
        return null
    }

    fun version(): String? = lib?.let { runCatching { it.pcap_lib_version() }.getOrNull() }

    private fun require(): PcapLib = lib ?: throw PcapException(loadError ?: t("Npcap no está instalado", "Npcap is not installed"))

    /** Lista de tarjetas. Las que tienen IPv4 y no son loopback van primero. */
    fun devices(): List<CaptureDevice> {
        val l = require()
        val err = ByteArray(512)
        val ref = PointerByReference()
        if (l.pcap_findalldevs(ref, err) != 0) throw PcapException(cstr(err))
        val head = ref.value ?: return emptyList()
        val ps = Native.POINTER_SIZE
        val out = mutableListOf<CaptureDevice>()
        try {
            var p: Pointer? = head
            while (p != null) {
                val name = p.getPointer(ps.toLong())?.getString(0) ?: ""
                val desc = p.getPointer(2L * ps)?.getString(0) ?: ""
                val flags = p.getInt(4L * ps)
                var ip: String? = null
                var prefix: Int? = null
                var a = p.getPointer(3L * ps)
                while (a != null) {
                    val sa = a.getPointer(ps.toLong())
                    if (sa != null && family(sa) == 2) {
                        val b = sa.getByteArray(4, 4)
                        if (ip == null) {
                            ip = Frames.ip4(b, 0)
                            prefix = a.getPointer(2L * ps)?.let { nm -> Integer.bitCount(Frames.i32(nm.getByteArray(4, 4), 0)) }
                        }
                    }
                    a = a.getPointer(0)
                }
                val loop = flags and 1 != 0 || name.contains("loopback", true) || desc.contains("loopback", true)
                // PCAP_IF_UP = 2 (desde libpcap 1.6); si la librería no lo informa, se asume activa
                val up = flags and 2 != 0 || flags == 0
                out += CaptureDevice(name, desc, ip, prefix, ip?.let { macOf(it) } ?: macOfName(name), loop, up)
                p = p.getPointer(0)
            }
        } finally {
            l.pcap_freealldevs(head)
        }
        return out.sortedWith(compareBy({ it.ipv4 == null }, { it.isLoopback }, { !it.isUp }))
    }

    private fun family(sa: Pointer): Int = if (Platform.isMac()) sa.getByte(1).toInt() and 0xff else sa.getShort(0).toInt() and 0xffff

    private fun macOf(ip: String): String? = runCatching {
        NetworkInterface.getByInetAddress(InetAddress.getByName(ip))?.hardwareAddress?.toMac()
    }.getOrNull()

    private fun macOfName(name: String): String? = runCatching { NetworkInterface.getByName(name)?.hardwareAddress?.toMac() }.getOrNull()

    private fun ByteArray.toMac(): String? = takeIf { it.size == 6 }?.joinToString(":") { "%02x".format(it.toInt() and 0xff) }

    /** Todas las MAC de este PC (para no listarse a sí mismo como "otro equipo"). */
    fun ownMacs(): Set<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().mapNotNull { it.hardwareAddress?.toMac() }.toSet()
    }.getOrDefault(emptySet())

    fun ownIps(): Set<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>().map { it.hostAddress }.toSet()
    }.getOrDefault(emptySet())

    /** Abre una tarjeta. [filter] null = sin filtro (para enviar). */
    fun open(device: String, filter: String?, promisc: Boolean): Handle {
        val l = require()
        val err = ByteArray(512)
        val p = l.pcap_create(device, err) ?: throw PcapException(cstr(err))
        try {
            l.pcap_set_snaplen(p, 2048)
            l.pcap_set_promisc(p, if (promisc) 1 else 0)
            l.pcap_set_timeout(p, 50)
            runCatching { l.pcap_set_immediate_mode(p, 1) }
            l.pcap_set_buffer_size(p, 8 shl 20)
            val rc = l.pcap_activate(p)
            if (rc < 0) {
                val msg = l.pcap_geterr(p).ifBlank { l.pcap_statustostr(rc) }
                throw PcapException(friendly(msg, rc))
            }
            if (filter != null) {
                val fp = Memory(16)
                fp.clear()
                if (l.pcap_compile(p, fp, filter, 1, -1) != 0) throw PcapException("Filtro: " + l.pcap_geterr(p))
                val ok = l.pcap_setfilter(p, fp)
                l.pcap_freecode(fp)
                if (ok != 0) throw PcapException("Filtro: " + l.pcap_geterr(p))
            }
            l.pcap_setnonblock(p, 1, err)
            return Handle(l, p)
        } catch (e: Exception) {
            l.pcap_close(p)
            throw e
        }
    }

    private fun friendly(msg: String, rc: Int): String = when {
        rc == -8 || msg.contains("permission", true) || msg.contains("access", true) || msg.contains("denied", true) ->
            t("Sin permiso para usar la tarjeta. Abre el programa como administrador (clic derecho › Ejecutar como administrador) ", "No permission to use the adapter. Run the program as administrator (right click › Run as administrator) ") +
                t("o reinstala Npcap sin la opción \"Restrict Npcap driver's access to Administrators only\". ($msg)", "or reinstall Npcap without the option \"Restrict Npcap driver's access to Administrators only\". ($msg)")
        else -> msg
    }

    private fun cstr(b: ByteArray) = String(b, 0, b.indexOf(0).let { if (it < 0) b.size else it }).trim()

    class Handle internal constructor(private val l: PcapLib, private val p: Pointer) : AutoCloseable {
        private val hdr = PointerByReference()
        private val data = PointerByReference()
        private val capOffset = 2L * NativeLong.SIZE // después de struct timeval
        @Volatile private var closed = false

        /** Devuelve la siguiente trama, o null si no hay ninguna ahora mismo. */
        @Synchronized
        fun next(): ByteArray? {
            if (closed) return null
            val rc = l.pcap_next_ex(p, hdr, data)
            if (rc == 1) {
                val h = hdr.value ?: return null
                val len = h.getInt(capOffset)
                if (len <= 0 || len > 65535) return null
                return data.value?.getByteArray(0, len)
            }
            if (rc < 0 && rc != -2) throw PcapException(l.pcap_geterr(p))
            return null
        }

        @Synchronized
        fun send(frame: ByteArray) {
            if (closed) return
            if (l.pcap_sendpacket(p, frame, frame.size) != 0) throw PcapException(t("No se pudo enviar: ", "Could not send: ") + l.pcap_geterr(p))
        }

        @Synchronized
        override fun close() {
            if (closed) return
            closed = true
            l.pcap_close(p)
        }
    }
}
