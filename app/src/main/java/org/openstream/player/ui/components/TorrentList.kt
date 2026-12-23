package org.openstream.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalReducedMotion
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.data.repository.DirectTorrentAggregator
import java.util.Locale

enum class TorrentUiSortMode(val label: String) {
    DEFAULT("По умолчанию"),
    SEEDS("По сидам"),
    SIZE("По размеру"),
    DATE("По дате")
}

@Immutable
data class TorrentFilterState(
    val sortMode: TorrentUiSortMode = TorrentUiSortMode.DEFAULT,
    val selectedSeason: Int? = null,
    val selectedQualities: Set<String> = emptySet(),
    val selectedVoice: String? = null
)

@Immutable
data class TorrentUiItem(
    val stableKey: String,
    val entryKey: String,
    val entry: TorrentEntry,
    val qualityBadge: String?,
    val sizeLabel: String,
    val metaLine: String,
    val season: Int?,
    val voices: List<String>
)

@Immutable
data class PreparedTorrents(
    val sourceRef: List<TorrentEntry> = emptyList(),
    val items: List<TorrentUiItem> = emptyList(),
    val availableSeasons: List<Int> = emptyList(),
    val availableVoices: List<String> = emptyList(),
    val isReady: Boolean = false
)

@Immutable
data class FilteredTorrentsState(
    val items: List<TorrentUiItem> = emptyList(),
    val isReady: Boolean = false
)

object TorrentFilterEngine {
    private val RU_LOCALE = Locale.forLanguageTag("ru-RU")

    private val KNOWN_TORRENT_VOICES = listOf(
        "LostFilm", "HDRezka", "Red Head Sound", "RHS", "NewStudio", "AlexFilm",
        "Кубик в кубе", "Jaskier", "TVShows", "BaibaKo", "ColdFilm", "Kerob",
        "AniLibria", "AniDUB", "AniStar", "StudioBand", "Flarrow Films", "Пифагор",
        "Мосфильм", "Невафильм", "СВ-Дубль", "Дубляж", "Многоголосый", "Озвучка",
        "Line", "MVO", "DVO", "AVO", "Original", "Оригинал", "Sub", "Субтитры"
    )

    private val KNOWN_VOICE_REGEXES: List<Pair<String, Regex>> = KNOWN_TORRENT_VOICES.map { known ->
        known to Regex("(?i)(?:^|[^\\p{L}0-9])${Regex.escape(known)}(?:$|[^\\p{L}0-9])")
    }

