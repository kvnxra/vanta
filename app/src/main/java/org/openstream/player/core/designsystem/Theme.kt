package org.openstream.player.core.designsystem

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private val CinematicExpressiveColorScheme = darkColorScheme(
    primary = PrimaryLavender,
    onPrimary = OnPrimaryLavender,
    primaryContainer = PrimaryLavenderContainer,
    onPrimaryContainer = OnPrimaryLavenderContainer,
    secondary = SecondaryBlue,
    onSecondary = OnSecondaryBlue,
    secondaryContainer = SecondaryBlueContainer,
    onSecondaryContainer = OnSecondaryBlueContainer,
    tertiary = TertiaryPeach,
    onTertiary = OnTertiaryPeach,
    tertiaryContainer = TertiaryPeachContainer,
    onTertiaryContainer = OnTertiaryPeachContainer,
    background = CinematicBackground,
    onBackground = CinematicForeground,
    surface = CinematicSurface,
    onSurface = CinematicForeground,
    surfaceVariant = CinematicSurfaceContainer,
    onSurfaceVariant = CinematicMutedForeground,
    surfaceContainerLowest = CinematicSurfaceLowest,
    surfaceContainerLow = CinematicSurfaceLow,
    surfaceContainer = CinematicSurfaceContainer,
    surfaceContainerHigh = CinematicSurfaceHigh,
    surfaceContainerHighest = CinematicSurfaceHighest,
    outline = CinematicOutline,
    outlineVariant = CinematicOutlineVariant,
    error = SemanticError,
    onError = OnSemanticError
)

@Composable
fun OpenStreamTheme(
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        CinematicMotion.isReducedMotionEnabled(context)
    }

    val baseScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context).copy(
            background = CinematicBackground,
            onBackground = CinematicForeground,
            surface = CinematicSurface,
            onSurface = CinematicForeground,
            onSurfaceVariant = CinematicMutedForeground,
            surfaceContainerLowest = CinematicSurfaceLowest,
            surfaceContainerLow = CinematicSurfaceLow,
            surfaceContainer = CinematicSurfaceContainer,
            surfaceContainerHigh = CinematicSurfaceHigh,
            surfaceContainerHighest = CinematicSurfaceHighest,
            outline = CinematicOutline,
            outlineVariant = CinematicOutlineVariant
        )
    } else {
        CinematicExpressiveColorScheme
    }

    CompositionLocalProvider(
        LocalOpenStreamColors provides OpenStreamSemanticColors(),
        LocalOpenStreamSpacing provides OpenStreamSpacing(),
        LocalOpenStreamShapeTokens provides OpenStreamShapeTokens(),
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = OpenStreamTypography,
            shapes = OpenStreamShapes,
            content = content
        )
    }
}
