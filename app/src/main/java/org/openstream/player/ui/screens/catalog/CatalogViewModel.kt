package org.openstream.player.ui.screens.catalog

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.HomeSectionConfig
import org.openstream.player.data.local.HomeSectionConfigCodec
import org.openstream.player.data.local.HomeSectionId
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.local.WatchHistoryEntity
import org.openstream.player.data.local.WatchProgressEntity
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.repository.CatalogSourceMode
import org.openstream.player.data.repository.CompatMediaRepository
import org.openstream.player.data.repository.MediaRepository
import java.util.Locale

private data class CatalogReloadTrigger(
    val ageMin: Int?,
    val sourceMode: CatalogSourceMode,
    val preferredMirror: String?,
    val dohMode: DohMode
)

private data class RecommendationSeed(
    val movieId: String,
    val mediaType: String
)

enum class HomeQuickFilter(val label: String, val mediaType: MediaType?) {
    ALL("Все", null),
    MOVIES("Фильмы", MediaType.MOVIE),
    SERIES("Сериалы", MediaType.SERIES),
    CARTOONS("Мультфильмы", MediaType.CARTOON),
    ANIME("Аниме", MediaType.ANIME)
}

@Immutable
data class ContinueWatchingEntry(
    val movieId: String,
    val mediaType: String,
    val title: String,
    val posterUrl: String?,
    val year: Int?,
    val imdbRating: Float?,
    val progressRatio: Float?,
    val subtitleLabel: String?,
    val catalogItem: CatalogItem
)

@Immutable
data class CatalogSectionRail(
    val section: CatalogSection,
    val items: List<CatalogItem>,
    val homeSectionId: HomeSectionId? = null
)

@Immutable
data class CatalogUiState(
    val sections: List<CatalogSection> = emptyList(),
    val selectedSectionId: String = "",
    val isEditorialOverview: Boolean = true,
    val quickFilter: HomeQuickFilter = HomeQuickFilter.ALL,
    val homeSectionConfigs: List<HomeSectionConfig> = HomeSectionConfigCodec.defaultList(),
    val showContinueWatching: Boolean = true,
    val featuredItem: CatalogItem? = null,
    val featuredSectionTitle: String? = null,
    val featuredDetails: MovieDetails? = null,
    val isFeaturedFavorite: Boolean = false,
    val continueWatching: List<ContinueWatchingEntry> = emptyList(),
    val sectionRails: List<CatalogSectionRail> = emptyList(),
    val items: List<CatalogItem> = emptyList(),
    val metadata: CatalogMetadata = CatalogMetadata(),
    val filter: CatalogFilter = CatalogFilter(),
    val isLoading: Boolean = true,
    val isLoadingHomeRails: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val errorMessage: String? = null
)

sealed interface CatalogEffect {
    data class OpenMovie(val movieId: String, val mediaType: String) : CatalogEffect
}

