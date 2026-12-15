package org.openstream.player.ui.screens.detail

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
import org.openstream.player.core.model.EpisodeNameInfo
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamFallbackException
import org.openstream.player.core.model.StreamSeasonOption
import org.openstream.player.core.model.StreamVoiceOption
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.FavoriteFolderEntity
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.LibraryDao
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.offline.OfflineDownloader
import org.openstream.player.data.repository.DirectTorrentAggregator
import org.openstream.player.data.repository.MediaRepository
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.player.PlayerEpisodeEntry
import org.openstream.player.player.PlayerLaunchRequest
import org.openstream.player.ui.components.StreamErrorNotice
import java.util.UUID

data class MovieDetailUiState(
    val isLoading: Boolean = true,
    val movie: MovieDetails? = null,
    val sources: VideoSourcesBundle = VideoSourcesBundle(),
    val torrents: List<TorrentEntry> = emptyList(),
    val selectedSeason: Int = 1,
    val isFavorite: Boolean = false,
    val favoriteFolderId: String = FavoriteItemEntity.DEFAULT_FOLDER_ID,
    val folders: List<FavoriteFolderEntity> = emptyList(),
    val watchedEpisodeKeys: Set<String> = emptySet(),
    val episodeProgressRatios: Map<String, Float> = emptyMap(),
    val hideScreenOnly: Boolean = true,
    val streamErrorNotice: StreamErrorNotice? = null,
    val isResolvingStream: Boolean = false,
    val errorMessage: String? = null
)

sealed interface MovieDetailEffect {
    data class OpenPerson(val personId: String) : MovieDetailEffect
    data class OpenMovie(val movieId: String, val mediaType: String) : MovieDetailEffect
    data class OpenTrailer(val youtubeKey: String) : MovieDetailEffect
    data class LaunchInternalPlayer(val request: PlayerLaunchRequest) : MovieDetailEffect
    data class LaunchExternalPlayer(
        val url: String,
        val title: String,
        val headers: Map<String, String>
    ) : MovieDetailEffect
    data class Toast(val message: String) : MovieDetailEffect
}

