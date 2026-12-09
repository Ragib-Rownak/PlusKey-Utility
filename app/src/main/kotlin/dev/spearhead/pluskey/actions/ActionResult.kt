package dev.spearhead.pluskey.actions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

enum class SettingsShortcut {
    OVERLAY_PERMISSION,
    DND_ACCESS,
}

sealed interface ActionResult {
    data class Success(val message: String) : ActionResult

    /**
     * Plain error following AGENTS.md §11: what happened, why, and one concrete fix.
     */
    data class Failure(
        val whatHappened: String,
        val why: String,
        val fix: String,
        val settingsShortcut: SettingsShortcut? = null,
    ) : ActionResult {
        val fullMessage: String
            get() = "$whatHappened $why $fix"
    }
}

fun SettingsShortcut.toSystemIntent(context: Context): Intent = when (this) {
    SettingsShortcut.OVERLAY_PERMISSION -> Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    SettingsShortcut.DND_ACCESS -> Intent(
        Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
