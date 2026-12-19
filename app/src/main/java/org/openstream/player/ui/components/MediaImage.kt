package org.openstream.player.ui.components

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision

@Composable
fun MediaImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    targetWidth: Dp? = null,
    targetHeight: Dp? = null,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderIcon: ImageVector = Icons.Outlined.Movie,
    placeholderIconSize: Dp = 32.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    crossfadeEnabled: Boolean = false
) {
    val cleanUrl = url?.trim()?.takeIf { it.isNotEmpty() }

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

    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = targetWidth?.let { with(density) { it.roundToPx().coerceAtLeast(1) } }
    val heightPx = targetHeight?.let { with(density) { it.roundToPx().coerceAtLeast(1) } }

    val request = remember(context, cleanUrl, widthPx, heightPx, crossfadeEnabled) {
        ImageRequest.Builder(context)
            .data(cleanUrl)
            .crossfade(crossfadeEnabled)
            .precision(Precision.INEXACT)
            .apply {
                if (widthPx != null && heightPx != null) {
                    size(widthPx, heightPx)
                }
            }
            .build()
    }

    var isError by remember(cleanUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier.background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onSuccess = { isError = false },
            onError = { isError = true },
            modifier = Modifier.fillMaxSize()
        )

        if (isError) {
            Icon(
                imageVector = placeholderIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(placeholderIconSize)
            )
        }
    }
}
