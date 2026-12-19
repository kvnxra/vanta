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
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.local.WatchHistoryEntity
import org.openstream.player.data.local.WatchProgressEntity
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.repository.CatalogSourceMode
import org.openstream.player.data.repository.CompatMediaRepository
import org.openstream.player.data.repository.MediaRepository

private data class CatalogReloadTrigger(
    val ageMin: Int?,
    val sourceMode: CatalogSourceMode,
    val preferredMirror: String?,
    val dohMode: DohMode
)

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
    val items: List<CatalogItem>
)

@Immutable
data class CatalogUiState(
    val sections: List<CatalogSection> = emptyList(),
    val selectedSectionId: String = "",
    val isEditorialOverview: Boolean = true,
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
    private var lastNetworkConfig: Pair<String?, DohMode>? = null
    private var currentFavoriteIds: Set<String> = emptySet()

    init {
        observeLocalLibrary()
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
                val progressByMovie = progressList.groupBy { it.movieId }
                val entries = history.take(12).map { item ->
                    buildContinueEntry(item, progressByMovie[item.movieId].orEmpty())
                }.toList()
                entries to favIds
            }
                .flowOn(Dispatchers.Default)
                .collect { (entries, favIds) ->
                    currentFavoriteIds = favIds
                    _uiState.update { cur ->
                        val featuredId = cur.featuredItem?.id
                        cur.copy(
                            continueWatching = entries,
                            isFeaturedFavorite = featuredId != null && favIds.contains(featuredId)
                        )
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
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val sectionsResult = repository.getCatalogs()
            val metadata = repository.getCatalogMetadata().getOrDefault(CatalogMetadata())

            val sections = sectionsResult.getOrElse { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Не удалось загрузить список каталогов"
                    )
                }
                return@launch
            }

            if (sections.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        sections = emptyList(),
                        sectionRails = emptyList(),
                        items = emptyList()
                    )
                }
                return@launch
            }

            val currentId = _uiState.value.selectedSectionId
                .takeIf { id -> sections.any { it.id == id } }
                ?: sections.first().id

            _uiState.update {
                it.copy(
                    sections = sections,
                    selectedSectionId = currentId,
                    metadata = metadata
                )
            }

            val railSections = sections.take(MAX_OVERVIEW_RAILS)
            val railFilter = CatalogFilter(ageMin = _uiState.value.filter.ageMin)
            val loadedRails = coroutineScope {
                railSections.map { section ->
                    async {
                        val page = repository.getCatalog(
                            name = section.id,
                            limit = RAIL_PAGE_SIZE,
                            offset = 0,
                            filter = railFilter
                        ).getOrNull()
                        val items = page?.items.orEmpty().distinctBy { it.id }.toList()
                        if (items.isNotEmpty()) CatalogSectionRail(section, items) else null
                    }
                }.awaitAll().filterNotNull().toList()
            }

            val firstRail = loadedRails.firstOrNull()
            val featured = firstRail?.items?.firstOrNull()

            _uiState.update { cur ->
                cur.copy(
                    sectionRails = loadedRails,
                    featuredItem = featured,
                    featuredSectionTitle = firstRail?.section?.title,
                    isFeaturedFavorite = featured != null && currentFavoriteIds.contains(featured.id),
                    isLoading = if (cur.isEditorialOverview) false else cur.isLoading,
                    errorMessage = if (cur.isEditorialOverview && loadedRails.isEmpty()) {
                        "Разделы каталога не вернули элементов"
                    } else {
                        null
                    }
                )
            }

            if (featured != null) {
                loadFeaturedDetails(featured)
            }

            if (!_uiState.value.isEditorialOverview) {
                loadSectionPage(sectionId = currentId, reset = true)
            }
        }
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
        _uiState.update { it.copy(isEditorialOverview = true, errorMessage = null) }
    }

    fun selectSection(sectionId: String) {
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
        private const val MAX_OVERVIEW_RAILS = 4
    }
}