class MovieDetailViewModel(
    private val movieId: String,
    private val mediaType: String,
    private val repository: MediaRepository,
    private val directTorrentAggregator: DirectTorrentAggregator,
    private val libraryDao: LibraryDao,
    private val settingsDataStore: SettingsDataStore,
    private val sessionIdProvider: SessionIdProvider,
    private val torrServeManager: TorrServeManager,
    private val offlineDownloader: OfflineDownloader
) : ViewModel() {

    private val _uiState = MutableStateFlow(MovieDetailUiState())
    val uiState: StateFlow<MovieDetailUiState> = _uiState.asStateFlow()

    private val _effects = Channel<MovieDetailEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        observeLocalState()
        loadAll()
    }

    private fun observeLocalState() {
        viewModelScope.launch {
            libraryDao.observeFavorite(movieId).collect { fav ->
                _uiState.update {
                    it.copy(
                        isFavorite = fav != null,
                        favoriteFolderId = fav?.folderId ?: FavoriteItemEntity.DEFAULT_FOLDER_ID
                    )
                }
            }
        }
        viewModelScope.launch {
            libraryDao.observeFolders().collect { folders ->
                _uiState.update { it.copy(folders = folders) }
            }
        }
        viewModelScope.launch {
            libraryDao.observeEpisodeWatches(movieId).collect { list ->
                _uiState.update { cur ->
                    cur.copy(watchedEpisodeKeys = list.map { "${it.season}|${it.episode}" }.toSet())
                }
            }
        }
        viewModelScope.launch {
            libraryDao.observeProgressForMovie(movieId).collect { list ->
                val map = list.mapNotNull { p ->
                    if (p.durationMs <= 0L) null
                    else "${p.season}|${p.episode}" to (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f)
                }.toMap()
                _uiState.update { it.copy(episodeProgressRatios = map) }
            }
        }
        viewModelScope.launch {
            settingsDataStore.settingsFlow.collect { s ->
                _uiState.update { it.copy(hideScreenOnly = s.hideScreenOnly) }
            }
        }
    }

    fun loadAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val detailsRes = repository.getMovieDetails(movieId, mediaType)
            val details = detailsRes.getOrElse { err ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = err.message ?: "Не удалось загрузить карточку")
                }
                return@launch
            }

            val isSeries = details.mediaType == MediaType.SERIES || details.seasonsCount > 0 || mediaType == "tv"
            val sourcesDeferred = async {
                repository.getVideoSources(
                    movieId = movieId,
                    type = details.mediaType.apiValue,
                    isSeries = isSeries,
                    kpId = details.kinopoiskId,
                    imdbId = details.imdbId,
                    includeAlloha = true
                ).getOrDefault(VideoSourcesBundle(isSeries = isSeries))
            }
            val epNamesDeferred = async {
                if (isSeries) repository.getEpisodeNames(movieId).getOrDefault(emptyList()) else emptyList()
            }
            val torrentsDeferred = async {
                val settings = settingsDataStore.settingsFlow.first()
                val rawTorrents = repository.getTorrents(
                    movieId = movieId,
                    type = details.mediaType.apiValue,
                    includeScreen = !settings.hideScreenOnly
                ).getOrDefault(emptyList())
                val query = details.title.ifBlank { details.originalTitle.orEmpty() }
                directTorrentAggregator.aggregate(
                    compatTorrents = rawTorrents,
                    query = query,
                    includeScreen = !settings.hideScreenOnly
                ).items
            }

            val rawSources = sourcesDeferred.await()
            val epNames = epNamesDeferred.await()
            val torrents = torrentsDeferred.await()
            val mergedSources = mergeEpisodeNames(rawSources, epNames)

            _uiState.update { cur ->
                cur.copy(
                    isLoading = false,
                    movie = details,
                    sources = mergedSources,
                    torrents = torrents,
                    selectedSeason = mergedSources.seasons.firstOrNull()?.season ?: 1
                )
            }
        }
    }

    private fun mergeEpisodeNames(
        bundle: VideoSourcesBundle,
        names: List<EpisodeNameInfo>
    ): VideoSourcesBundle {
        if (names.isEmpty() || bundle.seasons.isEmpty()) return bundle
        val nameMap = names.associateBy { "${it.season}|${it.episode}" }
        val updatedSeasons = bundle.seasons.map { s ->
            s.copy(
                episodes = s.episodes.map { ep ->
                    val info = nameMap["${ep.season}|${ep.episode}"]
                    if (info != null) {
                        ep.copy(
                            title = info.title.ifBlank { ep.title },
                            overview = info.overview ?: ep.overview
                        )
                    } else ep
                }
            )
        }
        return bundle.copy(seasons = updatedSeasons)
    }

    fun selectSeason(season: Int) {
        _uiState.update { it.copy(selectedSeason = season) }
    }

    fun toggleFavorite(folderId: String = FavoriteItemEntity.DEFAULT_FOLDER_ID) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            if (_uiState.value.isFavorite && folderId == _uiState.value.favoriteFolderId) {
                libraryDao.removeFavorite(movie.id)
            } else {
                libraryDao.upsertFavorite(
                    FavoriteItemEntity(
                        movieId = movie.id,
                        folderId = folderId,
                        mediaType = movie.mediaType.apiValue,
                        title = movie.title,
                        posterUrl = movie.posterUrl,
                        year = movie.year,
                        imdbRating = movie.imdbRating ?: movie.tmdbRating
                    )
                )
            }
        }
    }

    fun createFavoriteFolderAndSave(folderName: String) {
        val trimmed = folderName.trim()
        if (trimmed.isEmpty()) return
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            val folderId = "folder_${UUID.randomUUID().toString().take(8)}"
            libraryDao.upsertFolder(FavoriteFolderEntity(id = folderId, name = trimmed))
            libraryDao.upsertFavorite(
                FavoriteItemEntity(
                    movieId = movie.id,
                    folderId = folderId,
                    mediaType = movie.mediaType.apiValue,
                    title = movie.title,
                    posterUrl = movie.posterUrl,
                    year = movie.year,
                    imdbRating = movie.imdbRating ?: movie.tmdbRating
                )
            )
        }
    }

    fun toggleHideScreenOnly(hide: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setHideScreenOnly(hide)
            val movie = _uiState.value.movie ?: return@launch
            val rawTorrents = repository.getTorrents(
                movieId = movie.id,
                type = movie.mediaType.apiValue,
                includeScreen = !hide
            ).getOrDefault(_uiState.value.torrents)
            val query = movie.title.ifBlank { movie.originalTitle.orEmpty() }
            val aggregated = directTorrentAggregator.aggregate(
                compatTorrents = rawTorrents,
                query = query,
                includeScreen = !hide
            ).items
            _uiState.update { it.copy(torrents = aggregated) }
        }
    }

    fun playVoice(voice: StreamVoiceOption) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isResolvingStream = true, streamErrorNotice = null) }
            val res = repository.resolveStream(voice.playbackKey)
            _uiState.update { it.copy(isResolvingStream = false) }

            res.fold(
                onSuccess = { resolved ->
                    val settings = settingsDataStore.settingsFlow.first()
                    if (settings.useExternalPlayer) {
                        val url = resolved.primaryUrl()
                        if (url.isNullOrBlank()) {
                            _effects.send(MovieDetailEffect.Toast("Пустой URL потока"))
                        } else {
                            _effects.send(MovieDetailEffect.LaunchExternalPlayer(url, movie.title, resolved.headers))
                        }
                    } else {
                        _effects.send(
                            MovieDetailEffect.LaunchInternalPlayer(
                                buildStreamLaunchRequest(
                                    movie = movie,
                                    season = voice.season ?: 0,
                                    episode = voice.episode ?: 0,
                                    playbackKey = voice.playbackKey
                                )
                            )
                        )
                    }
                },
                onFailure = { err ->
                    val fallbackErr = err as? StreamFallbackException
                    _uiState.update {
                        it.copy(
                            streamErrorNotice = StreamErrorNotice(
                                message = err.message ?: "Ошибка источника ${voice.provider}",
                                failedProvider = fallbackErr?.provider ?: voice.provider,
                                canRetryWithFreshSession = fallbackErr?.canRetryWithNewSessionId
                                    ?: (voice.provider.equals("Alloha", true) || voice.provider.equals("VeoVeo", true)),
                                failedPlaybackKey = voice.playbackKey,
                                alternativeProviders = fallbackErr?.alternativeProviders.orEmpty()
                            )
                        )
                    }
                }
            )
        }
    }

    fun retryWithNewDeviceId(playbackKey: String) {
        sessionIdProvider.rotateSessionId()
        val matchingVoice = findVoiceByPlaybackKey(playbackKey)
            ?: StreamVoiceOption(label = "Повтор", playbackKey = playbackKey, provider = "Alloha")
        playVoice(matchingVoice)
    }

    fun playEpisode(episode: StreamEpisodeOption) {
        val voice = episode.voices.firstOrNull { !it.isLocked } ?: episode.voices.firstOrNull()
        if (voice == null) {
            viewModelScope.launch { _effects.send(MovieDetailEffect.Toast("Нет доступных озвучек для серии")) }
            return
        }
        playVoice(voice.copy(season = episode.season, episode = episode.episode))
    }

    fun downloadVoice(voice: StreamVoiceOption) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            offlineDownloader.enqueue(
                movieId = movie.id,
                title = movie.title,
                posterUrl = movie.posterUrl,
                mediaType = movie.mediaType.apiValue,
                season = voice.season ?: 0,
                episode = voice.episode ?: 0,
                voiceLabel = voice.label,
                playbackKey = voice.playbackKey,
                sourceType = DownloadSourceType.STREAM
            ).fold(
                onSuccess = { _effects.send(MovieDetailEffect.Toast("Добавлено в загрузки")) },
                onFailure = { _effects.send(MovieDetailEffect.Toast(it.message ?: "Ошибка загрузки")) }
            )
        }
    }

    fun downloadEpisode(episode: StreamEpisodeOption) {
        val voice = episode.voices.firstOrNull { !it.isLocked } ?: episode.voices.firstOrNull() ?: return
        downloadVoice(voice.copy(season = episode.season, episode = episode.episode))
    }

    fun downloadPrimaryOffline() {
        val sources = _uiState.value.sources
        val firstVoice = sources.voices.firstOrNull { !it.isLocked }
            ?: sources.voices.firstOrNull()
            ?: sources.seasons.firstOrNull()?.episodes?.firstOrNull()?.voices?.let { list ->
                list.firstOrNull { !it.isLocked } ?: list.firstOrNull()
            }
        if (firstVoice != null) {
            downloadVoice(firstVoice)
            return
        }
        val firstTorrent = _uiState.value.torrents.firstOrNull()
        if (firstTorrent != null) {
            downloadTorrent(firstTorrent)
            return
        }
        viewModelScope.launch { _effects.send(MovieDetailEffect.Toast("Нет доступного источника для скачивания")) }
    }

    fun playTorrent(torrent: TorrentEntry) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isResolvingStream = true) }
            val ready = torrServeManager.ensureReady()
            if (ready.isFailure) {
                _uiState.update { it.copy(isResolvingStream = false) }
                _effects.send(
                    MovieDetailEffect.Toast(ready.exceptionOrNull()?.message ?: "TorrServer недоступен")
                )
                return@launch
            }

            val settings = settingsDataStore.settingsFlow.first()
            if (settings.useExternalPlayer) {
                val client = torrServeManager.client
                client.addTorrent(torrent.magnetOrUrl, movie.title, movie.posterUrl.orEmpty())
                val stat = client.getStreamStat(torrent.magnetOrUrl).getOrNull()
                val fileId = stat?.files?.maxByOrNull { it.length }?.id ?: 1
                val streamUrl = client.buildStreamPlayUrl(torrent.magnetOrUrl, fileId)
                _uiState.update { it.copy(isResolvingStream = false) }
                _effects.send(MovieDetailEffect.LaunchExternalPlayer(streamUrl, movie.title, emptyMap()))
            } else {
                _uiState.update { it.copy(isResolvingStream = false) }
                _effects.send(
                    MovieDetailEffect.LaunchInternalPlayer(
                        PlayerLaunchRequest(
                            movieId = movie.id,
                            title = movie.title,
                            mediaType = movie.mediaType.apiValue,
                            posterUrl = movie.posterUrl,
                            sourceType = DownloadSourceType.TORRENT.name,
                            initialTorrentLink = torrent.magnetOrUrl
                        )
                    )
                )
            }
        }
    }

    fun downloadTorrent(torrent: TorrentEntry) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            offlineDownloader.enqueue(
                movieId = movie.id,
                title = "${movie.title} (${torrent.quality ?: "Torrent"})",
                posterUrl = movie.posterUrl,
                mediaType = movie.mediaType.apiValue,
                voiceLabel = torrent.voice.orEmpty(),
                playbackKey = torrent.magnetOrUrl,
                sourceType = DownloadSourceType.TORRENT
            ).fold(
                onSuccess = { _effects.send(MovieDetailEffect.Toast("Торрент добавлен в загрузки")) },
                onFailure = { _effects.send(MovieDetailEffect.Toast(it.message ?: "Ошибка загрузки")) }
            )
        }
    }

    fun openTrailer() {
        val key = _uiState.value.movie?.trailerKey ?: return
        viewModelScope.launch { _effects.send(MovieDetailEffect.OpenTrailer(key)) }
    }

    fun openPerson(personId: String) {
        viewModelScope.launch { _effects.send(MovieDetailEffect.OpenPerson(personId)) }
    }

    fun openSimilar(movieId: String, type: String) {
        viewModelScope.launch { _effects.send(MovieDetailEffect.OpenMovie(movieId, type)) }
    }

    private fun findVoiceByPlaybackKey(key: String): StreamVoiceOption? {
        _uiState.value.sources.voices.firstOrNull { it.playbackKey == key }?.let { return it }
        _uiState.value.sources.seasons.forEach { s ->
            s.episodes.forEach { e ->
                e.voices.firstOrNull { it.playbackKey == key }?.let { return it }
            }
        }
        return null
    }

    private fun buildStreamLaunchRequest(
        movie: MovieDetails,
        season: Int,
        episode: Int,
        playbackKey: String
    ): PlayerLaunchRequest {
        val episodeEntries = _uiState.value.sources.seasons.flatMap { s ->
            s.episodes.mapNotNull { ep ->
                val bestVoice = ep.voices.firstOrNull { !it.isLocked } ?: ep.voices.firstOrNull()
                bestVoice?.let {
                    PlayerEpisodeEntry(
                        season = ep.season,
                        episode = ep.episode,
                        title = ep.title,
                        playbackKey = if (ep.season == season && ep.episode == episode) playbackKey else it.playbackKey
                    )
                }
            }
        }
        return PlayerLaunchRequest(
            movieId = movie.id,
            title = movie.title,
            mediaType = movie.mediaType.apiValue,
            posterUrl = movie.posterUrl,
            sourceType = DownloadSourceType.STREAM.name,
            initialSeason = season,
            initialEpisode = episode,
            initialPlaybackKey = playbackKey,
            episodes = episodeEntries
        )
    }
}