    fun prepare(torrents: List<TorrentEntry>): PreparedTorrents {
        if (torrents.isEmpty()) return PreparedTorrents(sourceRef = torrents, isReady = true)
        val seenKeys = HashMap<String, Int>(torrents.size)
        val seasonsSet = sortedSetOf<Int>()
        val voicesSet = sortedSetOf<String>()

        val prepared = torrents.map { entry ->
            val eKey = torrentKey(entry)
            val baseKey = "${eKey}|${entry.tracker.orEmpty()}|${entry.sizeBytes}|${entry.title.hashCode()}"
            val dupIndex = seenKeys[baseKey] ?: 0
            seenKeys[baseKey] = dupIndex + 1
            val stableKey = if (dupIndex == 0) baseKey else "$baseKey#$dupIndex"

            val qBadge = normalizeTorrentQualityBadge(entry)
            val sizeLabel = formatTorrentSizeDisplay(entry)
            val season = entry.season ?: DirectTorrentAggregator.inferSeasonFromTitle(entry.title)
            if (season != null) seasonsSet.add(season)

            val voices = extractTorrentVoices(entry)
            voicesSet.addAll(voices)

            val metaLine = buildList {
                if (!qBadge.isNullOrBlank()) add(qBadge)
                if (sizeLabel.isNotBlank()) add(sizeLabel)
                entry.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
                entry.publishedAt?.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString(" · ")

            TorrentUiItem(
                stableKey = stableKey,
                entryKey = eKey,
                entry = entry,
                qualityBadge = qBadge,
                sizeLabel = sizeLabel,
                metaLine = metaLine,
                season = season,
                voices = voices.toList()
            )
        }.toList()

        return PreparedTorrents(
            sourceRef = torrents,
            items = prepared,
            availableSeasons = seasonsSet.toList(),
            availableVoices = voicesSet.toList(),
            isReady = true
        )
    }

    fun filterAndSort(
        items: List<TorrentUiItem>,
        hideScreenOnly: Boolean,
        filterState: TorrentFilterState
    ): List<TorrentUiItem> {
        val base = items.filter { item ->
            val entry = item.entry
            val screenOk = !hideScreenOnly || !entry.isScreen
            val seasonOk = filterState.selectedSeason == null || item.season == filterState.selectedSeason
            val qBadge = item.qualityBadge
            val qualityOk = filterState.selectedQualities.isEmpty() ||
                (qBadge != null && filterState.selectedQualities.any { it.equals(qBadge, ignoreCase = true) }) ||
                filterState.selectedQualities.any { q -> entry.title.contains(q.removeSuffix("p"), ignoreCase = true) }
            val voiceOk = filterState.selectedVoice == null ||
                item.voices.any { it.equals(filterState.selectedVoice, ignoreCase = true) } ||
                entry.title.contains(filterState.selectedVoice, ignoreCase = true)
            screenOk && seasonOk && qualityOk && voiceOk
        }
        return when (filterState.sortMode) {
            TorrentUiSortMode.DEFAULT -> base.toList()
            TorrentUiSortMode.SEEDS -> base.sortedByDescending { it.entry.seeders }.toList()
            TorrentUiSortMode.SIZE -> base.sortedByDescending { it.entry.sizeBytes }.toList()
            TorrentUiSortMode.DATE -> base.sortedByDescending { it.entry.publishedTimestamp }.toList()
        }
    }

    fun torrentKey(entry: TorrentEntry): String {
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
                String.format(RU_LOCALE, "%.2f ГБ", gb)
            } else {
                val mb = entry.sizeBytes / (1024.0 * 1024.0)
                String.format(RU_LOCALE, "%.0f МБ", mb)
            }
        }
        return entry.sizeText.trim()
    }

    private fun extractTorrentVoices(entry: TorrentEntry): List<String> {
        val result = LinkedHashSet<String>()
        entry.voice?.split(',', '/', '|')?.forEach { part ->
            val clean = part.trim()
            if (clean.isNotBlank()) result.add(clean)
        }
        val title = entry.title
        for ((known, regex) in KNOWN_VOICE_REGEXES) {
            if (regex.containsMatchIn(title)) {
                result.add(known)
            }
        }
        return result.toList()
    }
}

@Composable
fun rememberPreparedTorrents(torrents: List<TorrentEntry>): PreparedTorrents {
    return produceState(initialValue = PreparedTorrents(isReady = false), key1 = torrents) {
        value = if (torrents.isEmpty()) {
            PreparedTorrents(sourceRef = torrents, isReady = true)
        } else {
            withContext(Dispatchers.Default) {
                TorrentFilterEngine.prepare(torrents)
            }
        }
    }.value
}

@Composable
fun rememberFilteredTorrentsState(
    prepared: PreparedTorrents,
    hideScreenOnly: Boolean,
    filterState: TorrentFilterState
): FilteredTorrentsState {
    return produceState(
        initialValue = FilteredTorrentsState(isReady = false),
        key1 = prepared,
        key2 = hideScreenOnly,
        key3 = filterState
    ) {
        if (!prepared.isReady) {
            value = FilteredTorrentsState(items = emptyList(), isReady = false)
            return@produceState
        }
        value = if (prepared.items.isEmpty()) {
            FilteredTorrentsState(items = emptyList(), isReady = true)
        } else {
            val result = withContext(Dispatchers.Default) {
                TorrentFilterEngine.filterAndSort(prepared.items, hideScreenOnly, filterState)
            }
            FilteredTorrentsState(items = result, isReady = true)
        }
    }.value
}

