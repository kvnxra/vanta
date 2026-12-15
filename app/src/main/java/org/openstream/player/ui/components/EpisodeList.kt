package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamSeasonOption

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EpisodeList(
    seasons: List<StreamSeasonOption>,
    selectedSeason: Int,
    watchedKeys: Set<String>,
    episodeProgressRatios: Map<String, Float>,
    onSelectSeason: (Int) -> Unit,
    onPlayEpisode: (StreamEpisodeOption) -> Unit,
    onDownloadEpisode: (StreamEpisodeOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val semanticColors = LocalOpenStreamColors.current
    val currentSeason = seasons.firstOrNull { it.season == selectedSeason } ?: seasons.firstOrNull()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (seasons.size > 1) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                seasons.forEach { season ->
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "${ep.episode}. ${ep.title}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (isWatched) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "Просмотрено",
                                                tint = semanticColors.success,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    if (!ep.overview.isNullOrBlank()) {
                                        Text(
                                            text = ep.overview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    } else {
                                        Text(
                                            text = "Озвучек: ${ep.voices.size}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (ep.voices.isNotEmpty()) {
                                        IconButton(onClick = { onDownloadEpisode(ep) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = "Скачать серию",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onPlayEpisode(ep) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Смотреть серию",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            if (progress != null && progress in 0.02f..0.98f) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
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
