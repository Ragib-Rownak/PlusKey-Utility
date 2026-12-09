package dev.spearhead.pluskey.core.engine

import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings

/**
 * Clock abstraction so GestureEngine and ActionDispatcher can be tested deterministically,
 * including deep-sleep scenarios where uptime freezes while elapsedRealtime advances.
 */
interface EngineClock {
    fun uptimeMillis(): Long
    fun elapsedRealtimeMillis(): Long
}

fun interface Cancellable {
    fun cancel()
}

/**
 * Uptime-based timer scheduler (implemented via Handler in production, FakeScheduler in tests).
 */
interface EngineScheduler {
    fun schedule(delayMs: Long, task: Runnable): Cancellable
}

/**
 * Screen and lock state ordered by strictness (AGENTS.md §10).
 * SCREEN_OFF (including AOD) > SCREEN_ON_LOCKED > SCREEN_ON_UNLOCKED.
 */
enum class ScreenLockState(private val strictness: Int) {
    SCREEN_ON_UNLOCKED(0),
    SCREEN_ON_LOCKED(1),
    SCREEN_OFF(2),
    ;

    companion object {
        fun stricterOf(a: ScreenLockState, b: ScreenLockState): ScreenLockState =
            if (a.strictness >= b.strictness) a else b
    }
}

fun interface ScreenLockProvider {
    fun currentState(): ScreenLockState
}

fun interface ActionSupportChecker {
    fun isSupported(action: KeyAction): Boolean

    companion object {
        val ALL_SUPPORTED = ActionSupportChecker { it != KeyAction.None }
    }
}

data class GestureEngineConfig(
    val enabled: Boolean = false,
    val singlePress: GestureMapping = GestureMapping(),
    val doublePress: GestureMapping = GestureMapping(),
    val longPress: GestureMapping = GestureMapping(),
    val longPressMs: Int = PlusKeySettings.DEFAULT_LONG_PRESS_MS,
    val doubleWindowMs: Int = PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS,
    val actionSupport: ActionSupportChecker = ActionSupportChecker.ALL_SUPPORTED,
) {
    fun mappingFor(gesture: GestureType): GestureMapping = when (gesture) {
        GestureType.SINGLE -> singlePress
        GestureType.DOUBLE -> doublePress
        GestureType.LONG -> longPress
    }

    fun isMappingAllowed(mapping: GestureMapping, screenState: ScreenLockState): Boolean {
        if (!enabled) return false
        if (mapping.action == KeyAction.None) return false
        if (!actionSupport.isSupported(mapping.action)) return false
        return when (screenState) {
            ScreenLockState.SCREEN_OFF -> false
            ScreenLockState.SCREEN_ON_LOCKED ->
                mapping.allowWhenLocked && mapping.action.supportsAllowWhenLocked
            ScreenLockState.SCREEN_ON_UNLOCKED -> true
        }
    }

    fun isGestureAllowed(gesture: GestureType, screenState: ScreenLockState): Boolean =
        isMappingAllowed(mappingFor(gesture), screenState)
}

data class ActionRequest(
    val gesture: GestureType,
    val mapping: GestureMapping,
    val screenStateAtDown: ScreenLockState,
    val enqueuedElapsedRealtimeMs: Long,
)

enum class DropReason {
    SCREEN_OFF,
    LOCKED_BLOCKED,
    UNMAPPED,
    STALE_EVENT,
    STALE_TIMER,
    STALE_QUEUED_ACTION,
    QUEUE_OVERFLOW,
    DUPLICATE_LOG_EVENT,
    HOLD_TOO_LONG,
    DISABLED_OR_RESET,
    TIMEOUT,
}

interface GestureObserver {
    fun onGestureFired(gesture: GestureType, action: KeyAction) {}
    fun onDropped(reason: DropReason) {}

    companion object {
        val NO_OP = object : GestureObserver {}
    }
}
