package org.openstream.player.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.PersonCreditBrief
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.SearchHistoryEntity
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.offline.OfflineDownloader
import org.openstream.player.data.repository.MediaRepository
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.player.PlayerLaunchRequest

data class SearchUiState(
    val query: String = "",
    val history: List<SearchHistoryEntity> = emptyList(),
    val movies: List<CatalogItem> = emptyList(),
    val persons: List<PersonCreditBrief> = emptyList(),
    val torrents: List<TorrentEntry> = emptyList(),
    val hideScreenOnly: Boolean = true,
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null
)

sealed interface SearchEffect {
    data class OpenMovie(val movieId: String, val mediaType: String) : SearchEffect
    data class OpenPerson(val personId: String) : SearchEffect
    data class LaunchPlayer(val request: PlayerLaunchRequest) : SearchEffect
    data class Toast(val message: String) : SearchEffect
}

class SearchViewModel(
    private val repository: MediaRepository,
    private val libraryDao: LibraryDao,
    private val settingsDataStore: SettingsDataStore,
    private val torrServeManager: TorrServeManager,
    private val offlineDownloader: OfflineDownloader
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val _effects = Channel<SearchEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            libraryDao.observeSearchHistory().collect { items ->
                _uiState.update { it.copy(history = items) }
            }
        }
        viewModelScope.launch {
            settingsDataStore.settingsFlow.collect { s ->
                _uiState.update { it.copy(hideScreenOnly = s.hideScreenOnly) }
            }
        }
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun submitSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: _uiState.value.query).trim()
        if (q.isEmpty()) return
        _uiState.update { it.copy(query = q, isSearching = true, errorMessage = null, hasSearched = true) }

        viewModelScope.launch {
            libraryDao.upsertSearchQuery(SearchHistoryEntity(q, System.currentTimeMillis()))
            val settings = settingsDataStore.settingsFlow.first()
            val catalogDeferred = async {
                repository.search(q, limit = 40, offset = 0, ageMin = settings.ageMinFilter)
            }
            val torrentDeferred = async {
                repository.searchTorrents(q, includeScreen = !settings.hideScreenOnly)
            }

            val catRes = catalogDeferred.await()
            val torrRes = torrentDeferred.await()

            _uiState.update { cur ->
                val bundle = catRes.getOrNull()
                cur.copy(
                    isSearching = false,
                    movies = bundle?.movies.orEmpty(),
                    persons = bundle?.persons.orEmpty(),
                    torrents = torrRes.getOrDefault(emptyList()),
                    errorMessage = catRes.exceptionOrNull()?.message
                )
            }
        }
    }

    fun deleteHistoryItem(query: String) {
        viewModelScope.launch { libraryDao.deleteSearchQuery(query) }
    }

    fun clearHistory() {
        viewModelScope.launch { libraryDao.clearSearchHistory() }
    }

    fun toggleHideScreenOnly(hide: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setHideScreenOnly(hide)
            if (_uiState.value.hasSearched) submitSearch()
        }
    }

    fun openMovie(item: CatalogItem) {
        viewModelScope.launch { _effects.send(SearchEffect.OpenMovie(item.id, item.mediaType.apiValue)) }
    }

    fun openPerson(person: PersonCreditBrief) {
        viewModelScope.launch { _effects.send(SearchEffect.OpenPerson(person.id)) }
    }

    fun playTorrent(torrent: TorrentEntry) {
        viewModelScope.launch {
            val ready = torrServeManager.ensureReady()
            if (ready.isFailure) {
                _effects.send(SearchEffect.Toast(ready.exceptionOrNull()?.message ?: "TorrServer недоступен"))
                return@launch
            }
            val id = torrent.magnetOrUrl.hashCode().toUInt().toString(16)
            _effects.send(
                SearchEffect.LaunchPlayer(
                    PlayerLaunchRequest(
                        movieId = "torr_$id",
                        title = torrent.title,
                        sourceType = DownloadSourceType.TORRENT.name,
                        initialTorrentLink = torrent.magnetOrUrl
                    )
                )
            )
        }
    }

    fun downloadTorrent(torrent: TorrentEntry) {
        viewModelScope.launch {
            val id = "torr_${torrent.magnetOrUrl.hashCode().toUInt().toString(16)}"
            offlineDownloader.enqueue(
                movieId = id,
                title = torrent.title,
                posterUrl = null,
                mediaType = "movie",
                playbackKey = torrent.magnetOrUrl,
                sourceType = DownloadSourceType.TORRENT
            ).fold(
                onSuccess = { _effects.send(SearchEffect.Toast("Добавлено в загрузки")) },
                onFailure = { _effects.send(SearchEffect.Toast(it.message ?: "Ошибка постановки в очередь")) }
            )
        }
    }
}
