package org.openstream.player.ui.components

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalReducedMotion

@Composable
fun MediaImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderIcon: ImageVector = Icons.Outlined.Movie,
    placeholderIconSize: Dp = 32.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh
) {
    val cleanUrl = url?.trim()?.takeIf { it.isNotEmpty() }
    val reducedMotion = LocalReducedMotion.current

    if (cleanUrl == null) {
        Box(
            modifier = modifier.background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = placeholderIcon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(placeholderIconSize)
            )
        }
        return
    }

    val painter = rememberAsyncImagePainter(model = cleanUrl)
    val state = painter.state

    val loadingColor = if (state is AsyncImagePainter.State.Loading && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "image_loading")
        val animated by transition.animateColor(
            initialValue = MaterialTheme.colorScheme.surfaceContainer,
            targetValue = MaterialTheme.colorScheme.surfaceContainerHigh,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 700, easing = CinematicMotion.StandardEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "image_pulse"
        )
        animated
    } else {
        containerColor
    }

    Box(
        modifier = modifier.background(loadingColor),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painter,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize()
        )

        if (state is AsyncImagePainter.State.Error) {
            Icon(
                imageVector = placeholderIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(placeholderIconSize)
            )
        }
    }
}