class CatalogViewModel(
    private val repository: MediaRepository,
    private val compatRepository: CompatMediaRepository,
    private val libraryDao: LibraryDao,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(CatalogUiState())
    val uiState: StateFlow<CatalogUiState> = _uiState.asStateFlow()

    private val _effects = Channel<CatalogEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var loadJob: Job? = null
    private var sectionJob: Job? = null
    private var featuredJob: Job? = null
    private var missingRailJob: Job? = null
    private var lastNetworkConfig: Pair<String?, DohMode>? = null
    private var currentFavoriteIds: Set<String> = emptySet()
    private var currentHistoryIds: Set<String> = emptySet()
    private var currentRecSeeds: List<RecommendationSeed> = emptyList()
    private var lastRecSeedKey: List<String> = emptyList()
    private var allContinueWatching: List<ContinueWatchingEntry> = emptyList()

    private val cachedRailsByHomeId = HashMap<HomeSectionId, CatalogSectionRail>()
    private var cachedRecommendationItems: List<CatalogItem> = emptyList()
    private var cachedSections: List<CatalogSection> = emptyList()
    private var currentHomeConfigs: List<HomeSectionConfig> = HomeSectionConfigCodec.defaultList()

    init {
        observeLocalLibrary()
        observeHomeSectionConfigs()
        observeSettings()
    }

    private fun observeLocalLibrary() {
        viewModelScope.launch {
            combine(
                libraryDao.observeHistory(),
                libraryDao.observeAllProgress(),
                libraryDao.observeFavorites()
            ) { history, progressList, favorites ->
                val favIds = favorites.map { it.movieId }.toSet()
                val histIds = history.map { it.movieId }.toSet()
                val progressByMovie = progressList.groupBy { it.movieId }
                val entries = history.take(12).map { item ->
                    buildContinueEntry(item, progressByMovie[item.movieId].orEmpty())
                }.toList()

                val seeds = buildList<RecommendationSeed> {
                    for (h in history) {
                        if (none { it.movieId == h.movieId }) {
                            add(RecommendationSeed(h.movieId, h.mediaType))
                        }
                        if (size >= MAX_REC_SEEDS) break
                    }
                    if (size < MAX_REC_SEEDS) {
                        for (f in favorites) {
                            if (none { it.movieId == f.movieId }) {
                                add(RecommendationSeed(f.movieId, f.mediaType))
                            }
                            if (size >= MAX_REC_SEEDS) break
                        }
                    }
                }
                Triple(entries, favIds to histIds, seeds)
            }
                .flowOn(Dispatchers.Default)
                .collect { (entries, idsPair, seeds) ->
                    val (favIds, histIds) = idsPair
                    val prevSeedKey = lastRecSeedKey
                    val nextSeedKey = seeds.map { "${it.movieId}|${it.mediaType}" }
                    currentFavoriteIds = favIds
                    currentHistoryIds = histIds
                    currentRecSeeds = seeds
                    lastRecSeedKey = nextSeedKey
                    allContinueWatching = entries

                    if (cachedRecommendationItems.isNotEmpty()) {
                        val excluded = favIds + histIds
                        val pruned = cachedRecommendationItems.filterNot { it.id in excluded }
                        if (pruned.size != cachedRecommendationItems.size) {
                            cachedRecommendationItems = pruned
                            updateRecommendationRailCache(pruned)
                        }
                    }

                    rebuildDisplayedHomeState()

                    val recEnabled = currentHomeConfigs.any { it.id == HomeSectionId.RECOMMENDATIONS && it.enabled }
                    if (recEnabled && seeds.isNotEmpty() && prevSeedKey != nextSeedKey && cachedSections.isNotEmpty()) {
                        loadMissingActiveRails()
                    }
                }
        }
    }

    private fun observeHomeSectionConfigs() {
        viewModelScope.launch {
            settingsDataStore.ensureHomeSectionsLoaded()
            settingsDataStore.homeSectionsFlow.collect { configs ->
                currentHomeConfigs = configs
                _uiState.update {
                    it.copy(
                        homeSectionConfigs = configs,
                        showContinueWatching = configs.any { c -> c.id == HomeSectionId.CONTINUE_WATCHING && c.enabled }
                    )
                }
                // Re-order and filter already loaded rails purely in memory without network calls.
                rebuildDisplayedHomeState()
                // Only fetch newly enabled sections that are not cached yet.
                if (cachedSections.isNotEmpty() || currentRecSeeds.isNotEmpty()) {
                    loadMissingActiveRails()
                }
            }
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            settingsDataStore.settingsFlow
                .map {
                    CatalogReloadTrigger(
                        ageMin = it.ageMinFilter,
                        sourceMode = it.catalogSourceMode,
                        preferredMirror = it.preferredMirror,
                        dohMode = it.dohMode
                    )
                }
                .distinctUntilChanged()
                .collect { trigger ->
                    val nextNetwork = trigger.preferredMirror to trigger.dohMode
                    val networkChanged = lastNetworkConfig != null && lastNetworkConfig != nextNetwork
                    lastNetworkConfig = nextNetwork
                    compatRepository.applyNetworkSettings(
                        preferredMirror = trigger.preferredMirror,
                        dohMode = trigger.dohMode,
                        clearCatalogCache = networkChanged
                    )
                    _uiState.update { it.copy(filter = it.filter.copy(ageMin = trigger.ageMin)) }
                    loadInitial()
                }
        }
    }

    fun loadInitial() {
        loadJob?.cancel()
        missingRailJob?.cancel()
        loadJob = viewModelScope.launch {
            val configs = settingsDataStore.ensureHomeSectionsLoaded()
            currentHomeConfigs = configs
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isLoadingHomeRails = true,
                    errorMessage = null,
                    homeSectionConfigs = configs,
                    showContinueWatching = configs.any { c -> c.id == HomeSectionId.CONTINUE_WATCHING && c.enabled }
                )
            }

            val sectionsResult = repository.getCatalogs()
            val metadata = repository.getCatalogMetadata().getOrDefault(CatalogMetadata())

            val sections = sectionsResult.getOrElse { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingHomeRails = false,
                        errorMessage = err.message ?: "Не удалось загрузить список каталогов"
                    )
                }
                return@launch
            }

            cachedSections = sections

            val currentId = _uiState.value.selectedSectionId
                .takeIf { id -> sections.any { it.id == id } }
                ?: sections.firstOrNull()?.id.orEmpty()

            _uiState.update {
                it.copy(
                    sections = sections,
                    selectedSectionId = currentId,
                    metadata = metadata
                )
            }

            val enabledIds = configs.filter { it.enabled }.map { it.id }
            val catalogTargetIds = enabledIds.filter { it in CATALOG_HOME_SECTION_IDS }
            val recEnabled = HomeSectionId.RECOMMENDATIONS in enabledIds
            val wantsAnyRemote = catalogTargetIds.isNotEmpty() || (recEnabled && currentRecSeeds.isNotEmpty())

            if (sections.isEmpty() && catalogTargetIds.isNotEmpty()) {
                cachedRailsByHomeId.clear()
                rebuildDisplayedHomeState()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingHomeRails = false,
                        errorMessage = "Зеркало вернуло пустой список каталогов"
                    )
                }
                return@launch
            }

            val railFilterBase = CatalogFilter(ageMin = _uiState.value.filter.ageMin)

            val (loadedCatalogRails, loadedRecItems) = coroutineScope {
                val catalogDeferreds = catalogTargetIds.mapNotNull { homeId ->
                    val target = resolveCatalogTarget(homeId, sections, railFilterBase)
                    target?.let { (section, filter) ->
                        async {
                            val page = repository.getCatalog(
                                name = section.id,
                                limit = RAIL_PAGE_SIZE,
                                offset = 0,
                                filter = filter
                            ).getOrNull()
                            val items = page?.items.orEmpty().distinctBy { it.id }.toList()
                            if (items.isNotEmpty()) {
                                homeId to CatalogSectionRail(
                                    section = section.copy(title = homeId.title),
                                    items = items,
                                    homeSectionId = homeId
                                )
                            } else {
                                null
                            }
                        }
                    }
                }

                val recDeferred = if (recEnabled && currentRecSeeds.isNotEmpty()) {
                    async { fetchRecommendations(currentRecSeeds) }
                } else {
                    null
                }

                val catRails = catalogDeferreds.awaitAll().filterNotNull()
                val recs = recDeferred?.await().orEmpty()
                catRails to recs
            }

            cachedRailsByHomeId.clear()
            for ((homeId, rail) in loadedCatalogRails) {
                cachedRailsByHomeId[homeId] = rail
            }
            cachedRecommendationItems = loadedRecItems
            updateRecommendationRailCache(loadedRecItems)

            val hasAnyLoadedRemote = loadedCatalogRails.isNotEmpty() || loadedRecItems.isNotEmpty()
            val errorMsg = if (wantsAnyRemote && !hasAnyLoadedRemote) {
                "Не удалось загрузить разделы каталога"
            } else {
                null
            }

            rebuildDisplayedHomeState()

            val featured = _uiState.value.sectionRails
                .firstOrNull { it.homeSectionId != HomeSectionId.RECOMMENDATIONS }
                ?.items?.firstOrNull()
                ?: _uiState.value.sectionRails.firstOrNull()?.items?.firstOrNull()
            val featuredTitle = _uiState.value.sectionRails
                .firstOrNull { rail -> featured != null && rail.items.any { it.id == featured.id } }
                ?.section?.title

            _uiState.update { cur ->
                cur.copy(
                    featuredItem = featured,
                    featuredSectionTitle = featuredTitle,
                    isFeaturedFavorite = featured != null && currentFavoriteIds.contains(featured.id),
                    isLoading = if (cur.isEditorialOverview) false else cur.isLoading,
                    isLoadingHomeRails = false,
                    errorMessage = if (cur.isEditorialOverview) errorMsg else cur.errorMessage
                )
            }

            if (featured != null) {
                loadFeaturedDetails(featured)
            }

            if (!_uiState.value.isEditorialOverview && currentId.isNotBlank()) {
                loadSectionPage(sectionId = currentId, reset = true)
            }
        }
    }

    private fun loadMissingActiveRails() {
        val enabledIds = currentHomeConfigs.filter { it.enabled }.map { it.id }
        val missingCatalogIds = enabledIds.filter {
            it in CATALOG_HOME_SECTION_IDS && !cachedRailsByHomeId.containsKey(it)
        }
        val needRecs = HomeSectionId.RECOMMENDATIONS in enabledIds &&
            currentRecSeeds.isNotEmpty() &&
            !cachedRailsByHomeId.containsKey(HomeSectionId.RECOMMENDATIONS)

        if (missingCatalogIds.isEmpty() && !needRecs) return
        if (cachedSections.isEmpty() && !needRecs) return

        missingRailJob?.cancel()
        missingRailJob = viewModelScope.launch {
            val baseFilter = CatalogFilter(ageMin = _uiState.value.filter.ageMin)
            val (newRails, newRecs) = coroutineScope {
                val catDefs = missingCatalogIds.mapNotNull { homeId ->
                    val target = resolveCatalogTarget(homeId, cachedSections, baseFilter)
                    target?.let { (section, filter) ->
                        async {
                            val page = repository.getCatalog(
                                name = section.id,
                                limit = RAIL_PAGE_SIZE,
                                offset = 0,
                                filter = filter
                            ).getOrNull()
                            val items = page?.items.orEmpty().distinctBy { it.id }.toList()
                            if (items.isNotEmpty()) {
                                homeId to CatalogSectionRail(
                                    section = section.copy(title = homeId.title),
                                    items = items,
                                    homeSectionId = homeId
                                )
                            } else {
                                null
                            }
                        }
                    }
                }
                val recDef = if (needRecs) {
                    async { fetchRecommendations(currentRecSeeds) }
                } else {
                    null
                }
                catDefs.awaitAll().filterNotNull() to recDef?.await()
            }

            for ((homeId, rail) in newRails) {
                cachedRailsByHomeId[homeId] = rail
            }
            if (newRecs != null) {
                cachedRecommendationItems = newRecs
                updateRecommendationRailCache(newRecs)
            }
            rebuildDisplayedHomeState()
        }
    }

    private suspend fun fetchRecommendations(seeds: List<RecommendationSeed>): List<CatalogItem> =
        coroutineScope {
            val results = seeds.take(MAX_REC_SEEDS).map { seed ->
                async(Dispatchers.IO) {
                    repository.getMovieDetails(seed.movieId, seed.mediaType)
                        .getOrNull()
                        ?.similar
                        .orEmpty()
                }
            }.awaitAll()

            withContext(Dispatchers.Default) {
                val excluded = currentHistoryIds + currentFavoriteIds
                results.flatten()
                    .distinctBy { "${it.mediaType.apiValue}_${it.id}" }
                    .filterNot { it.id in excluded }
                    .take(RAIL_PAGE_SIZE)
                    .toList()
            }
        }

    private fun updateRecommendationRailCache(items: List<CatalogItem>) {
        if (items.isEmpty()) {
            cachedRailsByHomeId.remove(HomeSectionId.RECOMMENDATIONS)
        } else {
            cachedRailsByHomeId[HomeSectionId.RECOMMENDATIONS] = CatalogSectionRail(
                section = CatalogSection(
                    id = HomeSectionId.RECOMMENDATIONS.stableKey,
                    title = HomeSectionId.RECOMMENDATIONS.title,
                    mediaType = "all"
                ),
                items = items.toList(),
                homeSectionId = HomeSectionId.RECOMMENDATIONS
            )
        }
    }

    private fun rebuildDisplayedHomeState() {
        val quickFilter = _uiState.value.quickFilter
        val typeFilter = quickFilter.mediaType
        val orderedConfigs = currentHomeConfigs.sortedBy { it.order }

        val filteredContinue = if (typeFilter == null) {
            allContinueWatching
        } else {
            allContinueWatching.filter { MediaType.fromRaw(it.mediaType) == typeFilter }
        }

        val orderedRails = buildList {
            for (cfg in orderedConfigs) {
                if (!cfg.enabled || cfg.id == HomeSectionId.CONTINUE_WATCHING) continue
                val rail = cachedRailsByHomeId[cfg.id] ?: continue
                val items = if (typeFilter == null) {
                    rail.items
                } else {
                    rail.items.filter { it.mediaType == typeFilter }
                }
                if (items.isNotEmpty()) {
                    add(rail.copy(items = items))
                }
            }
        }

        _uiState.update { cur ->
            val featuredId = cur.featuredItem?.id
            cur.copy(
                continueWatching = filteredContinue,
                sectionRails = orderedRails,
                showContinueWatching = orderedConfigs.any {
                    it.id == HomeSectionId.CONTINUE_WATCHING && it.enabled
                },
                isFeaturedFavorite = featuredId != null && currentFavoriteIds.contains(featuredId)
            )
        }
    }

    private fun resolveCatalogTarget(
        homeId: HomeSectionId,
        sections: List<CatalogSection>,
        baseFilter: CatalogFilter
    ): Pair<CatalogSection, CatalogFilter>? {
        if (sections.isEmpty()) return null
        val matched = sections.firstOrNull { matchesHomeSection(it, homeId) }
        return when (homeId) {
            HomeSectionId.TRENDING -> {
                val sec = matched ?: sections.first()
                sec to baseFilter.copy(sort = "popularity")
            }
            HomeSectionId.TOP_RATED -> {
                val sec = matched ?: sections.first()
                sec to baseFilter.copy(sort = "rating")
            }
            HomeSectionId.MOVIES,
            HomeSectionId.SERIES,
            HomeSectionId.CARTOONS,
            HomeSectionId.ANIME -> {
                matched?.let { it to baseFilter }
            }
            HomeSectionId.CONTINUE_WATCHING,
            HomeSectionId.RECOMMENDATIONS -> null
        }
    }

    fun selectQuickFilter(filter: HomeQuickFilter) {
        _uiState.update { it.copy(quickFilter = filter) }
        rebuildDisplayedHomeState()
    }

    private fun loadFeaturedDetails(item: CatalogItem) {
        featuredJob?.cancel()
        featuredJob = viewModelScope.launch {
            val details = repository.getMovieDetails(item.id, item.mediaType.apiValue).getOrNull()
            _uiState.update { cur ->
                if (cur.featuredItem?.id == item.id) {
                    cur.copy(featuredDetails = details)
                } else {
                    cur
                }
            }
        }
    }

    fun selectOverview() {
        _uiState.update { it.copy(isEditorialOverview = true) }
    }

    fun selectSection(sectionId: String) {
        if (sectionId == HomeSectionId.RECOMMENDATIONS.stableKey) {
            _uiState.update { it.copy(isEditorialOverview = true) }
            return
        }
        val cur = _uiState.value
        if (!cur.isEditorialOverview && sectionId == cur.selectedSectionId && cur.items.isNotEmpty()) return
        _uiState.update {
            it.copy(
                isEditorialOverview = false,
                selectedSectionId = sectionId,
                items = if (cur.selectedSectionId != sectionId) emptyList() else cur.items
            )
        }
        sectionJob?.cancel()
        sectionJob = viewModelScope.launch { loadSectionPage(sectionId, reset = true) }
    }

    fun applyFilter(filter: CatalogFilter) {
        _uiState.update {
            it.copy(
                filter = filter,
                isEditorialOverview = false,
                items = emptyList()
            )
        }
        sectionJob?.cancel()
        sectionJob = viewModelScope.launch {
            loadSectionPage(_uiState.value.selectedSectionId, reset = true)
        }
    }

    fun resetFilters() {
        val reset = CatalogFilter(ageMin = _uiState.value.filter.ageMin)
        applyFilter(reset)
    }

    fun toggleFeaturedFavorite() {
        val featured = _uiState.value.featuredItem ?: return
        viewModelScope.launch {
            if (_uiState.value.isFeaturedFavorite) {
                libraryDao.removeFavorite(featured.id)
            } else {
                libraryDao.upsertFavorite(
                    FavoriteItemEntity(
                        movieId = featured.id,
                        folderId = FavoriteItemEntity.DEFAULT_FOLDER_ID,
                        mediaType = featured.mediaType.apiValue,
                        title = featured.title,
                        posterUrl = featured.posterUrl,
                        year = featured.year,
                        imdbRating = featured.displayRating()
                    )
                )
            }
        }
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (state.isEditorialOverview || state.isLoading || state.isLoadingMore || !state.hasMore) return
        viewModelScope.launch {
            loadSectionPage(state.selectedSectionId, reset = false)
        }
    }

    fun onMovieClick(item: CatalogItem) {
        viewModelScope.launch {
            _effects.send(CatalogEffect.OpenMovie(item.id, item.mediaType.apiValue))
        }
    }

    fun onContinueClick(entry: ContinueWatchingEntry) {
        viewModelScope.launch {
            _effects.send(CatalogEffect.OpenMovie(entry.movieId, entry.mediaType))
        }
    }

    private suspend fun loadSectionPage(sectionId: String, reset: Boolean) {
        if (sectionId.isBlank()) return
        val offset = if (reset) 0 else _uiState.value.items.size
        _uiState.update {
            if (reset) it.copy(isLoading = true, errorMessage = null)
            else it.copy(isLoadingMore = true)
        }

        repository.getCatalog(
            name = sectionId,
            limit = PAGE_SIZE,
            offset = offset,
            filter = _uiState.value.filter
        ).fold(
            onSuccess = { page ->
                _uiState.update { cur ->
                    val merged = if (reset) {
                        page.items.distinctBy { it.id }.toList()
                    } else {
                        (cur.items + page.items).distinctBy { it.id }.toList()
                    }
                    cur.copy(
                        items = merged,
                        isLoading = false,
                        isLoadingMore = false,
                        hasMore = page.hasMore,
                        errorMessage = null
                    )
                }
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        errorMessage = err.message ?: "Ошибка загрузки каталога"
                    )
                }
            }
        )
    }

    private fun buildContinueEntry(
        history: WatchHistoryEntity,
        progressEntries: List<WatchProgressEntity>
    ): ContinueWatchingEntry {
        val latest = progressEntries.maxByOrNull { it.updatedAt }
        val ratio = latest?.takeIf { it.durationMs > 0L }?.let { p ->
            (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f)
        }
        val remainingMinutes = latest?.takeIf { it.durationMs > it.positionMs && it.durationMs > 0L }?.let { p ->
            ((p.durationMs - p.positionMs) / 60_000L).toInt().coerceAtLeast(1)
        }
        val subtitle = when {
            latest != null && latest.season > 0 && latest.episode > 0 -> {
                if (remainingMinutes != null) {
                    "С${latest.season}:Э${latest.episode} · осталось $remainingMinutes мин"
                } else {
                    "Сезон ${latest.season} · Серия ${latest.episode}"
                }
            }
            remainingMinutes != null -> "Осталось $remainingMinutes мин"
            history.year != null && history.year > 0 -> {
                val typeText = when (MediaType.fromRaw(history.mediaType)) {
                    MediaType.SERIES -> "Сериал"
                    MediaType.CARTOON -> "Мультфильм"
                    MediaType.ANIME -> "Аниме"
                    else -> "Фильм"
                }
                "${history.year} · $typeText"
            }
            else -> null
        }

        return ContinueWatchingEntry(
            movieId = history.movieId,
            mediaType = history.mediaType,
            title = history.title,
            posterUrl = history.posterUrl,
            year = history.year,
            imdbRating = history.imdbRating,
            progressRatio = ratio,
            subtitleLabel = subtitle,
            catalogItem = CatalogItem(
                id = history.movieId,
                title = history.title,
                mediaType = MediaType.fromRaw(history.mediaType),
                year = history.year,
                posterUrl = history.posterUrl,
                imdbRating = history.imdbRating
            )
        )
    }

    companion object {
        private const val PAGE_SIZE = 48
        private const val RAIL_PAGE_SIZE = 14
        private const val MAX_REC_SEEDS = 3

        private val CATALOG_HOME_SECTION_IDS = setOf(
            HomeSectionId.TRENDING,
            HomeSectionId.MOVIES,
            HomeSectionId.SERIES,
            HomeSectionId.CARTOONS,
            HomeSectionId.ANIME,
            HomeSectionId.TOP_RATED
        )

        fun matchesHomeSection(section: CatalogSection, homeId: HomeSectionId): Boolean {
            val id = section.id.trim().lowercase(Locale.ROOT)
            val title = section.title.trim().lowercase(Locale.ROOT)
            val type = section.mediaType.trim().lowercase(Locale.ROOT)
            val combined = "$id $title"

            return when (homeId) {
                HomeSectionId.ANIME ->
                    type == "anime" || combined.contains("anime") || combined.contains("аниме")
                HomeSectionId.CARTOONS ->
                    type == "cartoon" || combined.contains("cartoon") || combined.contains("mult") ||
                        combined.contains("мульт") || combined.contains("анимац")
                HomeSectionId.SERIES ->
                    type == "tv" || type == "series" || combined.contains("series") ||
                        combined.contains("serial") || combined.contains("сериал")
                HomeSectionId.MOVIES ->
                    (type == "movie" || type == "film" || combined.contains("movie") ||
                        combined.contains("film") || combined.contains("фильм") || combined.contains("кино")) &&
                        !combined.contains("мульт") && !combined.contains("аниме") && !combined.contains("сериал")
                HomeSectionId.TOP_RATED ->
                    combined.contains("top") || combined.contains("rating") || combined.contains("best") ||
                        combined.contains("рейтинг") || combined.contains("лучш") || combined.contains("топ")
                HomeSectionId.TRENDING ->
                    combined.contains("trend") || combined.contains("popular") || combined.contains("популяр") ||
                        combined.contains("тренд") || combined.contains("новин") || combined.contains("хит")
                HomeSectionId.CONTINUE_WATCHING,
                HomeSectionId.RECOMMENDATIONS -> false
            }
        }
    }
}
