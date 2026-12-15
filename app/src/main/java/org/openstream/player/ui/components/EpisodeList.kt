package org.openstream.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalReducedMotion
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamSeasonOption
import org.openstream.player.core.model.StreamVoiceGrouping

@Composable
fun EpisodeList(
    seasons: List<StreamSeasonOption>,
    selectedSeason: Int,
    watchedKeys: Set<String>,
    episodeProgressRatios: Map<String, Float>,
    onSelectSeason: (Int) -> Unit,
    onPlayEpisode: (StreamEpisodeOption) -> Unit,
    onContinueEpisode: (StreamEpisodeOption) -> Unit = onPlayEpisode,
    onDownloadEpisode: (StreamEpisodeOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val reducedMotion = LocalReducedMotion.current

    val currentSeason = seasons.firstOrNull { it.season == selectedSeason } ?: seasons.firstOrNull()
    val seasonListState = rememberLazyListState()

    val activeIndex = seasons.indexOfFirst { it.season == currentSeason?.season }
    LaunchedEffect(activeIndex, seasons.size, reducedMotion) {
        if (activeIndex >= 0 && activeIndex < seasons.size) {
            if (reducedMotion) {
                seasonListState.scrollToItem(activeIndex)
            } else {
                seasonListState.animateScrollToItem(activeIndex)
            }
        }
    }

    val episodes = currentSeason?.episodes.orEmpty()
    val watchedInSeason = episodes.count { watchedKeys.contains("${it.season}|${it.episode}") }
    val totalInSeason = episodes.size
    val totalEpisodesAll = seasons.sumOf { it.episodes.size }
    val watchedAll = seasons.sumOf { s -> s.episodes.count { watchedKeys.contains("${it.season}|${it.episode}") } }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (seasons.size > 1) {
            LazyRow(
                state = seasonListState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(seasons, key = { _, season -> season.season }) { _, season ->
                    CinematicFilterChip(
                        selected = season.season == currentSeason?.season,
                        onClick = { onSelectSeason(season.season) },
                        label = season.title
                    )
                }
            }
        }

        if (totalInSeason > 0) {
            val seasonProgress = watchedInSeason.toFloat() / totalInSeason.toFloat()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (seasons.size > 1) {
                            "Просмотрено в сезоне: $watchedInSeason из $totalInSeason"
                        } else {
                            "Просмотрено: $watchedInSeason из $totalInSeason"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (seasons.size > 1 && totalEpisodesAll > totalInSeason) {
                        Text(
                            text = "Всего: $watchedAll / $totalEpisodesAll",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { seasonProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = if (watchedInSeason == totalInSeason) {
                        semanticColors.success
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }
        }

        if (episodes.isEmpty()) {
            CinematicStatePanel(
                icon = Icons.Outlined.Tv,
                title = "Список серий недоступен",
                description = "Источники для выбранного сезона пока не получены."
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                episodes.forEach { ep ->
                    val key = "${ep.season}|${ep.episode}"
                    val isWatched = watchedKeys.contains(key)
                    val progress = episodeProgressRatios[key]
                    val inProgress = progress != null && progress > 0.01f && !isWatched
                    val uniqueVoicesCount = StreamVoiceGrouping.uniqueVoiceCount(ep.voices)

                    val containerColor = when {
                        isWatched -> MaterialTheme.colorScheme.surfaceContainerLow
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                    val borderStroke = when {
                        inProgress -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        isWatched -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        else -> null
                    }
                    val headingColor = if (isWatched) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }

                    Surface(
                        onClick = { onPlayEpisode(ep) },
                        shape = shapeTokens.card,
                        color = containerColor,
                        border = borderStroke
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = formatEpisodeHeading(ep.episode, ep.title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = headingColor,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isWatched) {
                                            Icon(
                                                imageVector = Icons.Outlined.CheckCircle,
                                                contentDescription = "Просмотрено",
                                                tint = semanticColors.success,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    ep.overview?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    val statusText = buildList {
                                        add(formatVoicesCount(uniqueVoicesCount))
                                        if (isWatched) {
                                            add("Просмотрено")
                                        } else if (inProgress && progress != null) {
                                            add("Просмотрено ${(progress * 100).toInt()}%")
                                        }
                                    }.joinToString(" · ")

                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isWatched) {
                                            semanticColors.success
                                        } else if (inProgress) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (ep.voices.isNotEmpty()) {
                                        IconButton(onClick = { onDownloadEpisode(ep) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.Download,
                                                contentDescription = "Скачать серию",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    if (inProgress && ep.voices.isNotEmpty()) {
                                        Button(
                                            onClick = { onContinueEpisode(ep) },
                                            shape = shapeTokens.control,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier.heightIn(min = 44.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Продолжить",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    } else {
                                        FilledTonalButton(
                                            onClick = { onPlayEpisode(ep) },
                                            shape = shapeTokens.control,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier.heightIn(min = 44.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = "Выбрать источник",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (progress != null && progress > 0f) {
                                LinearProgressIndicator(
                                    progress = { progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp),
                                    color = if (isWatched) {
                                        semanticColors.success
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatEpisodeHeading(episodeNumber: Int, rawTitle: String): String {
    val clean = rawTitle.trim()
    val defaultForms = setOf(
        "серия $episodeNumber",
        "$episodeNumber серия",
        "episode $episodeNumber"
    )
    return if (clean.isBlank() || defaultForms.contains(clean.lowercase())) {
        "Серия $episodeNumber"
    } else {
        "$episodeNumber. $clean"
    }
}

private fun formatVoicesCount(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "озвучек"
        mod10 == 1 -> "озвучка"
        mod10 in 2..4 -> "озвучки"
        else -> "озвучек"
    }
    return "$count $word"
}
