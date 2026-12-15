package org.openstream.player.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val AmoledBlack = Color(0xFF000000)
val SurfaceLow = Color(0xFF0D0D11)
val SurfaceElevated = Color(0xFF16161E)
val SurfaceHighest = Color(0xFF20212C)

val ExpressiveIndigo = Color(0xFF8B9FFF)
val OnExpressiveIndigo = Color(0xFF0C122B)
val ExpressiveIndigoContainer = Color(0xFF28315A)
val OnExpressiveIndigoContainer = Color(0xFFDCE1FF)

val ExpressiveLavender = Color(0xFFB3BCE6)
val ExpressiveGold = Color(0xFFF6C453)
val OnExpressiveGold = Color(0xFF2B1E00)

val TextPrimary = Color(0xFFF3F4F8)
val TextSecondary = Color(0xFFB0B3C2)
val OutlineSubtle = Color(0xFF2A2B38)

val SuccessGreen = Color(0xFF7DCEA0)
val WarningAmber = Color(0xFFFFB74D)
val ErrorCoral = Color(0xFFFCA5A5)

@Immutable
data class OpenStreamSemanticColors(
    val ratingGold: Color = ExpressiveGold,
    val success: Color = SuccessGreen,
    val warning: Color = WarningAmber,
    val errorAccent: Color = ErrorCoral,
    val badgeContainer: Color = Color(0xCC16161E),
    val scrim: Color = Color(0xB3000000)
)

val LocalOpenStreamColors = staticCompositionLocalOf { OpenStreamSemanticColors() }
