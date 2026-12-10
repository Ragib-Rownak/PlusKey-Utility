package dev.spearhead.pluskey.backend.logcat

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.SettingsShortcut
import dev.spearhead.pluskey.backend.shizuku.DaemonProtocol
import dev.spearhead.pluskey.backend.shizuku.DiagnosticEvent
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LogcatBackendState(
    val readLogsGranted: Boolean = false,
    val notificationsAllowed: Boolean = false,
    val overlayPermissionGranted: Boolean = false,
    val status: BackendStatus = BackendStatus.Disabled,
    val sessionRunning: Boolean = false,
    val lastStartElapsedMs: Long = 0L,
    val unrecognizedLineSeen: Boolean = false,
    val stoppedUnexpectedly: Boolean = false,
    val errorMessage: String? = null,
    val lastActionFailure: ActionResult.Failure? = null,
    val eventsReceived: Long = 0L,
    val staleDropped: Long = 0L,
    val screenOffIgnored: Long = 0L,
    val recentEvents: List<DiagnosticEvent> = emptyList(),
) {
    val retryAvailableAtElapsedMs: Long
        get() = if (lastStartElapsedMs > 0L) lastStartElapsedMs + RETRY_COOLDOWN_MS else 0L

    fun retryRemainingSeconds(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Int {
        val remainingMs = retryAvailableAtElapsedMs - nowElapsedMs
        return if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1_000L).toInt()
    }

    companion object {
        const val RETRY_COOLDOWN_MS = 60_000L
    }
}

/**
 * Application-scoped controller for Backend B (Logcat) (AGENTS.md §5, §8).
 *
 * Guarantees:
 * - Always reflects the real live state of [LogcatListenerService] and [LogcatReader],
 *   never a stale saved state.
 * - Starts the reader ONLY via [startOrRetryFromForegroundUserTap] when the Activity is
 *   resumed and focused (never from boot, a receiver, background, or retry timer).
 * - Enforces the 60 s Retry cooldown matching Android's log-access consent cache.
 */
