package dev.spearhead.pluskey.actions

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import dev.spearhead.pluskey.core.engine.ActionSupportChecker
import dev.spearhead.pluskey.core.model.KeyAction
import java.io.Closeable

/**
 * In-process app action executor used by Backend B (Logcat) and the M3 Test buttons (AGENTS.md §9).
 */
class AppActionExecutor(
    private val context: Context,
    private val sharedTorchController: TorchController? = null,
) : Closeable {

    private val appContext = context.applicationContext
    private val ownsTorchController = sharedTorchController == null
    private val torchController = sharedTorchController ?: TorchController(appContext)

    fun startTracking() {
        torchController.startTracking()
    }

    override fun close() {
        if (ownsTorchController) {
            torchController.close()
        }
    }

    fun execute(action: KeyAction): ActionResult = when (action) {
        KeyAction.None -> ActionResult.Failure(
            whatHappened = "No action selected.",
            why = "This gesture is set to None.",
            fix = "Choose an action or app before testing.",
        )

        is KeyAction.LaunchApp -> executeLaunchApp(action)
        is KeyAction.OpenUri -> executeOpenUri(action)
        KeyAction.MediaPlayPause -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Play / pause")
        KeyAction.MediaNext -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track")
        KeyAction.MediaPrevious -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track")
        KeyAction.ToggleDnd -> executeToggleDnd()
        KeyAction.ToggleTorch -> torchController.toggle()
        KeyAction.LockScreen -> ActionResult.Failure(
            whatHappened = "Lock screen is not available here.",
            why = "Only the Shizuku backend can lock the screen.",
            fix = "Choose Shizuku once Backend A is enabled.",
        )

        KeyAction.Screenshot -> ActionResult.Failure(
            whatHappened = "Screenshot is not available here.",
            why = "Only the Shizuku backend can trigger screenshots.",
            fix = "Choose Shizuku once Backend A is enabled.",
        )
    }

    private fun executeLaunchApp(action: KeyAction.LaunchApp): ActionResult {
        if (!UriValidator.isValidComponent(action.packageName, action.activityName)) {
            return ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = "Saved package or activity name is invalid.",
                fix = "Pick the app again from the list.",
            )
        }

        if (!Settings.canDrawOverlays(appContext)) {
            return ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = "\"Display over other apps\" is off, which Android requires to launch apps from the background.",
                fix = "Allow Display over other apps for PlusKey Utility, then try again.",
                settingsShortcut = SettingsShortcut.OVERLAY_PERMISSION,
            )
        }

        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(action.packageName, action.activityName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

        return try {
            appContext.startActivity(intent)
            val name = action.label.ifBlank { action.packageName }
            ActionResult.Success("Opened $name.")
        } catch (_: ActivityNotFoundException) {
            ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = "The selected app is no longer installed or its launcher activity changed.",
                fix = "Choose another app or reinstall it.",
            )
        } catch (e: SecurityException) {
            ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "Android blocked launching this activity.",
                fix = "Choose a different launcher app.",
            )
        } catch (e: RuntimeException) {
            ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "Android rejected launching this app.",
                fix = "Check app permissions and try again.",
            )
        }
    }

    private fun executeOpenUri(action: KeyAction.OpenUri): ActionResult {
        val (intent, validation) = UriValidator.buildSafeAndroidIntent(
            rawInput = action.uri,
            ownPackageName = appContext.packageName,
        )
        if (intent == null || validation is UriValidationResult.Invalid) {
            val error = (validation as? UriValidationResult.Invalid)?.error
                ?: UriValidationError.MISSING_SCHEME
            return ActionResult.Failure(
                whatHappened = "Could not open link.",
                why = uriValidationReason(error),
                fix = uriValidationFix(error),
            )
        }

        if (!Settings.canDrawOverlays(appContext)) {
            return ActionResult.Failure(
                whatHappened = "Could not open link.",
                why = "\"Display over other apps\" is off, which Android requires to launch activities from the background.",
                fix = "Allow Display over other apps for PlusKey Utility, then try again.",
                settingsShortcut = SettingsShortcut.OVERLAY_PERMISSION,
            )
        }

        return try {
            appContext.startActivity(intent)
            ActionResult.Success("Opened link.")
        } catch (_: ActivityNotFoundException) {
            ActionResult.Failure(
                whatHappened = "Could not open link.",
                why = "No installed app can handle this link or intent.",
                fix = "Check the URI or install an app that handles it.",
            )
        } catch (e: SecurityException) {
            ActionResult.Failure(
                whatHappened = "Could not open link.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "Android denied permission to start that activity.",
                fix = "Use an exported activity or a standard link.",
            )
        } catch (e: RuntimeException) {
            ActionResult.Failure(
                whatHappened = "Could not open link.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "The target rejected the intent.",
                fix = "Check the URI syntax and try again.",
            )
        }
    }

    private fun dispatchMediaKey(keyCode: Int, label: String): ActionResult {
        val audioManager = appContext.getSystemService(AudioManager::class.java)
            ?: return ActionResult.Failure(
                whatHappened = "Could not send $label.",
                why = "Audio service is unavailable.",
                fix = "Try again.",
            )
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        return ActionResult.Success("Sent $label media key.")
    }

    private fun executeToggleDnd(): ActionResult {
        val nm = appContext.getSystemService(NotificationManager::class.java)
            ?: return ActionResult.Failure(
                whatHappened = "Could not toggle Do not disturb.",
                why = "Notification service is unavailable.",
                fix = "Try again.",
            )

        if (!nm.isNotificationPolicyAccessGranted) {
            return ActionResult.Failure(
                whatHappened = "Could not toggle Do not disturb.",
                why = "Do not disturb access is not granted.",
                fix = "Allow Do not disturb access for PlusKey Utility, then try again.",
                settingsShortcut = SettingsShortcut.DND_ACCESS,
            )
        }

        return try {
            val current = nm.currentInterruptionFilter
            if (current == NotificationManager.INTERRUPTION_FILTER_ALL) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                ActionResult.Success("Do not disturb turned on (priority).")
            } else {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                // Android 15+ apps only control their own implicit DND rule.
                if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
                    ActionResult.Success(
                        "Turned off PlusKey Utility's DND rule. Another system DND rule is still active.",
                    )
                } else {
                    ActionResult.Success("Do not disturb turned off.")
                }
            }
        } catch (e: SecurityException) {
            ActionResult.Failure(
                whatHappened = "Could not toggle Do not disturb.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "Do not disturb permission was revoked.",
                fix = "Re-enable Do not disturb access in system settings.",
                settingsShortcut = SettingsShortcut.DND_ACCESS,
            )
        }
    }

    companion object {
        val APP_SUPPORTED_ACTIONS = ActionSupportChecker { action ->
            when (action) {
                KeyAction.None,
                KeyAction.LockScreen,
                KeyAction.Screenshot,
                -> false
                else -> true
            }
        }

        fun uriValidationReason(error: UriValidationError): String = when (error) {
            UriValidationError.EMPTY -> "The link field is empty."
            UriValidationError.MISSING_SCHEME -> "That link is not valid."
            UriValidationError.FORBIDDEN_SCHEME -> "Links using file, content, javascript, or data are blocked."
            UriValidationError.INVALID_INTENT_SYNTAX -> "The intent URI could not be parsed."
            UriValidationError.INTENT_SELECTOR_NOT_ALLOWED -> "Intent selectors are not allowed."
            UriValidationError.INTENT_TARGETS_SELF -> "An intent URI cannot target PlusKey Utility."
            UriValidationError.INTENT_FORBIDDEN_DATA_SCHEME -> "The intent data URI uses a blocked scheme (file, content, javascript, or data)."
            UriValidationError.INTENT_GRANT_URI_PERMISSION_NOT_ALLOWED -> "Intent URI permission grant flags are not allowed."
            UriValidationError.INTENT_EMPTY_TARGET -> "The intent URI has no action, component, package, or data."
        }

        fun uriValidationFix(error: UriValidationError): String = when (error) {
            UriValidationError.EMPTY,
            UriValidationError.MISSING_SCHEME,
            -> "Use a full link such as https://example.com or an intent: URI."
            UriValidationError.FORBIDDEN_SCHEME,
            UriValidationError.INTENT_FORBIDDEN_DATA_SCHEME,
            -> "Use a standard scheme such as https: or an app deep link."
            UriValidationError.INVALID_INTENT_SYNTAX -> "Check the intent:...#Intent;...;end format."
            UriValidationError.INTENT_SELECTOR_NOT_ALLOWED -> "Remove SEL from the intent URI."
            UriValidationError.INTENT_TARGETS_SELF -> "Target a different app."
            UriValidationError.INTENT_GRANT_URI_PERMISSION_NOT_ALLOWED -> "Remove FLAG_GRANT_*_URI_PERMISSION from launchFlags."
            UriValidationError.INTENT_EMPTY_TARGET -> "Add an action, component, package, or data URI."
        }
    }
}
