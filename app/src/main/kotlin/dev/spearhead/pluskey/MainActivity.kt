package dev.spearhead.pluskey

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.spearhead.pluskey.actions.AppActionExecutor
import dev.spearhead.pluskey.actions.toSystemIntent
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackend
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.ThemeMode
import dev.spearhead.pluskey.data.InstalledAppsRepository
import dev.spearhead.pluskey.data.SettingsRepository
import dev.spearhead.pluskey.data.plusKeyDataStore
import dev.spearhead.pluskey.ui.backend.BackendScreen
import dev.spearhead.pluskey.ui.diagnostics.DiagnosticsScreen
import dev.spearhead.pluskey.ui.home.HomeScreen
import dev.spearhead.pluskey.ui.home.HomeViewModel
import dev.spearhead.pluskey.ui.picker.ActionPickerScreen
import dev.spearhead.pluskey.ui.setup.SetupGuideScreen
import dev.spearhead.pluskey.ui.setup.SetupTab
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme
import dev.spearhead.pluskey.ui.timing.TimingScreen

private sealed interface AppDestination {
    data object Home : AppDestination
    data class ActionPicker(val gesture: GestureType) : AppDestination
    data object Timing : AppDestination
    data object Backend : AppDestination
    data class SetupGuide(val initialTab: SetupTab = SetupTab.SHIZUKU) : AppDestination
    data object Diagnostics : AppDestination
}

class MainActivity : ComponentActivity() {

    private val wirelessDebuggingState = mutableStateOf(false)

    private val homeViewModel: HomeViewModel by viewModels {
        val repo = SettingsRepository(applicationContext.plusKeyDataStore)
        val app = applicationContext as? PlusKeyApplication
        HomeViewModel.Factory(
            settingsRepository = repo,
            installedAppsRepository = InstalledAppsRepository(applicationContext),
            appActionExecutor = AppActionExecutor(
                context = applicationContext,
                sharedTorchController = app?.torchController,
            ),
            shizukuBackend = ShizukuBackend(applicationContext, repo),
        )
    }

