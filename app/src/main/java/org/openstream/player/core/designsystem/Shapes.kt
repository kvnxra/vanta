package org.openstream.player.core.designsystem

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val OpenStreamShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Immutable
data class OpenStreamShapeTokens(
    val hero: Shape = RoundedCornerShape(28.dp),
    val poster: Shape = RoundedCornerShape(18.dp),
    val card: Shape = RoundedCornerShape(20.dp),
    val control: Shape = RoundedCornerShape(16.dp),
    val chip: Shape = CircleShape,
    val sheetTop: Shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    val badge: Shape = RoundedCornerShape(8.dp)
)

@Immutable
data class OpenStreamSpacing(
    val xxs: Dp = 4.dp,
    val xs: Dp = 8.dp,
    val sm: Dp = 12.dp,
    val md: Dp = 16.dp,
    val lg: Dp = 24.dp,
    val xl: Dp = 32.dp,
    val xxl: Dp = 40.dp,
    val xxxl: Dp = 56.dp,
    val posterAspectRatio: Float = 2f / 3f,
    val heroAspectRatio: Float = 16f / 9f
)

val LocalOpenStreamSpacing = staticCompositionLocalOf { OpenStreamSpacing() }
val LocalOpenStreamShapeTokens = staticCompositionLocalOf { OpenStreamShapeTokens() }
