package dev.spearhead.pluskey.core.engine

import dev.spearhead.pluskey.core.model.GestureType

/**
 * Shared single-threaded gesture state machine used by both Backend A (Down/Up mode)
 * and Backend B (PressComplete mode) (AGENTS.md §6, §10).
 *
 * Every state transition cancels all active timers and increments [generation], so stale
 * timer callbacks can never fire. Sleep safety uses [EngineClock.elapsedRealtimeMillis]
 * to detect frozen uptime across device sleep.
 */
class GestureEngine(
    private val clock: EngineClock,
    private val scheduler: EngineScheduler,
    private val screenLockProvider: ScreenLockProvider,
    private val actionDispatcher: ActionDispatcher,
    private val observer: GestureObserver = GestureObserver.NO_OP,
    private val deduplicator: EventDeduplicator = EventDeduplicator(),
) {
    private enum class DownUpState {
        IDLE,
        PRESSED1,
        WAIT_SECOND,
        PRESSED2,
        LONG_DONE,
        DROPPED_PRESS,
    }

    private data class WaitingTap(
        val upTimeMs: Long,
        val screenState: ScreenLockState,
        val receivedElapsedMs: Long,
        val expiryDelayMs: Long,
    )

    private var config: GestureEngineConfig = GestureEngineConfig()

    // Shared timer / generation bookkeeping
    private var generation: Long = 0L
    private val activeTimers = ArrayList<Cancellable>(2)

    // Down/Up state (Backend A)
    private var downUpState: DownUpState = DownUpState.IDLE
    private var pressScreenState: ScreenLockState = ScreenLockState.SCREEN_ON_UNLOCKED
    private var stateEnteredElapsedMs: Long = 0L
    private var stateExpectedWindowMs: Long = 0L

    // PressComplete state (Backend B)
    private var waitingTap: WaitingTap? = null
    private var expiredWaitingUpTimeMs: Long? = null

    val isIdle: Boolean
        get() = downUpState == DownUpState.IDLE && waitingTap == null

    fun updateConfig(newConfig: GestureEngineConfig) {
        config = newConfig
        resetGestureState()
        actionDispatcher.updateConfig(newConfig)
    }

    fun stop() {
        resetGestureState()
        deduplicator.clear()
        actionDispatcher.stopAndClear()
    }

    fun onReaderError() {
        resetGestureState()
    }

    fun onStaleEvent() {
        resetGestureState()
        observer.onDropped(DropReason.STALE_EVENT)
    }

    // =========================================================================
    // Down/Up mode (Backend A)
    // =========================================================================

    fun onKeyDown() {
        checkDownUpSleepReset()
        if (!config.enabled) return

        when (downUpState) {
            DownUpState.IDLE -> {
                val screenState = screenLockProvider.currentState()
                if (screenState == ScreenLockState.SCREEN_OFF) {
                    transitionDownUp(DownUpState.DROPPED_PRESS, HOLD_GUARD_MS)
                    armHoldGuard()
                    observer.onDropped(DropReason.SCREEN_OFF)
                    return
                }
                pressScreenState = screenState
                val longMapped = config.isGestureAllowed(GestureType.LONG, pressScreenState)
                val expectedWindow = if (longMapped) config.longPressMs.toLong() else HOLD_GUARD_MS
                transitionDownUp(DownUpState.PRESSED1, expectedWindow)
                armHoldGuard()
                if (longMapped) {
                    armLongTimer(forSecondPress = false)
                }
            }

            DownUpState.WAIT_SECOND -> {
                val currentState = screenLockProvider.currentState()
                if (currentState == ScreenLockState.SCREEN_OFF) {
                    transitionDownUp(DownUpState.DROPPED_PRESS, HOLD_GUARD_MS)
                    armHoldGuard()
                    observer.onDropped(DropReason.SCREEN_OFF)
                    return
                }
                pressScreenState = ScreenLockState.stricterOf(pressScreenState, currentState)
                val longMapped = config.isGestureAllowed(GestureType.LONG, pressScreenState)
                val expectedWindow = if (longMapped) config.longPressMs.toLong() else HOLD_GUARD_MS
                transitionDownUp(DownUpState.PRESSED2, expectedWindow)
                armHoldGuard()
                if (longMapped) {
                    armLongTimer(forSecondPress = true)
                }
            }

            DownUpState.PRESSED1,
            DownUpState.PRESSED2,
            DownUpState.LONG_DONE,
            DownUpState.DROPPED_PRESS,
            -> {
                // Duplicate Down while already pressed/done: ignore.
            }
        }
    }

    fun onKeyUp() {
        checkDownUpSleepReset()
        if (!config.enabled) return

        when (downUpState) {
            DownUpState.IDLE,
            DownUpState.WAIT_SECOND,
            -> {
                // Up without Down or stray Up in WAIT_SECOND: ignore.
            }

            DownUpState.DROPPED_PRESS,
            DownUpState.LONG_DONE,
            -> {
                transitionToIdle()
            }

            DownUpState.PRESSED1 -> {
                val stateAtDown = pressScreenState
                if (config.isGestureAllowed(GestureType.DOUBLE, stateAtDown)) {
                    val windowMs = config.doubleWindowMs.toLong()
                    transitionDownUp(DownUpState.WAIT_SECOND, windowMs)
                    armDoubleWindowTimer(windowMs, stateAtDown)
                } else {
                    transitionToIdle()
                    fireIfAllowed(GestureType.SINGLE, stateAtDown)
                }
            }

            DownUpState.PRESSED2 -> {
                val stateAtDown = pressScreenState
                transitionToIdle()
                fireIfAllowed(GestureType.DOUBLE, stateAtDown)
            }
        }
    }

    private fun checkDownUpSleepReset() {
        if (downUpState == DownUpState.IDLE) return
        val elapsedSinceState = clock.elapsedRealtimeMillis() - stateEnteredElapsedMs
        if (elapsedSinceState < 0L || elapsedSinceState > stateExpectedWindowMs + SLEEP_GRACE_MS) {
            resetGestureState()
            observer.onDropped(DropReason.STALE_EVENT)
        }
    }

    private fun armLongTimer(forSecondPress: Boolean) {
        val delayMs = config.longPressMs.toLong()
        val stateAtDown = pressScreenState
        armTimer(delayMs) {
            val expectedState = if (forSecondPress) DownUpState.PRESSED2 else DownUpState.PRESSED1
            if (downUpState != expectedState) return@armTimer
            transitionDownUp(DownUpState.LONG_DONE, HOLD_GUARD_MS)
            armHoldGuard()
            fireIfAllowed(GestureType.LONG, stateAtDown)
        }
    }

    private fun armDoubleWindowTimer(windowMs: Long, stateAtDown: ScreenLockState) {
        armTimer(windowMs) {
            if (downUpState != DownUpState.WAIT_SECOND) return@armTimer
            transitionToIdle()
            fireIfAllowed(GestureType.SINGLE, stateAtDown)
        }
    }

    private fun armHoldGuard() {
        armTimer(HOLD_GUARD_MS) {
            if (downUpState != DownUpState.IDLE) {
                transitionToIdle()
                observer.onDropped(DropReason.HOLD_TOO_LONG)
            }
        }
    }

    private fun transitionDownUp(newState: DownUpState, expectedWindowMs: Long) {
        cancelAllTimersAndBumpGeneration()
        downUpState = newState
        stateEnteredElapsedMs = clock.elapsedRealtimeMillis()
        stateExpectedWindowMs = expectedWindowMs
    }

    private fun transitionToIdle() {
        cancelAllTimersAndBumpGeneration()
        downUpState = DownUpState.IDLE
        stateEnteredElapsedMs = 0L
        stateExpectedWindowMs = 0L
    }

    // =========================================================================
    // PressComplete mode (Backend B default)
    // =========================================================================

    fun onPressComplete(
        downTimeMs: Long,
        upTimeMs: Long,
        logAction: Int = DEFAULT_LOG_ACTION_UP,
        screenStateAtPress: ScreenLockState = screenLockProvider.currentState(),
    ) {
        if (!config.enabled) return

        // De-duplicate on (action, downTime), last 20 (AGENTS.md §8.3).
        if (deduplicator.isDuplicateAndRecord(logAction, downTimeMs)) {
            observer.onDropped(DropReason.DUPLICATE_LOG_EVENT)
            return
        }

        // Check sleep staleness on any pending waiting tap before handling the new report.
        checkPressCompleteSleepReset()

        val holdMs = upTimeMs - downTimeMs
        if (holdMs < 0L || holdMs >= PRESS_COMPLETE_MAX_HOLD_MS) {
            observer.onDropped(DropReason.HOLD_TOO_LONG)
            return
        }

        if (screenStateAtPress == ScreenLockState.SCREEN_OFF) {
            if (waitingTap != null) {
                cancelAllTimersAndBumpGeneration()
                waitingTap = null
            }
            observer.onDropped(DropReason.SCREEN_OFF)
            return
        }

        val isLong = config.isGestureAllowed(GestureType.LONG, screenStateAtPress) &&
            holdMs >= config.longPressMs

        // If a waiting tap already expired and fired SINGLE, a later tap starting within
        // doubleWindowMs of that waiting tap's upTime does nothing (AGENTS.md §6).
        val expiredUp = expiredWaitingUpTimeMs
        if (expiredUp != null) {
            val gapSinceExpired = downTimeMs - expiredUp
            if (!isLong && gapSinceExpired in 0L..config.doubleWindowMs.toLong()) {
                expiredWaitingUpTimeMs = null
                return
            }
            if (gapSinceExpired > config.doubleWindowMs.toLong() || gapSinceExpired < 0L) {
                expiredWaitingUpTimeMs = null
            }
        }

        val waiting = waitingTap
        val joinsWaiting = waiting != null &&
            (downTimeMs - waiting.upTimeMs) in 0L..config.doubleWindowMs.toLong()

        if (isLong) {
            if (waiting != null && joinsWaiting) {
                // A long press discards a joining waiting tap.
                val combinedState = ScreenLockState.stricterOf(waiting.screenState, screenStateAtPress)
                cancelAllTimersAndBumpGeneration()
                waitingTap = null
                fireIfAllowed(GestureType.LONG, combinedState)
            } else {
                if (waiting != null) {
                    // Non-joining report first fires SINGLE for the waiting tap.
                    cancelAllTimersAndBumpGeneration()
                    waitingTap = null
                    fireIfAllowed(GestureType.SINGLE, waiting.screenState)
                }
                fireIfAllowed(GestureType.LONG, screenStateAtPress)
            }
            return
        }

        // Tap
        if (waiting != null && joinsWaiting) {
            val combinedState = ScreenLockState.stricterOf(waiting.screenState, screenStateAtPress)
            cancelAllTimersAndBumpGeneration()
            waitingTap = null
            fireIfAllowed(GestureType.DOUBLE, combinedState)
            return
        }

        if (waiting != null) {
            cancelAllTimersAndBumpGeneration()
            waitingTap = null
            fireIfAllowed(GestureType.SINGLE, waiting.screenState)
        }

        if (config.isGestureAllowed(GestureType.DOUBLE, screenStateAtPress)) {
            val longMapped = config.isGestureAllowed(GestureType.LONG, screenStateAtPress)
            val longPartMs = if (longMapped) config.longPressMs.toLong() else PRESS_COMPLETE_MAX_HOLD_MS
            val expiryDelayMs = config.doubleWindowMs.toLong() + longPartMs + PRESS_COMPLETE_EXPIRY_BUFFER_MS

            cancelAllTimersAndBumpGeneration()
            val newWaiting = WaitingTap(
                upTimeMs = upTimeMs,
                screenState = screenStateAtPress,
                receivedElapsedMs = clock.elapsedRealtimeMillis(),
                expiryDelayMs = expiryDelayMs,
            )
            waitingTap = newWaiting
            armTimer(expiryDelayMs) {
                val active = waitingTap ?: return@armTimer
                cancelAllTimersAndBumpGeneration()
                waitingTap = null
                expiredWaitingUpTimeMs = active.upTimeMs
                fireIfAllowed(GestureType.SINGLE, active.screenState)
            }
        } else {
            fireIfAllowed(GestureType.SINGLE, screenStateAtPress)
        }
    }

    private fun checkPressCompleteSleepReset() {
        val waiting = waitingTap ?: return
        val elapsedSinceWait = clock.elapsedRealtimeMillis() - waiting.receivedElapsedMs
        if (elapsedSinceWait < 0L || elapsedSinceWait > waiting.expiryDelayMs + SLEEP_GRACE_MS) {
            resetGestureState()
            observer.onDropped(DropReason.STALE_EVENT)
        }
    }

    // =========================================================================
    // Shared helpers
    // =========================================================================

    private fun resetGestureState() {
        cancelAllTimersAndBumpGeneration()
        downUpState = DownUpState.IDLE
        stateEnteredElapsedMs = 0L
        stateExpectedWindowMs = 0L
        waitingTap = null
        expiredWaitingUpTimeMs = null
    }

    private fun cancelAllTimersAndBumpGeneration() {
        generation++
        for (timer in activeTimers) {
            timer.cancel()
        }
        activeTimers.clear()
    }

    private fun armTimer(delayMs: Long, action: () -> Unit) {
        val scheduledGen = generation
        val armedElapsedMs = clock.elapsedRealtimeMillis()
        val cancellable = scheduler.schedule(delayMs) {
            if (scheduledGen != generation) return@schedule
            val actualElapsed = clock.elapsedRealtimeMillis() - armedElapsedMs
            if (actualElapsed < 0L || actualElapsed > delayMs + SLEEP_GRACE_MS) {
                resetGestureState()
                observer.onDropped(DropReason.STALE_TIMER)
                return@schedule
            }
            action()
        }
        activeTimers.add(cancellable)
    }

    private fun fireIfAllowed(gesture: GestureType, screenStateAtDown: ScreenLockState) {
        val mapping = config.mappingFor(gesture)
        if (!config.isMappingAllowed(mapping, screenStateAtDown)) {
            val reason = when {
                !config.enabled -> DropReason.DISABLED_OR_RESET
                screenStateAtDown == ScreenLockState.SCREEN_OFF -> DropReason.SCREEN_OFF
                screenStateAtDown == ScreenLockState.SCREEN_ON_LOCKED &&
                    mapping.action != dev.spearhead.pluskey.core.model.KeyAction.None -> DropReason.LOCKED_BLOCKED
                else -> DropReason.UNMAPPED
            }
            observer.onDropped(reason)
            return
        }
        observer.onGestureFired(gesture, mapping.action)
        actionDispatcher.enqueue(
            ActionRequest(
                gesture = gesture,
                mapping = mapping,
                screenStateAtDown = screenStateAtDown,
                enqueuedElapsedRealtimeMs = clock.elapsedRealtimeMillis(),
            ),
        )
    }

    companion object {
        const val HOLD_GUARD_MS = 10_000L
        const val SLEEP_GRACE_MS = 1_000L
        const val PRESS_COMPLETE_MAX_HOLD_MS = 10_000L
        const val PRESS_COMPLETE_EXPIRY_BUFFER_MS = 100L
        const val DEFAULT_LOG_ACTION_UP = 1
    }
}
