package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.data.repository.DirectTorrentAggregator
import java.util.Locale

enum class TorrentUiSortMode(val label: String) {
    DEFAULT("По умолчанию"),
    SEEDS("По сидам"),
    SIZE("По размеру"),
    DATE("По дате")
}

private data class TorrentFilterState(
    val sortMode: TorrentUiSortMode = TorrentUiSortMode.DEFAULT,
    val selectedSeason: Int? = null,
    val selectedQualities: Set<String> = emptySet(),
    val selectedVoice: String? = null
)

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
    var filterState by remember { mutableStateOf(TorrentFilterState()) }
    val filtered = rememberFilteredTorrents(torrents, hideScreenOnly, filterState)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TorrentControlsSection(
            torrents = torrents,
            hideScreenOnly = hideScreenOnly,
            onToggleHideScreenOnly = onToggleHideScreenOnly,
            filterState = filterState,
            onFilterStateChange = { filterState = it },
            searchQuery = searchQuery,
            onSearchQueryChange = onSearchQueryChange,
            onSearchSubmit = onSearchSubmit,
            isSearching = isSearching,
            torrServerWarning = torrServerWarning
        )

        if (filtered.isEmpty()) {
            CinematicStatePanel(
                icon = Icons.Outlined.Search,
                title = "Раздачи не найдены",
                description = "Попробуйте отключить фильтр или изменить запрос."
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                filtered.forEach { torrent ->
                    TorrentEntryCard(
                        torrent = torrent,
                        launchedTorrentKeys = launchedTorrentKeys,
                        lastTorrentKey = lastTorrentKey,
                        onPlay = { onPlayTorrent(torrent) },
                        onDownload = { onDownloadTorrent(torrent) }
                    )
                }
            }
        }
    }
}

@Composable
fun LazyTorrentList(
    torrents: List<TorrentEntry>,
    hideScreenOnly: Boolean,
    onToggleHideScreenOnly: (Boolean) -> Unit,
    onPlayTorrent: (TorrentEntry) -> Unit,
    onDownloadTorrent: (TorrentEntry) -> Unit,
    modifier: Modifier = Modifier,
    launchedTorrentKeys: Set<String> = emptySet(),
    lastTorrentKey: String? = null,
    torrServerWarning: String? = null
) {
    var filterState by remember { mutableStateOf(TorrentFilterState()) }
    val filtered = rememberFilteredTorrents(torrents, hideScreenOnly, filterState)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "torrent_controls") {
            TorrentControlsSection(
                torrents = torrents,
                hideScreenOnly = hideScreenOnly,
                onToggleHideScreenOnly = onToggleHideScreenOnly,
                filterState = filterState,
                onFilterStateChange = { filterState = it },
                searchQuery = null,
                onSearchQueryChange = null,
                onSearchSubmit = null,
                isSearching = false,
                torrServerWarning = torrServerWarning
            )
        }

        if (filtered.isEmpty()) {
            item(key = "torrent_empty") {
                CinematicStatePanel(
                    icon = Icons.Outlined.Search,
                    title = "Подходящие раздачи не найдены",
                    description = "Измените фильтры качества, озвучки или обновите поиск."
                )
            }
        } else {
            items(
                items = filtered,
                key = { entry -> "${torrentKey(entry)}_${entry.title.hashCode()}" }
            ) { torrent ->
                TorrentEntryCard(
                    torrent = torrent,
                    launchedTorrentKeys = launchedTorrentKeys,
                    lastTorrentKey = lastTorrentKey,
                    onPlay = { onPlayTorrent(torrent) },
                    onDownload = { onDownloadTorrent(torrent) }
                )
            }
        }
    }
}

