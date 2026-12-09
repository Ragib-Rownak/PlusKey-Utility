package dev.spearhead.pluskey.backend

import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.PlusKeySettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface BackendSettingsPort {
    suspend fun currentSettings(): PlusKeySettings
    suspend fun setActiveBackend(backend: BackendType)
    suspend fun setEnabled(enabled: Boolean)
}

interface ShizukuBackendPort {
    suspend fun reconcile(settings: PlusKeySettings)
    suspend fun stopAndConfirm(settings: PlusKeySettings): Boolean
    suspend fun restart(settings: PlusKeySettings)
    fun isBlockingLogcat(): Boolean
}

interface LogcatBackendPort {
    suspend fun reconcile(settings: PlusKeySettings)
    suspend fun stopAndConfirm(): Boolean
}

sealed interface SwitchOutcome {
    data object Completed : SwitchOutcome
    data object NoOp : SwitchOutcome
    data class BlockedByStopUnconfirmed(val message: String) : SwitchOutcome
}

/**
 * Pure Kotlin, mutex-serialized backend coordinator enforcing the hard rules in AGENTS.md §3 & §7:
 * - Only one backend may ever run at a time.
 * - Switching = stop old backend, confirm it stopped, THEN persist and start new backend.
 * - Never auto-fallback between backends.
 * - Never allow Backend B (Logcat) to start or become active while Shizuku stop is unconfirmed.
 * - Master disable stops the active backend fully and checks stop confirmation.
 */
class BackendSwitchCoordinator(
    private val settingsPort: BackendSettingsPort,
    private val shizuku: ShizukuBackendPort,
    private val logcat: LogcatBackendPort,
) {
    private val mutex = Mutex()

    private val _isSwitching = MutableStateFlow(false)
    val isSwitching: StateFlow<Boolean> = _isSwitching.asStateFlow()

    suspend fun reconcile(settings: PlusKeySettings) {
        mutex.withLock {
            reconcileLocked(settings)
        }
    }

    suspend fun switchBackend(target: BackendType): SwitchOutcome = mutex.withLock {
        val current = settingsPort.currentSettings()
        if (current.activeBackend == target) {
            reconcileLocked(current)
            return@withLock SwitchOutcome.NoOp
        }

        _isSwitching.value = true
        try {
            // Step 1: Stop the currently active backend (and any stray Shizuku daemon) and confirm.
            if (current.activeBackend == BackendType.SHIZUKU || shizuku.isBlockingLogcat()) {
                val stopped = shizuku.stopAndConfirm(current.copy(activeBackend = target))
                if (!stopped) {
                    // Abort switch: NEVER switch to or start Backend B while Shizuku stop is unconfirmed.
                    return@withLock SwitchOutcome.BlockedByStopUnconfirmed(STOP_UNCONFIRMED_SWITCH_MESSAGE)
                }
            }

            if (current.activeBackend == BackendType.LOGCAT) {
                logcat.stopAndConfirm()
            }

            // Step 2: Persist new backend only AFTER old backend is confirmed stopped.
            settingsPort.setActiveBackend(target)

            // Step 3: Reconcile new backend (Logcat never auto-starts without foreground user tap).
            val updated = settingsPort.currentSettings()
            reconcileLocked(updated)
            SwitchOutcome.Completed
        } finally {
            _isSwitching.value = false
        }
    }

    suspend fun setEnabled(enabled: Boolean): SwitchOutcome = mutex.withLock {
        val current = settingsPort.currentSettings()
        _isSwitching.value = true
        try {
            if (!enabled) {
                settingsPort.setEnabled(false)
                logcat.stopAndConfirm()
                val shizukuStopped = shizuku.stopAndConfirm(current.copy(enabled = false))
                return@withLock if (shizukuStopped) {
                    SwitchOutcome.Completed
                } else {
                    SwitchOutcome.BlockedByStopUnconfirmed(STOP_UNCONFIRMED_DISABLE_MESSAGE)
                }
            }

            // Enabling: if Logcat is selected and Shizuku stop is unconfirmed, try confirming stop first.
            if (current.activeBackend == BackendType.LOGCAT && shizuku.isBlockingLogcat()) {
                val shizukuStopped = shizuku.stopAndConfirm(current)
                if (!shizukuStopped) {
                    return@withLock SwitchOutcome.BlockedByStopUnconfirmed(STOP_UNCONFIRMED_SWITCH_MESSAGE)
                }
            }

            settingsPort.setEnabled(true)
            val updated = settingsPort.currentSettings()
            reconcileLocked(updated)
            SwitchOutcome.Completed
        } finally {
            _isSwitching.value = false
        }
    }

    suspend fun recheckOrRestartShizuku(): SwitchOutcome = mutex.withLock {
        val current = settingsPort.currentSettings()
        _isSwitching.value = true
        try {
            val shouldShizukuRun = current.enabled && current.activeBackend == BackendType.SHIZUKU
            if (!shouldShizukuRun) {
                val stopped = shizuku.stopAndConfirm(current)
                if (!stopped) {
                    return@withLock SwitchOutcome.BlockedByStopUnconfirmed(STOP_UNCONFIRMED_DISABLE_MESSAGE)
                }
                logcat.reconcile(current)
                return@withLock SwitchOutcome.Completed
            }

            logcat.stopAndConfirm()
            shizuku.restart(current)
            SwitchOutcome.Completed
        } finally {
            _isSwitching.value = false
        }
    }

    private suspend fun reconcileLocked(settings: PlusKeySettings) {
        if (settings.enabled && settings.activeBackend == BackendType.SHIZUKU) {
            logcat.stopAndConfirm()
            shizuku.reconcile(settings)
        } else {
            shizuku.reconcile(settings)
            logcat.reconcile(settings)
        }
    }

    companion object {
        const val STOP_UNCONFIRMED_SWITCH_MESSAGE =
            "Could not confirm the Shizuku listener stopped. Nightzuku is unavailable so PlusKey Utility cannot switch backends safely. Restore Nightzuku access and tap Check again, or reboot your phone."
        const val STOP_UNCONFIRMED_DISABLE_MESSAGE =
            "Could not confirm the Shizuku listener stopped. Nightzuku is unavailable so PlusKey Utility cannot verify the daemon exited. Restore Nightzuku access and tap Check again, or reboot your phone."
    }
}
