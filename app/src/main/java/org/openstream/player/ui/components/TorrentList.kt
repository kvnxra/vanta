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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.model.TorrentEntry

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentList(
    torrents: List<TorrentEntry>,
    hideScreenOnly: Boolean,
    onToggleHideScreenOnly: (Boolean) -> Unit,
    onPlayTorrent: (TorrentEntry) -> Unit,
    onDownloadTorrent: (TorrentEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val semanticColors = LocalOpenStreamColors.current
    var qualityFilter by remember { mutableStateOf("Все") }

    val filtered = remember(torrents, hideScreenOnly, qualityFilter) {
        torrents.filter { entry ->
            (!hideScreenOnly || !entry.isScreen) &&
                (qualityFilter == "Все" || entry.quality?.contains(qualityFilter, ignoreCase = true) == true ||
                    entry.title.contains(qualityFilter, ignoreCase = true))
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Скрывать экранки (TS / CAMRip)",
                style = MaterialTheme.typography.bodyMedium
            )
            Switch(
                checked = hideScreenOnly,
                onCheckedChange = onToggleHideScreenOnly
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Все", "2160p", "1080p", "720p").forEach { q ->
                FilterChip(
                    selected = qualityFilter == q,
                    onClick = { qualityFilter = q },
                    label = { Text(q) }
                )
            }
        }

        if (filtered.isEmpty()) {
            Text(
                text = "Подходящие раздачи не найдены.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filtered.forEach { torrent ->
                    Surface(
                        onClick = { onPlayTorrent(torrent) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = torrent.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildList {
                                    if (torrent.sizeText.isNotBlank()) add(torrent.sizeText)
                                    torrent.quality?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    torrent.voice?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    torrent.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }.joinToString(" • ")
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "▲ ${torrent.seeders}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (torrent.seeders > 5) semanticColors.success else semanticColors.warning
                                    )
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onDownloadTorrent(torrent) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Скачать торрент",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onPlayTorrent(torrent) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Смотреть через TorrServer",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
