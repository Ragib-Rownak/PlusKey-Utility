package dev.spearhead.pluskey.core.engine

fun interface ActionExecutionHandle {
    fun cancel()
}

fun interface AsyncActionRunner {
    /**
     * Begins executing [request] on the action worker and invokes [onComplete] when finished.
     * The returned [ActionExecutionHandle] cancels the running action on timeout or stop.
     */
    fun start(request: ActionRequest, onComplete: () -> Unit): ActionExecutionHandle
}

/**
 * Serializes action execution on one worker (AGENTS.md §6):
 * - 5 s execution timeout per action.
 * - At most 1 queued action while another is running; extras are dropped.
 * - Queued actions older than 2 s (by elapsedRealtime) are dropped before running.
 * - Screen/lock rules are re-checked right before executing; the stricter of Down vs execute wins.
 * - Stop, switch, disable, and config change drop queued actions.
 */
class ActionDispatcher(
    private val clock: EngineClock,
    private val scheduler: EngineScheduler,
    private val screenLockProvider: ScreenLockProvider,
    private val runner: AsyncActionRunner,
    private val observer: GestureObserver = GestureObserver.NO_OP,
) {
    private var config: GestureEngineConfig = GestureEngineConfig()
    private var inFlight: Boolean = false
    private var inFlightGeneration: Long = 0L
    private var inFlightHandle: ActionExecutionHandle? = null
    private var inFlightTimeout: Cancellable? = null
    private var queuedRequest: ActionRequest? = null

    val hasQueuedAction: Boolean
        get() = queuedRequest != null

    val isExecuting: Boolean
        get() = inFlight

    fun updateConfig(newConfig: GestureEngineConfig) {
        config = newConfig
        dropQueued()
    }

    fun enqueue(request: ActionRequest) {
        if (!config.enabled) {
            observer.onDropped(DropReason.DISABLED_OR_RESET)
            return
        }
        if (!inFlight) {
            tryStart(request)
        } else if (queuedRequest == null) {
            queuedRequest = request
        } else {
            observer.onDropped(DropReason.QUEUE_OVERFLOW)
        }
    }

    fun dropQueued() {
        if (queuedRequest != null) {
            queuedRequest = null
            observer.onDropped(DropReason.DISABLED_OR_RESET)
        }
    }

    fun stopAndClear() {
        dropQueued()
        inFlightGeneration++
        inFlightTimeout?.cancel()
        inFlightTimeout = null
        val handle = inFlightHandle
        inFlightHandle = null
        inFlight = false
        handle?.cancel()
    }

    private fun tryStart(request: ActionRequest) {
        val nowElapsed = clock.elapsedRealtimeMillis()
        val ageMs = nowElapsed - request.enqueuedElapsedRealtimeMs
        if (ageMs < 0L || ageMs > MAX_QUEUED_AGE_MS) {
            observer.onDropped(DropReason.STALE_QUEUED_ACTION)
            drainQueue()
            return
        }

        if (!config.enabled) {
            observer.onDropped(DropReason.DISABLED_OR_RESET)
            drainQueue()
            return
        }

        val currentScreenState = screenLockProvider.currentState()
        val effectiveState = ScreenLockState.stricterOf(request.screenStateAtDown, currentScreenState)
        if (!config.isMappingAllowed(request.mapping, effectiveState)) {
            val reason = when (effectiveState) {
                ScreenLockState.SCREEN_OFF -> DropReason.SCREEN_OFF
                ScreenLockState.SCREEN_ON_LOCKED -> DropReason.LOCKED_BLOCKED
                ScreenLockState.SCREEN_ON_UNLOCKED -> DropReason.UNMAPPED
            }
            observer.onDropped(reason)
            drainQueue()
            return
        }

        val gen = ++inFlightGeneration
        inFlight = true
        inFlightTimeout = scheduler.schedule(ACTION_TIMEOUT_MS) {
            onTimeout(gen)
        }

        var completedSynchronously = false
        var started = false
        val handle = runner.start(request) {
            if (!started) {
                completedSynchronously = true
            } else {
                onExecutionFinished(gen)
            }
        }
        started = true

        if (completedSynchronously) {
            onExecutionFinished(gen)
        } else if (inFlight && inFlightGeneration == gen) {
            inFlightHandle = handle
        } else {
            // Timed out or stopped during start
            handle.cancel()
        }
    }

    private fun onExecutionFinished(gen: Long) {
        if (!inFlight || inFlightGeneration != gen) return
        inFlightTimeout?.cancel()
        inFlightTimeout = null
        inFlightHandle = null
        inFlight = false
        drainQueue()
    }

    private fun onTimeout(gen: Long) {
        if (!inFlight || inFlightGeneration != gen) return
        inFlightTimeout = null
        val handle = inFlightHandle
        inFlightHandle = null
        inFlight = false
        inFlightGeneration++
        handle?.cancel()
        observer.onDropped(DropReason.TIMEOUT)
        drainQueue()
    }

    private fun drainQueue() {
        val next = queuedRequest ?: return
        queuedRequest = null
        tryStart(next)
    }

    companion object {
        const val ACTION_TIMEOUT_MS = 5_000L
        const val MAX_QUEUED_AGE_MS = 2_000L
    }
}
