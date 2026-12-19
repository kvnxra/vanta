package org.openstream.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.openstream.player.R
import org.openstream.player.core.designsystem.CinematicBackground
import org.openstream.player.core.designsystem.CinematicForeground
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalReducedMotion

private object LaunchSplashState {
    @Volatile
    var hasPlayed: Boolean = false
}

@Composable
fun VantaLaunchSplash(
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    var visible by remember { mutableStateOf(!LaunchSplashState.hasPlayed && !reducedMotion) }

    if (!visible) {
        LaunchSplashState.hasPlayed = true
        return
    }

    val contentScale = remember { Animatable(0.88f) }
    val contentAlpha = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion || LaunchSplashState.hasPlayed) {
            LaunchSplashState.hasPlayed = true
            visible = false
            return@LaunchedEffect
        }

        val enterSpec = tween<Float>(
            durationMillis = CinematicMotion.EMPHASIZED_MS,
            easing = CinematicMotion.StandardEasing
        )
        val scaleJob = launch { contentScale.animateTo(1f, enterSpec) }
        val alphaJob = launch { contentAlpha.animateTo(1f, enterSpec) }
        scaleJob.join()
        alphaJob.join()

        delay(160L)

        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(
                durationMillis = CinematicMotion.STANDARD_MS,
                easing = CinematicMotion.StandardEasing
            )
        )

        LaunchSplashState.hasPlayed = true
        visible = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(CinematicBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.graphicsLayer {
                scaleX = contentScale.value
                scaleY = contentScale.value
                alpha = contentAlpha.value
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_vanta_mark),
                contentDescription = "Vanta",
                modifier = Modifier.size(64.dp)
            )
            Text(
                text = "Vanta",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = CinematicForeground
            )
        }
    }
}
