package dev.spearhead.pluskey.core.engine

import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction

class FakeClock(
    initialUptimeMs: Long = 1_000L,
    initialElapsedRealtimeMs: Long = 10_000L,
) : EngineClock {
    var uptimeMs: Long = initialUptimeMs
    var elapsedMs: Long = initialElapsedRealtimeMs

    override fun uptimeMillis(): Long = uptimeMs
    override fun elapsedRealtimeMillis(): Long = elapsedMs

    /** Advances both uptime and elapsedRealtime equally (awake device). */
    fun advanceAwake(deltaMs: Long) {
        require(deltaMs >= 0L)
        uptimeMs += deltaMs
        elapsedMs += deltaMs
    }

    /** Advances elapsedRealtime while uptime stays frozen (device deep sleep). */
    fun sleep(durationMs: Long) {
        require(durationMs >= 0L)
        elapsedMs += durationMs
    }
}

class FakeScheduler(
    private val clock: FakeClock,
) : EngineScheduler {

    private data class ScheduledTask(
        val id: Long,
        val fireAtUptimeMs: Long,
        val runnable: Runnable,
        var cancelled: Boolean = false,
    )

    private var nextId = 0L
    private val tasks = ArrayList<ScheduledTask>()

    val pendingCount: Int
        get() = tasks.count { !it.cancelled }

    override fun schedule(delayMs: Long, task: Runnable): Cancellable {
        val scheduled = ScheduledTask(
            id = nextId++,
            fireAtUptimeMs = clock.uptimeMs + delayMs,
            runnable = task,
        )
        tasks.add(scheduled)
        return Cancellable { scheduled.cancelled = true }
    }

    /**
     * Advances awake time by [deltaMs], firing due uptime timers in chronological order.
     */
    fun advanceAwakeBy(deltaMs: Long) {
        require(deltaMs >= 0L)
        val targetUptime = clock.uptimeMs + deltaMs
        while (true) {
            val next = tasks
                .filter { !it.cancelled && it.fireAtUptimeMs <= targetUptime }
                .minWithOrNull(compareBy<ScheduledTask> { it.fireAtUptimeMs }.thenBy { it.id })
                ?: break

            val step = next.fireAtUptimeMs - clock.uptimeMs
            if (step > 0L) {
                clock.advanceAwake(step)
            }
            next.cancelled = true
            tasks.remove(next)
            next.runnable.run()
        }
        val remaining = targetUptime - clock.uptimeMs
        if (remaining > 0L) {
            clock.advanceAwake(remaining)
        }
    }

    /**
     * Simulates deep sleep (only elapsedRealtime advances; uptime timers do NOT fire while asleep).
     */
    fun sleepFor(durationMs: Long) {
        clock.sleep(durationMs)
    }
}

class RecordingActionRunner(
    var completeImmediately: Boolean = true,
) : AsyncActionRunner {

    data class Invocation(
        val request: ActionRequest,
        val complete: () -> Unit,
        var cancelled: Boolean = false,
    )

    val invocations = ArrayList<Invocation>()

    val executedGestures: List<GestureType>
        get() = invocations.map { it.request.gesture }

    val executedActions: List<KeyAction>
        get() = invocations.map { it.request.mapping.action }

    override fun start(request: ActionRequest, onComplete: () -> Unit): ActionExecutionHandle {
        lateinit var invocation: Invocation
        invocation = Invocation(
            request = request,
            complete = { onComplete() },
        )
        invocations.add(invocation)
        if (completeImmediately) {
            onComplete()
        }
        return ActionExecutionHandle { invocation.cancelled = true }
    }
}

class RecordingObserver : GestureObserver {
    val fired = ArrayList<Pair<GestureType, KeyAction>>()
    val dropped = ArrayList<DropReason>()

    override fun onGestureFired(gesture: GestureType, action: KeyAction) {
        fired.add(gesture to action)
    }

    override fun onDropped(reason: DropReason) {
        dropped.add(reason)
    }
}

class TestEngineHarness(
    initialScreenState: ScreenLockState = ScreenLockState.SCREEN_ON_UNLOCKED,
    completeActionsImmediately: Boolean = true,
) {
    val clock = FakeClock()
    val scheduler = FakeScheduler(clock)
    var screenState: ScreenLockState = initialScreenState
    val runner = RecordingActionRunner(completeImmediately = completeActionsImmediately)
    val observer = RecordingObserver()
    val dispatcher = ActionDispatcher(
        clock = clock,
        scheduler = scheduler,
        screenLockProvider = { screenState },
        runner = runner,
        observer = observer,
    )
    val engine = GestureEngine(
        clock = clock,
        scheduler = scheduler,
        screenLockProvider = { screenState },
        actionDispatcher = dispatcher,
        observer = observer,
    )

    fun configure(
        enabled: Boolean = true,
        single: GestureMapping = GestureMapping(KeyAction.MediaPlayPause, allowWhenLocked = true),
        double: GestureMapping = GestureMapping(KeyAction.MediaNext, allowWhenLocked = true),
        long: GestureMapping = GestureMapping(KeyAction.ToggleTorch, allowWhenLocked = true),
        longPressMs: Int = 500,
        doubleWindowMs: Int = 300,
        actionSupport: ActionSupportChecker = ActionSupportChecker.ALL_SUPPORTED,
    ) {
        engine.updateConfig(
            GestureEngineConfig(
                enabled = enabled,
                singlePress = single,
                doublePress = double,
                longPress = long,
                longPressMs = longPressMs,
                doubleWindowMs = doubleWindowMs,
                actionSupport = actionSupport,
            ),
        )
    }

    fun tap(holdMs: Long = 80L) {
        engine.onKeyDown()
        scheduler.advanceAwakeBy(holdMs)
        engine.onKeyUp()
    }
}
