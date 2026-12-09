package dev.spearhead.pluskey.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.AppActionExecutor
import dev.spearhead.pluskey.backend.shizuku.ShellActionExecutor
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackend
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
    val brokenGestures: Set<GestureType> = emptySet(),
    val shizukuState: ShizukuBackendState = ShizukuBackendState(),
    val setupChecklist: SetupChecklistState = SetupChecklistState(),
)

data class PickerAppsState(
    val apps: List<InstalledApp> = emptyList(),
    val isLoading: Boolean = true,
)

class HomeViewModel(
    private val settingsRepository: SettingsRepository,
    private val installedAppsRepository: InstalledAppsRepository,
    private val appActionExecutor: AppActionExecutor,
    private val shizukuBackend: ShizukuBackend,
) : ViewModel() {

    private val _pickerAppsState = MutableStateFlow(PickerAppsState())
    val pickerAppsState: StateFlow<PickerAppsState> = _pickerAppsState.asStateFlow()

    private val _lastTestResult = MutableStateFlow<ActionResult?>(null)
    val lastTestResult: StateFlow<ActionResult?> = _lastTestResult.asStateFlow()

    init {
        appActionExecutor.startTracking()
        refreshInstalledApps()
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                shizukuBackend.reconcile(settings)
            }
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        settingsRepository.settings,
        shizukuBackend.state,
        _pickerAppsState,
        settingsRepository.setupChecklist,
    ) { settings, shizukuState, appsState, setupChecklist ->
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

        val honestStatus = when {
            // StopUnconfirmed MUST always win until daemon death or reboot is proven (AGENTS.md §7).
            shizukuState.status == BackendStatus.StopUnconfirmed -> BackendStatus.StopUnconfirmed
            !settings.enabled -> BackendStatus.Disabled
            settings.activeBackend == BackendType.NONE -> BackendStatus.NeedsSetup
            settings.activeBackend == BackendType.SHIZUKU -> shizukuState.status
            else -> BackendStatus.NeedsSetup
        }

        val detailMessage = when (honestStatus) {
            BackendStatus.Error,
            BackendStatus.StopUnconfirmed,
            -> shizukuState.errorMessage
            BackendStatus.NeedsSetup -> if (settings.activeBackend == BackendType.SHIZUKU) {
                shizukuState.errorMessage
            } else {
                null
            }
            else -> null
        }

        HomeUiState(
            settings = settings,
            status = honestStatus,
            statusDetailMessage = detailMessage,
            configNotApplied = settings.activeBackend == BackendType.SHIZUKU &&
                settings.enabled &&
                shizukuState.configNotApplied,
            brokenGestures = broken,
            shizukuState = shizukuState,
            setupChecklist = setupChecklist,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(),
    )

    fun onForegrounded() {
        shizukuBackend.onAppForegrounded()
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

    fun setRemappingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setEnabled(enabled)
        }
    }

    fun selectBackend(backend: BackendType) {
        viewModelScope.launch {
            settingsRepository.setActiveBackend(backend)
        }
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
        shizukuBackend.requestPermissionFromUserTap()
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
                _lastTestResult.value = shizukuBackend.testAction(action)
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
        viewModelScope.launch {
            settingsRepository.setThemeMode(nextMode)
        }
    }

    fun followSystemTheme() {
        viewModelScope.launch {
            settingsRepository.clearThemeOverride()
        }
    }

    override fun onCleared() {
        super.onCleared()
        appActionExecutor.close()
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val installedAppsRepository: InstalledAppsRepository,
        private val appActionExecutor: AppActionExecutor,
        private val shizukuBackend: ShizukuBackend,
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
                shizukuBackend = shizukuBackend,
            ) as T
        }
    }
}
