package dev.spearhead.pluskey.core.engine

import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureEnginePressCompleteTest {

    @Test
    fun singleTapWithDoubleUnmappedFiresImmediately() {
        val h = TestEngineHarness()
        h.configure(
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
        )

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun doubleJoinWithinWindowFiresDouble() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)

        // Exact boundary: new.downTime - waiting.upTime == 300 <= doubleWindowMs
        h.scheduler.advanceAwakeBy(360L)
        h.engine.onPressComplete(downTimeMs = 1_380L, upTimeMs = 1_440L)

        assertEquals(listOf(GestureType.DOUBLE), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun nonJoiningSecondTapFlushesWaitingSingleThenWaits() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        h.scheduler.advanceAwakeBy(400L)

        // Gap = 1_381 - 1_080 = 301 > 300 -> does not join
        h.engine.onPressComplete(downTimeMs = 1_381L, upTimeMs = 1_450L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)

        // Second tap expires after doubleWindowMs (300) + longPressMs (500) + 100 = 900 ms
        h.scheduler.advanceAwakeBy(899L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
        h.scheduler.advanceAwakeBy(1L)
        assertEquals(listOf(GestureType.SINGLE, GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun longThresholdMinusOneIsTapAndAtThresholdIsLong() {
        val h = TestEngineHarness()
        h.configure(
            double = GestureMapping(KeyAction.None),
            longPressMs = 500,
        )

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_499L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)

        h.engine.onPressComplete(downTimeMs = 2_000L, upTimeMs = 2_500L)
        assertEquals(listOf(GestureType.SINGLE, GestureType.LONG), h.runner.executedGestures)
    }

    @Test
    fun longUnmappedTreatsLongHoldUnderTenSecondsAsTap() {
        val h = TestEngineHarness()
        h.configure(
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
            longPressMs = 500,
        )

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 3_500L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun holdAtOrAboveTenSecondsIsIgnored() {
        val h = TestEngineHarness()
        h.configure(double = GestureMapping(KeyAction.None))

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 11_000L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.observer.dropped.contains(DropReason.HOLD_TOO_LONG))
    }

    @Test
    fun joiningLongPressDiscardsWaitingTap() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        h.scheduler.advanceAwakeBy(650L)

        // Starts 150 ms after waiting tap's upTime and held 500 ms -> LONG only
        h.engine.onPressComplete(downTimeMs = 1_230L, upTimeMs = 1_730L)
        h.scheduler.advanceAwakeBy(1_000L)

        assertEquals(listOf(GestureType.LONG), h.runner.executedGestures)
    }

    @Test
    fun nonJoiningLongPressFiresWaitingSingleThenLong() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        h.scheduler.advanceAwakeBy(850L)

        // Gap = 1_400 - 1_080 = 320 > 300 -> flushes waiting SINGLE, then fires LONG
        h.engine.onPressComplete(downTimeMs = 1_400L, upTimeMs = 1_900L)

        assertEquals(listOf(GestureType.SINGLE, GestureType.LONG), h.runner.executedGestures)
    }

    @Test
    fun waitingTapExpiryWithLongUnmappedUsesTenSecondFormula() {
        val h = TestEngineHarness()
        h.configure(
            long = GestureMapping(KeyAction.None),
            doubleWindowMs = 300,
        )

        // Expected expiry = 300 + 10_000 + 100 = 10_400 ms
        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        h.scheduler.advanceAwakeBy(10_399L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)

        h.scheduler.advanceAwakeBy(1L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun lateTapWithinDoubleWindowOfExpiredWaitingTapDoesNothing() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        // Tap 1 ends at upTime = 1_080; expires after 300 + 500 + 100 = 900 ms and fires SINGLE.
        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        h.scheduler.advanceAwakeBy(900L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)

        // A late tap whose downTime (1_280) started within 300 ms of 1_080 does nothing.
        h.engine.onPressComplete(downTimeMs = 1_280L, upTimeMs = 1_360L)
        h.scheduler.advanceAwakeBy(1_000L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)

        // A subsequent independent tap starting outside the window works normally.
        h.engine.onPressComplete(downTimeMs = 3_000L, upTimeMs = 3_080L)
        h.scheduler.advanceAwakeBy(900L)
        assertEquals(listOf(GestureType.SINGLE, GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun duplicateLogEventIsDeduplicatedAcrossLastTwentyEvents() {
        val h = TestEngineHarness()
        h.configure(
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
        )

        // Duplicate (action, downTime) ignored immediately
        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L, logAction = 1)
        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L, logAction = 1)
        assertEquals(1, h.runner.executedGestures.size)
        assertTrue(h.observer.dropped.contains(DropReason.DUPLICATE_LOG_EVENT))

        // Fill 19 more distinct events -> total 20 in window; first key (1_000L) still deduplicated
        for (i in 1..19) {
            val down = 1_000L + i * 500L
            h.engine.onPressComplete(downTimeMs = down, upTimeMs = down + 80L, logAction = 1)
        }
        assertEquals(20, h.runner.executedGestures.size)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L, logAction = 1)
        assertEquals(20, h.runner.executedGestures.size)

        // 21st distinct event evicts the 1st key (1_000L)
        h.engine.onPressComplete(downTimeMs = 20_000L, upTimeMs = 20_080L, logAction = 1)
        assertEquals(21, h.runner.executedGestures.size)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L, logAction = 1)
        assertEquals(22, h.runner.executedGestures.size)
    }

    @Test
    fun pressCompleteWaitingTapResetsAfterSleepWithoutFiring() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.engine.onPressComplete(downTimeMs = 1_000L, upTimeMs = 1_080L)
        // Sleep 10 minutes, then uptime reaches expiry (900 ms) -> stale timer drops without firing.
        h.scheduler.sleepFor(600_000L)
        h.scheduler.advanceAwakeBy(900L)

        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.observer.dropped.contains(DropReason.STALE_TIMER))
    }
}
