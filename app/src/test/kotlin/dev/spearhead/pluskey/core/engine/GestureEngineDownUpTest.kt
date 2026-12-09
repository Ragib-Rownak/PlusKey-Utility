package dev.spearhead.pluskey.core.engine

import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureEngineDownUpTest {

    private val cameraApp = KeyAction.LaunchApp("com.example.camera", "CameraActivity", "Camera")

    @Test
    fun singlePressWithDoubleUnmappedFiresImmediately() {
        val h = TestEngineHarness()
        h.configure(
            single = GestureMapping(KeyAction.MediaPlayPause),
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
        )

        h.tap(holdMs = 70L)

        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun singlePressWithDoubleMappedWaitsForDoubleWindow() {
        val h = TestEngineHarness()
        h.configure(doubleWindowMs = 300)

        h.tap(holdMs = 80L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)

        h.scheduler.advanceAwakeBy(299L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)

        h.scheduler.advanceAwakeBy(1L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun doublePressFiresDoubleOnSecondUp() {
        val h = TestEngineHarness()
        h.configure(doubleWindowMs = 300)

        h.tap(holdMs = 60L)
        h.scheduler.advanceAwakeBy(120L)
        h.tap(holdMs = 70L)

        assertEquals(listOf(GestureType.DOUBLE), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun twoSlowTapsProduceTwoSingles() {
        val h = TestEngineHarness()
        h.configure(doubleWindowMs = 300)

        h.tap(holdMs = 80L)
        h.scheduler.advanceAwakeBy(350L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)

        h.tap(holdMs = 80L)
        h.scheduler.advanceAwakeBy(300L)
        assertEquals(listOf(GestureType.SINGLE, GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun longPressThresholdMinusOneMsIsSingleAndAtThresholdIsLong() {
        val h = TestEngineHarness()
        h.configure(
            double = GestureMapping(KeyAction.None),
            longPressMs = 500,
        )

        // Threshold - 1 ms -> SINGLE
        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(499L)
        h.engine.onKeyUp()
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)

        // Exact threshold (500 ms) -> LONG fires before Up, Up does not fire SINGLE
        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(500L)
        assertEquals(listOf(GestureType.SINGLE, GestureType.LONG), h.runner.executedGestures)

        h.scheduler.advanceAwakeBy(100L)
        h.engine.onKeyUp()
        assertEquals(listOf(GestureType.SINGLE, GestureType.LONG), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun longUnmappedTreatsLongHoldAsNormalPress() {
        val h = TestEngineHarness()
        h.configure(
            single = GestureMapping(KeyAction.MediaPlayPause),
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
            longPressMs = 500,
        )

        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(1_500L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)

        h.engine.onKeyUp()
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun tapThenHoldFiresLongOnlyAndDiscardsFirstTap() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.tap(holdMs = 80L)
        h.scheduler.advanceAwakeBy(150L)
        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(500L)
        assertEquals(listOf(GestureType.LONG), h.runner.executedGestures)

        h.engine.onKeyUp()
        h.scheduler.advanceAwakeBy(500L)
        assertEquals(listOf(GestureType.LONG), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun tripleTapProducesDoubleThenSingle() {
        val h = TestEngineHarness()
        h.configure(doubleWindowMs = 300)

        h.tap(holdMs = 60L)
        h.scheduler.advanceAwakeBy(100L)
        h.tap(holdMs = 60L)
        h.scheduler.advanceAwakeBy(100L)
        h.tap(holdMs = 60L)
        h.scheduler.advanceAwakeBy(300L)

        assertEquals(listOf(GestureType.DOUBLE, GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun slightlySlowDoubleTapWithLongMappedGivesDoubleWithNoStaleLongTimer() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        // Tap 1 held 250 ms, gap 200 ms, tap 2 held 250 ms (total 700 ms > 500 ms longPressMs).
        // Must give DOUBLE only, never a stale LONG timer from Down 1 or Down 2.
        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(250L)
        h.engine.onKeyUp()

        h.scheduler.advanceAwakeBy(200L)

        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(250L)
        h.engine.onKeyUp()

        h.scheduler.advanceAwakeBy(1_000L)
        assertEquals(listOf(GestureType.DOUBLE), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun thirdDownJustAfterDoubleStartsFreshGesture() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.tap(holdMs = 60L)
        h.scheduler.advanceAwakeBy(100L)
        h.tap(holdMs = 60L)
        assertEquals(listOf(GestureType.DOUBLE), h.runner.executedGestures)

        // Immediate third Down + hold -> LONG
        h.scheduler.advanceAwakeBy(20L)
        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(500L)
        h.engine.onKeyUp()

        assertEquals(listOf(GestureType.DOUBLE, GestureType.LONG), h.runner.executedGestures)
    }

    @Test
    fun upWithoutDownIsIgnored() {
        val h = TestEngineHarness()
        h.configure()

        h.engine.onKeyUp()
        h.scheduler.advanceAwakeBy(1_000L)

        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun duplicateDownIsIgnored() {
        val h = TestEngineHarness()
        h.configure(double = GestureMapping(KeyAction.None), longPressMs = 500)

        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(100L)
        h.engine.onKeyDown() // duplicate must not restart timer or change state
        h.scheduler.advanceAwakeBy(400L) // total 500 ms since first Down

        assertEquals(listOf(GestureType.LONG), h.runner.executedGestures)

        h.engine.onKeyDown() // duplicate in LONG_DONE ignored
        h.engine.onKeyUp()
        assertEquals(listOf(GestureType.LONG), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun missingUpResetsToIdleAfterTenSecondGuard() {
        val h = TestEngineHarness()
        h.configure(
            single = GestureMapping(KeyAction.MediaPlayPause),
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
        )

        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(9_999L)
        assertTrue(!h.engine.isIdle)

        h.scheduler.advanceAwakeBy(1L)
        assertTrue(h.engine.isIdle)
        assertTrue(h.observer.dropped.contains(DropReason.HOLD_TOO_LONG))

        // Stray Up after guard reset does nothing
        h.engine.onKeyUp()
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
    }

    @Test
    fun screenOffAtDownDiscardsPressAndItsUp() {
        val h = TestEngineHarness(initialScreenState = ScreenLockState.SCREEN_OFF)
        h.configure(double = GestureMapping(KeyAction.None))

        h.engine.onKeyDown()
        // Even if the screen turns ON before Up, the press was dropped at Down so Up is dropped too.
        h.screenState = ScreenLockState.SCREEN_ON_UNLOCKED
        h.scheduler.advanceAwakeBy(80L)
        h.engine.onKeyUp()
        h.scheduler.advanceAwakeBy(500L)

        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.observer.dropped.contains(DropReason.SCREEN_OFF))
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun lockedAtDownButUnlockedAtExecuteAppliesStricterResult() {
        val h = TestEngineHarness(initialScreenState = ScreenLockState.SCREEN_ON_LOCKED)
        h.configure(
            single = GestureMapping(cameraApp, allowWhenLocked = false),
            double = GestureMapping(KeyAction.None),
            long = GestureMapping(KeyAction.None),
        )

        h.engine.onKeyDown()
        // Phone unlocks before Up / execute: Down was locked, so stricter (LOCKED) wins.
        h.screenState = ScreenLockState.SCREEN_ON_UNLOCKED
        h.scheduler.advanceAwakeBy(80L)
        h.engine.onKeyUp()

        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.observer.dropped.contains(DropReason.LOCKED_BLOCKED))
    }

    @Test
    fun lockedBlockedDoubleDoesNotDelayAllowedSingle() {
        val h = TestEngineHarness(initialScreenState = ScreenLockState.SCREEN_ON_LOCKED)
        h.configure(
            single = GestureMapping(KeyAction.ToggleTorch, allowWhenLocked = true),
            double = GestureMapping(cameraApp, allowWhenLocked = false),
            long = GestureMapping(KeyAction.None),
            doubleWindowMs = 300,
        )

        // DOUBLE is blocked while locked, so SINGLE fires immediately on Up.
        h.tap(holdMs = 80L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
    }

    @Test
    fun resetMidGestureCancelsPendingTimersAndFiresNothing() {
        val h = TestEngineHarness()
        h.configure(longPressMs = 500, doubleWindowMs = 300)

        h.tap(holdMs = 60L) // enters WAIT_SECOND
        h.engine.onReaderError()
        h.scheduler.advanceAwakeBy(500L)
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.engine.isIdle)

        // Also verify config change mid-hold resets and fires nothing
        h.engine.onKeyDown()
        h.scheduler.advanceAwakeBy(250L)
        h.configure(longPressMs = 500, doubleWindowMs = 300)
        h.scheduler.advanceAwakeBy(500L)
        h.engine.onKeyUp()
        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
    }

    @Test
    fun timerFiringLateAfterSleepResetsToIdleWithoutFiring() {
        val h = TestEngineHarness()
        h.configure(doubleWindowMs = 300)

        h.tap(holdMs = 60L) // enters WAIT_SECOND, double window timer armed for 300 ms
        // Device sleeps 10 minutes (uptime frozen, elapsedRealtime jumps 600_000 ms).
        h.scheduler.sleepFor(600_000L)
        // On wake, uptime advances 300 ms and the stale timer fires.
        h.scheduler.advanceAwakeBy(300L)

        assertEquals(emptyList<GestureType>(), h.runner.executedGestures)
        assertTrue(h.observer.dropped.contains(DropReason.STALE_TIMER))
        assertTrue(h.engine.isIdle)
    }

    @Test
    fun firstEventAfterSleepInsideOldWindowResetsAndGivesExactlyOneSingle() {
        val h = TestEngineHarness()
        h.configure(doubleWindowMs = 300)

        h.tap(holdMs = 60L) // enters WAIT_SECOND (window = 300 ms)
        // Sleep 10 minutes: uptime stays frozen, elapsedRealtime jumps 600_000 ms.
        h.scheduler.sleepFor(600_000L)
        // Wake and press once within 100 ms of uptime (still inside the old 300 ms uptime window).
        h.scheduler.advanceAwakeBy(100L)
        h.tap(holdMs = 70L)
        h.scheduler.advanceAwakeBy(300L)

        // Must reset before handling the new Down, yielding exactly one SINGLE (not DOUBLE).
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
        assertTrue(h.observer.dropped.contains(DropReason.STALE_EVENT))
    }

    @Test
    fun unsupportedActionDoesNotDelayOtherGestures() {
        val h = TestEngineHarness()
        h.configure(
            single = GestureMapping(KeyAction.MediaPlayPause),
            double = GestureMapping(KeyAction.LockScreen),
            long = GestureMapping(KeyAction.None),
            doubleWindowMs = 300,
            actionSupport = ActionSupportChecker { it != KeyAction.LockScreen },
        )

        // LockScreen is unsupported by backend, so DOUBLE is effectively unmapped and SINGLE fires immediately.
        h.tap(holdMs = 80L)
        assertEquals(listOf(GestureType.SINGLE), h.runner.executedGestures)
    }
}
