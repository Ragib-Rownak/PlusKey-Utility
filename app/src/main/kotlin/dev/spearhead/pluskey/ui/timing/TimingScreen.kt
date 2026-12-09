package dev.spearhead.pluskey.ui.timing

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.spearhead.pluskey.R
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.ui.theme.PlusKeySpacing
import dev.spearhead.pluskey.ui.theme.PlusKeyTheme
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimingScreen(
    longPressMs: Int,
    doubleWindowMs: Int,
    isDarkTheme: Boolean,
    onLongPressChange: (Int) -> Unit,
    onDoubleWindowChange: (Int) -> Unit,
    onResetDefaults: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.timing_title),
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
            TimingSliderCard(
                title = stringResource(R.string.timing_long_press_title),
                description = stringResource(R.string.timing_long_press_desc),
                valueMs = longPressMs,
                minMs = PlusKeySettings.MIN_LONG_PRESS_MS,
                maxMs = PlusKeySettings.MAX_LONG_PRESS_MS,
                defaultMs = PlusKeySettings.DEFAULT_LONG_PRESS_MS,
                stepMs = 50,
                isDarkTheme = isDarkTheme,
                onValueChange = onLongPressChange,
            )

            TimingSliderCard(
                title = stringResource(R.string.timing_double_window_title),
                description = stringResource(R.string.timing_double_window_desc),
                valueMs = doubleWindowMs,
                minMs = PlusKeySettings.MIN_DOUBLE_WINDOW_MS,
                maxMs = PlusKeySettings.MAX_DOUBLE_WINDOW_MS,
                defaultMs = PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS,
                stepMs = 50,
                isDarkTheme = isDarkTheme,
                onValueChange = onDoubleWindowChange,
            )

            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = PlusKeySpacing.GutterSm),
                horizontalArrangement = Arrangement.Center,
            ) {
                OutlinedButton(
                    onClick = onResetDefaults,
                    shape = CircleShape,
                    modifier = Modifier.heightIn(min = PlusKeySpacing.TouchMin),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.timing_reset_defaults),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun TimingSliderCard(
    title: String,
    description: String,
    valueMs: Int,
    minMs: Int,
    maxMs: Int,
    defaultMs: Int,
    stepMs: Int,
    isDarkTheme: Boolean,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillBackground = if (isDarkTheme) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    }
    val stepCount = ((maxMs - minMs) / stepMs) - 1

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    shape = CircleShape,
                    color = pillBackground,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.timing_value_ms, valueMs),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Slider(
                value = valueMs.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw - minMs) / stepMs).roundToInt() * stepMs + minMs
                    onValueChange(snapped.coerceIn(minMs, maxMs))
                },
                valueRange = minMs.toFloat()..maxMs.toFloat(),
                steps = stepCount.coerceAtLeast(0),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PlusKeySpacing.TouchMin),
            )

            Text(
                text = stringResource(R.string.timing_default_ms, defaultMs),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(name = "Timing — Light", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun TimingScreenLightPreview() {
    PlusKeyTheme(darkTheme = false) {
        TimingScreen(
            longPressMs = 500,
            doubleWindowMs = 300,
            isDarkTheme = false,
            onLongPressChange = {},
            onDoubleWindowChange = {},
            onResetDefaults = {},
            onNavigateBack = {},
        )
    }
}

@Preview(name = "Timing — Dark", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun TimingScreenDarkPreview() {
    PlusKeyTheme(darkTheme = true) {
        TimingScreen(
            longPressMs = 750,
            doubleWindowMs = 350,
            isDarkTheme = true,
            onLongPressChange = {},
            onDoubleWindowChange = {},
            onResetDefaults = {},
            onNavigateBack = {},
        )
    }
}
