package org.openstream.player.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openstream.player.core.model.ExternalSubtitle
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.DownloadStatus
import org.openstream.player.data.local.FavoriteFolderEntity
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.OfflineDownloadDao
import org.openstream.player.data.local.OfflineDownloadEntity
import org.openstream.player.data.local.WatchHistoryEntity
import org.openstream.player.data.offline.OfflineDownloader
import org.openstream.player.data.offline.StorageVolumeInfo
import org.openstream.player.player.PlayerExternalSubEntry
import org.openstream.player.player.PlayerLaunchRequest
import java.util.UUID

data class LibraryUiState(
    val history: List<WatchHistoryEntity> = emptyList(),
    val folders: List<FavoriteFolderEntity> = emptyList(),
    val favorites: List<FavoriteItemEntity> = emptyList(),
    val selectedFolderId: String? = null,
    val downloads: List<OfflineDownloadEntity> = emptyList(),
    val volumes: List<StorageVolumeInfo> = emptyList()
)

sealed interface LibraryEffect {
    data class OpenMovie(val movieId: String, val mediaType: String) : LibraryEffect
    data class LaunchOfflinePlayer(val request: PlayerLaunchRequest) : LibraryEffect
}

class LibraryViewModel(
    private val libraryDao: LibraryDao,
    private val downloadDao: OfflineDownloadDao,
    private val offlineDownloader: OfflineDownloader,
    private val gson: Gson = Gson()
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LibraryUiState(volumes = offlineDownloader.listStorageVolumes())
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _effects = Channel<LibraryEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(
                libraryDao.observeHistory(),
                libraryDao.observeFolders(),
                libraryDao.observeFavorites(),
                downloadDao.observeAll()
            ) { history, folders, favorites, downloads ->
                _uiState.value.copy(
                    history = history,
                    folders = folders,
                    favorites = favorites,
                    downloads = downloads,
                    volumes = offlineDownloader.listStorageVolumes()
                )
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    fun selectFolder(folderId: String?) {
        _uiState.update { it.copy(selectedFolderId = folderId) }
    }

    fun createFolder(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val id = "folder_${UUID.randomUUID().toString().take(8)}"
            libraryDao.upsertFolder(FavoriteFolderEntity(id = id, name = clean))
        }
    }

    fun deleteFolder(folderId: String) {
        if (folderId == FavoriteItemEntity.DEFAULT_FOLDER_ID) return
        viewModelScope.launch {
            libraryDao.moveFavoritesToDefault(folderId)
            libraryDao.deleteFolder(folderId)
            if (_uiState.value.selectedFolderId == folderId) {
                _uiState.update { it.copy(selectedFolderId = null) }
            }
        }
    }

    fun removeFavorite(movieId: String) {
        viewModelScope.launch { libraryDao.removeFavorite(movieId) }
    }

    fun deleteHistoryItem(movieId: String) {
        viewModelScope.launch { libraryDao.deleteHistoryItem(movieId) }
    }

    fun clearHistory() {
        viewModelScope.launch { libraryDao.clearHistory() }
    }

    fun openMovie(movieId: String, mediaType: String) {
        viewModelScope.launch { _effects.send(LibraryEffect.OpenMovie(movieId, mediaType)) }
    }

    fun playOffline(item: OfflineDownloadEntity) {
        val localPath = item.localMediaPath ?: return
        val subs = runCatching {
            val type = object : TypeToken<List<ExternalSubtitle>>() {}.type
            gson.fromJson<List<ExternalSubtitle>>(item.subtitlesJson, type).orEmpty()
        }.getOrDefault(emptyList())

        viewModelScope.launch {
            _effects.send(
                LibraryEffect.LaunchOfflinePlayer(
                    PlayerLaunchRequest(
                        movieId = item.movieId,
                        title = item.title,
                        mediaType = item.mediaType,
                        posterUrl = item.localPosterPath ?: item.posterUrl,
                        sourceType = DownloadSourceType.STREAM.name,
                        initialSeason = item.season,
                        initialEpisode = item.episode,
                        initialLocalPath = localPath,
                        externalSubtitles = subs.map {
                            PlayerExternalSubEntry(it.label, it.language, it.url, it.isDefault)
                        }
                    )
                )
            )
        }
    }

    fun retryDownload(item: OfflineDownloadEntity) {
        viewModelScope.launch {
            offlineDownloader.retry(item)
        }
    }

    fun deleteDownload(item: OfflineDownloadEntity) {
        viewModelScope.launch { offlineDownloader.remove(item) }
    }
}
