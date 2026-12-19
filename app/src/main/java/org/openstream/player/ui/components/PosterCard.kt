package org.openstream.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.MediaType
import java.util.Locale

@Composable
fun PosterCard(
    item: CatalogItem,
    ratingSource: String = "imdb",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    posterWidth: Dp = 160.dp,
    progressFraction: Float? = null,
    subtitleOverride: String? = null
) {
    val semanticColors = LocalOpenStreamColors.current
    val spacing = LocalOpenStreamSpacing.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val rating = remember(item.imdbRating, item.tmdbRating, item.kpRating, ratingSource) {
        item.displayRating(ratingSource)
    }
    val ratingText = remember(rating) {
        if (rating != null && rating > 0f) String.format(Locale.US, "%.1f", rating) else null
    }
    val metaText = remember(item.year, item.mediaType) {
        val typeLabel = when (item.mediaType) {
            MediaType.SERIES -> "Сериал"
            MediaType.CARTOON -> "Мультфильм"
            MediaType.ANIME -> "Аниме"
            else -> "Фильм"
        }
        val y = item.year?.takeIf { it > 0 }
        if (y != null) "$y · $typeLabel" else typeLabel
    }
    val targetHeight = remember(posterWidth, spacing.posterAspectRatio) {
        posterWidth / spacing.posterAspectRatio
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val borderStroke = remember(isFocused, primaryColor) {
        if (isFocused) BorderStroke(2.dp, primaryColor) else null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapeTokens.poster)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick
            )
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(spacing.posterAspectRatio)
                .clip(shapeTokens.poster)
                .then(
                    if (borderStroke != null) {
                        Modifier.border(borderStroke, shapeTokens.poster)
                    } else {
                        Modifier
                    }
                )
        ) {
            MediaImage(
                url = item.posterUrl,
                contentDescription = item.title,
                targetWidth = posterWidth,
                targetHeight = targetHeight,
                contentScale = ContentScale.Crop,
                placeholderIcon = Icons.Outlined.Movie,
                placeholderIconSize = 36.dp,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                crossfadeEnabled = false,
                modifier = Modifier.fillMaxSize()
            )

            if (progressFraction != null && progressFraction > 0f) {
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (!subtitleOverride.isNullOrBlank()) {
                Text(
                    text = subtitleOverride,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (ratingText != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Star,
                                contentDescription = null,
                                tint = semanticColors.ratingAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = ratingText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Text(
                            text = "·",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
