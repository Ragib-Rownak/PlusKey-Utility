package dev.spearhead.pluskey.ui.picker

import android.os.Handler
import android.os.Looper
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.AndroidIntentUriParser
import dev.spearhead.pluskey.actions.AppActionExecutor
import dev.spearhead.pluskey.actions.IntentUriParser
import dev.spearhead.pluskey.actions.ParsedIntentSummary
import dev.spearhead.pluskey.actions.SettingsShortcut
import dev.spearhead.pluskey.actions.UriValidationResult
import dev.spearhead.pluskey.actions.UriValidator
import dev.spearhead.pluskey.core.engine.ActionSupportChecker
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.data.InstalledApp
import dev.spearhead.pluskey.ui.theme.PlusKeySpacing
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme

private enum class BuiltInOption(
    val action: KeyAction?,
    @param:DrawableRes val iconRes: Int,
    val labelRes: Int,
) {
    NONE(KeyAction.None, R.drawable.ic_block, R.string.action_none),
    MEDIA_PLAY_PAUSE(KeyAction.MediaPlayPause, R.drawable.ic_play_pause, R.string.action_media_play_pause),
    MEDIA_NEXT(KeyAction.MediaNext, R.drawable.ic_skip_next, R.string.action_media_next),
    MEDIA_PREVIOUS(KeyAction.MediaPrevious, R.drawable.ic_skip_previous, R.string.action_media_previous),
    TORCH(KeyAction.ToggleTorch, R.drawable.ic_flashlight, R.string.action_toggle_torch),
    DND(KeyAction.ToggleDnd, R.drawable.ic_do_not_disturb, R.string.action_toggle_dnd),
    LOCK_SCREEN(KeyAction.LockScreen, R.drawable.ic_lock, R.string.action_lock_screen),
    SCREENSHOT(KeyAction.Screenshot, R.drawable.ic_screenshot, R.string.action_screenshot),
    OPEN_LINK(null, R.drawable.ic_link, R.string.action_open_link),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionPickerScreen(
    gesture: GestureType,
    initialMapping: GestureMapping,
    installedApps: List<InstalledApp>,
    isLoadingApps: Boolean,
    ownPackageName: String,
    actionSupport: ActionSupportChecker,
    lastTestResult: ActionResult?,
    onTestAction: (KeyAction) -> Unit,
    onDismissTestResult: () -> Unit = {},
    onOpenSettingsShortcut: (SettingsShortcut) -> Unit,
    onSaveMapping: (GestureMapping) -> Unit,
    onNavigateBack: () -> Unit,
    intentParser: IntentUriParser = AndroidIntentUriParser,
    initialSearchQuery: String = "",
    modifier: Modifier = Modifier,
) {
    // Auto-dismiss success test banners after 5 s using a single uptime-based Handler timer.
    DisposableEffect(lastTestResult) {
        if (lastTestResult is ActionResult.Success) {
            val handler = Handler(Looper.getMainLooper())
            val dismissRunnable = Runnable { onDismissTestResult() }
            handler.postDelayed(dismissRunnable, TEST_SUCCESS_AUTO_DISMISS_MS)
            onDispose { handler.removeCallbacks(dismissRunnable) }
        } else {
            onDispose {}
        }
    }

    var selectedAction by remember(gesture, initialMapping) {
        mutableStateOf(initialMapping.action)
    }
    var uriText by remember(gesture, initialMapping) {
        mutableStateOf((initialMapping.action as? KeyAction.OpenUri)?.uri.orEmpty())
    }
    var allowWhenLocked by remember(gesture, initialMapping) {
        mutableStateOf(initialMapping.allowWhenLocked && initialMapping.action.supportsAllowWhenLocked)
    }
    var searchQuery by remember(gesture) { mutableStateOf(initialSearchQuery) }

    val isOpenLinkSelected = selectedAction is KeyAction.OpenUri
    val uriValidation = remember(uriText, isOpenLinkSelected, ownPackageName) {
        if (isOpenLinkSelected) {
            UriValidator.validate(uriText, ownPackageName, intentParser)
        } else {
            null
        }
    }

    val effectiveAction: KeyAction = if (isOpenLinkSelected) {
        KeyAction.OpenUri(uriText)
    } else {
        selectedAction
    }

    val brokenApp: KeyAction.LaunchApp? = remember(selectedAction, installedApps, isLoadingApps) {
        val appAction = selectedAction as? KeyAction.LaunchApp ?: return@remember null
        if (isLoadingApps) return@remember null
        val isMissing = installedApps.none {
            it.packageName == appAction.packageName && it.activityName == appAction.activityName
        }
        if (isMissing) appAction else null
    }

    val filteredApps = remember(installedApps, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            installedApps
        } else {
            installedApps.filter { app ->
                app.label.contains(q, ignoreCase = true) ||
                    app.packageName.contains(q, ignoreCase = true)
            }
        }
    }

    val canSave = !isOpenLinkSelected || uriValidation !is UriValidationResult.Invalid
    val canTest = effectiveAction != KeyAction.None &&
        canSave &&
        actionSupport.isSupported(effectiveAction)

    val titleRes = when (gesture) {
        GestureType.SINGLE -> R.string.gesture_short_press
        GestureType.DOUBLE -> R.string.gesture_double_press
        GestureType.LONG -> R.string.gesture_long_press
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(titleRes),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    )
                    if (lastTestResult != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = PlusKeySpacing.ScreenX,
                                    top = 12.dp,
                                    end = PlusKeySpacing.ScreenX,
                                ),
                        ) {
                            TestResultBanner(
                                result = lastTestResult,
                                onOpenSettingsShortcut = onOpenSettingsShortcut,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PlusKeySpacing.ScreenX,
                                top = 12.dp,
                                end = PlusKeySpacing.ScreenX,
                                bottom = 16.dp,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { onTestAction(effectiveAction) },
                            enabled = canTest,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = PlusKeySpacing.TouchMin),
                        ) {
                            Text(
                                text = stringResource(R.string.picker_test_button),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Button(
                            onClick = {
                                onSaveMapping(
                                    GestureMapping(
                                        action = effectiveAction,
                                        allowWhenLocked = allowWhenLocked && effectiveAction.supportsAllowWhenLocked,
                                    ),
                                )
                            },
                            enabled = canSave,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1.4f)
                                .heightIn(min = PlusKeySpacing.TouchMin),
                        ) {
                            Text(
                                text = stringResource(R.string.picker_save_button),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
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
        ) {
            item(key = "search_apps") {
                SearchAppsField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    modifier = Modifier.padding(bottom = PlusKeySpacing.CardGap),
                )
            }

            if (brokenApp != null) {
                item(key = "broken_app_notice") {
                    BrokenAppBanner(
                        label = brokenApp.label.ifBlank { brokenApp.packageName },
                        modifier = Modifier.padding(bottom = PlusKeySpacing.CardGap),
                    )
                }
            }

            item(key = "actions_section") {
                BuiltInActionsSection(
                    selectedAction = selectedAction,
                    actionSupport = actionSupport,
                    onSelectOption = { option ->
                        onDismissTestResult()
                        if (option == BuiltInOption.OPEN_LINK) {
                            selectedAction = KeyAction.OpenUri(uriText)
                            allowWhenLocked = false
                        } else {
                            val act = option.action ?: KeyAction.None
                            selectedAction = act
                            if (!act.supportsAllowWhenLocked) {
                                allowWhenLocked = false
                            }
                        }
                    },
                    modifier = Modifier.padding(bottom = PlusKeySpacing.CardGap),
                )
            }

            if (isOpenLinkSelected) {
                item(key = "open_link_panel") {
                    OpenLinkPanel(
                        uriText = uriText,
                        validationResult = uriValidation,
                        onUriChange = { uriText = it },
                        modifier = Modifier.padding(bottom = PlusKeySpacing.CardGap),
                    )
                }
            }

            if (effectiveAction.supportsAllowWhenLocked) {
                item(key = "allow_locked_panel") {
                    AllowWhenLockedCard(
                        checked = allowWhenLocked,
                        onCheckedChange = { allowWhenLocked = it },
                        modifier = Modifier.padding(bottom = PlusKeySpacing.CardGap),
                    )
                }
            }

            // Emit Apps lazily inside LazyColumn so opening the screen never composes all installed apps at once.
            appsSectionItems(
                apps = filteredApps,
                isLoading = isLoadingApps,
                selectedApp = selectedAction as? KeyAction.LaunchApp,
                onSelectApp = { app ->
                    onDismissTestResult()
                    selectedAction = KeyAction.LaunchApp(
                        packageName = app.packageName,
                        activityName = app.activityName,
                        label = app.label,
                    )
                    allowWhenLocked = false
                },
            )
        }
    }
}

