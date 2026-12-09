package dev.spearhead.pluskey.actions

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.annotation.Keep
import dev.spearhead.pluskey.PlusKeyApplication
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.data.SettingsRepository
import dev.spearhead.pluskey.data.plusKeyDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Pure policy check for [TorchActionReceiver] so every guard is JVM unit-tested (AGENTS.md §10, §11).
 */
internal object TorchActionPolicy {
    /**
     * Returns `null` when toggling the flashlight is permitted, or a human-readable rejection reason.
     */
    fun checkRejectionReason(
        settings: PlusKeySettings,
        isInteractive: Boolean,
        isKeyguardLocked: Boolean,
    ): String? {
        if (!settings.enabled) {
            return "Remapping is disabled."
        }
        if (settings.activeBackend != BackendType.SHIZUKU) {
            return "Shizuku backend is not active."
        }
        if (!isInteractive) {
            return "Screen is off."
        }
        if (isKeyguardLocked) {
            val allowedWhileLocked = listOf(
                settings.singlePress,
                settings.doublePress,
                settings.longPress,
            ).any { mapping ->
                mapping.action == KeyAction.ToggleTorch && mapping.allowWhenLocked
            }
            if (!allowedWhileLocked) {
                return "Phone is locked and flashlight is not allowed while locked."
            }
        }
        return null
    }
}

/**
 * DUMP-protected receiver allowing the Shizuku shell UserService to toggle the camera flash
 * via [CameraManager.setTorchMode] (AGENTS.md §11, S10).
 *
 * Security & lifecycle rules:
 * - Manifest requires `android.permission.DUMP` (shell / system only).
 * - Accepts only [ACTION_TOGGLE_TORCH] and reads no untrusted extras.
 * - Independently verifies `enabled`, `activeBackend == SHIZUKU`, and screen/lock rules from DataStore.
 * - Holds no wakelock.
 */
@Keep
class TorchActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TOGGLE_TORCH) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        receiverScope.launch {
            try {
                val (code, message) = withTimeout(RECEIVER_TIMEOUT_MS) {
                    handleToggle(appContext)
                }
                pendingResult.setResult(code, message, null)
            } catch (e: Exception) {
                pendingResult.setResult(
                    RESULT_FAILURE,
                    e.message?.takeIf { it.isNotBlank() } ?: "Flashlight toggle timed out.",
                    null,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleToggle(appContext: Context): Pair<Int, String> {
        val settings = SettingsRepository(appContext.plusKeyDataStore).settings.first()
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val keyguardManager = appContext.getSystemService(KeyguardManager::class.java)
        if (powerManager == null || keyguardManager == null) {
            return RESULT_FAILURE to "Could not verify screen or lock state."
        }

        val rejection = TorchActionPolicy.checkRejectionReason(
            settings = settings,
            isInteractive = powerManager.isInteractive,
            isKeyguardLocked = keyguardManager.isKeyguardLocked,
        )
        if (rejection != null) {
            return RESULT_FAILURE to rejection
        }

        val app = appContext as? PlusKeyApplication
        val controller = app?.torchController ?: TorchController(appContext)
        val result = try {
            controller.toggle()
        } finally {
            if (app == null) {
                controller.close()
            }
        }

        return when (result) {
            is ActionResult.Success -> RESULT_SUCCESS to result.message
            is ActionResult.Failure -> RESULT_FAILURE to result.why
        }
    }

    companion object {
        const val ACTION_TOGGLE_TORCH = "dev.spearhead.pluskey.ACTION_TOGGLE_TORCH"
        const val COMPONENT_CLASS_NAME = ".actions.TorchActionReceiver"
        const val RESULT_SUCCESS = 1
        const val RESULT_FAILURE = 2

        private const val RECEIVER_TIMEOUT_MS = 4_000L
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
