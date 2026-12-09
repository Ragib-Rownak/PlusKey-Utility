package dev.spearhead.pluskey.backend.shizuku

import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileDescriptor
import java.util.concurrent.atomic.AtomicBoolean

interface InputReaderCallback {
    fun onKeyDown()
    fun onKeyUp()
    fun onSynDropped()
    fun onStaleEvent()
    fun onReadError(reason: String)
}

/**
 * Direct `/dev/input/eventN` reader using `android.system.Os.poll` with infinite timeout
 * and a self-pipe for immediate stop (AGENTS.md §3, §7).
 *
 * Hard rules enforced:
 * - Never grabs the device (`EVIOCGRAB`) or injects events.
 * - Never holds a wakelock or uses polling loops (blocks in kernel `poll()`).
 * - `stop()` unblocks `Os.poll` via self-pipe and returns only after the reader thread has ended.
 */
class InputReader(
    private val devicePath: String,
    private val callback: InputReaderCallback,
) {
    private val is64Bit: Boolean = Process.is64Bit()
    private val eventSize: Int = InputEventParser.eventSizeBytes(is64Bit)
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var readerThread: Thread? = null

    @Volatile
    private var wakeupWriteFd: FileDescriptor? = null

    val isRunning: Boolean
        get() {
            val t = readerThread
            return !stopped.get() && t != null && t.isAlive
        }

    fun start(): Result<Unit> {
        if (isRunning) return Result.success(Unit)
        stopped.set(false)

        val inputFd: FileDescriptor
        val pipeFds: Array<FileDescriptor>
        try {
            inputFd = Os.open(devicePath, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK, 0)
        } catch (e: ErrnoException) {
            return Result.failure(
                IllegalStateException("Cannot open $devicePath (${Os.strerror(e.errno)}).", e),
            )
        }

        try {
            pipeFds = Os.pipe()
        } catch (e: ErrnoException) {
            closeQuietly(inputFd)
            return Result.failure(
                IllegalStateException("Cannot create wakeup pipe (${Os.strerror(e.errno)}).", e),
            )
        }

        val wakeupReadFd = pipeFds[0]
        val writeFd = pipeFds[1]
        wakeupWriteFd = writeFd

        val thread = Thread({
            runPollLoop(inputFd, wakeupReadFd)
            closeQuietly(inputFd)
            closeQuietly(wakeupReadFd)
            closeQuietly(writeFd)
            if (wakeupWriteFd === writeFd) {
                wakeupWriteFd = null
            }
        }, "pluskey-input-reader")
        thread.isDaemon = true
        readerThread = thread
        thread.start()
        return Result.success(Unit)
    }

    /**
     * Signals the poll loop via self-pipe and waits until the reader thread terminates.
     */
    fun stop() {
        stopped.set(true)
        val writeFd = wakeupWriteFd
        if (writeFd != null && writeFd.valid()) {
            try {
                Os.write(writeFd, byteArrayOf(1), 0, 1)
            } catch (_: Exception) {
                // Pipe may already be closed
            }
        }
        val thread = readerThread
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(2_000L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        readerThread = null
    }

    private fun runPollLoop(
        inputFd: FileDescriptor,
        wakeupReadFd: FileDescriptor,
    ) {
        val buffer = ByteArray(eventSize * 16)
        val errorMask = (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)

        while (!stopped.get()) {
            val pollFds = arrayOf(
                StructPollfd().apply {
                    fd = inputFd
                    events = OsConstants.POLLIN.toShort()
                },
                StructPollfd().apply {
                    fd = wakeupReadFd
                    events = OsConstants.POLLIN.toShort()
                },
            )

            val rc = try {
                // Infinite timeout: kernel wakes thread only on hardware event or self-pipe stop.
                Os.poll(pollFds, -1)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EINTR) continue
                if (!stopped.get()) {
                    callback.onReadError("poll() failed: ${Os.strerror(e.errno)}")
                }
                return
            }

            if (stopped.get() || rc <= 0) {
                if (stopped.get()) return
                continue
            }

            if (pollFds[1].revents.toInt() != 0) {
                return
            }

            val revents = pollFds[0].revents.toInt()
            if ((revents and errorMask) != 0) {
                if (!stopped.get()) {
                    callback.onReadError("Input device disconnected (revents=0x${revents.toString(16)}).")
                }
                return
            }

            if ((revents and OsConstants.POLLIN) != 0) {
                if (!drainInput(inputFd, buffer)) {
                    return
                }
            }
        }
    }

    private fun drainInput(inputFd: FileDescriptor, buffer: ByteArray): Boolean {
        while (!stopped.get()) {
            val readBytes = try {
                Os.read(inputFd, buffer, 0, buffer.size)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EINTR) continue
                if (e.errno == OsConstants.EAGAIN) {
                    return true
                }
                if (!stopped.get()) {
                    callback.onReadError("read() failed: ${Os.strerror(e.errno)}")
                }
                return false
            }

            if (readBytes == 0) {
                if (!stopped.get()) {
                    callback.onReadError("Unexpected EOF on $devicePath.")
                }
                return false
            }

            val nowWallClockMs = System.currentTimeMillis()
            var offset = 0
            while (offset + eventSize <= readBytes) {
                when (InputEventParser.parse(buffer, offset, is64Bit, nowWallClockMs)) {
                    is ParsedRawInput.KeyDown -> callback.onKeyDown()
                    is ParsedRawInput.KeyUp -> callback.onKeyUp()
                    ParsedRawInput.SynDropped -> callback.onSynDropped()
                    is ParsedRawInput.Stale -> callback.onStaleEvent()
                    ParsedRawInput.Ignored -> Unit
                }
                offset += eventSize
            }
        }
        return false
    }

    private fun closeQuietly(fd: FileDescriptor?) {
        if (fd == null || !fd.valid()) return
        try {
            Os.close(fd)
        } catch (_: Exception) {
            // Ignore close errors during cleanup
        }
    }
}
