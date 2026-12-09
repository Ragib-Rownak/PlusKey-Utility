package dev.spearhead.pluskey.data

import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.core.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {

    @Test
    fun corruptValuesLoadAsDefaults() {
        assertEquals(BackendType.NONE, SettingsCodec.parseBackendType("CORRUPT"))
        assertEquals(BackendType.NONE, SettingsCodec.parseBackendType(null))
        assertEquals(ThemeMode.SYSTEM, SettingsCodec.parseThemeMode("INVALID"))
        assertEquals(ThemeMode.SYSTEM, SettingsCodec.parseThemeMode(null))
        assertEquals(
            GestureMapping(KeyAction.None, false),
            SettingsCodec.decodeGestureMapping("UNKNOWN", null, null, null, null, true),
        )
        assertEquals(
            GestureMapping(KeyAction.None, false),
            SettingsCodec.decodeGestureMapping(
                SettingsCodec.ACTION_LAUNCH_APP,
                packageName = "",
                activityName = "Main",
                label = "Broken",
                uri = null,
                allowWhenLocked = false,
            ),
        )
        assertEquals(
            GestureMapping(KeyAction.None, false),
            SettingsCodec.decodeGestureMapping(
                SettingsCodec.ACTION_OPEN_URI,
                packageName = null,
                activityName = null,
                label = null,
                uri = "   ",
                allowWhenLocked = false,
            ),
        )
    }

    @Test
    fun timingValuesClampToSpecBounds() {
        assertEquals(PlusKeySettings.DEFAULT_LONG_PRESS_MS, SettingsCodec.clampLongPressMs(null))
        assertEquals(PlusKeySettings.MIN_LONG_PRESS_MS, SettingsCodec.clampLongPressMs(100))
        assertEquals(PlusKeySettings.MAX_LONG_PRESS_MS, SettingsCodec.clampLongPressMs(5000))

        assertEquals(PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS, SettingsCodec.clampDoubleWindowMs(null))
        assertEquals(PlusKeySettings.MIN_DOUBLE_WINDOW_MS, SettingsCodec.clampDoubleWindowMs(50))
        assertEquals(PlusKeySettings.MAX_DOUBLE_WINDOW_MS, SettingsCodec.clampDoubleWindowMs(2000))
    }

    @Test
    fun allowWhenLockedOnlyAllowedForMediaAndTorch() {
        assertEquals(
            GestureMapping(KeyAction.ToggleTorch, allowWhenLocked = true),
            SettingsCodec.decodeGestureMapping(
                type = SettingsCodec.ACTION_TOGGLE_TORCH,
                packageName = null,
                activityName = null,
                label = null,
                uri = null,
                allowWhenLocked = true,
            ),
        )

        assertEquals(
            GestureMapping(KeyAction.ToggleDnd, allowWhenLocked = false),
            SettingsCodec.decodeGestureMapping(
                type = SettingsCodec.ACTION_TOGGLE_DND,
                packageName = null,
                activityName = null,
                label = null,
                uri = null,
                allowWhenLocked = true,
            ),
        )
    }

    @Test
    fun onlyListeningCountsAsConfirmedListening() {
        for (status in BackendStatus.entries) {
            if (status == BackendStatus.Listening) {
                assertTrue(status.isConfirmedListening)
            } else {
                assertFalse("Status $status must not be treated as confirmed listening", status.isConfirmedListening)
            }
        }
    }
}
