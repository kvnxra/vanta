package org.openstream.player.ui.screens.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.ExternalSubtitle
import org.openstream.player.core.model.MediaType
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.DownloadStatus
import org.openstream.player.data.local.FavoriteFolderEntity
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.OfflineDownloadDao
import org.openstream.player.data.local.OfflineDownloadEntity
import org.openstream.player.data.local.WatchHistoryEntity
import org.openstream.player.data.offline.OfflineDownloader
import org.openstream.player.player.PlayerExternalSubEntry
import org.openstream.player.player.PlayerLaunchRequest
import java.util.Locale
import java.util.UUID

enum class LibrarySortMode(val label: String) {
    RECENT("Недавние"),
    TITLE("По названию"),
    RATING("По рейтингу"),
    YEAR("По году")
}

enum class LibraryMediaFilter(val label: String) {
    ALL("Все"),
    MOVIE("Фильмы"),
    SERIES("Сериалы")
}

enum class DownloadStatusFilter(val label: String) {
    ALL("Все"),
    ACTIVE("Активные"),
    COMPLETED("Скачанные"),
    FAILED("С ошибкой")
}

@Immutable
data class StorageVolumeUi(
    val label: String,
    val freeBytes: Long
)

@Immutable
data class LibraryUiState(
    val history: List<WatchHistoryEntity> = emptyList(),
    val shownHistory: List<WatchHistoryEntity> = emptyList(),
    val folders: List<FavoriteFolderEntity> = emptyList(),
    val favorites: List<FavoriteItemEntity> = emptyList(),
    val shownFavorites: List<FavoriteItemEntity> = emptyList(),
    val folderCounts: Map<String, Int> = emptyMap(),
    val selectedFolderId: String? = null,
    val sortMode: LibrarySortMode = LibrarySortMode.RECENT,
    val mediaFilter: LibraryMediaFilter = LibraryMediaFilter.ALL,
    val downloadFilter: DownloadStatusFilter = DownloadStatusFilter.ALL,
    val downloads: List<OfflineDownloadEntity> = emptyList(),
    val shownDownloads: List<OfflineDownloadEntity> = emptyList(),
    val volumes: List<StorageVolumeUi> = emptyList(),
    val volumesSummary: String = ""
)

sealed interface LibraryEffect {
    data class OpenMovie(val movieId: String, val mediaType: String) : LibraryEffect
    data class LaunchOfflinePlayer(val request: PlayerLaunchRequest) : LibraryEffect
}

private data class LibraryFilterParams(
    val selectedFolderId: String? = null,
    val sortMode: LibrarySortMode = LibrarySortMode.RECENT,
    val mediaFilter: LibraryMediaFilter = LibraryMediaFilter.ALL,
    val downloadFilter: DownloadStatusFilter = DownloadStatusFilter.ALL
)

