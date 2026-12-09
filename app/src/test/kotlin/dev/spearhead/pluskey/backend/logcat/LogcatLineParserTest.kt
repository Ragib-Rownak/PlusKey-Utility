package dev.spearhead.pluskey.backend.logcat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogcatLineParserTest {

    // Sanitized S2 capture lines from ColorOS 16 / OnePlus Ace 6T (AGENTS.md §8.3, §13).
    private val sampleDownUnlocked =
        "         1796853468.503  1000  3548  4614 D KEYLOG_PhoneWindowManagerExtImpl: overrideInterceptKeyBeforeQueueing:KeyEvent { action=ACTION_DOWN, keyCode=KEYCODE_ACTION_BUTTON_CLICK, scanCode=735, metaState=0, flags=0x8, repeatCount=0, eventTime=389240252171000, downTime=389240252171000, deviceId=2, source=0x101, displayId=-1 },  keyguardOn = false,  screenOn = true,  policyFlags = 570425344,  SosPowerKeyEnabled = true,  WalletSwitchState = 1,  IsQuickLaunchSupport = true,  IsDoubleCheckAppSupport = false,  isQuickAppOn=false,  canceled = false"

    private val sampleUpUnlocked =
        "         1796853468.673  1000  3548  4614 D KEYLOG_PhoneWindowManagerExtImpl: overrideInterceptKeyBeforeQueueing:KeyEvent { action=ACTION_UP, keyCode=KEYCODE_ACTION_BUTTON_CLICK, scanCode=735, metaState=0, flags=0x8, repeatCount=0, eventTime=389240422285000, downTime=389240252171000, deviceId=2, source=0x101, displayId=-1 },  keyguardOn = false,  screenOn = true,  policyFlags = 570425344,  SosPowerKeyEnabled = true,  WalletSwitchState = 1,  IsQuickLaunchSupport = true,  IsDoubleCheckAppSupport = false,  isQuickAppOn=false,  canceled = false"

    private val sampleDownLocked =
        "         1796853488.715  1000  3548  4614 D KEYLOG_PhoneWindowManagerExtImpl: overrideInterceptKeyBeforeQueueing:KeyEvent { action=ACTION_DOWN, keyCode=KEYCODE_ACTION_BUTTON_CLICK, scanCode=735, metaState=0, flags=0x8, repeatCount=0, eventTime=389260464004000, downTime=389260464004000, deviceId=2, source=0x101, displayId=-1 },  keyguardOn = true,  screenOn = true,  policyFlags = 33554432,  SosPowerKeyEnabled = true,  WalletSwitchState = 1,  IsQuickLaunchSupport = true,  IsDoubleCheckAppSupport = false,  isQuickAppOn=false,  canceled = false"

    @Test
    fun parsesValidDownAndUpLinesWithNanosecondConversion() {
        val downOutcome = LogcatLineParser.parseLine(sampleDownUnlocked)
        assertTrue(downOutcome is LogcatParseOutcome.ValidEvent)
        val down = (downOutcome as LogcatParseOutcome.ValidEvent).event
        assertEquals(1796853468503L, down.epochMillis)
        assertEquals(LogcatKeyAction.DOWN, down.action)
        assertEquals(0, down.repeatCount)
        assertEquals(389240252L, down.eventTimeMs)
        assertEquals(389240252L, down.downTimeMs)
        assertTrue(down.screenOn)
        assertFalse(down.keyguardOn)
        assertFalse(down.canceled)

        val upOutcome = LogcatLineParser.parseLine(sampleUpUnlocked)
        assertTrue(upOutcome is LogcatParseOutcome.ValidEvent)
        val up = (upOutcome as LogcatParseOutcome.ValidEvent).event
        assertEquals(1796853468673L, up.epochMillis)
        assertEquals(LogcatKeyAction.UP, up.action)
        assertEquals(389240422L, up.eventTimeMs)
        assertEquals(389240252L, up.downTimeMs)
        assertEquals(170L, up.eventTimeMs - up.downTimeMs)
    }

    @Test
    fun parsesLockedScreenOffCanceledAndRepeatFlags() {
        val locked = (LogcatLineParser.parseLine(sampleDownLocked) as LogcatParseOutcome.ValidEvent).event
        assertTrue(locked.keyguardOn)
        assertTrue(locked.screenOn)

        val screenOffLine = sampleDownUnlocked.replace("screenOn = true", "screenOn = false")
        val screenOff = (LogcatLineParser.parseLine(screenOffLine) as LogcatParseOutcome.ValidEvent).event
        assertFalse(screenOff.screenOn)

        val canceledLine = sampleUpUnlocked.replace("canceled = false", "canceled = true")
        val canceled = (LogcatLineParser.parseLine(canceledLine) as LogcatParseOutcome.ValidEvent).event
        assertTrue(canceled.canceled)

        val repeatLine = sampleDownUnlocked.replace("repeatCount=0", "repeatCount=2")
        val repeat = (LogcatLineParser.parseLine(repeatLine) as LogcatParseOutcome.ValidEvent).event
        assertEquals(2, repeat.repeatCount)
    }

    @Test
    fun acceptsSystemUidNameAndRejectsNonSystemUid() {
        val systemNameLine = sampleDownUnlocked.replace(" 1000 ", " system ")
        assertTrue(LogcatLineParser.parseLine(systemNameLine) is LogcatParseOutcome.ValidEvent)

        val appUidLine = sampleDownUnlocked.replace(" 1000 ", " 10245 ")
        assertEquals(LogcatParseOutcome.UnrecognizedFormat, LogcatLineParser.parseLine(appUidLine))

        val shellUidLine = sampleDownUnlocked.replace(" 1000 ", " 2000 ")
        assertEquals(LogcatParseOutcome.UnrecognizedFormat, LogcatLineParser.parseLine(shellUidLine))
    }

    @Test
    fun ignoresHeadersOtherTagsAndOtherKeys() {
        assertEquals(
            LogcatParseOutcome.Irrelevant,
            LogcatLineParser.parseLine("--------- beginning of system"),
        )

        val notifyTagLine =
            "         1796853468.503  1000  3548  4614 D KEYLOG_Notify: INTERCEPT     Queueing down, event=KeyEvent { action=ACTION_DOWN, keyCode=KEYCODE_ACTION_BUTTON_CLICK, scanCode=735 }"
        assertEquals(LogcatParseOutcome.Irrelevant, LogcatLineParser.parseLine(notifyTagLine))

        val powerKeyLine =
            "         1796853487.829  1000  3548  3945 D KEYLOG_PhoneWindowManagerExtImpl: PowerKey: send msg sleep delay, interactive=false"
        assertEquals(LogcatParseOutcome.Irrelevant, LogcatLineParser.parseLine(powerKeyLine))

        val volumeKeyLine = sampleDownUnlocked
            .replace("KEYCODE_ACTION_BUTTON_CLICK", "KEYCODE_VOLUME_DOWN")
            .replace("scanCode=735", "scanCode=114")
        assertEquals(LogcatParseOutcome.Irrelevant, LogcatLineParser.parseLine(volumeKeyLine))

        // Partial number match like scanCode=7350 must NOT match whole-number scanCode=735.
        val superstringScanCode = sampleDownUnlocked
            .replace("KEYCODE_ACTION_BUTTON_CLICK", "KEYCODE_OTHER")
            .replace("scanCode=735", "scanCode=7350")
        assertEquals(LogcatParseOutcome.Irrelevant, LogcatLineParser.parseLine(superstringScanCode))
    }

    @Test
    fun reportsUnrecognizedFormatWhenPlusKeyLineStructureChanges() {
        val missingCanceled = sampleDownUnlocked.replace(",  canceled = false", "")
        assertEquals(LogcatParseOutcome.UnrecognizedFormat, LogcatLineParser.parseLine(missingCanceled))

        val invertedTimes = sampleDownUnlocked
            .replace("eventTime=389240252171000", "eventTime=389240252000000")
            .replace("downTime=389240252171000", "downTime=389240252999000")
        assertEquals(LogcatParseOutcome.UnrecognizedFormat, LogcatLineParser.parseLine(invertedTimes))

        val wrongLevel = sampleDownUnlocked.replace(" D KEYLOG_PhoneWindowManagerExtImpl:", " I KEYLOG_PhoneWindowManagerExtImpl:")
        assertEquals(LogcatParseOutcome.UnrecognizedFormat, LogcatLineParser.parseLine(wrongLevel))
    }

    @Test
    fun stalenessChecksPreStartAndThreeSecondAgeOnBothClocks() {
        val event = (LogcatLineParser.parseLine(sampleDownUnlocked) as LogcatParseOutcome.ValidEvent).event
        val startEpoch = event.epochMillis - 1_000L
        val startUptime = event.eventTimeMs - 1_000L

        // Fresh event right at receipt.
        assertFalse(
            LogcatLineParser.isStaleOrPreStart(
                event = event,
                readerStartEpochMs = startEpoch,
                readerStartUptimeMs = startUptime,
                nowEpochMs = event.epochMillis + 50L,
                nowUptimeMs = event.eventTimeMs + 50L,
            ),
        )

        // Exactly 3000 ms is allowed; 3001 ms is stale.
        assertFalse(
            LogcatLineParser.isStaleOrPreStart(
                event = event,
                readerStartEpochMs = startEpoch,
                readerStartUptimeMs = startUptime,
                nowEpochMs = event.epochMillis + 3_000L,
                nowUptimeMs = event.eventTimeMs + 3_000L,
            ),
        )
        assertTrue(
            LogcatLineParser.isStaleOrPreStart(
                event = event,
                readerStartEpochMs = startEpoch,
                readerStartUptimeMs = startUptime,
                nowEpochMs = event.epochMillis + 3_001L,
                nowUptimeMs = event.eventTimeMs + 50L,
            ),
        )
        assertTrue(
            LogcatLineParser.isStaleOrPreStart(
                event = event,
                readerStartEpochMs = startEpoch,
                readerStartUptimeMs = startUptime,
                nowEpochMs = event.epochMillis + 50L,
                nowUptimeMs = event.eventTimeMs + 3_001L,
            ),
        )

        // Older than reader start on either clock is discarded.
        assertTrue(
            LogcatLineParser.isStaleOrPreStart(
                event = event,
                readerStartEpochMs = event.epochMillis + 1L,
                readerStartUptimeMs = startUptime,
                nowEpochMs = event.epochMillis + 10L,
                nowUptimeMs = event.eventTimeMs + 10L,
            ),
        )
        assertTrue(
            LogcatLineParser.isStaleOrPreStart(
                event = event,
                readerStartEpochMs = startEpoch,
                readerStartUptimeMs = event.eventTimeMs + 1L,
                nowEpochMs = event.epochMillis + 10L,
                nowUptimeMs = event.eventTimeMs + 10L,
            ),
        )
    }

    @Test
    fun commandUsesExactVerifiedProfileWithoutShell() {
        assertEquals("logcat", LogcatLineParser.LOGCAT_COMMAND.first())
        assertTrue(LogcatLineParser.LOGCAT_COMMAND.contains("-b"))
        assertTrue(LogcatLineParser.LOGCAT_COMMAND.contains("main"))
        assertTrue(LogcatLineParser.LOGCAT_COMMAND.contains("KEYLOG_PhoneWindowManagerExtImpl:D"))
        assertTrue(LogcatLineParser.LOGCAT_COMMAND.contains("*:S"))
        assertFalse(LogcatLineParser.LOGCAT_COMMAND.contains("sh"))
    }
}
