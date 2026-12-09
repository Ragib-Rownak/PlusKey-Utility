package dev.spearhead.pluskey.backend.logcat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.spearhead.pluskey.PlusKeyApplication
import dev.spearhead.pluskey.core.model.BackendType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles BOOT_COMPLETED and MY_PACKAGE_REPLACED for both backends (AGENTS.md §7, §8.4):
 * - Backend B (Logcat): posts a 'Tap to resume' notification ONLY (never starts logcat in background).
 * - Backend A (Shizuku): triggers [dev.spearhead.pluskey.backend.BackendController.onBootOrPackageReplaced]
 *   so if Nightzuku is running it rebinds and pushes config without opening the UI, and otherwise
 *   clears stale pre-reboot daemon flags or stops stray daemons.
 */
class ResumeNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val app = appContext as? PlusKeyApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = app.settingsRepository.settings.first()
                if (settings.enabled && settings.activeBackend == BackendType.LOGCAT) {
                    LogcatNotifications.postResumeNotification(appContext)
                }
                app.backendController.onBootOrPackageReplaced()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
