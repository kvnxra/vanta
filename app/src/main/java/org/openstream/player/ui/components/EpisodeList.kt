package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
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
    val currentSeason = seasons.firstOrNull { it.season == selectedSeason } ?: seasons.firstOrNull()
    val seasonListState = rememberLazyListState()

    val activeIndex = seasons.indexOfFirst { it.season == currentSeason?.season }
    LaunchedEffect(activeIndex, seasons.size) {
        if (activeIndex >= 0 && activeIndex < seasons.size) {
            seasonListState.animateScrollToItem(activeIndex)
        }
    }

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
                    FilterChip(
                        selected = season.season == currentSeason?.season,
                        onClick = { onSelectSeason(season.season) },
                        label = { Text(season.title) }
                    )
                }
            }
        }

        val episodes = currentSeason?.episodes.orEmpty()
        if (episodes.isEmpty()) {
            Text(
                text = "Список серий недоступен.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                episodes.forEach { ep ->
                    val key = "${ep.season}|${ep.episode}"
                    val isWatched = watchedKeys.contains(key)
                    val progress = episodeProgressRatios[key]
                    val inProgress = progress != null && progress > 0.01f && !isWatched
                    val uniqueVoicesCount = StreamVoiceGrouping.uniqueVoiceCount(ep.voices)

                    Surface(
                        onClick = { onPlayEpisode(ep) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = formatEpisodeHeading(ep.episode, ep.title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isWatched) {
                                            Icon(
                                                imageVector = Icons.Rounded.Visibility,
                                                contentDescription = "Просмотрено",
                                                tint = semanticColors.success,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = formatVoicesCount(uniqueVoicesCount),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (inProgress && ep.voices.isNotEmpty()) {
                                        FilledTonalButton(
                                            onClick = { onContinueEpisode(ep) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = "Продолжить",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                    if (ep.voices.isNotEmpty()) {
                                        IconButton(onClick = { onDownloadEpisode(ep) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = "Скачать серию",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (!inProgress) {
                                        IconButton(onClick = { onPlayEpisode(ep) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = "Выбрать источник",
                                                tint = MaterialTheme.colorScheme.primary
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
                                    color = MaterialTheme.colorScheme.primary,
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
        "Серия $episodeNumber «$clean»"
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
