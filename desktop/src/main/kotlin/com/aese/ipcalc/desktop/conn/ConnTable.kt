package com.aese.ipcalc.desktop.conn

import com.aese.ipcalc.core.t
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference

/** Lee las tablas de conexiones de Windows (iphlpapi.dll), como TCPView, sin permisos de administrador. */
object ConnTable {

    @Suppress("FunctionName")
    private interface IpHlpApi : Library {
        fun GetExtendedTcpTable(table: Pointer?, size: IntByReference, order: Boolean, af: Int, tableClass: Int, reserved: Int): Int
        fun GetExtendedUdpTable(table: Pointer?, size: IntByReference, order: Boolean, af: Int, tableClass: Int, reserved: Int): Int
    }

    private val lib: IpHlpApi by lazy { Native.load("iphlpapi", IpHlpApi::class.java) }

    private const val AF_INET = 2
    private const val AF_INET6 = 23
    private const val TCP_TABLE_OWNER_PID_ALL = 5
    private const val UDP_TABLE_OWNER_PID = 1
    private const val ERROR_INSUFFICIENT_BUFFER = 122

    private fun read(tcp: Boolean, af: Int): ByteArray {
        val size = IntByReference(0)
        repeat(4) {
            val mem = if (size.value > 0) Memory(size.value.toLong() + 4096) else null
            if (mem != null) size.value = mem.size().toInt()
            val rc = if (tcp) lib.GetExtendedTcpTable(mem, size, true, af, TCP_TABLE_OWNER_PID_ALL, 0)
            else lib.GetExtendedUdpTable(mem, size, true, af, UDP_TABLE_OWNER_PID, 0)
            when {
                rc == 0 && mem != null -> return mem.getByteArray(0, size.value)
                rc == ERROR_INSUFFICIENT_BUFFER || (rc == 0 && mem == null) -> Unit
                else -> error(t("Windows devolvió el error $rc al leer las conexiones", "Windows returned error $rc reading connections"))
            }
        }
        error(t("La tabla de conexiones cambia demasiado rápido", "The connection table changes too fast"))
    }

    fun all(includeUdp: Boolean = true): List<ConnCore.Conn> {
        val out = ArrayList<ConnCore.Conn>()
        out += ConnCore.parseTcp4(read(true, AF_INET))
        out += runCatching { ConnCore.parseTcp6(read(true, AF_INET6)) }.getOrDefault(emptyList())
        if (includeUdp) {
            out += runCatching { ConnCore.parseUdp4(read(false, AF_INET)) }.getOrDefault(emptyList())
            out += runCatching { ConnCore.parseUdp6(read(false, AF_INET6)) }.getOrDefault(emptyList())
        }
        return out
    }

    data class ProcInfo(val pid: Int, val name: String, val path: String?)

    private val cache = HashMap<Int, ProcInfo>()
    private var tasklistAt = 0L
    private var tasklist: Map<Int, String> = emptyMap()

    /** Nombre y ruta del programa dueño de cada PID (los del sistema pueden no tener ruta). */
    @Synchronized
    fun process(pid: Int): ProcInfo {
        cache[pid]?.let { return it }
        val info = when (pid) {
            0 -> ProcInfo(0, t("Sistema (inactivo)", "System Idle"), null)
            4 -> ProcInfo(4, "System", null)
            else -> {
                val path = ProcessHandle.of(pid.toLong()).flatMap { it.info().command() }.orElse(null)
                if (path != null) ProcInfo(pid, path.substringAfterLast('\\').substringAfterLast('/'), path)
                else ProcInfo(pid, fromTasklist(pid) ?: "PID $pid", null)
            }
        }
        if (cache.size > 2000) cache.clear()
        cache[pid] = info
        return info
    }

    /** Los procesos de otros usuarios o protegidos no muestran ruta: su nombre se toma de "tasklist". */
    private fun fromTasklist(pid: Int): String? {
        if (System.currentTimeMillis() - tasklistAt > 5000 || pid !in tasklist) {
            tasklistAt = System.currentTimeMillis()
            tasklist = runCatching {
                val p = ProcessBuilder("tasklist", "/fo", "csv", "/nh").redirectErrorStream(true).start()
                val lines = p.inputStream.bufferedReader(com.aese.ipcalc.scan.OS.consoleCharset).readLines()
                p.waitFor()
                lines.mapNotNull { l ->
                    val f = Regex("\"([^\"]*)\"").findAll(l).map { it.groupValues[1] }.toList()
                    val id = f.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                    id to f[0]
                }.toMap()
            }.getOrDefault(emptyMap())
        }
        return tasklist[pid]
    }

    /** Para las capturas de pantalla: nombres de programa de ejemplo. */
    @Synchronized
    internal fun putDemo(info: ProcInfo) { cache[info.pid] = info }

    /** Sin bloquear: lo ya conocido o "PID n" (para la interfaz). */
    @Synchronized
    fun cached(pid: Int): ProcInfo = cache[pid] ?: ProcInfo(pid, "PID $pid", null)

    /** Olvida los PID que ya no existen (Windows los reutiliza). */
    @Synchronized
    fun forgetDead(alive: Set<Int>) { cache.keys.retainAll(alive) }
}
