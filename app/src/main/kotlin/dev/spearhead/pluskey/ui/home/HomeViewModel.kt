package dev.spearhead.pluskey.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.AppActionExecutor
import dev.spearhead.pluskey.backend.BackendController
import dev.spearhead.pluskey.backend.SwitchOutcome
import dev.spearhead.pluskey.backend.logcat.LogcatBackendState
import dev.spearhead.pluskey.backend.shizuku.ShellActionExecutor
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackendState
import dev.spearhead.pluskey.core.engine.ActionSupportChecker
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.core.model.ThemeMode
import dev.spearhead.pluskey.data.InstalledApp
import dev.spearhead.pluskey.data.InstalledAppsRepository
import dev.spearhead.pluskey.data.SettingsRepository
import dev.spearhead.pluskey.data.SetupChecklistState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val settings: PlusKeySettings = PlusKeySettings(),
    val status: BackendStatus = BackendStatus.Disabled,
    val statusDetailMessage: String? = null,
    val configNotApplied: Boolean = false,
    val isSwitchingBackend: Boolean = false,
    val brokenGestures: Set<GestureType> = emptySet(),
    val unsupportedGestures: Set<GestureType> = emptySet(),
    val shizukuState: ShizukuBackendState = ShizukuBackendState(),
    val logcatState: LogcatBackendState = LogcatBackendState(),
    val setupChecklist: SetupChecklistState = SetupChecklistState(),
)

data class PickerAppsState(
    val apps: List<InstalledApp> = emptyList(),
    val isLoading: Boolean = true,
)

private data class BackendRuntimeSnapshot(
    val shizuku: ShizukuBackendState,
    val logcat: LogcatBackendState,
    val isSwitching: Boolean,
)

