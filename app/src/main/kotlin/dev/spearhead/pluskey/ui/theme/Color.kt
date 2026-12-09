package dev.spearhead.pluskey.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Light Material 3 palette (docs/DESIGN.md §2.1, deep teal seed #00796B)
val LightPrimary = Color(0xFF00796B)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFB2DFDB)
val LightOnPrimaryContainer = Color(0xFF003730)
val LightSecondary = Color(0xFF4A635E)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFDCE5E2)
val LightOnSecondaryContainer = Color(0xFF233834)
val LightTertiary = Color(0xFF326677)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFD2EBF4)
val LightOnTertiaryContainer = Color(0xFF143D4B)
val LightError = Color(0xFFB3261E)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFCE8E6)
val LightOnErrorContainer = Color(0xFF6B1D1B)
val LightBackground = Color(0xFFFFFFFF)
val LightOnBackground = Color(0xFF1C1F1E)
val LightSurface = Color(0xFFFFFFFF)
val LightOnSurface = Color(0xFF1C1F1E)
val LightSurfaceVariant = Color(0xFFE2E8E7)
val LightOnSurfaceVariant = Color(0xFF555C5A)
val LightSurfaceDim = Color(0xFFDFE3E2)
val LightSurfaceBright = Color(0xFFFFFFFF)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFF3F5F5)
val LightSurfaceContainer = Color(0xFFEAEFEF)
val LightSurfaceContainerHigh = Color(0xFFE2E8E7)
val LightSurfaceContainerHighest = Color(0xFFD9E0DF)
val LightOutline = Color(0xFF737A78)
val LightOutlineVariant = Color(0xFFC4CAC8)
val LightInverseSurface = Color(0xFF1B1E1E)
val LightInverseOnSurface = Color(0xFFE4E8E7)
val LightInversePrimary = Color(0xFF80CBC4)

// Dark Material 3 palette (docs/DESIGN.md §2.1)
val DarkPrimary = Color(0xFF80CBC4)
val DarkOnPrimary = Color(0xFF003730)
val DarkPrimaryContainer = Color(0xFF005047)
val DarkOnPrimaryContainer = Color(0xFFB2DFDB)
val DarkSecondary = Color(0xFFB0C4BF)
val DarkOnSecondary = Color(0xFF1C3530)
val DarkSecondaryContainer = Color(0xFF273A36)
val DarkOnSecondaryContainer = Color(0xFFCDE0DB)
val DarkTertiary = Color(0xFF9CCEE2)
val DarkOnTertiary = Color(0xFF003543)
val DarkTertiaryContainer = Color(0xFF144D5D)
val DarkOnTertiaryContainer = Color(0xFFD2EBF4)
val DarkError = Color(0xFFE57373)
val DarkOnError = Color(0xFF490006)
val DarkErrorContainer = Color(0xFF441E1E)
val DarkOnErrorContainer = Color(0xFFF9DEDC)
val DarkBackground = Color(0xFF121414)
val DarkOnBackground = Color(0xFFE4E8E7)
val DarkSurface = Color(0xFF121414)
val DarkOnSurface = Color(0xFFE4E8E7)
val DarkSurfaceVariant = Color(0xFF2A2F2E)
val DarkOnSurfaceVariant = Color(0xFFA2AAA8)
val DarkSurfaceDim = Color(0xFF121414)
val DarkSurfaceBright = Color(0xFF2A2F2E)
val DarkSurfaceContainerLowest = Color(0xFF0C0E0E)
val DarkSurfaceContainerLow = Color(0xFF1B1E1E)
val DarkSurfaceContainer = Color(0xFF222626)
val DarkSurfaceContainerHigh = Color(0xFF2A2F2E)
val DarkSurfaceContainerHighest = Color(0xFF323837)
val DarkOutline = Color(0xFF727A78)
val DarkOutlineVariant = Color(0xFF3A403F)
val DarkInverseSurface = Color(0xFFFFFFFF)
val DarkInverseOnSurface = Color(0xFF1C1F1E)
val DarkInversePrimary = Color(0xFF00796B)

val PlusKeyLightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceDim = LightSurfaceDim,
    surfaceBright = LightSurfaceBright,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    inverseSurface = LightInverseSurface,
    inverseOnSurface = LightInverseOnSurface,
    inversePrimary = LightInversePrimary,
)

val PlusKeyDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceDim = DarkSurfaceDim,
    surfaceBright = DarkSurfaceBright,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    inversePrimary = DarkInversePrimary,
)

/**
 * Semantic status colors outside standard Material 3 ColorScheme (docs/DESIGN.md §2.2).
 */
@Immutable
data class PlusKeySemanticColors(
    val ready: Color,
    val onReady: Color,
    val readyContainer: Color,
    val onReadyContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
)

val LightSemanticColors = PlusKeySemanticColors(
    ready = Color(0xFF2E7D32),
    onReady = Color(0xFFFFFFFF),
    readyContainer = Color(0xFFE0F2E4),
    onReadyContainer = Color(0xFF0B4619),
    warning = Color(0xFF9A5B00),
    onWarning = Color(0xFFFFFFFF),
    warningContainer = Color(0xFFFDF0E1),
    onWarningContainer = Color(0xFF5A3300),
)

val DarkSemanticColors = PlusKeySemanticColors(
    ready = Color(0xFF81C784),
    onReady = Color(0xFF003909),
    readyContainer = Color(0xFF1B3B24),
    onReadyContainer = Color(0xFFC8E6C9),
    warning = Color(0xFFFFB74D),
    onWarning = Color(0xFF4B2800),
    warningContainer = Color(0xFF3D2B14),
    onWarningContainer = Color(0xFFFFE0B2),
)
