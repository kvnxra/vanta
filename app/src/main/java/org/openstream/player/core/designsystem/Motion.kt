package org.openstream.player.core.designsystem

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

@Immutable
object CinematicMotion {
    const val FAST_MS: Int = 120
    const val STANDARD_MS: Int = 220
    const val EMPHASIZED_MS: Int = 360

    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun <T> spec(
        durationMs: Int = STANDARD_MS,
        reducedMotion: Boolean = false
    ): FiniteAnimationSpec<T> {
        val effectiveMs = if (reducedMotion) 0 else durationMs
        return tween(durationMillis = effectiveMs, easing = StandardEasing)
    }

    fun isReducedMotionEnabled(context: Context): Boolean {
        return runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale <= 0f
        }.getOrDefault(false)
    }
}

val LocalReducedMotion = staticCompositionLocalOf { false }