@Composable
private fun SearchAppsField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PlusKeySpacing.TouchMin)
                .padding(horizontal = PlusKeySpacing.ScreenX),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.CardGap),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.picker_search_apps),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun TestResultBanner(
    result: ActionResult,
    onOpenSettingsShortcut: (SettingsShortcut) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    val scheme = MaterialTheme.colorScheme

    when (result) {
        is ActionResult.Success -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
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
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        is ActionResult.Failure -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = scheme.errorContainer,
                contentColor = scheme.onErrorContainer,
            ) {
                Column(
                    modifier = Modifier.padding(PlusKeySpacing.CardPad),
                    verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
                ) {
                    Row(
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
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = result.whatHappened,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "${result.why} ${result.fix}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    if (result.settingsShortcut != null) {
                        val buttonText = when (result.settingsShortcut) {
                            SettingsShortcut.OVERLAY_PERMISSION ->
                                stringResource(R.string.picker_open_overlay_settings)
                            SettingsShortcut.DND_ACCESS ->
                                stringResource(R.string.picker_open_dnd_settings)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = { onOpenSettingsShortcut(result.settingsShortcut) },
                                modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                            ) {
                                Text(
                                    text = buttonText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onErrorContainer,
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
private fun BrokenAppBanner(
    label: String,
    modifier: Modifier = Modifier,
) {
    val semantic = PlusKeyTheme.semanticColors
    Surface(
        modifier = modifier.fillMaxWidth(),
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
                painter = painterResource(R.drawable.ic_error),
                contentDescription = null,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Text(
                text = stringResource(R.string.picker_broken_app_notice, label),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun BuiltInActionsSection(
    selectedAction: KeyAction,
    actionSupport: ActionSupportChecker,
    onSelectOption: (BuiltInOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
    ) {
        Text(
            text = stringResource(R.string.picker_section_actions),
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
            Column(modifier = Modifier.fillMaxWidth()) {
                BuiltInOption.entries.forEachIndexed { index, option ->
                    if (index > 0) {
                        HorizontalDivider(color = dividerColor)
                    }
                    val isSelected = when (option) {
                        BuiltInOption.OPEN_LINK -> selectedAction is KeyAction.OpenUri
                        else -> selectedAction == option.action
                    }
                    val isSupported = when (option) {
                        BuiltInOption.NONE -> true
                        BuiltInOption.OPEN_LINK -> actionSupport.isSupported(KeyAction.OpenUri("https://example.com"))
                        else -> option.action?.let { actionSupport.isSupported(it) } ?: true
                    }

                    val rowBackground = if (!isSupported) {
                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBackground)
                            .heightIn(min = PlusKeySpacing.TouchMin)
                            .selectable(
                                selected = isSelected,
                                enabled = isSupported,
                                role = Role.RadioButton,
                                onClick = { onSelectOption(option) },
                            )
                            .padding(horizontal = PlusKeySpacing.CardPad, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(option.iconRes),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(modifier = Modifier.width(PlusKeySpacing.ScreenX))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(option.labelRes),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSupported) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (!isSupported) {
                                Text(
                                    text = stringResource(R.string.picker_not_available_backend),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(PlusKeySpacing.GutterSm))
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            enabled = isSupported,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenLinkPanel(
    uriText: String,
    validationResult: UriValidationResult?,
    onUriChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val invalid = validationResult as? UriValidationResult.Invalid
    val validIntent = validationResult as? UriValidationResult.ValidIntent
    val isError = invalid != null && uriText.isNotEmpty()

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PlusKeySpacing.CardPad),
            verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
        ) {
            OutlinedTextField(
                value = uriText,
                onValueChange = onUriChange,
                label = { Text(stringResource(R.string.picker_uri_label)) },
                placeholder = { Text(stringResource(R.string.picker_uri_placeholder)) },
                isError = isError,
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            )

            if (isError) {
                val reason = AppActionExecutor.uriValidationReason(invalid.error)
                val fix = AppActionExecutor.uriValidationFix(invalid.error)
                Text(
                    text = "$reason $fix",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (validIntent != null) {
                IntentSummaryBox(summary = validIntent.summary)
            }
        }
    }
}

@Composable
private fun IntentSummaryBox(
    summary: ParsedIntentSummary,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.picker_intent_preview_heading),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!summary.action.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.picker_intent_action_format, summary.action),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            val componentDisplay = summary.componentDisplay
            if (!componentDisplay.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.picker_intent_component_format, componentDisplay),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (!summary.targetPackage.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.picker_intent_package_format, summary.targetPackage),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun AllowWhenLockedCard(
    checked: Boolean,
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
                    value = checked,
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
                    text = stringResource(R.string.picker_allow_locked_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.picker_allow_locked_helper),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = null,
                thumbContent = if (checked) {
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

private fun LazyListScope.appsSectionItems(
    apps: List<InstalledApp>,
    isLoading: Boolean,
    selectedApp: KeyAction.LaunchApp?,
    onSelectApp: (InstalledApp) -> Unit,
) {
    item(key = "apps_header") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PlusKeySpacing.GutterXs,
                    end = PlusKeySpacing.GutterXs,
                    bottom = PlusKeySpacing.GutterSm,
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.picker_section_apps),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isLoading) {
                Text(
                    text = stringResource(R.string.picker_loading_apps),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    when {
        isLoading -> {
            item(key = "apps_loading") {
                val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    val widths = listOf(112.dp, 144.dp, 96.dp, 128.dp)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        widths.forEachIndexed { index, barWidth ->
                            if (index > 0) HorizontalDivider(color = dividerColor)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = PlusKeySpacing.TouchMin)
                                    .padding(horizontal = PlusKeySpacing.CardPad, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PlusKeySpacing.ScreenX),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                )
                                Box(
                                    modifier = Modifier
                                        .height(16.dp)
                                        .width(barWidth)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                )
                            }
                        }
                    }
                }
            }
        }

        apps.isEmpty() -> {
            item(key = "apps_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PlusKeySpacing.GutterLg),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(PlusKeySpacing.GutterSm),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_search_off),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                        Text(
                            text = stringResource(R.string.picker_empty_search),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        else -> {
            val total = apps.size
            itemsIndexed(
                items = apps,
                key = { _, app -> "app_${app.packageName}/${app.activityName}" },
            ) { index, app ->
                val isFirst = index == 0
                val isLast = index == total - 1
                val rowShape = when {
                    isFirst && isLast -> RoundedCornerShape(16.dp)
                    isFirst -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                    isLast -> RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
                    else -> RectangleShape
                }
                val isSelected = selectedApp != null &&
                    selectedApp.packageName == app.packageName &&
                    selectedApp.activityName == app.activityName
                val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

                // Compensate LazyColumn's 12.dp verticalArrangement spacing between consecutive app rows
                // by keeping rows flush inside the grouped card appearance.
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape),
                    shape = rowShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!isFirst) {
                            HorizontalDivider(color = dividerColor)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = PlusKeySpacing.TouchMin)
                                .clickable(role = Role.RadioButton) { onSelectApp(app) }
                                .padding(horizontal = PlusKeySpacing.CardPad, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (app.icon != null) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Surface(
                                    modifier = Modifier.size(36.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_apps),
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(PlusKeySpacing.ScreenX))
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(PlusKeySpacing.GutterSm))
                            RadioButton(
                                selected = isSelected,
                                onClick = null,
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val TEST_SUCCESS_AUTO_DISMISS_MS = 5_000L

private val PreviewApps = listOf(
    InstalledApp("com.example.calc", ".CalcActivity", "Calculator", null),
    InstalledApp("com.oneplus.camera", ".CameraActivity", "Camera", null),
    InstalledApp("com.example.clock", ".ClockActivity", "Clock", null),
    InstalledApp("com.example.notes", ".NotesActivity", "Notes", null),
)

@Preview(name = "Action Picker — Light (Flashlight + Locked Switch)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun ActionPickerFlashlightPreview() {
    PlusKeyTheme(darkTheme = false) {
        ActionPickerScreen(
            gesture = GestureType.LONG,
            initialMapping = GestureMapping(KeyAction.ToggleTorch, allowWhenLocked = true),
            installedApps = PreviewApps,
            isLoadingApps = false,
            ownPackageName = "dev.spearhead.pluskey",
            actionSupport = AppActionExecutor.APP_SUPPORTED_ACTIONS,
            lastTestResult = null,
            onTestAction = {},
            onOpenSettingsShortcut = {},
            onSaveMapping = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Action Picker — Dark (Open Link Error)", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun ActionPickerOpenLinkErrorPreview() {
    PlusKeyTheme(darkTheme = true) {
        ActionPickerScreen(
            gesture = GestureType.SINGLE,
            initialMapping = GestureMapping(KeyAction.OpenUri("example.com/notes")),
            installedApps = PreviewApps,
            isLoadingApps = false,
            ownPackageName = "dev.spearhead.pluskey",
            actionSupport = AppActionExecutor.APP_SUPPORTED_ACTIONS,
            lastTestResult = null,
            onTestAction = {},
            onOpenSettingsShortcut = {},
            onSaveMapping = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Action Picker — Loading & Empty", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun ActionPickerLoadingPreview() {
    PlusKeyTheme(darkTheme = false) {
        ActionPickerScreen(
            gesture = GestureType.DOUBLE,
            initialMapping = GestureMapping(KeyAction.None),
            installedApps = emptyList(),
            isLoadingApps = true,
            ownPackageName = "dev.spearhead.pluskey",
            actionSupport = AppActionExecutor.APP_SUPPORTED_ACTIONS,
            lastTestResult = ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = "\"Display over other apps\" is off.",
                fix = "Allow Display over other apps for PlusKey Utility, then try again.",
                settingsShortcut = SettingsShortcut.OVERLAY_PERMISSION,
            ),
            onTestAction = {},
            onOpenSettingsShortcut = {},
            onSaveMapping = {},
            onNavigateBack = {},
        )
    }
}
