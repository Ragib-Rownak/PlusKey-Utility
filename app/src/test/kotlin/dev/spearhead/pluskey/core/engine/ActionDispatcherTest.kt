package dev.spearhead.pluskey.core.engine

import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionDispatcherTest {

    private val cameraApp = KeyAction.LaunchApp("com.example.camera", "CameraActivity", "Camera")

    @Test
    fun staleQueuedActionOlderThanTwoSecondsIsDropped() {
        val h = TestEngineHarness(completeActionsImmediately = false)
        h.configure(double = GestureMapping(KeyAction.None))

        // Action 1 starts executing and stays in flight
        h.tap(holdMs = 50L)
        assertEquals(1, h.runner.invocations.size)
        assertTrue(h.dispatcher.isExecuting)

        // Action 2 is queued while Action 1 is still running
        h.scheduler.advanceAwakeBy(100L)
        h.tap(holdMs = 50L)
        assertTrue(h.dispatcher.hasQueuedAction)

        // 2_001 ms elapses before Action 1 completes -> queued Action 2 is stale and must be dropped.
        h.scheduler.advanceAwakeBy(2_001L)
        h.runner.invocations[0].complete()

        assertEquals(1, h.runner.invocations.size)
        assertFalse(h.dispatcher.hasQueuedAction)
        assertTrue(h.observer.dropped.contains(DropReason.STALE_QUEUED_ACTION))
    }

    @Test
    fun disableWithActionQueuedDropsQueuedAction() {
        val h = TestEngineHarness(completeActionsImmediately = false)
        h.configure(double = GestureMapping(KeyAction.None))

        h.tap(holdMs = 50L) // starts Action 1
        h.scheduler.advanceAwakeBy(100L)
        h.tap(holdMs = 50L) // queues Action 2
        assertTrue(h.dispatcher.hasQueuedAction)

        // Disable remapping while Action 2 is queued
        h.configure(enabled = false, double = GestureMapping(KeyAction.None))
        assertFalse(h.dispatcher.hasQueuedAction)

        // Completing Action 1 must not launch Action 2
        h.runner.invocations[0].complete()
        assertEquals(1, h.runner.invocations.size)
    }

    @Test
    fun atMostOneQueuedActionExtrasAreDropped() {
        val h = TestEngineHarness(completeActionsImmediately = false)
        h.configure(double = GestureMapping(KeyAction.None))

        h.tap(holdMs = 50L) // running (#1)
        h.scheduler.advanceAwakeBy(50L)
        h.tap(holdMs = 50L) // queued (#2)
        h.scheduler.advanceAwakeBy(50L)
        h.tap(holdMs = 50L) // overflow (#3 dropped)

        assertTrue(h.observer.dropped.contains(DropReason.QUEUE_OVERFLOW))

        h.runner.invocations[0].complete()
        assertEquals(2, h.runner.invocations.size)
        h.runner.invocations[1].complete()
        assertEquals(2, h.runner.invocations.size)
    }

    @Test
    fun fiveSecondTimeoutCancelsStuckAction() {
        val h = TestEngineHarness(completeActionsImmediately = false)
        h.configure(double = GestureMapping(KeyAction.None))

        h.tap(holdMs = 50L)
        assertEquals(1, h.runner.invocations.size)
        assertFalse(h.runner.invocations[0].cancelled)

        h.scheduler.advanceAwakeBy(4_999L)
        assertFalse(h.runner.invocations[0].cancelled)

        h.scheduler.advanceAwakeBy(1L)
        assertTrue(h.runner.invocations[0].cancelled)
        assertFalse(h.dispatcher.isExecuting)
        assertTrue(h.observer.dropped.contains(DropReason.TIMEOUT))
    }

    @Test
    fun queuedActionReChecksScreenLockBeforeExecuting() {
        val h = TestEngineHarness(
            initialScreenState = ScreenLockState.SCREEN_ON_UNLOCKED,
            completeActionsImmediately = false,
        )
        h.configure(
            single = GestureMapping(cameraApp, allowWhenLocked = false),
            double = GestureMapping(KeyAction.None),
        )

        // Action 1 starts while unlocked; Action 2 is queued while unlocked
        h.tap(holdMs = 50L)
        h.scheduler.advanceAwakeBy(50L)
        h.tap(holdMs = 50L)
        assertTrue(h.dispatcher.hasQueuedAction)

        // Phone locks before Action 2 begins executing -> stricter (LOCKED) wins and drops Action 2
        h.screenState = ScreenLockState.SCREEN_ON_LOCKED
        h.scheduler.advanceAwakeBy(100L)
        h.runner.invocations[0].complete()

        assertEquals(1, h.runner.invocations.size)
        assertTrue(h.observer.dropped.contains(DropReason.LOCKED_BLOCKED))
    }
}
