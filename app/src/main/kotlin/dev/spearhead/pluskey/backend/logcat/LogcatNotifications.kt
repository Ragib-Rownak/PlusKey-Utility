package dev.spearhead.pluskey.backend.logcat

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.spearhead.pluskey.MainActivity
import dev.spearhead.pluskey.R

/**
 * Quiet ongoing foreground notification + 'Tap to resume' notification for Backend B (AGENTS.md §8.4).
 * All PendingIntents are explicit and immutable (AGENTS.md §11).
 */
object LogcatNotifications {

    const val CHANNEL_LISTENER = "pluskey_logcat_listener"
    const val CHANNEL_RESUME = "pluskey_logcat_resume"

    const val NOTIFICATION_ID_LISTENER = 4101
    const val NOTIFICATION_ID_RESUME = 4102

    private const val REQUEST_CODE_OPEN_APP = 5101
    private const val REQUEST_CODE_STOP_SERVICE = 5102
    private const val REQUEST_CODE_RESUME_APP = 5103

    fun areNotificationsAllowed(context: Context): Boolean {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return

        val listenerChannel = NotificationChannel(
            CHANNEL_LISTENER,
            context.getString(R.string.logcat_notif_channel_listener_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.logcat_notif_channel_listener_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val resumeChannel = NotificationChannel(
            CHANNEL_RESUME,
            context.getString(R.string.logcat_notif_channel_resume_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.logcat_notif_channel_resume_desc)
            setShowBadge(false)
        }

        nm.createNotificationChannel(listenerChannel)
        nm.createNotificationChannel(resumeChannel)
    }

    fun buildListenerNotification(context: Context, isConfirmedListening: Boolean): Notification {
        ensureChannels(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val stopServiceIntent = Intent(context, LogcatListenerService::class.java).apply {
            action = LogcatListenerService.ACTION_STOP_FROM_NOTIFICATION
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            REQUEST_CODE_STOP_SERVICE,
            stopServiceIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val title = if (isConfirmedListening) {
            context.getString(R.string.logcat_notif_listening_title)
        } else {
            context.getString(R.string.logcat_notif_unconfirmed_title)
        }
        val text = if (isConfirmedListening) {
            context.getString(R.string.logcat_notif_listening_text)
        } else {
            context.getString(R.string.logcat_notif_unconfirmed_text)
        }

        val stopAction = Notification.Action.Builder(
            null,
            context.getString(R.string.logcat_notif_action_stop),
            stopPendingIntent,
        ).build()

        return Notification.Builder(context, CHANNEL_LISTENER)
            .setSmallIcon(R.drawable.ic_touch_app)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openAppPendingIntent)
            .addAction(stopAction)
            .build()
    }

    fun updateListenerNotification(context: Context, isConfirmedListening: Boolean) {
        if (!areNotificationsAllowed(context)) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID_LISTENER, buildListenerNotification(context, isConfirmedListening))
    }

    fun postResumeNotification(context: Context) {
        if (!areNotificationsAllowed(context)) return
        ensureChannels(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_RESUME_APP,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = Notification.Builder(context, CHANNEL_RESUME)
            .setSmallIcon(R.drawable.ic_touch_app)
            .setContentTitle(context.getString(R.string.logcat_notif_resume_title))
            .setContentText(context.getString(R.string.logcat_notif_resume_text))
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent)
            .build()

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID_RESUME, notification)
    }

    fun cancelResumeNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(NOTIFICATION_ID_RESUME)
    }
}
