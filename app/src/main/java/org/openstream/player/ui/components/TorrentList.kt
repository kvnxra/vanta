package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.data.repository.DirectTorrentAggregator
import java.util.Locale

enum class TorrentUiSortMode(val label: String) {
    DEFAULT("По умолчанию"),
    SEEDS("По сидам"),
    SIZE("По размеру"),
    DATE("По дате")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentList(
    torrents: List<TorrentEntry>,
    hideScreenOnly: Boolean,
    onToggleHideScreenOnly: (Boolean) -> Unit,
    onPlayTorrent: (TorrentEntry) -> Unit,
    onDownloadTorrent: (TorrentEntry) -> Unit,
    modifier: Modifier = Modifier,
    searchQuery: String? = null,
    onSearchQueryChange: ((String) -> Unit)? = null,
    onSearchSubmit: ((String) -> Unit)? = null,
    isSearching: Boolean = false,
    launchedTorrentKeys: Set<String> = emptySet(),
    lastTorrentKey: String? = null,
    torrServerWarning: String? = null
) {
    val semanticColors = LocalOpenStreamColors.current

    var sortMode by remember { mutableStateOf(TorrentUiSortMode.DEFAULT) }
    var selectedSeason by remember { mutableStateOf<Int?>(null) }
    var selectedQualities by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedVoice by remember { mutableStateOf<String?>(null) }

    var showSortMenu by remember { mutableStateOf(false) }
    var showSeasonMenu by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var showVoiceMenu by remember { mutableStateOf(false) }

    val availableSeasons = remember(torrents) {
        torrents.mapNotNull { it.season ?: DirectTorrentAggregator.inferSeasonFromTitle(it.title) }
            .distinct()
            .sorted()
    }

    val availableVoices = remember(torrents) {
        torrents.flatMap { extractTorrentVoices(it) }
            .distinct()
            .sorted()
    }

    val filtered = remember(
        torrents,
        hideScreenOnly,
        sortMode,
        selectedSeason,
        selectedQualities,
        selectedVoice
    ) {
        val base = torrents.filter { entry ->
            val screenOk = !hideScreenOnly || !entry.isScreen
            val seasonOk = selectedSeason == null ||
                (entry.season ?: DirectTorrentAggregator.inferSeasonFromTitle(entry.title)) == selectedSeason
            val qBadge = normalizeTorrentQualityBadge(entry)
            val qualityOk = selectedQualities.isEmpty() ||
                (qBadge != null && selectedQualities.any { it.equals(qBadge, ignoreCase = true) }) ||
                selectedQualities.any { q -> entry.title.contains(q.removeSuffix("p"), ignoreCase = true) }
            val voices = extractTorrentVoices(entry)
            val voiceOk = selectedVoice == null ||
                voices.any { it.equals(selectedVoice, ignoreCase = true) } ||
                entry.title.contains(selectedVoice!!, ignoreCase = true)
            screenOk && seasonOk && qualityOk && voiceOk
        }
        when (sortMode) {
            TorrentUiSortMode.DEFAULT -> base
            TorrentUiSortMode.SEEDS -> base.sortedByDescending { it.seeders }
            TorrentUiSortMode.SIZE -> base.sortedByDescending { it.sizeBytes }
            TorrentUiSortMode.DATE -> base.sortedByDescending { it.publishedTimestamp }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (searchQuery != null && onSearchQueryChange != null && onSearchSubmit != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Поиск по раздачам") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit(searchQuery) })
                )
                FilledTonalButton(
                    onClick = { onSearchSubmit(searchQuery) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Искать раздачи",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (isSearching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (!torrServerWarning.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = semanticColors.warning
                    )
                    Text(
                        text = torrServerWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Row 1: Без экранок + Сорт.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = hideScreenOnly,
                onClick = { onToggleHideScreenOnly(!hideScreenOnly) },
                label = { Text("Без экранок") }
            )

            Box {
                OutlinedButton(
                    onClick = { showSortMenu = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = "Сорт.: ${sortMode.label}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    TorrentUiSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = {
                                sortMode = mode
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
        }

        // Row 2: Сезон + Кач. (multi-select) + Озвуч.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box {
                OutlinedButton(
                    onClick = { showSeasonMenu = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    val label = selectedSeason?.let { "Сезон $it" } ?: "Все сезоны"
                    Text(
                        text = "Сезон: $label",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showSeasonMenu,
                    onDismissRequest = { showSeasonMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Все сезоны") },
                        onClick = {
                            selectedSeason = null
                            showSeasonMenu = false
                        }
                    )
                    availableSeasons.forEach { seasonNum ->
                        DropdownMenuItem(
                            text = { Text("Сезон $seasonNum") },
                            onClick = {
                                selectedSeason = seasonNum
                                showSeasonMenu = false
                            }
                        )
                    }
                }
            }

            Box {
                OutlinedButton(
                    onClick = { showQualityMenu = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    val qSummary = if (selectedQualities.isEmpty()) {
                        "Все"
                    } else {
                        selectedQualities.joinToString(",")
                    }
                    Text(
                        text = "Кач.: $qSummary",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showQualityMenu,
                    onDismissRequest = { showQualityMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = selectedQualities.isEmpty(),
                                    onCheckedChange = null
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Все")
                            }
                        },
                        onClick = {
                            selectedQualities = emptySet()
                        }
                    )
                    listOf("2160p", "1080p", "720p", "480p").forEach { q ->
                        val checked = selectedQualities.contains(q)
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = null
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(q)
                                }
                            },
                            onClick = {
                                selectedQualities = if (checked) {
                                    selectedQualities - q
                                } else {
                                    selectedQualities + q
                                }
                            }
                        )
                    }
                }
            }

            Box {
                OutlinedButton(
                    onClick = { showVoiceMenu = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = "Озвуч.: ${selectedVoice ?: "Все"}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showVoiceMenu,
                    onDismissRequest = { showVoiceMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Все") },
                        onClick = {
                            selectedVoice = null
                            showVoiceMenu = false
                        }
                    )
                    availableVoices.forEach { voiceName ->
                        DropdownMenuItem(
                            text = { Text(voiceName) },
                            onClick = {
                                selectedVoice = voiceName
                                showVoiceMenu = false
                            }
                        )
                    }
                }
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
                    val entryKey = torrentKey(torrent)
                    val isLastLaunched = lastTorrentKey != null && lastTorrentKey == entryKey
                    val wasLaunched = launchedTorrentKeys.contains(entryKey)
                    val qualityBadge = normalizeTorrentQualityBadge(torrent)
                    val sizeLabel = formatTorrentSizeDisplay(torrent)
                    val trackerDate = buildList {
                        torrent.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
                        torrent.publishedAt?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" · ")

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
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = torrent.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (trackerDate.isNotBlank()) {
                                    Text(
                                        text = trackerDate,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!qualityBadge.isNullOrBlank()) {
                                        Surface(
                                            shape = MaterialTheme.shapes.extraSmall,
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = qualityBadge,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Сиды: ${torrent.seeders}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (torrent.seeders > 5) semanticColors.success else semanticColors.warning
                                    )
                                    if (sizeLabel.isNotBlank()) {
                                        Text(
                                            text = sizeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (wasLaunched && !isLastLaunched) {
                                        Icon(
                                            imageVector = Icons.Rounded.Visibility,
                                            contentDescription = "Просмотрено",
                                            tint = semanticColors.success,
                                            modifier = Modifier
                                                .padding(end = 6.dp)
                                                .size(18.dp)
                                        )
                                    }
                                    if (isLastLaunched) {
                                        FilledTonalButton(
                                            onClick = { onPlayTorrent(torrent) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(3.dp))
                                            Text("Продолжить", style = MaterialTheme.typography.labelSmall)
                                        }
                                    } else {
                                        IconButton(onClick = { onPlayTorrent(torrent) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = "Смотреть через TorrServer",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onDownloadTorrent(torrent) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = "Скачать торрент",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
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
}

private fun torrentKey(entry: TorrentEntry): String {
    return entry.infoHash?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
        ?: entry.magnetOrUrl.trim()
}

private fun normalizeTorrentQualityBadge(entry: TorrentEntry): String? {
    val raw = entry.quality?.trim().orEmpty()
    val combined = "$raw ${entry.title}".lowercase(Locale.ROOT)
    return when {
        combined.contains("2160") || combined.contains("4k") || combined.contains("uhd") -> "2160p"
        combined.contains("1440") -> "1440p"
        combined.contains("1080") -> "1080p"
        combined.contains("720") -> "720p"
        combined.contains("480") -> "480p"
        raw.isNotBlank() -> raw
        else -> null
    }
}

private fun formatTorrentSizeDisplay(entry: TorrentEntry): String {
    if (entry.sizeBytes > 0L) {
        val gb = entry.sizeBytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.forLanguageTag("ru-RU"), "%.2f GB", gb)
        } else {
            val mb = entry.sizeBytes / (1024.0 * 1024.0)
            String.format(Locale.forLanguageTag("ru-RU"), "%.0f MB", mb)
        }
    }
    return entry.sizeText.trim()
}

private val KNOWN_TORRENT_VOICES = listOf(
    "LostFilm", "HDRezka", "Red Head Sound", "RHS", "NewStudio", "AlexFilm",
    "Кубик в кубе", "Jaskier", "TVShows", "BaibaKo", "ColdFilm", "Kerob",
    "AniLibria", "AniDUB", "AniStar", "StudioBand", "Flarrow Films", "Пифагор",
    "Мосфильм", "Невафильм", "СВ-Дубль", "Дубляж", "Многоголосый", "Озвучка",
    "Line", "MVO", "DVO", "AVO", "Original", "Оригинал", "Sub", "Субтитры"
)

private fun extractTorrentVoices(entry: TorrentEntry): List<String> {
    val result = LinkedHashSet<String>()
    entry.voice?.split(',', '/', '|')?.forEach { part ->
        val clean = part.trim()
        if (clean.isNotBlank()) result.add(clean)
    }
    val title = entry.title
    KNOWN_TORRENT_VOICES.forEach { known ->
        if (Regex("(?i)(?:^|[^\\p{L}0-9])${Regex.escape(known)}(?:$|[^\\p{L}0-9])").containsMatchIn(title)) {
            result.add(known)
        }
    }
    return result.toList()
}
