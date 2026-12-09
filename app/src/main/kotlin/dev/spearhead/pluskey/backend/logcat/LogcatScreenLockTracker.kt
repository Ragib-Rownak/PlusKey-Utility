package dev.spearhead.pluskey.backend.logcat

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import dev.spearhead.pluskey.core.engine.ScreenLockState

/**
 * Pure screen/lock policy for Backend B (AGENTS.md §10):
 * - Combines the log line's screenOn/keyguardOn flags, broadcast history (SCREEN_ON, SCREEN_OFF,
 *   USER_PRESENT uptime timestamps), and live PowerManager/KeyguardManager state.
 * - Drops a press (returns SCREEN_OFF) if SCREEN_ON or SCREEN_OFF arrived after its downTime.
 * - Treats a press as locked (returns SCREEN_ON_LOCKED) if USER_PRESENT arrived after its downTime.
 * - Always takes the strictest state across all signals.
 */
class LogcatScreenLockPolicy {

    @Volatile
    private var lastScreenToggleUptimeMs: Long = Long.MIN_VALUE

    @Volatile
    private var lastUserPresentUptimeMs: Long = Long.MIN_VALUE

    fun recordScreenToggle(uptimeMs: Long) {
        lastScreenToggleUptimeMs = uptimeMs
    }

    fun recordUserPresent(uptimeMs: Long) {
        lastUserPresentUptimeMs = uptimeMs
    }

    fun reset() {
        lastScreenToggleUptimeMs = Long.MIN_VALUE
        lastUserPresentUptimeMs = Long.MIN_VALUE
    }

    fun evaluateAtEvent(
        downTimeMs: Long,
        lineScreenOn: Boolean,
        lineKeyguardOn: Boolean,
        liveState: ScreenLockState,
    ): ScreenLockState {
        val lineState = when {
            !lineScreenOn -> ScreenLockState.SCREEN_OFF
            lineKeyguardOn -> ScreenLockState.SCREEN_ON_LOCKED
            else -> ScreenLockState.SCREEN_ON_UNLOCKED
        }

        val broadcastState = when {
            lastScreenToggleUptimeMs > downTimeMs -> ScreenLockState.SCREEN_OFF
            lastUserPresentUptimeMs > downTimeMs -> ScreenLockState.SCREEN_ON_LOCKED
            else -> ScreenLockState.SCREEN_ON_UNLOCKED
        }

        return ScreenLockState.stricterOf(
            ScreenLockState.stricterOf(lineState, broadcastState),
            liveState,
        )
    }
}

/**
 * Runtime receiver wrapper for SCREEN_ON, SCREEN_OFF, and USER_PRESENT while Backend B runs
 * (AGENTS.md §10). Always unregistered on stop.
 */
class LogcatScreenLockTracker(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val keyguardManager = appContext.getSystemService(KeyguardManager::class.java)
    private val policy = LogcatScreenLockPolicy()

    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val nowUptime = SystemClock.uptimeMillis()
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_SCREEN_OFF,
                -> policy.recordScreenToggle(nowUptime)
                Intent.ACTION_USER_PRESENT -> policy.recordUserPresent(nowUptime)
            }
        }
    }

    fun register() {
        if (registered) return
        policy.reset()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        registered = true
    }

    fun unregister() {
        if (!registered) return
        registered = false
        runCatching { appContext.unregisterReceiver(receiver) }
        policy.reset()
    }

    fun liveState(): ScreenLockState {
        val pm = powerManager ?: return ScreenLockState.SCREEN_OFF
        val km = keyguardManager ?: return ScreenLockState.SCREEN_OFF
        return when {
            !pm.isInteractive -> ScreenLockState.SCREEN_OFF
            km.isKeyguardLocked -> ScreenLockState.SCREEN_ON_LOCKED
            else -> ScreenLockState.SCREEN_ON_UNLOCKED
        }
    }

    fun evaluateAtEvent(event: ParsedLogcatKeyEvent): ScreenLockState =
        policy.evaluateAtEvent(
            downTimeMs = event.downTimeMs,
            lineScreenOn = event.screenOn,
            lineKeyguardOn = event.keyguardOn,
            liveState = liveState(),
        )
}
