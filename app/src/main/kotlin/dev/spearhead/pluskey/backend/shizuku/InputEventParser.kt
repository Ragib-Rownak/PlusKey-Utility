package dev.spearhead.pluskey.backend.shizuku

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

sealed interface ParsedRawInput {
    data class KeyDown(val eventWallClockMs: Long) : ParsedRawInput
    data class KeyUp(val eventWallClockMs: Long) : ParsedRawInput
    data object SynDropped : ParsedRawInput
    data class Stale(val eventWallClockMs: Long, val deltaMs: Long) : ParsedRawInput
    data object Ignored : ParsedRawInput
}

/**
 * Pure binary parser for Linux `struct input_event` (AGENTS.md §7):
 * - 24 bytes on 64-bit (`arm64-v8a`): 8B tv_sec, 8B tv_usec, 2B type, 2B code, 4B value.
 * - 16 bytes on 32-bit: 4B tv_sec, 4B tv_usec, 2B type, 2B code, 4B value.
 * - Accepts only type=EV_KEY (0x0001), code=0x02df (735), value 1 (Down) or 0 (Up);
 *   ignores value 2 (repeat).
 * - Reports SYN_DROPPED (type=0x0000, code=0x0003) so the engine resets.
 * - Discards events whose wall-clock timestamp differs from [nowWallClockMs] by > 2 s.
 */
object InputEventParser {

    const val EVENT_SIZE_64 = 24
    const val EVENT_SIZE_32 = 16

    const val EV_SYN = 0x0000
    const val SYN_DROPPED = 0x0003
    const val EV_KEY = 0x0001
    const val PLUS_KEY_CODE = 0x02DF // 735
    const val VALUE_UP = 0
    const val VALUE_DOWN = 1
    const val VALUE_REPEAT = 2

    const val MAX_STALE_DELTA_MS = 2_000L

    fun eventSizeBytes(is64Bit: Boolean): Int =
        if (is64Bit) EVENT_SIZE_64 else EVENT_SIZE_32

    fun parse(
        bytes: ByteArray,
        offset: Int,
        is64Bit: Boolean,
        nowWallClockMs: Long,
        byteOrder: ByteOrder = ByteOrder.nativeOrder(),
    ): ParsedRawInput {
        val size = eventSizeBytes(is64Bit)
        if (offset < 0 || offset + size > bytes.size) {
            return ParsedRawInput.Ignored
        }

        val buffer = ByteBuffer.wrap(bytes, offset, size).order(byteOrder)
        val tvSec: Long
        val tvUsec: Long
        if (is64Bit) {
            tvSec = buffer.long
            tvUsec = buffer.long
        } else {
            tvSec = buffer.int.toLong() and 0xFFFF_FFFFL
            tvUsec = buffer.int.toLong() and 0xFFFF_FFFFL
        }
        val type = buffer.short.toInt() and 0xFFFF
        val code = buffer.short.toInt() and 0xFFFF
        val value = buffer.int

        if (type == EV_SYN && code == SYN_DROPPED) {
            return ParsedRawInput.SynDropped
        }

        if (type != EV_KEY || code != PLUS_KEY_CODE) {
            return ParsedRawInput.Ignored
        }

        if (value == VALUE_REPEAT || (value != VALUE_DOWN && value != VALUE_UP)) {
            return ParsedRawInput.Ignored
        }

        val eventWallClockMs = tvSec * 1_000L + tvUsec / 1_000L
        val deltaMs = abs(nowWallClockMs - eventWallClockMs)
        if (deltaMs > MAX_STALE_DELTA_MS) {
            return ParsedRawInput.Stale(eventWallClockMs = eventWallClockMs, deltaMs = deltaMs)
        }

        return if (value == VALUE_DOWN) {
            ParsedRawInput.KeyDown(eventWallClockMs)
        } else {
            ParsedRawInput.KeyUp(eventWallClockMs)
        }
    }
}
