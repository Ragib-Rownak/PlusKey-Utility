package dev.spearhead.pluskey.actions

import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TorchActionPolicyTest {

    private val activeShizukuSettings = PlusKeySettings(
        activeBackend = BackendType.SHIZUKU,
        enabled = true,
        singlePress = GestureMapping(action = KeyAction.ToggleTorch, allowWhenLocked = false),
    )

    @Test
    fun allowsWhenEnabledShizukuAndUnlocked() {
        assertNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings,
                isInteractive = true,
                isKeyguardLocked = false,
            ),
        )
    }

    @Test
    fun allowsTestWhenUnlockedEvenBeforeTorchMappingSaved() {
        val unsavedSettings = PlusKeySettings(
            activeBackend = BackendType.SHIZUKU,
            enabled = true,
        )
        assertNull(
            TorchActionPolicy.checkRejectionReason(
                settings = unsavedSettings,
                isInteractive = true,
                isKeyguardLocked = false,
            ),
        )
    }

    @Test
    fun rejectsWhenDisabledOrWrongBackend() {
        assertNotNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings.copy(enabled = false),
                isInteractive = true,
                isKeyguardLocked = false,
            ),
        )
        assertNotNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings.copy(activeBackend = BackendType.LOGCAT),
                isInteractive = true,
                isKeyguardLocked = false,
            ),
        )
        assertNotNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings.copy(activeBackend = BackendType.NONE),
                isInteractive = true,
                isKeyguardLocked = false,
            ),
        )
    }

    @Test
    fun rejectsWhenScreenOff() {
        assertNotNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings.copy(
                    singlePress = GestureMapping(action = KeyAction.ToggleTorch, allowWhenLocked = true),
                ),
                isInteractive = false,
                isKeyguardLocked = true,
            ),
        )
    }

    @Test
    fun enforcesAllowWhenLockedOnLockScreen() {
        assertNotNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings,
                isInteractive = true,
                isKeyguardLocked = true,
            ),
        )
        assertNull(
            TorchActionPolicy.checkRejectionReason(
                settings = activeShizukuSettings.copy(
                    longPress = GestureMapping(action = KeyAction.ToggleTorch, allowWhenLocked = true),
                ),
                isInteractive = true,
                isKeyguardLocked = true,
            ),
        )
    }
}
