package org.openstream.player.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val CinematicBackground = Color(0xFF111219)
val CinematicSurface = Color(0xFF191A23)
val CinematicSurfaceLowest = Color(0xFF0D0E14)
val CinematicSurfaceLow = Color(0xFF1D1E28)
val CinematicSurfaceContainer = Color(0xFF242530)
val CinematicSurfaceHigh = Color(0xFF2C2D39)
val CinematicSurfaceHighest = Color(0xFF353644)

val CinematicForeground = Color(0xFFE7E1F2)
val CinematicMutedForeground = Color(0xFFC7C2D2)
val CinematicOutline = Color(0xFF918B9D)
val CinematicOutlineVariant = Color(0xFF484653)

val PrimaryLavender = Color(0xFFC7B5FF)
val OnPrimaryLavender = Color(0xFF30245A)
val PrimaryLavenderContainer = Color(0xFF493B72)
val OnPrimaryLavenderContainer = Color(0xFFE9DDFF)

val SecondaryBlue = Color(0xFFAFC9F8)
val OnSecondaryBlue = Color(0xFF182C4C)
val SecondaryBlueContainer = Color(0xFF2B3D5E)
val OnSecondaryBlueContainer = Color(0xFFD9E6FF)

val TertiaryPeach = Color(0xFFEFB7A9)
val OnTertiaryPeach = Color(0xFF4B251D)
val TertiaryPeachContainer = Color(0xFF663B31)
val OnTertiaryPeachContainer = Color(0xFFFFDAD1)

val SemanticSuccess = Color(0xFFA8D5B5)
val SemanticWarning = Color(0xFFF0C987)
val SemanticError = Color(0xFFF2B8B5)
val OnSemanticError = Color(0xFF4D1F1D)

@Immutable
data class OpenStreamSemanticColors(
    val ratingAccent: Color = SemanticWarning,
    val success: Color = SemanticSuccess,
    val warning: Color = SemanticWarning,
    val errorAccent: Color = SemanticError,
    val secondaryAccent: Color = SecondaryBlue,
    val tertiaryAccent: Color = TertiaryPeach,
    val badgeContainer: Color = Color(0xDB191A23),
    val scrim: Color = Color(0xB8111219),
    val playerOverlaySurface: Color = Color(0xD9191A23)
)

val LocalOpenStreamColors = staticCompositionLocalOf { OpenStreamSemanticColors() }