    override fun onResume() {
        super.onResume()
        wirelessDebuggingState.value = isWirelessDebuggingEnabled()
        homeViewModel.onForegrounded()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        wirelessDebuggingState.value = isWirelessDebuggingEnabled()

        setContent {
            val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
            val pickerApps by homeViewModel.pickerAppsState.collectAsStateWithLifecycle()
            val lastTestResult by homeViewModel.lastTestResult.collectAsStateWithLifecycle()
            val wirelessDebuggingEnabled by wirelessDebuggingState

            val backStack = remember { mutableStateListOf<AppDestination>(AppDestination.Home) }
            val currentDestination = backStack.lastOrNull() ?: AppDestination.Home

            fun navigateTo(dest: AppDestination) {
                backStack.add(dest)
            }

            fun navigateBack() {
                if (backStack.size > 1) {
                    backStack.removeAt(backStack.lastIndex)
                }
            }

            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (uiState.settings.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
                onDispose {}
            }

            BackHandler(enabled = backStack.size > 1) {
                homeViewModel.clearTestResult()
                navigateBack()
            }

            PlusKeyTheme(darkTheme = isDarkTheme) {
                when (val screen = currentDestination) {
                    AppDestination.Home -> {
                        HomeScreen(
                            uiState = uiState,
                            isDarkTheme = isDarkTheme,
                            onToggleTheme = { homeViewModel.toggleTheme(isDarkTheme) },
                            onFollowSystemTheme = homeViewModel::followSystemTheme,
                            onToggleRemapping = homeViewModel::setRemappingEnabled,
                            onOpenBackend = { navigateTo(AppDestination.Backend) },
                            onSelectGesture = { gesture ->
                                homeViewModel.clearTestResult()
                                navigateTo(AppDestination.ActionPicker(gesture))
                            },
                            onOpenTiming = { navigateTo(AppDestination.Timing) },
                            onOpenDiagnostics = { navigateTo(AppDestination.Diagnostics) },
                        )
                    }

                    is AppDestination.ActionPicker -> {
                        ActionPickerScreen(
                            gesture = screen.gesture,
                            initialMapping = uiState.settings.mappingFor(screen.gesture),
                            installedApps = pickerApps.apps,
                            isLoadingApps = pickerApps.isLoading,
                            ownPackageName = packageName,
                            actionSupport = homeViewModel.actionSupportFor(uiState.settings.activeBackend),
                            lastTestResult = lastTestResult,
                            onTestAction = homeViewModel::testAction,
                            onDismissTestResult = homeViewModel::clearTestResult,
                            onOpenSettingsShortcut = { shortcut ->
                                runCatching {
                                    startActivity(shortcut.toSystemIntent(this@MainActivity))
                                }
                            },
                            onSaveMapping = { mapping ->
                                homeViewModel.saveGestureMapping(screen.gesture, mapping)
                                homeViewModel.clearTestResult()
                                navigateBack()
                            },
                            onNavigateBack = {
                                homeViewModel.clearTestResult()
                                navigateBack()
                            },
                        )
                    }

                    AppDestination.Timing -> {
                        TimingScreen(
                            longPressMs = uiState.settings.longPressMs,
                            doubleWindowMs = uiState.settings.doubleWindowMs,
                            isDarkTheme = isDarkTheme,
                            onLongPressChange = homeViewModel::setLongPressMs,
                            onDoubleWindowChange = homeViewModel::setDoubleWindowMs,
                            onResetDefaults = homeViewModel::resetTiming,
                            onNavigateBack = ::navigateBack,
                        )
                    }

                    AppDestination.Backend -> {
                        BackendScreen(
                            activeBackend = uiState.settings.activeBackend,
                            shizukuState = uiState.shizukuState,
                            isDarkTheme = isDarkTheme,
                            onSelectBackend = homeViewModel::selectBackend,
                            onOpenSetupGuide = { tab -> navigateTo(AppDestination.SetupGuide(tab)) },
                            onNavigateBack = ::navigateBack,
                        )
                    }

                    is AppDestination.SetupGuide -> {
                        SetupGuideScreen(
                            wirelessDebuggingEnabled = wirelessDebuggingEnabled,
                            stockNoneConfirmed = uiState.setupChecklist.stockPlusKeyNoneConfirmed,
                            logcatBgActivityConfirmed = uiState.setupChecklist.logcatBgActivityConfirmed,
                            logcatAutoLaunchConfirmed = uiState.setupChecklist.logcatAutoLaunchConfirmed,
                            shizukuState = uiState.shizukuState,
                            isDarkTheme = isDarkTheme,
                            onToggleStockNoneConfirmed = homeViewModel::setStockPlusKeyNoneConfirmed,
                            onToggleLogcatBgActivityConfirmed = homeViewModel::setLogcatBgActivityConfirmed,
                            onToggleLogcatAutoLaunchConfirmed = homeViewModel::setLogcatAutoLaunchConfirmed,
                            onOpenDeveloperOptions = ::openDeveloperOptions,
                            onOpenAppSettings = ::openAppSettings,
                            onOpenShizukuApp = ::openShizukuOrNightzuku,
                            onRequestShizukuPermission = homeViewModel::requestShizukuPermissionFromUserTap,
                            onCopyCommand = ::copyToClipboard,
                            onNavigateBack = ::navigateBack,
                            initialTab = screen.initialTab,
                        )
                    }

                    AppDestination.Diagnostics -> {
                        DiagnosticsScreen(
                            activeBackend = uiState.settings.activeBackend,
                            shizukuState = uiState.shizukuState,
                            onCopyReport = ::copyToClipboard,
                            onNavigateBack = ::navigateBack,
                        )
                    }
                }
            }
        }
    }

    private fun isWirelessDebuggingEnabled(): Boolean = runCatching {
        Settings.Global.getInt(contentResolver, "adb_wifi_enabled", 0) == 1
    }.getOrDefault(false)

    private fun openDeveloperOptions() {
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        if (runCatching { startActivity(devIntent) }.isFailure) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun openAppSettings() {
        val detailsIntent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        if (runCatching { startActivity(detailsIntent) }.isFailure) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun openShizukuOrNightzuku(): Boolean {
        val candidates = listOf("kerneldroid.nightzuku", "moe.shizuku.privileged.api")
        for (pkg in candidates) {
            val launch = packageManager.getLaunchIntentForPackage(pkg) ?: continue
            if (runCatching { startActivity(launch) }.isSuccess) {
                return true
            }
        }
        return false
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("PlusKey Utility", text))
    }
}
