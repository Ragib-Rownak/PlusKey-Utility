package dev.spearhead.pluskey.ui.backend

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackendState
import dev.spearhead.pluskey.backend.shizuku.ShizukuEnvironmentState
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.ui.setup.SetupTab
import dev.spearhead.pluskey.ui.theme.PlusKeySpacing
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme

private enum class CheckRowState {
    PASSED,
    FAILED,
    WAITING,
}

private data class RequirementItem(
    val title: String,
    val state: CheckRowState,
    val fixLine: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackendScreen(
    activeBackend: BackendType,
    shizukuState: ShizukuBackendState,
    isDarkTheme: Boolean,
    onSelectBackend: (BackendType) -> Unit,
    onOpenSetupGuide: (SetupTab) -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shizukuSelected = activeBackend == BackendType.SHIZUKU
    val logcatSelected = activeBackend == BackendType.LOGCAT

    val shizukuChecks = buildCascadingShizukuChecks(
        shizukuState = shizukuState,
        runningLabel = stringResource(R.string.backend_check_shizuku_running),
        runningFix = stringResource(R.string.backend_check_shizuku_running_fix),
        permissionLabel = stringResource(R.string.backend_check_permission_granted),
        permissionFix = stringResource(R.string.backend_check_permission_granted_fix),
        uidLabel = stringResource(R.string.backend_check_shell_uid),
        uidFix = stringResource(R.string.backend_check_shell_uid_fix),
        buttonLabel = stringResource(R.string.backend_check_button_found),
        buttonFix = shizukuState.errorMessage ?: stringResource(R.string.backend_check_button_found_fix),
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.backend_title),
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
            if (shizukuState.status == BackendStatus.StopUnconfirmed) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(PlusKeySpacing.CardPad),
                        horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_error),
                            contentDescription = null,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.status_desc_stop_unconfirmed),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            BackendOptionCard(
                title = stringResource(R.string.backend_name_shizuku),
                subtitle = stringResource(R.string.backend_shizuku_subtitle),
                selected = shizukuSelected,
                enabled = true,
                isDarkTheme = isDarkTheme,
                checks = shizukuChecks,
                warningBannerText = null,
                onClick = { onSelectBackend(BackendType.SHIZUKU) },
                onSetupClick = { onOpenSetupGuide(SetupTab.SHIZUKU) },
            )

            // Logcat stays unavailable until S2 log capture and M5 (AGENTS.md §8.3).
            BackendOptionCard(
                title = stringResource(R.string.backend_name_logcat),
                subtitle = stringResource(R.string.backend_logcat_subtitle),
                selected = logcatSelected,
                enabled = false,
                isDarkTheme = isDarkTheme,
                checks = listOf(
                    RequirementItem(
                        title = stringResource(R.string.backend_check_log_permission),
                        state = CheckRowState.WAITING,
                    ),
                    RequirementItem(
                        title = stringResource(R.string.backend_check_log_session),
                        state = CheckRowState.WAITING,
                    ),
                ),
                warningBannerText = "${stringResource(R.string.backend_logcat_warning)} ${stringResource(R.string.backend_logcat_unavailable)}",
                onClick = {},
                onSetupClick = { onOpenSetupGuide(SetupTab.LOGCAT) },
            )

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = PlusKeySpacing.GutterSm),
                horizontalArrangement = Arrangement.Center,
            ) {
                TextButton(
                    onClick = {
                        val defaultTab = if (logcatSelected) SetupTab.LOGCAT else SetupTab.SHIZUKU
                        onOpenSetupGuide(defaultTab)
                    },
                    modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                ) {
                    Text(
                        text = stringResource(R.string.backend_how_to_set_up),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun BackendOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    isDarkTheme: Boolean,
    checks: List<RequirementItem>,
    warningBannerText: String?,
    onClick: () -> Unit,
    onSetupClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val allChecksPassed = checks.isNotEmpty() && checks.all { it.state == CheckRowState.PASSED }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkTheme) 0.30f else 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val border = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            ),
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
                    bottom = if (!allChecksPassed) PlusKeySpacing.GutterSm else PlusKeySpacing.CardPad,
                ),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RadioButton(
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm)) {
                for (item in checks) {
                    RequirementRow(item = item)
                }
            }

            if (warningBannerText != null) {
                val semantic = PlusKeyTheme.semanticColors
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = semantic.warningContainer,
                    contentColor = semantic.onWarningContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_warning),
                            contentDescription = null,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp),
                        )
                        Text(
                            text = warningBannerText,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            if (!allChecksPassed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onSetupClick,
                        modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                    ) {
                        Text(
                            text = stringResource(R.string.setup_title),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RequirementRow(
    item: RequirementItem,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val scheme = MaterialTheme.colorScheme

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        when (item.state) {
            CheckRowState.PASSED -> {
                Icon(
                    painter = painterResource(R.drawable.ic_check_circle),
                    contentDescription = null,
                    tint = semantic.ready,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }

            CheckRowState.FAILED -> {
                Icon(
                    painter = painterResource(R.drawable.ic_cancel),
                    contentDescription = null,
                    tint = scheme.error,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                    )
                    if (!item.fixLine.isNullOrBlank()) {
                        Text(
                            text = item.fixLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            CheckRowState.WAITING -> {
                Icon(
                    painter = painterResource(R.drawable.ic_hourglass_empty),
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.backend_check_waiting),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun buildCascadingShizukuChecks(
    shizukuState: ShizukuBackendState,
    runningLabel: String,
    runningFix: String,
    permissionLabel: String,
    permissionFix: String,
    uidLabel: String,
    uidFix: String,
    buttonLabel: String,
    buttonFix: String,
): List<RequirementItem> {
    val env = shizukuState.env
    val runningOk = env.binderAlive && !env.isPreV11
    val permOk = runningOk && env.permissionGranted
    val uidOk = permOk && env.hasValidUid
    val buttonOk = uidOk && !shizukuState.devicePath.isNullOrBlank()

    // Every check after a failed one MUST be Waiting (grey), never green (STITCH_PROMPTS & AGENTS.md).
    val step1 = if (runningOk) {
        RequirementItem(runningLabel, CheckRowState.PASSED)
    } else {
        RequirementItem(runningLabel, CheckRowState.FAILED, runningFix)
    }

    val step2 = when {
        !runningOk -> RequirementItem(permissionLabel, CheckRowState.WAITING)
        permOk -> RequirementItem(permissionLabel, CheckRowState.PASSED)
        else -> RequirementItem(permissionLabel, CheckRowState.FAILED, permissionFix)
    }

    val step3 = when {
        !permOk -> RequirementItem(uidLabel, CheckRowState.WAITING)
        uidOk -> RequirementItem(uidLabel, CheckRowState.PASSED)
        else -> RequirementItem(uidLabel, CheckRowState.FAILED, uidFix)
    }

    val step4 = when {
        !uidOk -> RequirementItem(buttonLabel, CheckRowState.WAITING)
        buttonOk -> RequirementItem(buttonLabel, CheckRowState.PASSED)
        shizukuState.status == BackendStatus.Error ->
            RequirementItem(buttonLabel, CheckRowState.FAILED, buttonFix)
        else -> RequirementItem(buttonLabel, CheckRowState.WAITING)
    }

    return listOf(step1, step2, step3, step4)
}

@Preview(name = "Backend — Dark (Shizuku Waiting)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun BackendScreenDarkPreview() {
    PlusKeyTheme(darkTheme = true) {
        BackendScreen(
            activeBackend = BackendType.SHIZUKU,
            shizukuState = ShizukuBackendState(
                env = ShizukuEnvironmentState(binderAlive = false),
                status = BackendStatus.NeedsSetup,
            ),
            isDarkTheme = true,
            onSelectBackend = {},
            onOpenSetupGuide = { _ -> },
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Backend — Light (Shizuku Connected)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun BackendScreenLightReadyPreview() {
    PlusKeyTheme(darkTheme = false) {
        BackendScreen(
            activeBackend = BackendType.SHIZUKU,
            shizukuState = ShizukuBackendState(
                env = ShizukuEnvironmentState(
                    binderAlive = true,
                    permissionGranted = true,
                    uid = 2000,
                    shizukuVersion = 13,
                ),
                status = BackendStatus.Listening,
                daemonConnected = true,
                devicePath = "/dev/input/event0",
            ),
            isDarkTheme = false,
            onSelectBackend = {},
            onOpenSetupGuide = { _ -> },
            onNavigateBack = {},
        )
    }
}
