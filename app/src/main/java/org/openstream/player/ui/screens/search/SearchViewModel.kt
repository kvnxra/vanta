package org.openstream.player.ui.screens.search

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.PersonCreditBrief
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.SearchHistoryEntity
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.repository.MediaRepository

@Immutable
data class SearchUiState(
    val query: String = "",
    val history: List<SearchHistoryEntity> = emptyList(),
    val catalogSuggestions: List<String> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
    val rawMovies: List<CatalogItem> = emptyList(),
    val movies: List<CatalogItem> = emptyList(),
    val persons: List<PersonCreditBrief> = emptyList(),
    val metadata: CatalogMetadata = CatalogMetadata(),
    val filter: CatalogFilter = CatalogFilter(),
    val selectedMediaType: MediaType? = null,
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

sealed interface SearchEffect {
    data class OpenMovie(val movieId: String, val mediaType: String) : SearchEffect
    data class OpenPerson(val personId: String) : SearchEffect
}

class SearchViewModel(
    private val repository: MediaRepository,
    private val libraryDao: LibraryDao,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _effects = Channel<SearchEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var searchJob: Job? = null
    private var filterJob: Job? = null

    init {
        viewModelScope.launch {
            libraryDao.observeSearchHistory().collect { items ->
                _uiState.update { it.copy(history = items.toList()) }
            }
        }
        viewModelScope.launch {
            settingsDataStore.settingsFlow.collect { s ->
                _uiState.update {
                    it.copy(filter = it.filter.copy(ageMin = s.ageMinFilter))
                }
            }
        }
        loadCatalogContext()
    }

    private fun loadCatalogContext() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSuggestions = true) }
            val metadataDeferred = async { repository.getCatalogMetadata().getOrDefault(CatalogMetadata()) }
            val sections = repository.getCatalogs().getOrDefault(emptyList())
            val firstSectionId = sections.firstOrNull()?.id
            val settings = settingsDataStore.settingsFlow.first()
            val suggestions = if (!firstSectionId.isNullOrBlank()) {
                repository.getCatalog(
                    name = firstSectionId,
                    limit = 12,
                    offset = 0,
                    filter = CatalogFilter(ageMin = settings.ageMinFilter)
                ).getOrNull()?.items.orEmpty()
                    .map { it.title.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(10)
            } else {
                emptyList()
            }
            val metadata = metadataDeferred.await()
            _uiState.update {
                it.copy(
                    catalogSuggestions = suggestions,
                    metadata = metadata,
                    isLoadingSuggestions = false
                )
            }
        }
    }

    fun onQueryChange(value: String) {
        _uiState.update { cur ->
            if (value.isEmpty()) {
                cur.copy(
                    query = "",
                    hasSearched = false,
                    errorMessage = null
                )
            } else {
                cur.copy(query = value)
            }
        }
    }

    fun submitSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: _uiState.value.query).trim()
        if (q.isEmpty()) return
        searchJob?.cancel()
        filterJob?.cancel()
        _uiState.update { it.copy(query = q, isSearching = true, errorMessage = null, hasSearched = true) }

        searchJob = viewModelScope.launch {
            libraryDao.upsertSearchQuery(SearchHistoryEntity(q, System.currentTimeMillis()))
            val settings = settingsDataStore.settingsFlow.first()
            val catRes = repository.search(q, limit = 40, offset = 0, ageMin = settings.ageMinFilter)
            val curSnapshot = _uiState.value

            val (raw, filteredMovies, persons) = withContext(Dispatchers.Default) {
                val bundle = catRes.getOrNull()
                val rawList = bundle?.movies.orEmpty().distinctBy { "${it.mediaType.apiValue}_${it.id}" }.toList()
                val filteredList = applyLocalFilterAndSort(
                    rawList,
                    curSnapshot.filter,
                    curSnapshot.selectedMediaType,
                    curSnapshot.metadata
                )
                val personsList = bundle?.persons.orEmpty().distinctBy { it.id }.toList()
                Triple(rawList, filteredList, personsList)
            }

            _uiState.update { cur ->
                cur.copy(
                    isSearching = false,
                    rawMovies = raw,
                    movies = filteredMovies,
                    persons = persons,
                    errorMessage = catRes.exceptionOrNull()?.message
                )
            }
        }
    }

    fun selectMediaType(type: MediaType?) {
        _uiState.update { it.copy(selectedMediaType = type) }
        recomputeFilteredMovies()
    }

    fun applyFilter(filter: CatalogFilter) {
        _uiState.update { it.copy(filter = filter) }
        recomputeFilteredMovies()
    }

    fun resetFilter() {
        val cur = _uiState.value
        val reset = CatalogFilter(ageMin = cur.filter.ageMin)
        _uiState.update { it.copy(filter = reset, selectedMediaType = null) }
        recomputeFilteredMovies()
    }

    private fun recomputeFilteredMovies() {
        val snapshot = _uiState.value
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            val filtered = withContext(Dispatchers.Default) {
                applyLocalFilterAndSort(
                    snapshot.rawMovies,
                    snapshot.filter,
                    snapshot.selectedMediaType,
                    snapshot.metadata
                )
            }
            _uiState.update { it.copy(movies = filtered) }
        }
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch { libraryDao.deleteSearchQuery(query) }
    }

    fun clearHistory() {
        viewModelScope.launch { libraryDao.clearSearchHistory() }
    }

    fun openMovie(item: CatalogItem) {
        viewModelScope.launch { _effects.send(SearchEffect.OpenMovie(item.id, item.mediaType.apiValue)) }
    }

    fun openPerson(person: PersonCreditBrief) {
        viewModelScope.launch { _effects.send(SearchEffect.OpenPerson(person.id)) }
    }

    private fun applyLocalFilterAndSort(
        source: List<CatalogItem>,
        filter: CatalogFilter,
        typeFilter: MediaType?,
        metadata: CatalogMetadata
    ): List<CatalogItem> {
        val genreNamesById = metadata.genres.associateBy({ it.id }, { it.name.lowercase() })
        val selectedGenreNames = filter.genreIds.mapNotNull { genreNamesById[it] }.toSet()

        val filtered = source.filter { item ->
            val typeOk = typeFilter == null || item.mediaType == typeFilter
            val y = item.year
            val yearFromOk = filter.yearFrom == null || (y != null && y >= filter.yearFrom)
            val yearToOk = filter.yearTo == null || (y != null && y <= filter.yearTo)
            val rating = item.displayRating(filter.ratingSource)
            val ratingFromOk = filter.ratingFrom == null || (rating != null && rating >= filter.ratingFrom)
            val countryOk = filter.countries.isEmpty() || item.countries.isEmpty() ||
                item.countries.any { c -> filter.countries.any { it.equals(c, ignoreCase = true) } }
            val genreOk = selectedGenreNames.isEmpty() || item.genres.isEmpty() ||
                item.genres.any { g -> selectedGenreNames.contains(g.lowercase()) }
            typeOk && yearFromOk && yearToOk && ratingFromOk && countryOk && genreOk
        }

        return when (filter.sort) {
            "rating" -> filtered.sortedByDescending { it.displayRating(filter.ratingSource) ?: 0f }.toList()
            "year" -> filtered.sortedByDescending { it.year ?: 0 }.toList()
            else -> filtered.toList()
        }
    }
}