fun LazyListScope.torrentListItems(
    prepared: PreparedTorrents,
    filteredState: FilteredTorrentsState,
    hideScreenOnly: Boolean,
    filterState: TorrentFilterState,
    onFilterStateChange: (TorrentFilterState) -> Unit,
    onToggleHideScreenOnly: (Boolean) -> Unit,
    onPlayTorrent: (TorrentEntry) -> Unit,
    onDownloadTorrent: (TorrentEntry) -> Unit,
    searchQuery: String? = null,
    onSearchQueryChange: ((String) -> Unit)? = null,
    onSearchSubmit: ((String) -> Unit)? = null,
    isSearching: Boolean = false,
    launchedTorrentKeys: Set<String> = emptySet(),
    watchedTorrentKeys: Set<String> = emptySet(),
    lastTorrentKey: String? = null,
    launchingTorrentKey: String? = null,
    launchingStatusText: String? = null,
    torrServerWarning: String? = null,
    showDownloadIcon: Boolean = false,
    itemModifier: Modifier = Modifier
) {
    item(key = "torrent_controls", contentType = "torrent_controls") {
        Box(modifier = itemModifier.padding(bottom = 12.dp)) {
            TorrentControlsSection(
                availableSeasons = prepared.availableSeasons,
                availableVoices = prepared.availableVoices,
                hideScreenOnly = hideScreenOnly,
                onToggleHideScreenOnly = onToggleHideScreenOnly,
                filterState = filterState,
                onFilterStateChange = onFilterStateChange,
                searchQuery = searchQuery,
                onSearchQueryChange = onSearchQueryChange,
                onSearchSubmit = onSearchSubmit,
                isSearching = isSearching,
                torrServerWarning = torrServerWarning
            )
        }
    }

    if (filteredState.isReady && filteredState.items.isEmpty()) {
        item(key = "torrent_empty", contentType = "torrent_empty") {
            Box(modifier = itemModifier.padding(bottom = 12.dp)) {
                CinematicStatePanel(
                    icon = Icons.Outlined.Search,
                    title = "Подходящие раздачи не найдены",
                    description = "Измените фильтры качества, озвучки или обновите поиск."
                )
            }
        }
    } else {
        items(
            items = filteredState.items,
            key = { it.stableKey },
            contentType = { "torrent_card" }
        ) { torrentItem ->
            val statusText = if (launchingTorrentKey != null && launchingTorrentKey == torrentItem.entryKey) {
                launchingStatusText
            } else {
                null
            }
            Box(modifier = itemModifier.padding(bottom = 10.dp)) {
                TorrentEntryCard(
                    torrentItem = torrentItem,
                    launchedTorrentKeys = launchedTorrentKeys,
                    watchedTorrentKeys = watchedTorrentKeys,
                    lastTorrentKey = lastTorrentKey,
                    launchStatusText = statusText,
                    showDownloadIcon = showDownloadIcon,
                    onPlay = { onPlayTorrent(torrentItem.entry) },
                    onDownload = { onDownloadTorrent(torrentItem.entry) }
                )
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
    val prepared = rememberPreparedTorrents(torrents)
    val filteredState = rememberFilteredTorrentsState(prepared, hideScreenOnly, filterState)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        torrentListItems(
            prepared = prepared,
            filteredState = filteredState,
            hideScreenOnly = hideScreenOnly,
            filterState = filterState,
            onFilterStateChange = { filterState = it },
            onToggleHideScreenOnly = onToggleHideScreenOnly,
            onPlayTorrent = onPlayTorrent,
            onDownloadTorrent = onDownloadTorrent,
            launchedTorrentKeys = launchedTorrentKeys,
            lastTorrentKey = lastTorrentKey,
            torrServerWarning = torrServerWarning,
            showDownloadIcon = true
        )
    }
}

@Composable
private fun TorrentControlsSection(
    availableSeasons: List<Int>,
    availableVoices: List<String>,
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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                ) {
                    Text(
                        text = "Сорт.: ${filterState.sortMode.label}",
                        style = MaterialTheme.typography.labelMedium,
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
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (availableSeasons.isNotEmpty()) {
                Box {
                    OutlinedButton(
                        onClick = { showSeasonMenu = true },
                        shape = shapeTokens.chip,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        val label = filterState.selectedSeason?.let { "Сезон: $it" } ?: "Сезон: Все"
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                ) {
                    val qSummary = if (filterState.selectedQualities.isEmpty()) {
                        "Все"
                    } else {
                        filterState.selectedQualities.joinToString(",")
                    }
                    Text(
                        text = "Кач.: $qSummary",
                        style = MaterialTheme.typography.labelMedium,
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
                    QUALITY_OPTIONS.forEach { q ->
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
                                onFilterStateChange(filterState.copy(selectedQualities = next.toSet()))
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
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp)
                    ) {
                        Text(
                            text = "Озвуч.: ${filterState.selectedVoice ?: "Все"}",
                            style = MaterialTheme.typography.labelMedium,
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

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TorrentEntryCard(
    torrentItem: TorrentUiItem,
    launchedTorrentKeys: Set<String>,
    watchedTorrentKeys: Set<String>,
    lastTorrentKey: String?,
    launchStatusText: String?,
    showDownloadIcon: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val reducedMotion = LocalReducedMotion.current
    val smallStrokePx = with(LocalDensity.current) { 2.dp.toPx() }
    val smallStroke = remember(smallStrokePx) { Stroke(width = smallStrokePx, cap = StrokeCap.Round) }
    val torrent = torrentItem.entry
    val entryKey = torrentItem.entryKey
    val isLaunching = !launchStatusText.isNullOrBlank()
    val isLastLaunched = lastTorrentKey != null && lastTorrentKey == entryKey
    val wasLaunched = launchedTorrentKeys.contains(entryKey) || watchedTorrentKeys.contains(entryKey)
    val trackerAndDate = remember(torrent.tracker, torrent.publishedAt) {
        buildList {
            torrent.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
            torrent.publishedAt?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.joinToString(" · ")
    }

    Surface(
        shape = shapeTokens.card,
        color = if (isLaunching || isLastLaunched) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (isLaunching) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
        } else {
            null
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapeTokens.card)
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onDownload
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = torrent.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    torrentItem.qualityBadge?.takeIf { it.isNotBlank() }?.let { q ->
                        Surface(
                            shape = shapeTokens.badge,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = q,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                    Text(
                        text = "Сиды: ${torrent.seeders}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (torrent.seeders > 5) semanticColors.success else semanticColors.warning,
                        maxLines = 1
                    )
                    if (torrentItem.sizeLabel.isNotBlank()) {
                        Text(
                            text = torrentItem.sizeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = trackerAndDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isLaunching) {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            stroke = smallStroke,
                            trackStroke = smallStroke,
                            amplitude = if (reducedMotion) 0f else 1f
                        )
                        Text(
                            text = launchStatusText.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    } else if (isLastLaunched) {
                        Surface(
                            shape = shapeTokens.badge,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Продолжить",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    } else if (wasLaunched) {
                        Icon(
                            imageVector = Icons.Outlined.Visibility,
                            contentDescription = "Просмотрено",
                            tint = semanticColors.success,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    if (showDownloadIcon) {
                        IconButton(
                            onClick = onDownload,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = "Скачать торрент",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private val QUALITY_OPTIONS = listOf("2160p", "1080p", "720p", "480p")
