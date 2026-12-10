package dev.spearhead.pluskey.ui.home

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.SettingsShortcut
import dev.spearhead.pluskey.backend.logcat.LogcatBackendState
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.core.model.ThemeMode
import dev.spearhead.pluskey.ui.theme.PlusKeySpacing
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: HomeUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleRemapping: (Boolean) -> Unit,
    onOpenBackend: () -> Unit,
    onSelectGesture: (GestureType) -> Unit,
    onOpenTiming: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenSetup: () -> Unit = onOpenBackend,
    onStartLogcat: () -> Unit = {},
    onRetryLogcat: () -> Unit = {},
    onRecheckOrRestartShizuku: () -> Unit = {},
    onOpenSettingsShortcut: (SettingsShortcut) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showThemeDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                actions = {
                    val toggleThemeLabel = stringResource(
                        if (isDarkTheme) {
                            R.string.cd_switch_to_light_theme
                        } else {
                            R.string.cd_switch_to_dark_theme
                        },
                    )
                    Box(
                        modifier = Modifier
                            .size(PlusKeySpacing.TouchMin)
                            .clip(CircleShape)
                            .combinedClickable(
                                role = Role.Button,
                                onClickLabel = toggleThemeLabel,
                                onLongClickLabel = stringResource(R.string.cd_theme_options),
                                onClick = onToggleTheme,
                                onLongClick = { showThemeDialog = true },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isDarkTheme) R.drawable.ic_light_mode else R.drawable.ic_dark_mode,
                            ),
                            contentDescription = toggleThemeLabel,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(
                start = PlusKeySpacing.ScreenX,
                top = innerPadding.calculateTopPadding() + PlusKeySpacing.GutterSm,
                end = PlusKeySpacing.ScreenX,
                bottom = innerPadding.calculateBottomPadding() + PlusKeySpacing.GutterLg,
            ),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        ) {
            item(key = "master_toggle") {
                MasterRemappingCard(
                    enabled = uiState.settings.enabled,
                    interactive = !uiState.isSwitchingBackend,
                    onCheckedChange = onToggleRemapping,
                )
            }

            item(key = "status_card") {
                val needsOverlayForLogcat = uiState.settings.activeBackend == BackendType.LOGCAT &&
                    !uiState.logcatState.overlayPermissionGranted &&
                    listOf(
                        uiState.settings.singlePress.action,
                        uiState.settings.doublePress.action,
                        uiState.settings.longPress.action,
                    ).any { it is KeyAction.LaunchApp || it is KeyAction.OpenUri }

                BackendStatusCard(
                    status = uiState.status,
                    backend = uiState.settings.activeBackend,
                    detailOverride = uiState.statusDetailMessage,
                    configNotApplied = uiState.configNotApplied,
                    isSwitchingBackend = uiState.isSwitchingBackend,
                    logcatState = uiState.logcatState,
                    needsOverlayForLogcat = needsOverlayForLogcat,
                    remappingEnabled = uiState.settings.enabled,
                    onChangeBackend = onOpenBackend,
                    onOpenSetup = onOpenSetup,
                    onStartLogcat = onStartLogcat,
                    onRetryLogcat = onRetryLogcat,
                    onRecheckOrRestartShizuku = onRecheckOrRestartShizuku,
                    onOpenSettingsShortcut = onOpenSettingsShortcut,
                )
            }

            item(key = "button_actions") {
                ButtonActionsSection(
                    settings = uiState.settings,
                    brokenGestures = uiState.brokenGestures,
                    unsupportedGestures = uiState.unsupportedGestures,
                    onSelectGesture = onSelectGesture,
                )
            }

            item(key = "footer_links") {
                HomeFooterRow(
                    onOpenTiming = onOpenTiming,
                    onOpenDiagnostics = onOpenDiagnostics,
                )
            }
        }
    }

    if (showThemeDialog) {
        ThemeModeDialog(
            selectedMode = uiState.settings.themeMode,
            onSelectMode = { mode ->
                showThemeDialog = false
                onSelectThemeMode(mode)
            },
            onDismiss = { showThemeDialog = false },
        )
    }
}