@Composable
private fun rememberFilteredTorrents(
    torrents: List<TorrentEntry>,
    hideScreenOnly: Boolean,
    filterState: TorrentFilterState
): List<TorrentEntry> {
    return remember(torrents, hideScreenOnly, filterState) {
        val base = torrents.filter { entry ->
            val screenOk = !hideScreenOnly || !entry.isScreen
            val seasonOk = filterState.selectedSeason == null ||
                (entry.season ?: DirectTorrentAggregator.inferSeasonFromTitle(entry.title)) == filterState.selectedSeason
            val qBadge = normalizeTorrentQualityBadge(entry)
            val qualityOk = filterState.selectedQualities.isEmpty() ||
                (qBadge != null && filterState.selectedQualities.any { it.equals(qBadge, ignoreCase = true) }) ||
                filterState.selectedQualities.any { q -> entry.title.contains(q.removeSuffix("p"), ignoreCase = true) }
            val voices = extractTorrentVoices(entry)
            val voiceOk = filterState.selectedVoice == null ||
                voices.any { it.equals(filterState.selectedVoice, ignoreCase = true) } ||
                entry.title.contains(filterState.selectedVoice, ignoreCase = true)
            screenOk && seasonOk && qualityOk && voiceOk
        }
        when (filterState.sortMode) {
            TorrentUiSortMode.DEFAULT -> base
            TorrentUiSortMode.SEEDS -> base.sortedByDescending { it.seeders }
            TorrentUiSortMode.SIZE -> base.sortedByDescending { it.sizeBytes }
            TorrentUiSortMode.DATE -> base.sortedByDescending { it.publishedTimestamp }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TorrentControlsSection(
    torrents: List<TorrentEntry>,
    hideScreenOnly: Boolean,
    onToggleHideScreenOnly: (Boolean) -> Unit,
    filterState: TorrentFilterState,
    onFilterStateChange: (TorrentFilterState) -> Unit,
    searchQuery: String?,
    onSearchQueryChange: ((String) -> Unit)?,
    onSearchSubmit: ((String) -> Unit)?,
    isSearching: Boolean,
    torrServerWarning: String?
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current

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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    shape = shapeTokens.control,
                    placeholder = { Text("Поиск по раздачам") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit(searchQuery) })
                )
                FilledTonalButton(
                    onClick = { onSearchSubmit(searchQuery) },
                    shape = shapeTokens.control,
                    modifier = Modifier.heightIn(min = 52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = "Искать раздачи",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (isSearching) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainer
            )
        }

        if (!torrServerWarning.isNullOrBlank()) {
            Surface(
                shape = shapeTokens.card,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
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

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CinematicFilterChip(
                selected = hideScreenOnly,
                onClick = { onToggleHideScreenOnly(!hideScreenOnly) },
                label = "Без экранок"
            )

            Box {
                OutlinedButton(
                    onClick = { showSortMenu = true },
                    shape = shapeTokens.chip,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Text(
                        text = "Сорт.: ${filterState.sortMode.label}",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                    Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    TorrentUiSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = {
                                onFilterStateChange(filterState.copy(sortMode = mode))
                                showSortMenu = false
                            }
                        )
                    }
                }
            }

            if (availableSeasons.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { showSeasonMenu = true },
                        shape = shapeTokens.chip,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        val label = filterState.selectedSeason?.let { "Сезон $it" } ?: "Все сезоны"
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                        Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = showSeasonMenu,
                        onDismissRequest = { showSeasonMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Все сезоны") },
                            onClick = {
                                onFilterStateChange(filterState.copy(selectedSeason = null))
                                showSeasonMenu = false
                            }
                        )
                        availableSeasons.forEach { seasonNum ->
                            DropdownMenuItem(
                                text = { Text("Сезон $seasonNum") },
                                onClick = {
                                    onFilterStateChange(filterState.copy(selectedSeason = seasonNum))
                                    showSeasonMenu = false
                                }
                            )
                        }
                    }
                }
            }

            Box {
                OutlinedButton(
                    onClick = { showQualityMenu = true },
                    shape = shapeTokens.chip,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    val qSummary = if (filterState.selectedQualities.isEmpty()) {
                        "Все"
                    } else {
                        filterState.selectedQualities.joinToString(",")
                    }
                    Text(
                        text = "Качество: $qSummary",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                    Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = showQualityMenu,
                    onDismissRequest = { showQualityMenu = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = filterState.selectedQualities.isEmpty(), onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Все")
                            }
                        },
                        onClick = { onFilterStateChange(filterState.copy(selectedQualities = emptySet())) }
                    )
                    listOf("2160p", "1080p", "720p", "480p").forEach { q ->
                        val checked = filterState.selectedQualities.contains(q)
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = checked, onCheckedChange = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(q)
                                }
                            },
                            onClick = {
                                val next = if (checked) filterState.selectedQualities - q else filterState.selectedQualities + q
                                onFilterStateChange(filterState.copy(selectedQualities = next))
                            }
                        )
                    }
                }
            }

            if (availableVoices.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { showVoiceMenu = true },
                        shape = shapeTokens.chip,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) {
                        Text(
                            text = "Озвучка: ${filterState.selectedVoice ?: "Все"}",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = showVoiceMenu,
                        onDismissRequest = { showVoiceMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Все") },
                            onClick = {
                                onFilterStateChange(filterState.copy(selectedVoice = null))
                                showVoiceMenu = false
                            }
                        )
                        availableVoices.forEach { voiceName ->
                            DropdownMenuItem(
                                text = { Text(voiceName) },
                                onClick = {
                                    onFilterStateChange(filterState.copy(selectedVoice = voiceName))
                                    showVoiceMenu = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentEntryCard(
    torrent: TorrentEntry,
    launchedTorrentKeys: Set<String>,
    lastTorrentKey: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val entryKey = torrentKey(torrent)
    val isLastLaunched = lastTorrentKey != null && lastTorrentKey == entryKey
    val wasLaunched = launchedTorrentKeys.contains(entryKey)
    val qualityBadge = normalizeTorrentQualityBadge(torrent)
    val sizeLabel = formatTorrentSizeDisplay(torrent)

    val metaParts = buildList {
        if (!qualityBadge.isNullOrBlank()) add(qualityBadge)
        if (sizeLabel.isNotBlank()) add(sizeLabel)
        torrent.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
        torrent.publishedAt?.takeIf { it.isNotBlank() }?.let { add(it) }
    }.joinToString(" · ")

    Surface(
        onClick = onPlay,
        shape = shapeTokens.card,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = torrent.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (metaParts.isNotBlank()) {
                        Text(
                            text = metaParts,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Сиды: ${torrent.seeders}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (torrent.seeders > 5) semanticColors.success else semanticColors.warning
                        )
                        if (wasLaunched && !isLastLaunched) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Visibility,
                                    contentDescription = null,
                                    tint = semanticColors.success,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Просмотрено",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = semanticColors.success
                                )
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onDownload) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Скачать торрент",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (isLastLaunched) {
                        Button(
                            onClick = onPlay,
                            shape = shapeTokens.control,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Продолжить", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onPlay,
                            shape = shapeTokens.control,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Смотреть", style = MaterialTheme.typography.labelLarge)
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
            String.format(Locale.forLanguageTag("ru-RU"), "%.2f ГБ", gb)
        } else {
            val mb = entry.sizeBytes / (1024.0 * 1024.0)
            String.format(Locale.forLanguageTag("ru-RU"), "%.0f МБ", mb)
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