class HomeViewModel(
    private val settingsRepository: SettingsRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val appActionExecutor: AppActionExecutor,
    private val backendController: BackendController,
) : ViewModel() {

    private val _pickerAppsState = MutableStateFlow(PickerAppsState())
    val pickerAppsState: StateFlow<PickerAppsState> = _pickerAppsState.asStateFlow()

    private val _lastTestResult = MutableStateFlow<ActionResult?>(null)
    val lastTestResult: StateFlow<ActionResult?> = _lastTestResult.asStateFlow()

    init {
        appActionExecutor.startTracking()
        refreshInstalledApps()
    }

    private val runtimeSnapshot = combine(
        backendController.shizukuState,
        backendController.logcatState,
        backendController.isSwitching,
    ) { shizuku, logcat, switching ->
        BackendRuntimeSnapshot(shizuku, logcat, switching)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        settingsRepository.settings,
        runtimeSnapshot,
        _pickerAppsState,
        settingsRepository.setupChecklist,
    ) { settings, runtime, appsState, setupChecklist ->
        val shizukuState = runtime.shizuku
        val logcatState = runtime.logcat

        val broken = if (appsState.isLoading) {
            emptySet()
        } else {
            val installedSet = appsState.apps.mapTo(HashSet(appsState.apps.size)) {
                "${it.packageName}/${it.activityName}"
            }
            GestureType.entries.filterTo(HashSet()) { gesture ->
                val action = settings.mappingFor(gesture).action as? KeyAction.LaunchApp
                    ?: return@filterTo false
                "${action.packageName}/${action.activityName}" !in installedSet
            }
        }

        // AGENTS.md §9: Existing unsupported mappings are kept, marked inactive, never silently changed.
        val supportChecker = actionSupportFor(settings.activeBackend)
        val unsupported = if (settings.activeBackend == BackendType.NONE) {
            emptySet()
        } else {
            GestureType.entries.filterTo(HashSet()) { gesture ->
                val action = settings.mappingFor(gesture).action
                action != KeyAction.None && !supportChecker.isSupported(action)
            }
        }

        val honestStatus = when {
            // StopUnconfirmed MUST always win until daemon death or reboot is proven (AGENTS.md §7).
            shizukuState.status == BackendStatus.StopUnconfirmed -> BackendStatus.StopUnconfirmed
            !settings.enabled -> BackendStatus.Disabled
            settings.activeBackend == BackendType.NONE -> BackendStatus.NeedsSetup
            settings.activeBackend == BackendType.SHIZUKU -> shizukuState.status
            settings.activeBackend == BackendType.LOGCAT -> logcatState.status
            else -> BackendStatus.NeedsSetup
        }

        val detailMessage = when {
            honestStatus == BackendStatus.StopUnconfirmed -> shizukuState.errorMessage
            settings.activeBackend == BackendType.SHIZUKU &&
                honestStatus in setOf(BackendStatus.Error, BackendStatus.NeedsSetup) -> shizukuState.errorMessage
            settings.activeBackend == BackendType.LOGCAT &&
                honestStatus in setOf(
                    BackendStatus.Error,
                    BackendStatus.NeedsSetup,
                    BackendStatus.Stopped,
                    BackendStatus.Unconfirmed,
                ) -> logcatState.errorMessage
            else -> null
        }

        HomeUiState(
            settings = settings,
            status = honestStatus,
            statusDetailMessage = detailMessage,
            configNotApplied = settings.activeBackend == BackendType.SHIZUKU &&
                settings.enabled &&
                shizukuState.configNotApplied,
            isSwitchingBackend = runtime.isSwitching,
            brokenGestures = broken,
            unsupportedGestures = unsupported,
            shizukuState = shizukuState,
            logcatState = logcatState,
            setupChecklist = setupChecklist,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(),
    )

    fun onForegrounded() {
        backendController.onAppForegrounded()
        refreshInstalledApps()
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            if (_pickerAppsState.value.apps.isEmpty()) {
                _pickerAppsState.value = _pickerAppsState.value.copy(isLoading = true)
            }
            val loaded = installedAppsRepository.loadLaunchableApps()
            _pickerAppsState.value = PickerAppsState(apps = loaded, isLoading = false)
        }
    }

    fun setRemappingEnabled(
        enabled: Boolean,
        isActivityResumedAndFocused: Boolean = false,
    ) {
        val currentSettings = uiState.value.settings
        if (enabled && currentSettings.activeBackend == BackendType.LOGCAT) {
            backendController.enableLogcatFromForegroundToggle(
                isActivityResumedAndFocused = isActivityResumedAndFocused,
                currentSettings = currentSettings,
            )
            return
        }
        viewModelScope.launch {
            backendController.setEnabled(enabled)
        }
    }

    fun selectBackend(backend: BackendType) {
        viewModelScope.launch {
            backendController.switchBackend(backend)
        }
    }

    fun switchBackendThen(target: BackendType, onSwitched: () -> Unit) {
        viewModelScope.launch {
            val outcome = backendController.switchBackend(target)
            if (outcome !is SwitchOutcome.BlockedByStopUnconfirmed) {
                onSwitched()
            }
        }
    }

    fun recheckOrRestartShizuku() {
        viewModelScope.launch {
            backendController.recheckOrRestartShizuku()
        }
    }

    fun startOrRetryLogcatFromForegroundTap(
        isActivityResumedAndFocused: Boolean,
        isRetry: Boolean,
    ) {
        backendController.startOrRetryLogcatFromForegroundTap(
            isActivityResumedAndFocused = isActivityResumedAndFocused,
            isRetry = isRetry,
            currentSettings = uiState.value.settings,
        )
    }

    fun setStockPlusKeyNoneConfirmed(confirmed: Boolean) {
        viewModelScope.launch {
            settingsRepository.setStockPlusKeyNoneConfirmed(confirmed)
        }
    }

    fun setLogcatBgActivityConfirmed(confirmed: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLogcatBgActivityConfirmed(confirmed)
        }
    }

    fun setLogcatAutoLaunchConfirmed(confirmed: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLogcatAutoLaunchConfirmed(confirmed)
        }
    }

    fun requestShizukuPermissionFromUserTap() {
        backendController.requestShizukuPermissionFromUserTap()
    }

    fun saveGestureMapping(gesture: GestureType, mapping: GestureMapping) {
        viewModelScope.launch {
            settingsRepository.setGestureMapping(gesture, mapping)
        }
    }

    fun setLongPressMs(longPressMs: Int) {
        viewModelScope.launch {
            settingsRepository.setLongPressMs(longPressMs)
        }
    }

    fun setDoubleWindowMs(doubleWindowMs: Int) {
        viewModelScope.launch {
            settingsRepository.setDoubleWindowMs(doubleWindowMs)
        }
    }

    fun resetTiming() {
        viewModelScope.launch {
            settingsRepository.resetTiming()
        }
    }

    fun actionSupportFor(backend: BackendType): ActionSupportChecker = when (backend) {
        BackendType.SHIZUKU -> ShellActionExecutor.SHIZUKU_SUPPORTED_ACTIONS
        BackendType.LOGCAT,
        BackendType.NONE,
        -> AppActionExecutor.APP_SUPPORTED_ACTIONS
    }

    fun testAction(action: KeyAction) {
        val currentBackend = uiState.value.settings.activeBackend
        if (currentBackend == BackendType.SHIZUKU) {
            viewModelScope.launch {
                _lastTestResult.value = backendController.testShizukuAction(action)
            }
        } else {
            _lastTestResult.value = appActionExecutor.execute(action)
        }
    }

    fun clearTestResult() {
        _lastTestResult.value = null
    }

    fun toggleTheme(isCurrentlyDark: Boolean) {
        val nextMode = if (isCurrentlyDark) ThemeMode.LIGHT else ThemeMode.DARK
        setThemeMode(nextMode)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun followSystemTheme() {
        setThemeMode(ThemeMode.SYSTEM)
    }

    override fun onCleared() {
        super.onCleared()
        appActionExecutor.close()
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val installedAppsRepository: InstalledAppsRepository,
        private val appActionExecutor: AppActionExecutor,
        private val backendController: BackendController,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return HomeViewModel(
                settingsRepository = settingsRepository,
                installedAppsRepository = installedAppsRepository,
                appActionExecutor = appActionExecutor,
                backendController = backendController,
            ) as T
        }
    }
}
