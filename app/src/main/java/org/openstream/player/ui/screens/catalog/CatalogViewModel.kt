package org.openstream.player.ui.screens.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.data.local.SettingsDataStore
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

data class CatalogUiState(
    val sections: List<CatalogSection> = emptyList(),
    val selectedSectionId: String = "",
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
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(CatalogUiState())
    val uiState: StateFlow<CatalogUiState> = _uiState.asStateFlow()

    private val _effects = Channel<CatalogEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var loadJob: Job? = null
    private var lastNetworkConfig: Pair<String?, DohMode>? = null

    init {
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
                _uiState.update { it.copy(isLoading = false, sections = emptyList(), items = emptyList()) }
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
            launch { runCatching { compatRepository.prefetchCatalogs(sections) } }
            loadSectionPage(sectionId = currentId, reset = true)
        }
    }

    fun selectSection(sectionId: String) {
        if (sectionId == _uiState.value.selectedSectionId && _uiState.value.items.isNotEmpty()) return
        _uiState.update { it.copy(selectedSectionId = sectionId) }
        viewModelScope.launch { loadSectionPage(sectionId, reset = true) }
    }

    fun applyFilter(filter: CatalogFilter) {
        _uiState.update { it.copy(filter = filter) }
        viewModelScope.launch {
            loadSectionPage(_uiState.value.selectedSectionId, reset = true)
        }
    }

    fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore) return
        viewModelScope.launch {
            loadSectionPage(state.selectedSectionId, reset = false)
        }
    }

    fun onMovieClick(item: CatalogItem) {
        viewModelScope.launch {
            _effects.send(CatalogEffect.OpenMovie(item.id, item.mediaType.apiValue))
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
                    val merged = if (reset) page.items else (cur.items + page.items).distinctBy { it.id }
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

    companion object {
        private const val PAGE_SIZE = 48
    }
}
