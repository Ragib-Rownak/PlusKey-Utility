package dev.spearhead.pluskey.backend.shizuku

import java.io.File

/**
 * Finds older copies of the listener process that still hold the single-instance lock.
 *
 * An old copy is left behind when the Shizuku server restarts (it forgets its daemon
 * user services) or when the app process is killed while a bind is in flight. Shizuku
 * then starts a fresh listener, which must replace the old copy instead of giving up.
 *
 * Only processes with the exact same process name AND the same UID are returned, so a
 * listener can never select any other process. Pure JVM logic, unit-tested with a fake
 * /proc tree.
 */
internal object StaleListenerReaper {

    fun findStalePids(
        procRoot: File,
        processName: String,
        selfPid: Int,
        selfUid: Int,
    ): List<Int> {
        val entries = procRoot.listFiles() ?: return emptyList()
        return entries.mapNotNull { dir ->
            val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
            if (pid == selfPid) return@mapNotNull null
            if (readProcessName(dir) != processName) return@mapNotNull null
            if (readRealUid(dir) != selfUid) return@mapNotNull null
            pid
        }.sorted()
    }

    /** First NUL-terminated part of /proc/<pid>/cmdline. */
    private fun readProcessName(dir: File): String? = runCatching {
        val bytes = File(dir, "cmdline").readBytes()
        val end = bytes.indexOf(0.toByte()).let { if (it < 0) bytes.size else it }
        String(bytes, 0, end, Charsets.UTF_8)
    }.getOrNull()

    /** Real UID from the "Uid:" line of /proc/<pid>/status. */
    private fun readRealUid(dir: File): Int? = runCatching {
        File(dir, "status").useLines { lines ->
            lines.firstOrNull { it.startsWith("Uid:") }
                ?.substringAfter("Uid:")
                ?.trim()
                ?.split(Regex("\\s+"))
                ?.firstOrNull()
                ?.toIntOrNull()
        }
    }.getOrNull()
}
