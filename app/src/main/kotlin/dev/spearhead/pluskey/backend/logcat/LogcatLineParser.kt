package dev.spearhead.pluskey.backend.logcat

import kotlin.math.abs

enum class LogcatKeyAction(val code: Int) {
    DOWN(0),
    UP(1),
}

data class ParsedLogcatKeyEvent(
    val epochMillis: Long,
    val action: LogcatKeyAction,
    val repeatCount: Int,
    val eventTimeMs: Long,
    val downTimeMs: Long,
    val screenOn: Boolean,
    val keyguardOn: Boolean,
    val canceled: Boolean,
)

sealed interface LogcatParseOutcome {
    /** Line is unrelated to the Plus Key (e.g. header, PowerKey, volume key). */
    data object Irrelevant : LogcatParseOutcome

    /** Line appears to reference the Plus Key (scanCode=735 or KEYCODE_ACTION_BUTTON_CLICK)
     *  but does not match the verified S2 structure. Filters are never loosened. */
    data object UnrecognizedFormat : LogcatParseOutcome

    data class ValidEvent(val event: ParsedLogcatKeyEvent) : LogcatParseOutcome
}

/**
 * Compile-time verified S2 profile for ColorOS 16 / OnePlus Ace 6T (AGENTS.md §8.3, §13).
 * Pure Kotlin parser — never logs matched lines and never loosens filters automatically.
 */
object LogcatLineParser {

    const val LOGCAT_BUFFER = "main"
    const val EXPECTED_TAG = "KEYLOG_PhoneWindowManagerExtImpl"
    const val EXPECTED_LEVEL = "D"
    const val EXPECTED_SCAN_CODE = 735
    const val EXPECTED_KEY_CODE = "KEYCODE_ACTION_BUTTON_CLICK"
    const val MAX_EVENT_AGE_MS = 3_000L

    private val ALLOWED_UIDS = setOf("1000", "system")

    /** Argument list for ProcessBuilder — never executed through sh -c (AGENTS.md §3, §8.3). */
    val LOGCAT_COMMAND: List<String> = listOf(
        "logcat",
        "-b",
        LOGCAT_BUFFER,
        "-v",
        "epoch",
        "-v",
        "uid",
        "-T",
        "1",
        "$EXPECTED_TAG:$EXPECTED_LEVEL",
        "*:S",
    )

    // Matches `logcat -v epoch -v uid` header:
    //   1796853468.503  1000  3548  4614 D KEYLOG_PhoneWindowManagerExtImpl: <message>
    private val HEADER_REGEX = Regex(
        """^\s*(\d+)\.(\d{3})\s+(\S+)\s+\d+\s+\d+\s+([VDIWEFA])\s+([^\s:]+)\s*:\s*(.*)$""",
    )

    private val PLUS_KEY_HINT_REGEX = Regex(
        """\bscanCode=735\b|\bKEYCODE_ACTION_BUTTON_CLICK\b""",
    )

    private val INTERCEPT_PREFIX_REGEX = Regex(
        """overrideInterceptKeyBeforeQueueing:KeyEvent\s*\{([^}]*)\}(.*)$""",
    )

    private val ACTION_REGEX = Regex("""\baction=(ACTION_DOWN|ACTION_UP)\b""")
    private val KEY_CODE_REGEX = Regex("""\bkeyCode=KEYCODE_ACTION_BUTTON_CLICK\b""")
    private val SCAN_CODE_REGEX = Regex("""\bscanCode=735\b""")
    private val REPEAT_COUNT_REGEX = Regex("""\brepeatCount=(\d+)\b""")
    private val EVENT_TIME_REGEX = Regex("""\beventTime=(\d+)\b""")
    private val DOWN_TIME_REGEX = Regex("""\bdownTime=(\d+)\b""")

    private val KEYGUARD_ON_REGEX = Regex("""\bkeyguardOn\s*=\s*(true|false)\b""")
    private val SCREEN_ON_REGEX = Regex("""\bscreenOn\s*=\s*(true|false)\b""")
    private val CANCELED_REGEX = Regex("""\bcanceled\s*=\s*(true|false)\b""")

    private const val NANOS_PER_MILLI = 1_000_000L

