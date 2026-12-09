package dev.spearhead.pluskey.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalPlusKeyColors = staticCompositionLocalOf { LightSemanticColors }

object PlusKeyTheme {
    val semanticColors: PlusKeySemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalPlusKeyColors.current
}

@Composable
fun PlusKeyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) PlusKeyDarkColorScheme else PlusKeyLightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalPlusKeyColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PlusKeyTypography,
            shapes = PlusKeyShapes,
            content = content,
        )
    }
}
