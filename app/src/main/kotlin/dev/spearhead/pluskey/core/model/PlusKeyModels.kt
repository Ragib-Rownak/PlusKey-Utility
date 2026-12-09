package dev.spearhead.pluskey.core.model

enum class BackendType {
    NONE,
    SHIZUKU,
    LOGCAT,
}

enum class GestureType {
    SINGLE,
    DOUBLE,
    LONG,
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * Honest backend status states (AGENTS.md §5).
 * UI must never show green/ready styling for any state other than [Listening].
 */
enum class BackendStatus {
    Disabled,
    NeedsSetup,
    Starting,
    Unconfirmed,
    Listening,
    Stopped,
    StopUnconfirmed,
    Error,
    ;

    val isConfirmedListening: Boolean
        get() = this == Listening
}

/**
 * Closed typed set of allowed actions (AGENTS.md §3, §9).
 */
sealed interface KeyAction {
    data object None : KeyAction

    data class LaunchApp(
        val packageName: String,
        val activityName: String,
        val label: String = "",
    ) : KeyAction

    data class OpenUri(val uri: String) : KeyAction

    data object MediaPlayPause : KeyAction

    data object MediaNext : KeyAction

    data object MediaPrevious : KeyAction

    data object ToggleDnd : KeyAction

    data object ToggleTorch : KeyAction

    data object LockScreen : KeyAction

    data object Screenshot : KeyAction

    val supportsAllowWhenLocked: Boolean
        get() = when (this) {
            MediaPlayPause,
            MediaNext,
            MediaPrevious,
            ToggleTorch,
            -> true
            else -> false
        }
}

data class GestureMapping(
    val action: KeyAction = KeyAction.None,
    val allowWhenLocked: Boolean = false,
)

data class PlusKeySettings(
    val activeBackend: BackendType = BackendType.NONE,
    val enabled: Boolean = false,
    val singlePress: GestureMapping = GestureMapping(),
    val doublePress: GestureMapping = GestureMapping(),
    val longPress: GestureMapping = GestureMapping(),
    val longPressMs: Int = DEFAULT_LONG_PRESS_MS,
    val doubleWindowMs: Int = DEFAULT_DOUBLE_WINDOW_MS,
    val configRevision: Long = 0L,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
) {
    fun mappingFor(gesture: GestureType): GestureMapping = when (gesture) {
        GestureType.SINGLE -> singlePress
        GestureType.DOUBLE -> doublePress
        GestureType.LONG -> longPress
    }

    companion object {
        const val DEFAULT_LONG_PRESS_MS = 500
        const val MIN_LONG_PRESS_MS = 300
        const val MAX_LONG_PRESS_MS = 1500

        const val DEFAULT_DOUBLE_WINDOW_MS = 300
        const val MIN_DOUBLE_WINDOW_MS = 200
        const val MAX_DOUBLE_WINDOW_MS = 600
    }
}
