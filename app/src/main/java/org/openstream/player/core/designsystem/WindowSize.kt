package org.openstream.player.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class WindowWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED
}

@Immutable
data class WindowLayoutMetrics(
    val widthClass: WindowWidthClass = WindowWidthClass.COMPACT,
    val contentMaxWidth: Dp = 1200.dp,
    val gridColumns: Int = 2,
    val horizontalPadding: Dp = 16.dp
) {
    val isCompact: Boolean get() = widthClass == WindowWidthClass.COMPACT
    val isMediumOrWider: Boolean get() = widthClass != WindowWidthClass.COMPACT
    val isExpanded: Boolean get() = widthClass == WindowWidthClass.EXPANDED

    companion object {
        fun fromWidth(width: Dp): WindowLayoutMetrics {
            return when {
                width >= 960.dp -> WindowLayoutMetrics(
                    widthClass = WindowWidthClass.EXPANDED,
                    contentMaxWidth = 1200.dp,
                    gridColumns = 5,
                    horizontalPadding = 24.dp
                )
                width >= 600.dp -> WindowLayoutMetrics(
                    widthClass = WindowWidthClass.MEDIUM,
                    contentMaxWidth = 900.dp,
                    gridColumns = 3,
                    horizontalPadding = 20.dp
                )
                else -> WindowLayoutMetrics(
                    widthClass = WindowWidthClass.COMPACT,
                    contentMaxWidth = Dp.Unspecified,
                    gridColumns = 2,
                    horizontalPadding = 16.dp
                )
            }
        }
    }
}

val LocalWindowLayoutMetrics = staticCompositionLocalOf { WindowLayoutMetrics() }
