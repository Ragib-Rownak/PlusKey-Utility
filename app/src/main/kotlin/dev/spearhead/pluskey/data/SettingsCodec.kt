package dev.spearhead.pluskey.data

import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.core.model.ThemeMode

/**
 * Pure validation & decoding helpers for persisted settings.
 * Corrupt or unknown values always degrade safely to defaults / [KeyAction.None] (AGENTS.md §5).
 */
object SettingsCodec {

    const val ACTION_NONE = "NONE"
    const val ACTION_LAUNCH_APP = "LAUNCH_APP"
    const val ACTION_OPEN_URI = "OPEN_URI"
    const val ACTION_MEDIA_PLAY_PAUSE = "MEDIA_PLAY_PAUSE"
    const val ACTION_MEDIA_NEXT = "MEDIA_NEXT"
    const val ACTION_MEDIA_PREVIOUS = "MEDIA_PREVIOUS"
    const val ACTION_TOGGLE_DND = "TOGGLE_DND"
    const val ACTION_TOGGLE_TORCH = "TOGGLE_TORCH"
    const val ACTION_LOCK_SCREEN = "LOCK_SCREEN"
    const val ACTION_SCREENSHOT = "SCREENSHOT"

    fun parseBackendType(raw: String?): BackendType = when (raw) {
        BackendType.SHIZUKU.name -> BackendType.SHIZUKU
        BackendType.LOGCAT.name -> BackendType.LOGCAT
        else -> BackendType.NONE
    }

    fun parseThemeMode(raw: String?): ThemeMode = when (raw) {
        ThemeMode.LIGHT.name -> ThemeMode.LIGHT
        ThemeMode.DARK.name -> ThemeMode.DARK
        else -> ThemeMode.SYSTEM
    }

    fun clampLongPressMs(raw: Int?): Int {
        if (raw == null) return PlusKeySettings.DEFAULT_LONG_PRESS_MS
        return raw.coerceIn(
            PlusKeySettings.MIN_LONG_PRESS_MS,
            PlusKeySettings.MAX_LONG_PRESS_MS,
        )
    }

    fun clampDoubleWindowMs(raw: Int?): Int {
        if (raw == null) return PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS
        return raw.coerceIn(
            PlusKeySettings.MIN_DOUBLE_WINDOW_MS,
            PlusKeySettings.MAX_DOUBLE_WINDOW_MS,
        )
    }

    fun actionTypeCode(action: KeyAction): String = when (action) {
        KeyAction.None -> ACTION_NONE
        is KeyAction.LaunchApp -> ACTION_LAUNCH_APP
        is KeyAction.OpenUri -> ACTION_OPEN_URI
        KeyAction.MediaPlayPause -> ACTION_MEDIA_PLAY_PAUSE
        KeyAction.MediaNext -> ACTION_MEDIA_NEXT
        KeyAction.MediaPrevious -> ACTION_MEDIA_PREVIOUS
        KeyAction.ToggleDnd -> ACTION_TOGGLE_DND
        KeyAction.ToggleTorch -> ACTION_TOGGLE_TORCH
        KeyAction.LockScreen -> ACTION_LOCK_SCREEN
        KeyAction.Screenshot -> ACTION_SCREENSHOT
    }

    fun decodeGestureMapping(
        type: String?,
        packageName: String?,
        activityName: String?,
        label: String?,
        uri: String?,
        allowWhenLocked: Boolean?,
    ): GestureMapping {
        val action: KeyAction = when (type) {
            ACTION_NONE, null -> KeyAction.None
            ACTION_LAUNCH_APP -> {
                if (packageName.isNullOrBlank() || activityName.isNullOrBlank()) {
                    return GestureMapping()
                }
                KeyAction.LaunchApp(
                    packageName = packageName,
                    activityName = activityName,
                    label = label.orEmpty(),
                )
            }
            ACTION_OPEN_URI -> {
                if (uri.isNullOrBlank()) return GestureMapping()
                KeyAction.OpenUri(uri)
            }
            ACTION_MEDIA_PLAY_PAUSE -> KeyAction.MediaPlayPause
            ACTION_MEDIA_NEXT -> KeyAction.MediaNext
            ACTION_MEDIA_PREVIOUS -> KeyAction.MediaPrevious
            ACTION_TOGGLE_DND -> KeyAction.ToggleDnd
            ACTION_TOGGLE_TORCH -> KeyAction.ToggleTorch
            ACTION_LOCK_SCREEN -> KeyAction.LockScreen
            ACTION_SCREENSHOT -> KeyAction.Screenshot
            else -> return GestureMapping()
        }
        val locked = (allowWhenLocked == true) && action.supportsAllowWhenLocked
        return GestureMapping(action = action, allowWhenLocked = locked)
    }
}
