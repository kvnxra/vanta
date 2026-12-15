package org.openstream.player.core.designsystem

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val AmoledExpressiveColorScheme = darkColorScheme(
    primary = ExpressiveIndigo,
    onPrimary = OnExpressiveIndigo,
    primaryContainer = ExpressiveIndigoContainer,
    onPrimaryContainer = OnExpressiveIndigoContainer,
    secondary = ExpressiveLavender,
    onSecondary = OnExpressiveIndigo,
    secondaryContainer = SurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = ExpressiveGold,
    onTertiary = OnExpressiveGold,
    background = AmoledBlack,
    onBackground = TextPrimary,
    surface = SurfaceLow,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = AmoledBlack,
    surfaceContainerLow = SurfaceLow,
    surfaceContainer = SurfaceElevated,
    surfaceContainerHigh = SurfaceHighest,
    surfaceContainerHighest = Color(0xFF282936),
    outline = OutlineSubtle,
    outlineVariant = Color(0xFF1E1F2A),
    error = ErrorCoral,
    onError = Color(0xFF3E0A0A)
)

@Composable
fun OpenStreamTheme(
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val baseScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context).copy(
            background = AmoledBlack,
            surface = SurfaceLow,
            surfaceContainerLowest = AmoledBlack,
            surfaceContainerLow = SurfaceLow,
            surfaceContainer = SurfaceElevated
        )
    } else {
        AmoledExpressiveColorScheme
    }

    CompositionLocalProvider(
        LocalOpenStreamColors provides OpenStreamSemanticColors(),
        LocalOpenStreamSpacing provides OpenStreamSpacing()
    ) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = OpenStreamTypography,
            shapes = OpenStreamShapes,
            content = content
        )
    }
}
