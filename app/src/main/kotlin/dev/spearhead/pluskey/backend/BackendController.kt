package dev.spearhead.pluskey.backend

import android.content.Context
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.backend.logcat.LogcatBackend
import dev.spearhead.pluskey.backend.logcat.LogcatBackendState
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackend
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackendState
import dev.spearhead.pluskey.backend.shizuku.ShizukuBinderMonitor
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Application-scoped facade owning [ShizukuBackend], [LogcatBackend], and [BackendSwitchCoordinator]
 * (AGENTS.md §5, §7, §8).
 *
 * Lives in [dev.spearhead.pluskey.PlusKeyApplication] so Shizuku binder arrivals, reboot/update
 * broadcasts, and stray-daemon cleanups work reliably even before the Activity opens.
 */
class BackendController(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val shizukuBackend = ShizukuBackend(appContext, settingsRepository)
    val logcatBackend = LogcatBackend(appContext, settingsRepository)

    private val coordinator = BackendSwitchCoordinator(
        settingsPort = object : BackendSettingsPort {
            override suspend fun currentSettings(): PlusKeySettings =
                settingsRepository.settings.first()

            override suspend fun setActiveBackend(backend: BackendType) {
                settingsRepository.setActiveBackend(backend)
            }

            override suspend fun setEnabled(enabled: Boolean) {
                settingsRepository.setEnabled(enabled)
            }
        },
        shizuku = object : ShizukuBackendPort {
            override suspend fun reconcile(settings: PlusKeySettings) {
                shizukuBackend.reconcile(settings)
            }

            override suspend fun stopAndConfirm(settings: PlusKeySettings): Boolean =
                shizukuBackend.stopAndConfirm(settings)

            override suspend fun restart(settings: PlusKeySettings) {
                shizukuBackend.restartDaemon(settings)
            }

            override fun isBlockingLogcat(): Boolean =
                shizukuBackend.isBlockingLogcat()
        },
        logcat = object : LogcatBackendPort {
            override suspend fun reconcile(settings: PlusKeySettings) {
                logcatBackend.reconcileSettings(settings)
            }

            override suspend fun stopAndConfirm(): Boolean =
                logcatBackend.stopAndConfirm()
        },
    )

    val shizukuState: StateFlow<ShizukuBackendState> = shizukuBackend.state
    val logcatState: StateFlow<LogcatBackendState> = logcatBackend.state
    val isSwitching: StateFlow<Boolean> = coordinator.isSwitching

    @Volatile
    private var started = false

    fun startObserving() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
        }

        // Observe persisted settings changes (always reads real persisted settings).
        scope.launch {
            settingsRepository.settings.collect { settings ->
                coordinator.reconcile(settings)
            }
        }

        // Observe Shizuku binder arrivals / deaths / permission updates (AGENTS.md §7).
        scope.launch {
            ShizukuBinderMonitor.state.collect { env ->
                shizukuBackend.updateEnvironment(env)
                val settings = settingsRepository.settings.first()
                coordinator.reconcile(settings)
            }
        }
    }

    fun onAppForegrounded() {
        ShizukuBinderMonitor.refresh()
        logcatBackend.refreshEnvironment()
        scope.launch {
            val settings = settingsRepository.settings.first()
            coordinator.reconcile(settings)
        }
    }

    suspend fun onBootOrPackageReplaced() {
        ShizukuBinderMonitor.refresh()
        logcatBackend.refreshEnvironment()
        val settings = settingsRepository.settings.first()
        coordinator.reconcile(settings)
    }

    suspend fun switchBackend(target: BackendType): SwitchOutcome =
        coordinator.switchBackend(target)

    suspend fun setEnabled(enabled: Boolean): SwitchOutcome =
        coordinator.setEnabled(enabled)

    suspend fun recheckOrRestartShizuku(): SwitchOutcome =
        coordinator.recheckOrRestartShizuku()

    fun requestShizukuPermissionFromUserTap(): Boolean =
        shizukuBackend.requestPermissionFromUserTap()

    suspend fun testShizukuAction(action: KeyAction): ActionResult =
        shizukuBackend.testAction(action)

    fun isShizukuBlockingLogcat(): Boolean =
        shizukuBackend.isBlockingLogcat()

    /**
     * Foreground user-tap start/retry for Backend B (Logcat) (AGENTS.md §8.2).
     * Runs synchronously on the tap when Shizuku is confirmed inactive so Android's
     * log-access consent dialog opens immediately over the focused Activity.
     */
    fun startOrRetryLogcatFromForegroundTap(
        isActivityResumedAndFocused: Boolean,
        isRetry: Boolean,
        currentSettings: PlusKeySettings,
    ): Boolean {
        val shizukuBlocking = isShizukuBlockingLogcat()
        val targetSettings = currentSettings.copy(
            activeBackend = BackendType.LOGCAT,
            enabled = true,
        )
        if (!shizukuBlocking &&
            (currentSettings.activeBackend != BackendType.LOGCAT || !currentSettings.enabled)
        ) {
            scope.launch {
                if (currentSettings.activeBackend != BackendType.LOGCAT) {
                    settingsRepository.setActiveBackend(BackendType.LOGCAT)
                }
                if (!currentSettings.enabled) {
                    settingsRepository.setEnabled(true)
                }
            }
        }
        return logcatBackend.startOrRetryFromForegroundUserTap(
            isActivityResumedAndFocused = isActivityResumedAndFocused,
            shizukuBlocking = shizukuBlocking,
            isRetry = isRetry,
            settings = targetSettings,
        )
    }

    /**
     * Enables remapping from a foreground tap on HomeScreen when Logcat is selected.
     */
    fun enableLogcatFromForegroundToggle(
        isActivityResumedAndFocused: Boolean,
        currentSettings: PlusKeySettings,
    ) {
        val shizukuBlocking = isShizukuBlockingLogcat()
        if (shizukuBlocking) {
            scope.launch {
                coordinator.setEnabled(true)
            }
            return
        }
        val nextSettings = currentSettings.copy(enabled = true)
        scope.launch {
            settingsRepository.setEnabled(true)
        }
        logcatBackend.startOrRetryFromForegroundUserTap(
            isActivityResumedAndFocused = isActivityResumedAndFocused,
            shizukuBlocking = false,
            isRetry = false,
            settings = nextSettings,
        )
    }
}