class LibraryViewModel(
    private val libraryDao: LibraryDao,
    private val downloadDao: OfflineDownloadDao,
    private val offlineDownloader: OfflineDownloader,
    private val gson: Gson = Gson()
) : ViewModel() {

    private val filterParams = MutableStateFlow(LibraryFilterParams())
    private val volumesFlow = MutableStateFlow<List<StorageVolumeUi>>(emptyList())

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _effects = Channel<LibraryEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        refreshStorageVolumes()
        viewModelScope.launch {
            val dataFlow = combine(
                libraryDao.observeHistory(),
                libraryDao.observeFolders(),
                libraryDao.observeFavorites(),
                downloadDao.observeAll()
            ) { history, folders, favorites, downloads ->
                LibraryRawSnapshot(history, folders, favorites, downloads)
            }
            combine(dataFlow, filterParams, volumesFlow) { raw, filters, volumes ->
                val historyList = raw.history.toList()
                val foldersList = raw.folders.toList()
                val favoritesList = raw.favorites.toList()
                val downloadsList = raw.downloads.toList()

                val shownHistory = historyList
                    .filter { matchesMediaFilter(it.mediaType, filters.mediaFilter) }
                    .let { filtered ->
                        when (filters.sortMode) {
                            LibrarySortMode.RECENT -> filtered.sortedByDescending { it.watchedAt }
                            LibrarySortMode.TITLE -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
                            LibrarySortMode.RATING -> filtered.sortedByDescending { it.imdbRating ?: 0f }
                            LibrarySortMode.YEAR -> filtered.sortedByDescending { it.year ?: 0 }
                        }
                    }
                    .toList()

                val folderCounts = favoritesList.groupingBy { it.folderId }.eachCount()

                val shownFavorites = favoritesList
                    .filter { fav ->
                        (filters.selectedFolderId == null || fav.folderId == filters.selectedFolderId) &&
                            matchesMediaFilter(fav.mediaType, filters.mediaFilter)
                    }
                    .let { filtered ->
                        when (filters.sortMode) {
                            LibrarySortMode.RECENT -> filtered.sortedByDescending { it.addedAt }
                            LibrarySortMode.TITLE -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
                            LibrarySortMode.RATING -> filtered.sortedByDescending { it.imdbRating ?: 0f }
                            LibrarySortMode.YEAR -> filtered.sortedByDescending { it.year ?: 0 }
                        }
                    }
                    .toList()

                val shownDownloads = downloadsList
                    .filter { matchesDownloadFilter(it.status, filters.downloadFilter) }
                    .toList()

                val volumesSummary = volumes.joinToString(" · ") { v ->
                    val gb = v.freeBytes / (1024.0 * 1024.0 * 1024.0)
                    String.format(RU_LOCALE, "%s: %.1f ГБ свободно", v.label, gb)
                }

                LibraryUiState(
                    history = historyList,
                    shownHistory = shownHistory,
                    folders = foldersList,
                    favorites = favoritesList,
                    shownFavorites = shownFavorites,
                    folderCounts = folderCounts,
                    selectedFolderId = filters.selectedFolderId,
                    sortMode = filters.sortMode,
                    mediaFilter = filters.mediaFilter,
                    downloadFilter = filters.downloadFilter,
                    downloads = downloadsList,
                    shownDownloads = shownDownloads,
                    volumes = volumes.toList(),
                    volumesSummary = volumesSummary
                )
            }
                .flowOn(Dispatchers.Default)
                .collect { next ->
                    _uiState.value = next
                }
        }
    }

    private fun refreshStorageVolumes() {
        viewModelScope.launch {
            val vols = offlineDownloader.listStorageVolumesAsync()
                .map { StorageVolumeUi(label = it.label, freeBytes = it.freeBytes) }
                .toList()
            volumesFlow.value = vols
        }
    }

    fun selectFolder(folderId: String?) {
        filterParams.update { it.copy(selectedFolderId = folderId) }
    }

    fun selectSortMode(mode: LibrarySortMode) {
        filterParams.update { it.copy(sortMode = mode) }
    }

    fun selectMediaFilter(filter: LibraryMediaFilter) {
        filterParams.update { it.copy(mediaFilter = filter) }
    }

    fun selectDownloadFilter(filter: DownloadStatusFilter) {
        filterParams.update { it.copy(downloadFilter = filter) }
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
            if (filterParams.value.selectedFolderId == folderId) {
                filterParams.update { it.copy(selectedFolderId = null) }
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
        viewModelScope.launch {
            val subs = withContext(Dispatchers.Default) {
                runCatching {
                    val type = object : TypeToken<List<ExternalSubtitle>>() {}.type
                    gson.fromJson<List<ExternalSubtitle>>(item.subtitlesJson, type).orEmpty()
                }.getOrDefault(emptyList())
                    .map { PlayerExternalSubEntry(it.label, it.language, it.url, it.isDefault) }
                    .toList()
            }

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
                        externalSubtitles = subs
                    )
                )
            )
        }
    }

    fun retryDownload(item: OfflineDownloadEntity) {
        viewModelScope.launch {
            offlineDownloader.retry(item)
            refreshStorageVolumes()
        }
    }

    fun deleteDownload(item: OfflineDownloadEntity) {
        viewModelScope.launch {
            offlineDownloader.remove(item)
            refreshStorageVolumes()
        }
    }

    private data class LibraryRawSnapshot(
        val history: List<WatchHistoryEntity>,
        val folders: List<FavoriteFolderEntity>,
        val favorites: List<FavoriteItemEntity>,
        val downloads: List<OfflineDownloadEntity>
    )

    companion object {
        private val RU_LOCALE = Locale.forLanguageTag("ru-RU")

        fun matchesMediaFilter(rawMediaType: String, filter: LibraryMediaFilter): Boolean {
            if (filter == LibraryMediaFilter.ALL) return true
            val parsed = MediaType.fromRaw(rawMediaType)
            return when (filter) {
                LibraryMediaFilter.MOVIE -> parsed == MediaType.MOVIE || parsed == MediaType.CARTOON
                LibraryMediaFilter.SERIES -> parsed == MediaType.SERIES || parsed == MediaType.ANIME
                LibraryMediaFilter.ALL -> true
            }
        }

        fun matchesDownloadFilter(status: String, filter: DownloadStatusFilter): Boolean {
            return when (filter) {
                DownloadStatusFilter.ALL -> true
                DownloadStatusFilter.ACTIVE -> status == DownloadStatus.QUEUED.name ||
                    status == DownloadStatus.DOWNLOADING.name ||
                    status == DownloadStatus.PAUSED.name
                DownloadStatusFilter.COMPLETED -> status == DownloadStatus.COMPLETED.name
                DownloadStatusFilter.FAILED -> status == DownloadStatus.FAILED.name
            }
        }
    }
}