class LogcatBackend(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(LogcatBackendState())
    val state: StateFlow<LogcatBackendState> = _state.asStateFlow()

    @Volatile
    private var attachedService: LogcatListenerService? = null

    @Volatile
    private var latestSettings: PlusKeySettings = PlusKeySettings()

    fun isReadLogsGranted(): Boolean =
        appContext.checkSelfPermission(Manifest.permission.READ_LOGS) ==
            PackageManager.PERMISSION_GRANTED

    fun areNotificationsAllowed(): Boolean =
        LogcatNotifications.areNotificationsAllowed(appContext)

    fun isOverlayPermissionGranted(): Boolean =
        Settings.canDrawOverlays(appContext)

    private fun isDndAccessGranted(): Boolean =
        appContext.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true

    fun refreshEnvironment() {
        val readLogs = isReadLogsGranted()
        val notifications = areNotificationsAllowed()
        val overlayGranted = isOverlayPermissionGranted()
        val dndGranted = isDndAccessGranted()
        val liveService = attachedService
        val readerLive = liveService?.isReaderRunning == true

        _state.update { current ->
            val reconciledStatus = computeHonestStatus(
                current = current,
                settings = latestSettings,
                readLogsGranted = readLogs,
                notificationsAllowed = notifications,
                readerLive = readerLive,
            )
            val resolvedActionFailure = current.lastActionFailure?.takeUnless { failure ->
                reconciledStatus == BackendStatus.Disabled ||
                    (failure.settingsShortcut == SettingsShortcut.OVERLAY_PERMISSION && overlayGranted) ||
                    (failure.settingsShortcut == SettingsShortcut.DND_ACCESS && dndGranted)
            }
            current.copy(
                readLogsGranted = readLogs,
                notificationsAllowed = notifications,
                overlayPermissionGranted = overlayGranted,
                sessionRunning = readerLive,
                status = reconciledStatus,
                lastActionFailure = resolvedActionFailure,
                errorMessage = when (reconciledStatus) {
                    BackendStatus.NeedsSetup -> missingPermissionMessage(readLogs, notifications)
                    BackendStatus.Disabled -> null
                    else -> current.errorMessage
                },
            )
        }
    }

    /**
     * Reconciles settings changes without ever auto-starting the logcat process (AGENTS.md §8.2).
     * - If Backend B is disabled or not the active backend: stops any running service cleanly.
     * - If Backend B is already running: pushes updated GestureEngineConfig live without restarting logcat.
     */
    fun reconcileSettings(settings: PlusKeySettings) {
        latestSettings = settings
        val readLogs = isReadLogsGranted()
        val notifications = areNotificationsAllowed()
        val overlayGranted = isOverlayPermissionGranted()

        if (!settings.enabled || settings.activeBackend != BackendType.LOGCAT) {
            stopServiceIfRunning()
            LogcatNotifications.cancelResumeNotification(appContext)
            _state.update { current ->
                current.copy(
                    readLogsGranted = readLogs,
                    notificationsAllowed = notifications,
                    overlayPermissionGranted = overlayGranted,
                    sessionRunning = false,
                    status = if (!settings.enabled) BackendStatus.Disabled else BackendStatus.Stopped,
                    stoppedUnexpectedly = false,
                    unrecognizedLineSeen = false,
                    errorMessage = null,
                    lastActionFailure = null,
                )
            }
            return
        }

        val liveService = attachedService
        if (liveService != null && liveService.isReaderRunning) {
            liveService.applySettings(settings)
            _state.update { current ->
                current.copy(
                    readLogsGranted = readLogs,
                    notificationsAllowed = notifications,
                    overlayPermissionGranted = overlayGranted,
                    sessionRunning = true,
                )
            }
        } else {
            refreshEnvironment()
        }
    }

    /**
     * Starts or retries the Logcat reader ONLY from a resumed, focused Activity after a user tap
     * (AGENTS.md §8.2). Returns true if the foreground service start was initiated.
     */
    fun startOrRetryFromForegroundUserTap(
        isActivityResumedAndFocused: Boolean,
        shizukuBlocking: Boolean,
        isRetry: Boolean,
        settings: PlusKeySettings = latestSettings,
    ): Boolean {
        latestSettings = settings
        val readLogs = isReadLogsGranted()
        val notifications = areNotificationsAllowed()

        if (shizukuBlocking) {
            _state.update {
                it.copy(
                    readLogsGranted = readLogs,
                    notificationsAllowed = notifications,
                    errorMessage = appContext.getString(R.string.logcat_hint_shizuku_blocking),
                )
            }
            return false
        }

        if (!isActivityResumedAndFocused) {
            _state.update {
                it.copy(
                    readLogsGranted = readLogs,
                    notificationsAllowed = notifications,
                    status = BackendStatus.Stopped,
                    errorMessage = appContext.getString(R.string.logcat_hint_need_foreground),
                )
            }
            return false
        }

        if (!readLogs || !notifications) {
            _state.update {
                it.copy(
                    readLogsGranted = readLogs,
                    notificationsAllowed = notifications,
                    sessionRunning = false,
                    status = BackendStatus.NeedsSetup,
                    errorMessage = missingPermissionMessage(readLogs, notifications),
                )
            }
            return false
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        if (isRetry && _state.value.retryRemainingSeconds(nowElapsed) > 0) {
            return false
        }

        LogcatNotifications.cancelResumeNotification(appContext)
        _state.update {
            it.copy(
                readLogsGranted = true,
                notificationsAllowed = true,
                status = BackendStatus.Starting,
                lastStartElapsedMs = nowElapsed,
                unrecognizedLineSeen = false,
                stoppedUnexpectedly = false,
                errorMessage = null,
            )
        }

        val intent = Intent(appContext, LogcatListenerService::class.java).apply {
            action = LogcatListenerService.ACTION_START_OR_RESTART
        }
        return try {
            appContext.startForegroundService(intent)
            true
        } catch (e: RuntimeException) {
            _state.update {
                it.copy(
                    status = BackendStatus.Error,
                    sessionRunning = false,
                    errorMessage = e.message?.takeIf { msg -> msg.isNotBlank() }
                        ?: appContext.getString(R.string.logcat_hint_need_foreground),
                )
            }
            false
        }
    }

    fun clearShizukuBlockingError() {
        val blockingMsg = appContext.getString(R.string.logcat_hint_shizuku_blocking)
        _state.update { current ->
            if (current.errorMessage == blockingMsg) current.copy(errorMessage = null) else current
        }
    }

    fun stopAndWait() {
        stopServiceIfRunning()
        LogcatNotifications.cancelResumeNotification(appContext)
        refreshEnvironment()
    }

    suspend fun stopAndConfirm(): Boolean = withContext(Dispatchers.IO) {
        stopAndWait()
        !_state.value.sessionRunning
    }

    fun currentLatestSettings(): PlusKeySettings = latestSettings

    // --- Callbacks invoked by LogcatListenerService ---

    internal fun attachService(service: LogcatListenerService) {
        attachedService = service
    }

    internal fun detachService(service: LogcatListenerService) {
        if (attachedService === service) {
            attachedService = null
        }
        refreshEnvironment()
    }

    internal fun onReaderStartedUnconfirmed() {
        _state.update {
            it.copy(
                readLogsGranted = isReadLogsGranted(),
                notificationsAllowed = areNotificationsAllowed(),
                status = BackendStatus.Unconfirmed,
                sessionRunning = true,
                stoppedUnexpectedly = false,
                unrecognizedLineSeen = false,
                errorMessage = null,
            )
        }
    }

    internal fun onConfirmedListening() {
        _state.update {
            it.copy(
                status = BackendStatus.Listening,
                sessionRunning = true,
                stoppedUnexpectedly = false,
                unrecognizedLineSeen = false,
                errorMessage = null,
            )
        }
    }

    internal fun onUnrecognizedFormatLine() {
        _state.update {
            it.copy(
                unrecognizedLineSeen = true,
                errorMessage = appContext.getString(R.string.logcat_hint_unrecognized),
            )
        }
    }

    internal fun onReaderExitedUnexpectedly(reason: String) {
        _state.update {
            it.copy(
                status = BackendStatus.Stopped,
                sessionRunning = false,
                stoppedUnexpectedly = true,
                errorMessage = appContext.getString(R.string.logcat_hint_stopped_unexpected) + " ($reason)",
            )
        }
    }

    internal fun onReaderFailedToStart(reason: String) {
        _state.update {
            it.copy(
                status = BackendStatus.Error,
                sessionRunning = false,
                errorMessage = reason,
            )
        }
    }

    internal fun onStoppedFromNotification() {
        _state.update {
            it.copy(
                status = BackendStatus.Disabled,
                sessionRunning = false,
                stoppedUnexpectedly = false,
                errorMessage = null,
            )
        }
        scope.launch {
            settingsRepository.setEnabled(false)
        }
    }

    internal fun onActionFailure(failure: ActionResult.Failure) {
        _state.update {
            it.copy(
                overlayPermissionGranted = isOverlayPermissionGranted(),
                lastActionFailure = failure,
            )
        }
    }

    internal fun onActionSuccess() {
        _state.update {
            if (it.lastActionFailure == null) it else it.copy(lastActionFailure = null)
        }
    }

    internal fun onDiagnosticsUpdate(
        eventsReceived: Long,
        staleDropped: Long,
        screenOffIgnored: Long,
        newEvent: DiagnosticEvent?,
    ) {
        _state.update { current ->
            val updatedEvents = if (newEvent != null) {
                (listOf(newEvent) + current.recentEvents)
                    .take(DaemonProtocol.MAX_DIAGNOSTIC_EVENTS)
            } else {
                current.recentEvents
            }
            current.copy(
                eventsReceived = eventsReceived,
                staleDropped = staleDropped,
                screenOffIgnored = screenOffIgnored,
                recentEvents = updatedEvents,
            )
        }
    }

    private fun stopServiceIfRunning() {
        val service = attachedService
        if (service != null) {
            service.stopReaderBlockingAndStopSelf()
        } else {
            runCatching {
                appContext.stopService(Intent(appContext, LogcatListenerService::class.java))
            }
        }
    }

    private fun computeHonestStatus(
        current: LogcatBackendState,
        settings: PlusKeySettings,
        readLogsGranted: Boolean,
        notificationsAllowed: Boolean,
        readerLive: Boolean,
    ): BackendStatus = when {
        !settings.enabled -> BackendStatus.Disabled
        settings.activeBackend != BackendType.LOGCAT -> BackendStatus.Stopped
        !readLogsGranted || !notificationsAllowed -> BackendStatus.NeedsSetup
        readerLive -> if (current.status == BackendStatus.Listening) {
            BackendStatus.Listening
        } else {
            BackendStatus.Unconfirmed
        }
        current.status == BackendStatus.Starting -> BackendStatus.Starting
        current.status == BackendStatus.Error -> BackendStatus.Error
        else -> BackendStatus.Stopped
    }

    private fun missingPermissionMessage(
        readLogsGranted: Boolean,
        notificationsAllowed: Boolean,
    ): String? = when {
        !readLogsGranted -> appContext.getString(R.string.logcat_hint_missing_read_logs)
        !notificationsAllowed -> appContext.getString(R.string.logcat_hint_missing_notifications)
        else -> null
    }
}