@Composable
private fun ThemeModeDialog(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        ThemeMode.LIGHT to stringResource(R.string.theme_option_light),
        ThemeMode.DARK to stringResource(R.string.theme_option_dark),
        ThemeMode.SYSTEM to stringResource(R.string.theme_option_system),
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(PlusKeySpacing.GutterLg),
                verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
            ) {
                Text(
                    text = stringResource(R.string.theme_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                ) {
                    options.forEach { (mode, label) ->
                        val isSelected = mode == selectedMode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = PlusKeySpacing.TouchMin)
                                .clip(MaterialTheme.shapes.medium)
                                .selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { onSelectMode(mode) },
                                )
                                .padding(horizontal = PlusKeySpacing.GutterSm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MasterRemappingCard(
    enabled: Boolean,
    interactive: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PlusKeySpacing.TouchMin)
                .toggleable(
                    value = enabled,
                    enabled = interactive,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .padding(PlusKeySpacing.CardPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.ScreenX),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_remapping_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.home_remapping_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = null,
                enabled = interactive,
                thumbContent = if (enabled) {
                    {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun BackendStatusCard(
    status: BackendStatus,
    backend: BackendType,
    detailOverride: String?,
    configNotApplied: Boolean,
    isSwitchingBackend: Boolean,
    logcatState: LogcatBackendState,
    needsOverlayForLogcat: Boolean,
    remappingEnabled: Boolean,
    onChangeBackend: () -> Unit,
    onOpenSetup: () -> Unit,
    onStartLogcat: () -> Unit,
    onRetryLogcat: () -> Unit,
    onRecheckOrRestartShizuku: () -> Unit,
    onOpenSettingsShortcut: (SettingsShortcut) -> Unit,
    modifier: Modifier = Modifier,
) {
    val backendLabel = when (backend) {
        BackendType.NONE -> stringResource(R.string.backend_name_none)
        BackendType.SHIZUKU -> stringResource(R.string.backend_name_shizuku)
        BackendType.LOGCAT -> stringResource(R.string.backend_name_logcat)
    }

    val retryAvailableAt = logcatState.retryAvailableAtElapsedMs
    var retryRemainingSec by remember(retryAvailableAt) {
        mutableIntStateOf(logcatState.retryRemainingSeconds(SystemClock.elapsedRealtime()))
    }
    LaunchedEffect(retryAvailableAt) {
        if (retryAvailableAt <= 0L) {
            retryRemainingSec = 0
            return@LaunchedEffect
        }
        while (true) {
            val remaining = logcatState.retryRemainingSeconds(SystemClock.elapsedRealtime())
            retryRemainingSec = remaining
            if (remaining <= 0) break
            delay(500L)
        }
    }

    val defaultDescription = when (status) {
        BackendStatus.Disabled -> stringResource(R.string.status_desc_disabled)
        BackendStatus.NeedsSetup -> when (backend) {
            BackendType.NONE -> stringResource(R.string.status_desc_needs_setup_none)
            BackendType.SHIZUKU -> stringResource(R.string.status_desc_needs_setup_shizuku)
            BackendType.LOGCAT -> stringResource(R.string.status_desc_needs_setup_logcat)
        }
        BackendStatus.Starting -> stringResource(R.string.status_desc_starting)
        BackendStatus.Unconfirmed -> if (backend == BackendType.LOGCAT) {
            stringResource(R.string.logcat_hint_unconfirmed)
        } else {
            stringResource(R.string.status_desc_unconfirmed)
        }
        BackendStatus.Listening -> stringResource(R.string.status_desc_listening)
        BackendStatus.Stopped -> stringResource(R.string.status_desc_stopped)
        BackendStatus.StopUnconfirmed -> stringResource(R.string.status_desc_stop_unconfirmed)
        BackendStatus.Error -> stringResource(R.string.status_desc_error)
    }
    val description = if (isSwitchingBackend) {
        stringResource(R.string.home_switching_backend)
    } else {
        detailOverride?.takeIf { it.isNotBlank() } ?: defaultDescription
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PlusKeySpacing.CardPad,
                    top = PlusKeySpacing.CardPad,
                    end = PlusKeySpacing.CardPad,
                    bottom = PlusKeySpacing.GutterSm,
                ),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        ) {
            StatusChip(status = status)

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.home_backend_line, backendLabel),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (configNotApplied) {
                    Text(
                        text = stringResource(R.string.home_config_not_applied),
                        style = MaterialTheme.typography.labelMedium,
                        color = PlusKeyTheme.semanticColors.warning,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            val logcatActionFailure = if (backend == BackendType.LOGCAT) {
                logcatState.lastActionFailure
            } else {
                null
            }
            if (logcatActionFailure != null) {
                LogcatActionAlertBanner(
                    message = logcatActionFailure.fullMessage,
                    shortcut = logcatActionFailure.settingsShortcut,
                    isError = true,
                    onOpenSettingsShortcut = onOpenSettingsShortcut,
                )
            } else if (needsOverlayForLogcat) {
                LogcatActionAlertBanner(
                    message = stringResource(R.string.home_logcat_overlay_missing),
                    shortcut = SettingsShortcut.OVERLAY_PERMISSION,
                    isError = false,
                    onOpenSettingsShortcut = onOpenSettingsShortcut,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (status == BackendStatus.StopUnconfirmed) {
                    Button(
                        onClick = onRecheckOrRestartShizuku,
                        enabled = !isSwitchingBackend,
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                    ) {
                        Text(
                            text = stringResource(R.string.home_check_again),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else if (backend == BackendType.SHIZUKU && remappingEnabled && status == BackendStatus.Error) {
                    Button(
                        onClick = onRecheckOrRestartShizuku,
                        enabled = !isSwitchingBackend,
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                    ) {
                        Text(
                            text = stringResource(R.string.home_restart_listener),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else if (backend == BackendType.LOGCAT && remappingEnabled) {
                    when (status) {
                        BackendStatus.Unconfirmed -> {
                            Button(
                                onClick = onRetryLogcat,
                                enabled = retryRemainingSec == 0,
                                shape = CircleShape,
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                            ) {
                                Text(
                                    text = if (retryRemainingSec > 0) {
                                        stringResource(R.string.home_retry_logcat_wait, retryRemainingSec)
                                    } else {
                                        stringResource(R.string.home_retry_logcat)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        BackendStatus.Stopped,
                        BackendStatus.Error,
                        -> {
                            val needsCooldown = logcatState.lastStartElapsedMs > 0L && retryRemainingSec > 0
                            Button(
                                onClick = if (logcatState.lastStartElapsedMs > 0L) onRetryLogcat else onStartLogcat,
                                enabled = !needsCooldown,
                                shape = CircleShape,
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                            ) {
                                Text(
                                    text = if (needsCooldown) {
                                        stringResource(R.string.home_retry_logcat_wait, retryRemainingSec)
                                    } else if (logcatState.stoppedUnexpectedly) {
                                        stringResource(R.string.home_resume_logcat)
                                    } else {
                                        stringResource(R.string.home_start_logcat)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        BackendStatus.NeedsSetup -> {
                            TextButton(
                                onClick = onOpenSetup,
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                            ) {
                                Text(
                                    text = stringResource(R.string.home_open_setup),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        else -> Unit
                    }
                } else if (status == BackendStatus.NeedsSetup && backend != BackendType.NONE) {
                    TextButton(
                        onClick = onOpenSetup,
                        modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                    ) {
                        Text(
                            text = stringResource(R.string.home_open_setup),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                TextButton(
                    onClick = onChangeBackend,
                    modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                ) {
                    Text(
                        text = stringResource(R.string.home_change_backend),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun LogcatActionAlertBanner(
    message: String,
    shortcut: SettingsShortcut?,
    isError: Boolean,
    onOpenSettingsShortcut: (SettingsShortcut) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        semantic.warningContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        semantic.onWarningContainer
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 12.dp,
                    top = 12.dp,
                    end = 12.dp,
                    bottom = if (shortcut != null) 4.dp else 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterXs),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    painter = painterResource(if (isError) R.drawable.ic_error else R.drawable.ic_warning),
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            if (shortcut != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { onOpenSettingsShortcut(shortcut) },
                        modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                    ) {
                        Text(
                            text = stringResource(
                                when (shortcut) {
                                    SettingsShortcut.OVERLAY_PERMISSION -> R.string.picker_open_overlay_settings
                                    SettingsShortcut.DND_ACCESS -> R.string.picker_open_dnd_settings
                                },
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = contentColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    status: BackendStatus,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val scheme = MaterialTheme.colorScheme

    // AGENTS.md §5: Never use green/ready colors unless status == BackendStatus.Listening.
    val spec = when {
        status.isConfirmedListening -> StatusChipSpec(
            containerColor = semantic.readyContainer,
            contentColor = semantic.onReadyContainer,
            iconRes = R.drawable.ic_check_circle,
            labelRes = R.string.status_chip_ready,
        )
        status == BackendStatus.Disabled -> StatusChipSpec(
            containerColor = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurfaceVariant,
            iconRes = R.drawable.ic_pause_circle,
            labelRes = R.string.status_chip_disabled,
        )
        status == BackendStatus.NeedsSetup -> StatusChipSpec(
            containerColor = semantic.warningContainer,
            contentColor = semantic.onWarningContainer,
            iconRes = R.drawable.ic_schedule,
            labelRes = R.string.status_chip_needs_setup,
        )
        status == BackendStatus.Starting -> StatusChipSpec(
            containerColor = semantic.warningContainer,
            contentColor = semantic.onWarningContainer,
            iconRes = R.drawable.ic_schedule,
            labelRes = R.string.status_chip_starting,
        )
        status == BackendStatus.Unconfirmed -> StatusChipSpec(
            containerColor = semantic.warningContainer,
            contentColor = semantic.onWarningContainer,
            iconRes = R.drawable.ic_schedule,
            labelRes = R.string.status_chip_unconfirmed,
        )
        status == BackendStatus.Stopped -> StatusChipSpec(
            containerColor = semantic.warningContainer,
            contentColor = semantic.onWarningContainer,
            iconRes = R.drawable.ic_pause_circle,
            labelRes = R.string.status_chip_stopped,
        )
        else -> StatusChipSpec(
            containerColor = scheme.errorContainer,
            contentColor = scheme.onErrorContainer,
            iconRes = R.drawable.ic_error,
            labelRes = R.string.status_chip_problem,
        )
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = spec.containerColor,
        contentColor = spec.contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(spec.iconRes),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(spec.labelRes),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

private data class StatusChipSpec(
    val containerColor: Color,
    val contentColor: Color,
    @param:DrawableRes val iconRes: Int,
    val labelRes: Int,
)

@Composable
private fun ButtonActionsSection(
    settings: PlusKeySettings,
    brokenGestures: Set<GestureType>,
    unsupportedGestures: Set<GestureType>,
    onSelectGesture: (GestureType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBackendLabel = when (settings.activeBackend) {
        BackendType.NONE -> stringResource(R.string.backend_name_none)
        BackendType.SHIZUKU -> stringResource(R.string.backend_name_shizuku)
        BackendType.LOGCAT -> stringResource(R.string.backend_name_logcat)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PlusKeySpacing.GutterSm),
        verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
    ) {
        Text(
            text = stringResource(R.string.home_button_actions),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = PlusKeySpacing.GutterXs),
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            Column(modifier = Modifier.fillMaxWidth()) {
                GestureActionRow(
                    iconRes = R.drawable.ic_touch_app,
                    title = stringResource(R.string.gesture_short_press),
                    mapping = settings.singlePress,
                    isBroken = GestureType.SINGLE in brokenGestures,
                    isUnsupported = GestureType.SINGLE in unsupportedGestures,
                    activeBackendLabel = activeBackendLabel,
                    onClick = { onSelectGesture(GestureType.SINGLE) },
                )
                HorizontalDivider(color = dividerColor)
                GestureActionRow(
                    iconRes = R.drawable.ic_double_press,
                    title = stringResource(R.string.gesture_double_press),
                    mapping = settings.doublePress,
                    isBroken = GestureType.DOUBLE in brokenGestures,
                    isUnsupported = GestureType.DOUBLE in unsupportedGestures,
                    activeBackendLabel = activeBackendLabel,
                    onClick = { onSelectGesture(GestureType.DOUBLE) },
                )
                HorizontalDivider(color = dividerColor)
                GestureActionRow(
                    iconRes = R.drawable.ic_timer,
                    title = stringResource(R.string.gesture_long_press),
                    mapping = settings.longPress,
                    isBroken = GestureType.LONG in brokenGestures,
                    isUnsupported = GestureType.LONG in unsupportedGestures,
                    activeBackendLabel = activeBackendLabel,
                    onClick = { onSelectGesture(GestureType.LONG) },
                )
            }
        }
    }
}

@Composable
private fun GestureActionRow(
    @DrawableRes iconRes: Int,
    title: String,
    mapping: GestureMapping,
    isBroken: Boolean,
    isUnsupported: Boolean,
    activeBackendLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAssigned = mapping.action != KeyAction.None
    val iconTint = when {
        isBroken -> MaterialTheme.colorScheme.error
        isUnsupported -> MaterialTheme.colorScheme.onSurfaceVariant
        isAssigned -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val subtitleColor = when {
        isBroken -> MaterialTheme.colorScheme.error
        isUnsupported -> PlusKeyTheme.semanticColors.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val baseLabel = actionLabel(mapping.action, isBroken = isBroken)
    val subtitleText = if (isUnsupported && !isBroken) {
        stringResource(R.string.action_inactive_on_backend_format, baseLabel, activeBackendLabel)
    } else {
        baseLabel
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = PlusKeySpacing.TouchMin)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PlusKeySpacing.CardPad, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(PlusKeySpacing.ScreenX))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(PlusKeySpacing.ScreenX))
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun actionLabel(action: KeyAction, isBroken: Boolean): String = when (action) {
    KeyAction.None -> stringResource(R.string.action_not_set)
    is KeyAction.LaunchApp -> {
        val display = action.label.ifBlank { action.packageName }
        if (isBroken) {
            stringResource(R.string.action_app_uninstalled_format, display)
        } else {
            stringResource(R.string.action_open_app_format, display)
        }
    }
    is KeyAction.OpenUri -> stringResource(R.string.action_open_uri_format, action.uri)
    KeyAction.MediaPlayPause -> stringResource(R.string.action_media_play_pause)
    KeyAction.MediaNext -> stringResource(R.string.action_media_next)
    KeyAction.MediaPrevious -> stringResource(R.string.action_media_previous)
    KeyAction.ToggleDnd -> stringResource(R.string.action_toggle_dnd)
    KeyAction.ToggleTorch -> stringResource(R.string.action_toggle_torch)
    KeyAction.LockScreen -> stringResource(R.string.action_lock_screen)
    KeyAction.Screenshot -> stringResource(R.string.action_screenshot)
}

@Composable
private fun HomeFooterRow(
    onOpenTiming: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PlusKeySpacing.GutterSm),
        horizontalArrangement = Arrangement.spacedBy(
            space = PlusKeySpacing.GutterLg,
            alignment = Alignment.CenterHorizontally,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onOpenTiming,
            modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
        ) {
            Text(
                text = stringResource(R.string.home_timing),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        TextButton(
            onClick = onOpenDiagnostics,
            modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
        ) {
            Text(
                text = stringResource(R.string.home_diagnostics),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private val SampleActiveSettings = PlusKeySettings(
    activeBackend = BackendType.SHIZUKU,
    enabled = true,
    singlePress = GestureMapping(
        action = KeyAction.LaunchApp(
            packageName = "com.oneplus.camera",
            activityName = "com.oneplus.camera.OPCameraActivity",
            label = "Camera",
        ),
    ),
    doublePress = GestureMapping(KeyAction.None),
    longPress = GestureMapping(KeyAction.ToggleDnd),
)

@Preview(name = "Home Light — Listening", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun HomeScreenLightListeningPreview() {
    PlusKeyTheme(darkTheme = false) {
        HomeScreen(
            uiState = HomeUiState(
                settings = SampleActiveSettings,
                status = BackendStatus.Listening,
            ),
            isDarkTheme = false,
            onToggleTheme = {},
            onSelectThemeMode = {},
            onToggleRemapping = {},
            onOpenBackend = {},
            onSelectGesture = {},
            onOpenTiming = {},
            onOpenDiagnostics = {},
        )
    }
}

@Preview(name = "Home Dark — Unconfirmed", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun HomeScreenDarkUnconfirmedPreview() {
    PlusKeyTheme(darkTheme = true) {
        HomeScreen(
            uiState = HomeUiState(
                settings = SampleActiveSettings,
                status = BackendStatus.Unconfirmed,
            ),
            isDarkTheme = true,
            onToggleTheme = {},
            onSelectThemeMode = {},
            onToggleRemapping = {},
            onOpenBackend = {},
            onSelectGesture = {},
            onOpenTiming = {},
            onOpenDiagnostics = {},
        )
    }
}