    fun parseLine(line: String): LogcatParseOutcome {
        if (line.isBlank() || line.startsWith("---------")) {
            return LogcatParseOutcome.Irrelevant
        }

        val hasPlusKeyHint = PLUS_KEY_HINT_REGEX.containsMatchIn(line)
        val header = HEADER_REGEX.matchEntire(line)
            ?: return if (hasPlusKeyHint) LogcatParseOutcome.UnrecognizedFormat else LogcatParseOutcome.Irrelevant

        val epochSec = header.groupValues[1].toLongOrNull()
        val epochMsPart = header.groupValues[2].toLongOrNull()
        val uid = header.groupValues[3]
        val level = header.groupValues[4]
        val tag = header.groupValues[5]
        val message = header.groupValues[6]

        if (tag != EXPECTED_TAG) {
            // Other tags (e.g. KEYLOG_Notify) are ignored cleanly; we only watch EXPECTED_TAG.
            return LogcatParseOutcome.Irrelevant
        }

        if (!hasPlusKeyHint) {
            // Other lines under KEYLOG_PhoneWindowManagerExtImpl (PowerKey, volume keys, etc.).
            return LogcatParseOutcome.Irrelevant
        }

        if (epochSec == null || epochMsPart == null || uid !in ALLOWED_UIDS || level != EXPECTED_LEVEL) {
            return LogcatParseOutcome.UnrecognizedFormat
        }
        val epochMillis = epochSec * 1_000L + epochMsPart

        val interceptMatch = INTERCEPT_PREFIX_REGEX.find(message)
            ?: return LogcatParseOutcome.UnrecognizedFormat
        val keyEventBody = interceptMatch.groupValues[1]
        val trailingFields = interceptMatch.groupValues[2]

        if (!KEY_CODE_REGEX.containsMatchIn(keyEventBody) || !SCAN_CODE_REGEX.containsMatchIn(keyEventBody)) {
            return LogcatParseOutcome.UnrecognizedFormat
        }

        val action = when (ACTION_REGEX.find(keyEventBody)?.groupValues?.get(1)) {
            "ACTION_DOWN" -> LogcatKeyAction.DOWN
            "ACTION_UP" -> LogcatKeyAction.UP
            else -> return LogcatParseOutcome.UnrecognizedFormat
        }

        val repeatCount = REPEAT_COUNT_REGEX.find(keyEventBody)?.groupValues?.get(1)?.toIntOrNull()
            ?: return LogcatParseOutcome.UnrecognizedFormat
        val eventTimeNs = EVENT_TIME_REGEX.find(keyEventBody)?.groupValues?.get(1)?.toLongOrNull()
            ?: return LogcatParseOutcome.UnrecognizedFormat
        val downTimeNs = DOWN_TIME_REGEX.find(keyEventBody)?.groupValues?.get(1)?.toLongOrNull()
            ?: return LogcatParseOutcome.UnrecognizedFormat

        if (downTimeNs > eventTimeNs) {
            return LogcatParseOutcome.UnrecognizedFormat
        }

        val keyguardOn = KEYGUARD_ON_REGEX.find(trailingFields)?.groupValues?.get(1)?.toBooleanStrictOrNull()
            ?: return LogcatParseOutcome.UnrecognizedFormat
        val screenOn = SCREEN_ON_REGEX.find(trailingFields)?.groupValues?.get(1)?.toBooleanStrictOrNull()
            ?: return LogcatParseOutcome.UnrecognizedFormat
        val canceled = CANCELED_REGEX.find(trailingFields)?.groupValues?.get(1)?.toBooleanStrictOrNull()
            ?: return LogcatParseOutcome.UnrecognizedFormat

        return LogcatParseOutcome.ValidEvent(
            ParsedLogcatKeyEvent(
                epochMillis = epochMillis,
                action = action,
                repeatCount = repeatCount,
                eventTimeMs = eventTimeNs / NANOS_PER_MILLI,
                downTimeMs = downTimeNs / NANOS_PER_MILLI,
                screenOn = screenOn,
                keyguardOn = keyguardOn,
                canceled = canceled,
            ),
        )
    }

    /**
     * Checks staleness & pre-start rules (AGENTS.md §8.3):
     * - Discard events older than the reader start (both epoch and uptime).
     * - Discard events older than 3 s at receipt (checked against both epoch and uptime).
     */
    fun isStaleOrPreStart(
        event: ParsedLogcatKeyEvent,
        readerStartEpochMs: Long,
        readerStartUptimeMs: Long,
        nowEpochMs: Long,
        nowUptimeMs: Long,
    ): Boolean {
        if (event.epochMillis < readerStartEpochMs) return true
        if (event.eventTimeMs < readerStartUptimeMs) return true
        if (abs(nowEpochMs - event.epochMillis) > MAX_EVENT_AGE_MS) return true
        if (abs(nowUptimeMs - event.eventTimeMs) > MAX_EVENT_AGE_MS) return true
        return false
    }
}
