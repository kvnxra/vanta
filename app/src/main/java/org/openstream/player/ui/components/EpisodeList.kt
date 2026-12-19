package org.openstream.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.remember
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

fun LazyListScope.episodeListItems(
    seasons: List<StreamSeasonOption>,
    selectedSeason: Int,
    watchedKeys: Set<String>,
    episodeProgressRatios: Map<String, Float>,
    onSelectSeason: (Int) -> Unit,
    onPlayEpisode: (StreamEpisodeOption) -> Unit,
    onContinueEpisode: (StreamEpisodeOption) -> Unit = onPlayEpisode,
    onDownloadEpisode: (StreamEpisodeOption) -> Unit,
    itemModifier: Modifier = Modifier
) {
    val currentSeason = seasons.firstOrNull { it.season == selectedSeason } ?: seasons.firstOrNull()
    val episodes = currentSeason?.episodes.orEmpty()

    item(key = "episode_header", contentType = "episode_header") {
        Box(modifier = itemModifier.padding(bottom = 12.dp)) {
            EpisodeSeasonHeader(
                seasons = seasons,
                currentSeason = currentSeason,
                watchedKeys = watchedKeys,
                onSelectSeason = onSelectSeason
            )
        }
    }

    if (episodes.isEmpty()) {
        item(key = "episode_empty", contentType = "episode_empty") {
            Box(modifier = itemModifier.padding(bottom = 12.dp)) {
                CinematicStatePanel(
                    icon = Icons.Outlined.Tv,
                    title = "Список серий недоступен",
                    description = "Источники для выбранного сезона пока не получены."
                )
            }
        }
    } else {
        items(
            items = episodes,
            key = { ep -> "ep_${ep.season}_${ep.episode}" },
            contentType = { "episode_card" }
        ) { ep ->
            val key = "${ep.season}|${ep.episode}"
            Box(modifier = itemModifier.padding(bottom = 10.dp)) {
                EpisodeCard(
                    episode = ep,
                    isWatched = watchedKeys.contains(key),
                    progress = episodeProgressRatios[key],
                    onPlay = { onPlayEpisode(ep) },
                    onContinue = { onContinueEpisode(ep) },
                    onDownload = { onDownloadEpisode(ep) }
                )
            }
        }
    }
}

@Composable
private fun EpisodeSeasonHeader(
    seasons: List<StreamSeasonOption>,
    currentSeason: StreamSeasonOption?,
    watchedKeys: Set<String>,
    onSelectSeason: (Int) -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val reducedMotion = LocalReducedMotion.current
    val seasonListState = rememberLazyListState()

    val activeIndex = remember(seasons, currentSeason?.season) {
        seasons.indexOfFirst { it.season == currentSeason?.season }
    }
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
    val stats = remember(seasons, episodes, watchedKeys) {
        val watchedInSeason = episodes.count { watchedKeys.contains("${it.season}|${it.episode}") }
        val totalInSeason = episodes.size
        val totalEpisodesAll = seasons.sumOf { it.episodes.size }
        val watchedAll = seasons.sumOf { s ->
            s.episodes.count { watchedKeys.contains("${it.season}|${it.episode}") }
        }
        Triple(watchedInSeason to totalInSeason, watchedAll, totalEpisodesAll)
    }
    val (watchedInSeason, totalInSeason) = stats.first
    val watchedAll = stats.second
    val totalEpisodesAll = stats.third

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (seasons.size > 1) {
            LazyRow(
                state = seasonListState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(
                    items = seasons,
                    key = { _, season -> season.season },
                    contentType = { _, _ -> "season_chip" }
                ) { _, season ->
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
    }
}

@Composable
private fun EpisodeCard(
    episode: StreamEpisodeOption,
    isWatched: Boolean,
    progress: Float?,
    onPlay: () -> Unit,
    onContinue: () -> Unit,
    onDownload: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val inProgress = progress != null && progress > 0.01f && !isWatched
    val uniqueVoicesCount = remember(episode.voices) {
        StreamVoiceGrouping.uniqueVoiceCount(episode.voices)
    }
    val statusText = remember(uniqueVoicesCount, isWatched, inProgress, progress) {
        buildList {
            add(formatVoicesCount(uniqueVoicesCount))
            if (isWatched) {
                add("Просмотрено")
            } else if (inProgress && progress != null) {
                add("Просмотрено ${(progress * 100).toInt()}%")
            }
        }.joinToString(" · ")
    }
    val heading = remember(episode.episode, episode.title) {
        formatEpisodeHeading(episode.episode, episode.title)
    }

    val containerColor = if (isWatched) {
        MaterialTheme.colorScheme.surfaceContainerLow
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val borderStroke = remember(inProgress, isWatched, primaryColor, outlineVariant) {
        when {
            inProgress -> BorderStroke(1.dp, primaryColor.copy(alpha = 0.55f))
            isWatched -> BorderStroke(1.dp, outlineVariant.copy(alpha = 0.45f))
            else -> null
        }
    }
    val headingColor = if (isWatched) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        onClick = onPlay,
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
                            text = heading,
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

                    episode.overview?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isWatched -> semanticColors.success
                            inProgress -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (episode.voices.isNotEmpty()) {
                        IconButton(onClick = onDownload) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = "Скачать серию",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (inProgress && episode.voices.isNotEmpty()) {
                        Button(
                            onClick = onContinue,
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
                            onClick = onPlay,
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
