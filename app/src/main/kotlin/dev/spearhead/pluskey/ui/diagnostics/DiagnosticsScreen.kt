package dev.spearhead.pluskey.ui.diagnostics

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.spearhead.pluskey.BuildConfig
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.backend.logcat.LogcatBackendState
import dev.spearhead.pluskey.backend.logcat.LogcatLineParser
import dev.spearhead.pluskey.backend.shizuku.DaemonProtocol
import dev.spearhead.pluskey.backend.shizuku.DiagnosticEvent
import dev.spearhead.pluskey.backend.shizuku.ShizukuBackendState
import dev.spearhead.pluskey.backend.shizuku.ShizukuEnvironmentState
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.ui.theme.MonoSmallTextStyle
import dev.spearhead.pluskey.ui.theme.PlusKeySpacing
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    activeBackend: BackendType,
    shizukuState: ShizukuBackendState,
    onCopyReport: (String) -> Unit,
    onNavigateBack: () -> Unit,
    logcatState: LogcatBackendState = LogcatBackendState(),
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.diagnostics_report_copied)

    val isLogcat = activeBackend == BackendType.LOGCAT
    val eventsReceived = if (isLogcat) logcatState.eventsReceived else shizukuState.eventsReceived
    val staleDropped = if (isLogcat) logcatState.staleDropped else shizukuState.staleDropped
    val screenOffIgnored = if (isLogcat) logcatState.screenOffIgnored else shizukuState.screenOffIgnored
    val recentEvents = if (isLogcat) logcatState.recentEvents else shizukuState.recentEvents

    val appVersionLabel = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val androidVersionLabel = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    val backendVersionLabel = when (activeBackend) {
        BackendType.NONE -> stringResource(R.string.backend_name_none)
        BackendType.SHIZUKU -> {
            val apiVer = shizukuState.env.shizukuVersion?.let { "v$it" } ?: "not running"
            "Shizuku ($apiVer, svc v${DaemonProtocol.SERVICE_VERSION})"
        }
        BackendType.LOGCAT -> "Logcat (-b ${LogcatLineParser.LOGCAT_BUFFER}, Down/Up)"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.diagnostics_title),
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
            if (staleDropped > 0L) {
                val semantic = PlusKeyTheme.semanticColors
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = semantic.warningContainer,
                    contentColor = semantic.onWarningContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(PlusKeySpacing.CardPad),
                        horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_warning),
                            contentDescription = null,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.diagnostics_clock_warning),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // Counters card
            CountersCard(
                eventsReceived = eventsReceived,
                staleDropped = staleDropped,
                screenOffIgnored = screenOffIgnored,
            )

            // Recent events (monospace exclusively, max 50 in memory)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
            ) {
                Text(
                    text = stringResource(R.string.diagnostics_recent_events),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PlusKeySpacing.GutterXs),
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    if (recentEvents.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_no_events),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(PlusKeySpacing.CardPad),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(PlusKeySpacing.CardPad),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (event in recentEvents) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = event.timeText,
                                        style = MonoSmallTextStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = event.edge,
                                        style = MonoSmallTextStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(64.dp),
                                    )
                                    Text(
                                        text = event.result,
                                        style = MonoSmallTextStyle,
                                        color = if (event.result == "ignored" || event.result == "stale") {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Versions card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
            ) {
                Text(
                    text = stringResource(R.string.diagnostics_versions),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PlusKeySpacing.GutterXs),
                )
                VersionsCard(
                    appVersion = appVersionLabel,
                    androidVersion = androidVersionLabel,
                    backendLabel = backendVersionLabel,
                    deviceNode = if (isLogcat) null else shizukuState.devicePath,
                )
            }

            // Copy report button (sanitized, no raw log lines)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = PlusKeySpacing.GutterSm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
            ) {
                Button(
                    onClick = {
                        val report = buildSanitizedReport(
                            activeBackend = activeBackend,
                            appVersion = appVersionLabel,
                            androidVersion = androidVersionLabel,
                            backend = backendVersionLabel,
                            shizukuState = shizukuState,
                            logcatState = logcatState,
                        )
                        onCopyReport(report)
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(copiedMessage)
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PlusKeySpacing.TouchMin),
                ) {
                    Text(
                        text = stringResource(R.string.diagnostics_copy_report),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Text(
                    text = stringResource(R.string.diagnostics_report_helper),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CountersCard(
    eventsReceived: Long,
    staleDropped: Long,
    screenOffIgnored: Long,
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            CounterRow(stringResource(R.string.diagnostics_events_received), eventsReceived)
            HorizontalDivider(color = dividerColor)
            CounterRow(stringResource(R.string.diagnostics_events_stale), staleDropped)
            HorizontalDivider(color = dividerColor)
            CounterRow(stringResource(R.string.diagnostics_presses_screen_off), screenOffIgnored)
        }
    }
}

@Composable
private fun CounterRow(label: String, value: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PlusKeySpacing.TouchMin)
            .padding(horizontal = PlusKeySpacing.CardPad, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun VersionsCard(
    appVersion: String,
    androidVersion: String,
    backendLabel: String,
    deviceNode: String?,
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            KeyValueRow(stringResource(R.string.diagnostics_app_version), appVersion)
            HorizontalDivider(color = dividerColor)
            KeyValueRow(stringResource(R.string.diagnostics_android_version), androidVersion)
            HorizontalDivider(color = dividerColor)
            KeyValueRow(stringResource(R.string.diagnostics_backend), backendLabel)
            if (!deviceNode.isNullOrBlank()) {
                HorizontalDivider(color = dividerColor)
                KeyValueRow(stringResource(R.string.diagnostics_device_node), deviceNode)
            }
        }
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PlusKeySpacing.TouchMin)
            .padding(horizontal = PlusKeySpacing.CardPad, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun buildSanitizedReport(
    activeBackend: BackendType,
    appVersion: String,
    androidVersion: String,
    backend: String,
    shizukuState: ShizukuBackendState,
    logcatState: LogcatBackendState,
): String = buildString {
    appendLine("PlusKey Utility Diagnostics (no raw log lines)")
    appendLine("App: $appVersion")
    appendLine("Android: $androidVersion")
    appendLine("Backend: $backend")
    if (activeBackend == BackendType.LOGCAT) {
        appendLine("Status: ${logcatState.status.name}")
        appendLine("READ_LOGS granted: ${logcatState.readLogsGranted}")
        appendLine("Notifications allowed: ${logcatState.notificationsAllowed}")
        appendLine("Overlay permission granted: ${logcatState.overlayPermissionGranted}")
        appendLine("Session running: ${logcatState.sessionRunning}")
        appendLine("Counters: received=${logcatState.eventsReceived}, stale=${logcatState.staleDropped}, screenOff=${logcatState.screenOffIgnored}")
        if (!logcatState.errorMessage.isNullOrBlank()) {
            appendLine("Last error: ${logcatState.errorMessage}")
        }
        val actionFailure = logcatState.lastActionFailure
        if (actionFailure != null) {
            appendLine("Last action error: ${actionFailure.fullMessage}")
        }
        if (logcatState.recentEvents.isNotEmpty()) {
            appendLine("Recent parsed events:")
            for (ev in logcatState.recentEvents) {
                appendLine("  ${ev.timeText} ${ev.edge} ${ev.result}")
            }
        }
    } else {
        appendLine("Status: ${shizukuState.status.name}")
        appendLine("Shizuku UID: ${shizukuState.env.uid ?: "none"}")
        appendLine("Input device: ${shizukuState.devicePath ?: "none"}")
        appendLine("Config revision: applied=${shizukuState.appliedConfigRevision} expected=${shizukuState.expectedConfigRevision}")
        appendLine("Counters: received=${shizukuState.eventsReceived}, stale=${shizukuState.staleDropped}, screenOff=${shizukuState.screenOffIgnored}")
        if (!shizukuState.errorMessage.isNullOrBlank()) {
            appendLine("Last error: ${shizukuState.errorMessage}")
        }
        if (shizukuState.recentEvents.isNotEmpty()) {
            appendLine("Recent parsed events:")
            for (ev in shizukuState.recentEvents) {
                appendLine("  ${ev.timeText} ${ev.edge} ${ev.result}")
            }
        }
    }
}

@Preview(name = "Diagnostics — Dark", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun DiagnosticsScreenDarkPreview() {
    PlusKeyTheme(darkTheme = true) {
        DiagnosticsScreen(
            activeBackend = BackendType.SHIZUKU,
            shizukuState = ShizukuBackendState(
                env = ShizukuEnvironmentState(binderAlive = true, permissionGranted = true, uid = 2000, shizukuVersion = 13),
                status = BackendStatus.Listening,
                devicePath = "/dev/input/event0",
                eventsReceived = 42,
                staleDropped = 2,
                screenOffIgnored = 5,
                recentEvents = listOf(
                    DiagnosticEvent("21:04:12.481", "DOWN", "key735"),
                    DiagnosticEvent("21:04:12.560", "UP", "key735"),
                    DiagnosticEvent("21:04:12.562", "ACTION", "short"),
                    DiagnosticEvent("21:04:18.102", "DOWN", "key735"),
                    DiagnosticEvent("21:04:18.194", "ACTION", "double"),
                    DiagnosticEvent("21:06:41.009", "DROP", "ignored"),
                ),
            ),
            onCopyReport = {},
            onNavigateBack = {},
        )
    }
}
