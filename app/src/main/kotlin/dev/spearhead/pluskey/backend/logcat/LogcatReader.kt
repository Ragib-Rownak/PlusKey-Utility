package dev.spearhead.pluskey.backend.logcat

import android.os.SystemClock
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Blocking I/O logcat child-process reader (AGENTS.md §3, §8.3).
 *
 * - Runs [LogcatLineParser.LOGCAT_COMMAND] as an argument list (never sh -c).
 * - Blocks on BufferedReader.readLine(); no polling loops or wakelocks.
 * - [stop] destroys the child process and waits for the reader thread to exit before returning.
 */
class LogcatReader(
    private val onLine: (line: String, startEpochMs: Long, startUptimeMs: Long) -> Unit,
    private val onUnexpectedExit: (reason: String) -> Unit,
) {
    private val stopping = AtomicBoolean(false)

    @Volatile
    private var process: Process? = null

    @Volatile
    private var readerThread: Thread? = null

    val isRunning: Boolean
        get() = !stopping.get() && readerThread?.isAlive == true

    fun start(): Boolean {
        if (readerThread?.isAlive == true) return true
        stopping.set(false)

        val startEpochMs = System.currentTimeMillis()
        val startUptimeMs = SystemClock.uptimeMillis()

        val proc = try {
            ProcessBuilder(LogcatLineParser.LOGCAT_COMMAND)
                .redirectErrorStream(false)
                .start()
        } catch (e: IOException) {
            onUnexpectedExit("Could not start logcat process: ${e.message ?: "I/O error"}.")
            return false
        } catch (e: SecurityException) {
            onUnexpectedExit("Blocked from starting logcat process: ${e.message ?: "permission denied"}.")
            return false
        }

        process = proc

        // Drain stderr on a tiny daemon thread so the child process can never block on a full pipe.
        Thread(
            {
                runCatching {
                    proc.errorStream.bufferedReader().use { err ->
                        while (err.readLine() != null) {
                            // Intentionally discarded — never log or store raw logcat output.
                        }
                    }
                }
            },
            "pluskey-logcat-stderr",
        ).apply {
            isDaemon = true
            start()
        }

        val thread = Thread(
            {
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                        while (!stopping.get()) {
                            val line = reader.readLine() ?: break
                            if (stopping.get()) break
                            onLine(line, startEpochMs, startUptimeMs)
                        }
                    }
                } catch (_: IOException) {
                    // Expected when stop() destroys the process and closes stdout.
                } finally {
                    val exitCode = runCatching {
                        if (proc.waitFor(500L, TimeUnit.MILLISECONDS)) {
                            proc.exitValue()
                        } else {
                            proc.destroyForcibly()
                            -1
                        }
                    }.getOrDefault(-1)

                    if (!stopping.get()) {
                        val reason = if (exitCode == 0) {
                            "Logcat reader ended unexpectedly."
                        } else {
                            "Logcat reader exited (code $exitCode)."
                        }
                        onUnexpectedExit(reason)
                    }
                }
            },
            "pluskey-logcat-reader",
        ).apply {
            isDaemon = true
            start()
        }

        readerThread = thread
        return true
    }

    fun stop() {
        stopping.set(true)
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.destroy() }
            val exited = runCatching { proc.waitFor(500L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!exited) {
                runCatching { proc.destroyForcibly() }
                runCatching { proc.waitFor(500L, TimeUnit.MILLISECONDS) }
            }
        }
        val thread = readerThread
        readerThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(1_500L) }
        }
    }
}
