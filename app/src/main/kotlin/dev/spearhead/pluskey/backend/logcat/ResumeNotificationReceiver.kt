package dev.spearhead.pluskey.backend.logcat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.data.SettingsRepository
import dev.spearhead.pluskey.data.plusKeyDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Posts a 'Tap to resume' notification after reboot or app update when Backend B (Logcat)
 * is enabled (AGENTS.md §8.4). Never starts the logcat process or foreground service in
 * the background, because Android 13+ log consent requires a visible foreground Activity.
 */
class ResumeNotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext.plusKeyDataStore).settings.first()
                if (settings.enabled && settings.activeBackend == BackendType.LOGCAT) {
                    LogcatNotifications.postResumeNotification(appContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
