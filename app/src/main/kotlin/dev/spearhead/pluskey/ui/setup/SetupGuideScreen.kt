package dev.spearhead.pluskey.ui.setup

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.backend.logcat.LogcatBackendState
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackendState
import dev.spearhead.pluskey.backend.shizuku.ShizukuEnvironmentState
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.ui.theme.MonoSmallTextStyle
import dev.spearhead.pluskey.ui.theme.PlusKeySpacing
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class SetupTab {
    SHIZUKU,
    LOGCAT,
}

private enum class StepStatus {
    DONE,
    CURRENT,
    WAITING,
    BLOCKED,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupGuideScreen(
    wirelessDebuggingEnabled: Boolean,
    stockNoneConfirmed: Boolean,
    shizukuState: ShizukuBackendState,
    isDarkTheme: Boolean,
    onToggleStockNoneConfirmed: (Boolean) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenShizukuApp: () -> Boolean,
    onRequestShizukuPermission: () -> Unit,
    onCopyCommand: (String) -> Unit,
    onNavigateBack: () -> Unit,
    initialTab: SetupTab = SetupTab.SHIZUKU,
    logcatState: LogcatBackendState = LogcatBackendState(),
    isSwitchingBackend: Boolean = false,
    logcatBgActivityConfirmed: Boolean = false,
    logcatAutoLaunchConfirmed: Boolean = false,
    onToggleLogcatBgActivityConfirmed: (Boolean) -> Unit = {},
    onToggleLogcatAutoLaunchConfirmed: (Boolean) -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onOpenOverlaySettings: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onSwitchToLogcat: () -> Unit = {},
    onStartLogcat: () -> Unit = {},
    onRetryLogcat: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val shizukuNotFoundMessage = stringResource(R.string.setup_shizuku_not_found)
    val copiedMessage = stringResource(R.string.setup_copied_notice)

    val env = shizukuState.env
    val step1Done = stockNoneConfirmed && wirelessDebuggingEnabled
    val step2Done = stockNoneConfirmed && env.binderAlive && !env.isPreV11
    val step3Done = step2Done && env.permissionGranted && env.hasValidUid
    val step3Blocked = step2Done && !env.permissionGranted && env.permanentlyDenied
    val step4Done = step3Done && shizukuState.status.isConfirmedListening

    val shizukuDoneCount = listOf(step1Done, step2Done, step3Done, step4Done).count { it }
    val logcatPrereqsDone = stockNoneConfirmed && logcatBgActivityConfirmed && logcatAutoLaunchConfirmed
    val logcatStep1Done = logcatPrereqsDone && logcatState.readLogsGranted
    val logcatStep2Done = logcatStep1Done && logcatState.notificationsAllowed
    val logcatStep3Done = logcatStep2Done && (logcatState.sessionRunning || logcatState.status.isConfirmedListening)
    val logcatStep4Done = logcatStep3Done && logcatState.status.isConfirmedListening
    val logcatDoneCount = listOf(logcatStep1Done, logcatStep2Done, logcatStep3Done, logcatStep4Done).count { it }
    val doneCount = if (selectedTab == SetupTab.SHIZUKU) shizukuDoneCount else logcatDoneCount

    val step1Status = when {
        !stockNoneConfirmed -> StepStatus.WAITING
        step1Done -> StepStatus.DONE
        else -> StepStatus.CURRENT
    }
    val step2Status = when {
        !stockNoneConfirmed -> StepStatus.WAITING
        step2Done -> StepStatus.DONE
        step1Done -> StepStatus.CURRENT
        else -> StepStatus.WAITING
    }
    val step3Status = when {
        !stockNoneConfirmed -> StepStatus.WAITING
        step3Done -> StepStatus.DONE
        step3Blocked -> StepStatus.BLOCKED
        step2Done -> StepStatus.CURRENT
        else -> StepStatus.WAITING
    }
    val step4Status = when {
        !stockNoneConfirmed -> StepStatus.WAITING
        step4Done -> StepStatus.DONE
        step3Done -> StepStatus.CURRENT
        else -> StepStatus.WAITING
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.setup_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.size(PlusKeySpacing.TouchMin),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.cd_navigate_up),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = PlusKeySpacing.ScreenX,
                        top = innerPadding.calculateTopPadding() + PlusKeySpacing.GutterSm,
                        end = PlusKeySpacing.ScreenX,
                        bottom = innerPadding.calculateBottomPadding() + PlusKeySpacing.GutterLg,
                    ),
                ),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        ) {
            SetupSegmentedTabs(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
            )

            SetupProgressBar(doneCount = doneCount, totalCount = 4)

            // Step 0 (both backends, AGENTS.md §11): must be confirmed before steps unlock.
            BeforeYouStartCard(
                checked = stockNoneConfirmed,
                isDarkTheme = isDarkTheme,
                onCheckedChange = onToggleStockNoneConfirmed,
            )

            val stepsModifier = if (stockNoneConfirmed) Modifier else Modifier.alpha(0.45f)

            Column(
                modifier = stepsModifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
            ) {
                if (selectedTab == SetupTab.SHIZUKU) {
                    if (step4Done) {
                        AllDoneCard()
                    }

                    SetupStepCard(
                        number = 1,
                        status = step1Status,
                        title = stringResource(R.string.setup_step_wireless_debugging_title),
                        description = stringResource(
                            if (step1Done) {
                                R.string.setup_step_wireless_debugging_done
                            } else {
                                R.string.setup_step_wireless_debugging_todo
                            },
                        ),
                        buttonText = stringResource(R.string.setup_btn_dev_options),
                        buttonEnabled = stockNoneConfirmed,
                        isDarkTheme = isDarkTheme,
                        onButtonClick = onOpenDeveloperOptions,
                    )

                    SetupStepCard(
                        number = 2,
                        status = step2Status,
                        title = stringResource(R.string.setup_step_shizuku_title),
                        description = stringResource(
                            if (step2Done) R.string.setup_step_shizuku_done else R.string.setup_step_shizuku_todo,
                        ),
                        buttonText = stringResource(R.string.setup_btn_open_shizuku),
                        buttonEnabled = stockNoneConfirmed,
                        isDarkTheme = isDarkTheme,
                        onButtonClick = {
                            if (!onOpenShizukuApp()) {
                                scope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(shizukuNotFoundMessage)
                                }
                            }
                        },
                    )

                    SetupStepCard(
                        number = 3,
                        status = step3Status,
                        title = stringResource(R.string.setup_step_perm_title),
                        description = when (step3Status) {
                            StepStatus.DONE -> stringResource(R.string.setup_step_perm_done)
                            StepStatus.BLOCKED -> stringResource(R.string.setup_step_perm_blocked)
                            else -> stringResource(R.string.setup_step_perm_todo)
                        },
                        buttonText = when {
                            !stockNoneConfirmed -> stringResource(R.string.setup_btn_grant_permission)
                            step3Status == StepStatus.BLOCKED -> stringResource(R.string.setup_btn_open_shizuku)
                            step3Status == StepStatus.CURRENT -> stringResource(R.string.setup_btn_grant_permission)
                            else -> null
                        },
                        buttonEnabled = stockNoneConfirmed,
                        isDarkTheme = isDarkTheme,
                        onButtonClick = {
                            if (step3Status == StepStatus.BLOCKED) {
                                if (!onOpenShizukuApp()) {
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(shizukuNotFoundMessage)
                                    }
                                }
                            } else {
                                onRequestShizukuPermission()
                            }
                        },
                    )

                    SetupStepCard(
                        number = 4,
                        status = step4Status,
                        title = stringResource(R.string.setup_step_press_title),
                        description = stringResource(R.string.setup_step_press_desc),
                        buttonText = null,
                        buttonEnabled = stockNoneConfirmed,
                        isDarkTheme = isDarkTheme,
                        onButtonClick = {},
                    )
                } else {
                    LogcatSetupTabContent(
                        stockNoneConfirmed = stockNoneConfirmed,
                        bgActivityConfirmed = logcatBgActivityConfirmed,
                        autoLaunchConfirmed = logcatAutoLaunchConfirmed,
                        logcatState = logcatState,
                        shizukuStopUnconfirmed = shizukuState.status == BackendStatus.StopUnconfirmed,
                        shizukuStillRunning = shizukuState.daemonMayBeAlive &&
                            shizukuState.status != BackendStatus.StopUnconfirmed,
                        isSwitchingBackend = isSwitchingBackend,
                        isDarkTheme = isDarkTheme,
                        onToggleBgActivityConfirmed = onToggleLogcatBgActivityConfirmed,
                        onToggleAutoLaunchConfirmed = onToggleLogcatAutoLaunchConfirmed,
                        onOpenAppSettings = onOpenAppSettings,
                        onOpenOverlaySettings = onOpenOverlaySettings,
                        onOpenNotificationSettings = onOpenNotificationSettings,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        onSwitchToLogcat = onSwitchToLogcat,
                        onStartLogcat = onStartLogcat,
                        onRetryLogcat = onRetryLogcat,
                        onCopyCommand = { cmd ->
                            onCopyCommand(cmd)
                            scope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(copiedMessage)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupSegmentedTabs(
    selectedTab: SetupTab,
    onSelectTab: (SetupTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            SegmentButtonItem(
                label = stringResource(R.string.backend_name_shizuku),
                selected = selectedTab == SetupTab.SHIZUKU,
                onClick = { onSelectTab(SetupTab.SHIZUKU) },
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(PlusKeySpacing.TouchMin)
                    .background(MaterialTheme.colorScheme.outline),
            )
            SegmentButtonItem(
                label = stringResource(R.string.backend_name_logcat),
                selected = selectedTab == SetupTab.LOGCAT,
                onClick = { onSelectTab(SetupTab.LOGCAT) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SegmentButtonItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val fg = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .heightIn(min = PlusKeySpacing.TouchMin)
            .background(bg)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
        )
    }
}

@Composable
private fun SetupProgressBar(
    doneCount: Int,
    totalCount: Int,
    modifier: Modifier = Modifier,
) {
    val fraction = (doneCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = stringResource(R.string.setup_progress_format, doneCount, totalCount),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun BeforeYouStartCard(
    checked: Boolean,
    isDarkTheme: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (!checked) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkTheme) 0.30f else 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val border = if (!checked) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PlusKeySpacing.CardPad),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
        ) {
            Text(
                text = stringResource(R.string.setup_before_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PlusKeySpacing.TouchMin)
                    .toggleable(
                        value = checked,
                        role = Role.Checkbox,
                        onValueChange = onCheckedChange,
                    ),
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                verticalAlignment = Alignment.Top,
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = null,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.setup_before_checkbox),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.setup_before_helper),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AllDoneCard(modifier: Modifier = Modifier) {
    val semantic = PlusKeyTheme.semanticColors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = semantic.readyContainer,
        contentColor = semantic.onReadyContainer,
    ) {
        Row(
            modifier = Modifier.padding(PlusKeySpacing.CardPad),
            horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_check_circle),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = stringResource(R.string.setup_all_done),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun SetupStepCard(
    number: Int,
    status: StepStatus,
    title: String,
    description: String,
    buttonText: String?,
    buttonEnabled: Boolean,
    isDarkTheme: Boolean,
    onButtonClick: () -> Unit,
    onCardClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val scheme = MaterialTheme.colorScheme

    val cardColor = when (status) {
        StepStatus.CURRENT -> scheme.primaryContainer.copy(alpha = if (isDarkTheme) 0.30f else 0.25f)
        StepStatus.BLOCKED -> semantic.warningContainer
        StepStatus.DONE, StepStatus.WAITING -> scheme.surfaceContainerLow
    }
    val border = if (status == StepStatus.CURRENT) {
        BorderStroke(2.dp, scheme.primary)
    } else {
        null
    }
    val titleColor = if (status == StepStatus.BLOCKED) semantic.onWarningContainer else scheme.onSurface
    val bodyColor = if (status == StepStatus.BLOCKED) semantic.onWarningContainer else scheme.onSurfaceVariant

    val surfaceModifier = modifier
        .fillMaxWidth()
        .clip(MaterialTheme.shapes.large)
        .let { base ->
            if (onCardClick != null) base.clickable(onClick = onCardClick) else base
        }

    Surface(
        modifier = surfaceModifier,
        shape = MaterialTheme.shapes.large,
        color = cardColor,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PlusKeySpacing.CardPad,
                    top = PlusKeySpacing.CardPad,
                    end = PlusKeySpacing.CardPad,
                    bottom = if (buttonText != null) PlusKeySpacing.GutterSm else PlusKeySpacing.CardPad,
                ),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                verticalAlignment = Alignment.Top,
            ) {
                StepBadgeCircle(number = number, status = status)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = titleColor,
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = bodyColor,
                    )
                }
            }

            if (buttonText != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    when (status) {
                        StepStatus.CURRENT -> {
                            Button(
                                onClick = onButtonClick,
                                enabled = buttonEnabled,
                                shape = CircleShape,
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = buttonText,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        StepStatus.BLOCKED -> {
                            TextButton(
                                onClick = onButtonClick,
                                enabled = buttonEnabled,
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                            ) {
                                Text(
                                    text = buttonText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = semantic.onWarningContainer,
                                )
                            }
                        }

                        else -> {
                            TextButton(
                                onClick = onButtonClick,
                                enabled = buttonEnabled,
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                            ) {
                                Text(
                                    text = buttonText,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepBadgeCircle(
    number: Int,
    status: StepStatus,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val scheme = MaterialTheme.colorScheme

    val (bg, fg) = when (status) {
        StepStatus.DONE -> semantic.readyContainer to semantic.onReadyContainer
        StepStatus.CURRENT -> scheme.primary to scheme.onPrimary
        StepStatus.WAITING -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        StepStatus.BLOCKED -> semantic.warning to semantic.onWarning
    }

    Surface(
        modifier = modifier.size(28.dp),
        shape = CircleShape,
        color = bg,
        contentColor = fg,
    ) {
        Box(contentAlignment = Alignment.Center) {
            when (status) {
                StepStatus.DONE -> Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                StepStatus.BLOCKED -> Icon(
                    painter = painterResource(R.drawable.ic_priority_high),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                else -> Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun LogcatSetupTabContent(
    stockNoneConfirmed: Boolean,
    bgActivityConfirmed: Boolean,
    autoLaunchConfirmed: Boolean,
    logcatState: LogcatBackendState,
    shizukuStopUnconfirmed: Boolean,
    shizukuStillRunning: Boolean,
    isSwitchingBackend: Boolean,
    isDarkTheme: Boolean,
    onToggleBgActivityConfirmed: (Boolean) -> Unit,
    onToggleAutoLaunchConfirmed: (Boolean) -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSwitchToLogcat: () -> Unit,
    onStartLogcat: () -> Unit,
    onRetryLogcat: () -> Unit,
    onCopyCommand: (String) -> Unit,
) {
    val cmdGrant = stringResource(R.string.setup_logcat_cmd_grant)
    val cmdStop = stringResource(R.string.setup_logcat_cmd_stop)
    val colorOsConfirmed = bgActivityConfirmed && autoLaunchConfirmed
    val stepsUnlocked = stockNoneConfirmed && colorOsConfirmed

    var step1Expanded by remember { mutableStateOf(false) }
    var step2Expanded by remember { mutableStateOf(false) }
    var step3Expanded by remember { mutableStateOf(false) }

    val step1Done = stepsUnlocked && logcatState.readLogsGranted
    val step2Done = step1Done && logcatState.notificationsAllowed
    val step3Done = step2Done && (logcatState.sessionRunning || logcatState.status.isConfirmedListening)
    val step4Done = step3Done && logcatState.status.isConfirmedListening

    val step1Status = when {
        !stepsUnlocked -> StepStatus.WAITING
        step1Done -> StepStatus.DONE
        else -> StepStatus.CURRENT
    }
    val step2Status = when {
        !stepsUnlocked -> StepStatus.WAITING
        step2Done -> StepStatus.DONE
        step1Done -> StepStatus.CURRENT
        else -> StepStatus.WAITING
    }
    val step3Status = when {
        !stepsUnlocked -> StepStatus.WAITING
        shizukuStopUnconfirmed -> StepStatus.BLOCKED
        step4Done -> StepStatus.DONE
        step2Done -> StepStatus.CURRENT
        else -> StepStatus.WAITING
    }
    val step4Status = when {
        !stepsUnlocked -> StepStatus.WAITING
        step4Done -> StepStatus.DONE
        step3Done -> StepStatus.CURRENT
        else -> StepStatus.WAITING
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

    LogcatColorOsCard(
        enabled = stockNoneConfirmed,
        highlighted = stockNoneConfirmed && !colorOsConfirmed,
        bgActivityConfirmed = bgActivityConfirmed,
        autoLaunchConfirmed = autoLaunchConfirmed,
        overlayPermissionGranted = logcatState.overlayPermissionGranted,
        isDarkTheme = isDarkTheme,
        onToggleBgActivityConfirmed = onToggleBgActivityConfirmed,
        onToggleAutoLaunchConfirmed = onToggleAutoLaunchConfirmed,
        onOpenAppSettings = onOpenAppSettings,
        onOpenOverlaySettings = onOpenOverlaySettings,
    )

    val lockedStepsModifier = if (!stockNoneConfirmed || stepsUnlocked) {
        Modifier
    } else {
        Modifier.alpha(0.45f)
    }

    Column(
        modifier = lockedStepsModifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
    ) {
        if (step4Done) {
            AllDoneCard()
        }

        val step1Container = if (step1Status == StepStatus.CURRENT) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkTheme) 0.30f else 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
        val step1Border = if (step1Status == StepStatus.CURRENT) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .let { base ->
                    if (step1Done) {
                        base.clickable { step1Expanded = !step1Expanded }
                    } else {
                        base
                    }
                },
            shape = MaterialTheme.shapes.large,
            color = step1Container,
            border = step1Border,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(PlusKeySpacing.CardPad),
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                verticalAlignment = Alignment.Top,
            ) {
                StepBadgeCircle(number = 1, status = step1Status)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
                ) {
                    Text(
                        text = stringResource(R.string.setup_logcat_step1_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (step1Done) {
                        Text(
                            text = stringResource(R.string.setup_logcat_step1_done),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!step1Done || step1Expanded) {
                        CopyableCommandBox(
                            command = cmdGrant,
                            enabled = stepsUnlocked || step1Done,
                            onCopy = { onCopyCommand(cmdGrant) },
                        )
                        CopyableCommandBox(
                            command = cmdStop,
                            enabled = stepsUnlocked || step1Done,
                            onCopy = { onCopyCommand(cmdStop) },
                        )
                    }
                }
            }
        }

        SetupStepCard(
            number = 2,
            status = step2Status,
            title = stringResource(R.string.setup_logcat_step2_title),
            description = stringResource(
                if (step2Done) R.string.setup_logcat_step2_done else R.string.setup_logcat_step2_desc,
            ),
            buttonText = when {
                !step2Done -> stringResource(R.string.setup_logcat_btn_allow_notifications)
                step2Expanded -> stringResource(R.string.setup_logcat_btn_notification_settings)
                else -> null
            },
            buttonEnabled = if (step2Done) true else (stepsUnlocked && step1Done),
            isDarkTheme = isDarkTheme,
            onButtonClick = if (step2Done) onOpenNotificationSettings else onRequestNotificationPermission,
            onCardClick = if (step2Done) {
                { step2Expanded = !step2Expanded }
            } else {
                null
            },
        )

        val step3IsRetry = logcatState.sessionRunning || logcatState.lastStartElapsedMs > 0L
        val step3ButtonLabel = when {
            shizukuStopUnconfirmed -> null
            isSwitchingBackend -> stringResource(R.string.home_start_logcat)
            shizukuStillRunning -> stringResource(R.string.setup_logcat_btn_stop_shizuku)
            step4Done && !step3Expanded -> null
            step3IsRetry && retryRemainingSec > 0 -> stringResource(R.string.home_retry_logcat_wait, retryRemainingSec)
            step3IsRetry -> stringResource(R.string.home_retry_logcat)
            else -> stringResource(R.string.home_start_logcat)
        }
        val step3Desc = when {
            shizukuStopUnconfirmed -> stringResource(R.string.logcat_hint_shizuku_blocking)
            isSwitchingBackend -> stringResource(R.string.home_switching_backend)
            shizukuStillRunning -> stringResource(R.string.setup_logcat_shizuku_running)
            !logcatState.errorMessage.isNullOrBlank() && step2Done -> logcatState.errorMessage
            step3Done -> stringResource(R.string.setup_logcat_step3_done)
            else -> stringResource(R.string.setup_logcat_step3_desc)
        }
        val step3ButtonEnabled = when {
            shizukuStopUnconfirmed || isSwitchingBackend -> false
            shizukuStillRunning -> stepsUnlocked && step2Done
            else -> stepsUnlocked && step2Done && (!step3IsRetry || retryRemainingSec == 0)
        }
        SetupStepCard(
            number = 3,
            status = step3Status,
            title = stringResource(R.string.setup_logcat_step3_title),
            description = step3Desc,
            buttonText = step3ButtonLabel,
            buttonEnabled = step3ButtonEnabled,
            isDarkTheme = isDarkTheme,
            onButtonClick = {
                when {
                    shizukuStillRunning -> onSwitchToLogcat()
                    step3IsRetry -> onRetryLogcat()
                    else -> onStartLogcat()
                }
            },
            onCardClick = if (step4Done && !shizukuStopUnconfirmed && !shizukuStillRunning && !isSwitchingBackend) {
                { step3Expanded = !step3Expanded }
            } else {
                null
            },
        )

        SetupStepCard(
            number = 4,
            status = step4Status,
            title = stringResource(R.string.setup_step_press_title),
            description = stringResource(R.string.setup_step_press_desc),
            buttonText = null,
            buttonEnabled = stepsUnlocked,
            isDarkTheme = isDarkTheme,
            onButtonClick = {},
        )
    }
}

@Composable
private fun LogcatColorOsCard(
    enabled: Boolean,
    highlighted: Boolean,
    bgActivityConfirmed: Boolean,
    autoLaunchConfirmed: Boolean,
    overlayPermissionGranted: Boolean,
    isDarkTheme: Boolean,
    onToggleBgActivityConfirmed: (Boolean) -> Unit,
    onToggleAutoLaunchConfirmed: (Boolean) -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val containerColor = if (highlighted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkTheme) 0.30f else 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val border = if (highlighted) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = border,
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
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
        ) {
            Text(
                text = stringResource(R.string.setup_logcat_bg_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            MandatoryCheckRow(
                checked = bgActivityConfirmed,
                enabled = enabled,
                label = stringResource(R.string.setup_logcat_bg_activity_checkbox),
                onCheckedChange = onToggleBgActivityConfirmed,
            )

            MandatoryCheckRow(
                checked = autoLaunchConfirmed,
                enabled = enabled,
                label = stringResource(R.string.setup_logcat_auto_launch_checkbox),
                onCheckedChange = onToggleAutoLaunchConfirmed,
            )

            Text(
                text = stringResource(R.string.setup_logcat_bg_helper),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                modifier = Modifier.padding(vertical = 2.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    painter = painterResource(
                        if (overlayPermissionGranted) R.drawable.ic_check_circle else R.drawable.ic_warning,
                    ),
                    contentDescription = null,
                    tint = if (overlayPermissionGranted) semantic.ready else semantic.warning,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setup_logcat_overlay_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            if (overlayPermissionGranted) {
                                R.string.setup_logcat_overlay_done
                            } else {
                                R.string.setup_logcat_overlay_todo
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm, Alignment.End),
            ) {
                TextButton(
                    onClick = onOpenOverlaySettings,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                ) {
                    Text(
                        text = stringResource(R.string.picker_open_overlay_settings),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                TextButton(
                    onClick = onOpenAppSettings,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                ) {
                    Text(
                        text = stringResource(R.string.setup_btn_app_settings),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun MandatoryCheckRow(
    checked: Boolean,
    enabled: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = PlusKeySpacing.TouchMin)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            ),
        horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            enabled = enabled,
            onCheckedChange = null,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CopyableCommandBox(
    command: String,
    enabled: Boolean,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
        ) {
            Text(
                text = command,
                style = MonoSmallTextStyle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
            )
            IconButton(
                onClick = onCopy,
                enabled = enabled,
                modifier = Modifier.size(PlusKeySpacing.TouchMin),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_content_copy),
                    contentDescription = stringResource(R.string.cd_copy_command),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Preview(name = "Setup — Dark (Before You Start Locked)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun SetupGuideLockedPreview() {
    PlusKeyTheme(darkTheme = true) {
        SetupGuideScreen(
            wirelessDebuggingEnabled = true,
            stockNoneConfirmed = false,
            shizukuState = ShizukuBackendState(
                env = ShizukuEnvironmentState(binderAlive = true, permissionGranted = false),
                status = BackendStatus.NeedsSetup,
            ),
            isDarkTheme = true,
            onToggleStockNoneConfirmed = {},
            onOpenDeveloperOptions = {},
            onOpenShizukuApp = { true },
            onRequestShizukuPermission = {},
            onCopyCommand = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Setup — Dark (Step 3 Current)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun SetupGuideDarkCurrentPreview() {
    PlusKeyTheme(darkTheme = true) {
        SetupGuideScreen(
            wirelessDebuggingEnabled = true,
            stockNoneConfirmed = true,
            shizukuState = ShizukuBackendState(
                env = ShizukuEnvironmentState(binderAlive = true, permissionGranted = false),
                status = BackendStatus.NeedsSetup,
            ),
            isDarkTheme = true,
            onToggleStockNoneConfirmed = {},
            onOpenDeveloperOptions = {},
            onOpenShizukuApp = { true },
            onRequestShizukuPermission = {},
            onCopyCommand = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Setup — Light (Step 3 Blocked)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun SetupGuideBlockedPreview() {
    PlusKeyTheme(darkTheme = false) {
        SetupGuideScreen(
            wirelessDebuggingEnabled = true,
            stockNoneConfirmed = true,
            shizukuState = ShizukuBackendState(
                env = ShizukuEnvironmentState(
                    binderAlive = true,
                    permissionGranted = false,
                    permanentlyDenied = true,
                ),
                status = BackendStatus.NeedsSetup,
            ),
            isDarkTheme = false,
            onToggleStockNoneConfirmed = {},
            onOpenDeveloperOptions = {},
            onOpenShizukuApp = { true },
            onRequestShizukuPermission = {},
            onCopyCommand = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Setup — Dark (Logcat ColorOS Gate)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun SetupGuideLogcatColorOsPreview() {
    PlusKeyTheme(darkTheme = true) {
        SetupGuideScreen(
            wirelessDebuggingEnabled = false,
            stockNoneConfirmed = true,
            logcatBgActivityConfirmed = true,
            logcatAutoLaunchConfirmed = false,
            shizukuState = ShizukuBackendState(),
            isDarkTheme = true,
            initialTab = SetupTab.LOGCAT,
            onToggleStockNoneConfirmed = {},
            onOpenDeveloperOptions = {},
            onOpenShizukuApp = { true },
            onRequestShizukuPermission = {},
            onCopyCommand = {},
            onNavigateBack = {},
        )
    }
}
