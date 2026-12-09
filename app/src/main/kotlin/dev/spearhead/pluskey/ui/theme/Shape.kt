package dev.spearhead.pluskey.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val PlusKeyShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

object PlusKeySpacing {
    val GutterXs = 4.dp
    val GutterSm = 8.dp
    val CardGap = 12.dp
    val ScreenX = 16.dp
    val CardPad = 16.dp
    val GutterLg = 24.dp
    val TouchMin = 48.dp
}
