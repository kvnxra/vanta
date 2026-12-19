package org.openstream.player.ui.screens.detail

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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.EpisodeNameInfo
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.PersonCreditBrief
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamFallbackException
import org.openstream.player.core.model.StreamVoiceGrouping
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
import java.util.Locale
import java.util.UUID

@Immutable
data class SourcePickerState(
    val headerTitle: String,
    val subtitle: String? = null,
    val voices: List<StreamVoiceOption>,
    val season: Int = 0,
    val episode: Int = 0,
    val lastPlayedVoiceKey: String? = null
)

@Immutable
data class MovieDetailUiState(
    val isLoading: Boolean = true,
    val movie: MovieDetails? = null,
    val people: List<PersonCreditBrief> = emptyList(),
    val sources: VideoSourcesBundle = VideoSourcesBundle(),
    val torrents: List<TorrentEntry> = emptyList(),
    val torrentSearchQuery: String = "",
    val isSearchingTorrents: Boolean = false,
    val launchedTorrentKeys: Set<String> = emptySet(),
    val lastTorrentKey: String? = null,
    val torrServerWarning: String? = null,
    val selectedSeason: Int = 1,
    val preferredQuality: String = "",
    val lastRootVoiceKey: String? = null,
    val activeSourcePicker: SourcePickerState? = null,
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

    private var torrentSearchJob: Job? = null
    private var toggleScreenJob: Job? = null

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
            libraryDao.observeFolders()
                .map { it.toList() }
                .flowOn(Dispatchers.Default)
                .collect { folders ->
                    _uiState.update { it.copy(folders = folders) }
                }
        }
        viewModelScope.launch {
            libraryDao.observeEpisodeWatches(movieId)
                .map { list -> list.map { "${it.season}|${it.episode}" }.toSet() }
                .flowOn(Dispatchers.Default)
                .collect { keys ->
                    _uiState.update { cur -> cur.copy(watchedEpisodeKeys = keys) }
                }
        }
        viewModelScope.launch {
            libraryDao.observeProgressForMovie(movieId)
                .map { list ->
                    list.mapNotNull { p ->
                        if (p.durationMs <= 0L) null
                        else "${p.season}|${p.episode}" to (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f)
                    }.toMap()
                }
                .flowOn(Dispatchers.Default)
                .collect { map ->
                    _uiState.update { it.copy(episodeProgressRatios = map) }
                }
        }
        viewModelScope.launch {
            settingsDataStore.settingsFlow.collect { s ->
                _uiState.update {
                    it.copy(
                        hideScreenOnly = s.hideScreenOnly,
                        preferredQuality = s.preferredStreamQuality
                    )
                }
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
                val query = details.originalTitle?.takeIf { it.isNotBlank() } ?: details.title
                directTorrentAggregator.aggregate(
                    compatTorrents = rawTorrents,
                    query = query,
                    includeScreen = !settings.hideScreenOnly
                ).items.toList()
            }

            val rawSources = sourcesDeferred.await()
            val epNames = epNamesDeferred.await()
            val torrents = torrentsDeferred.await()
            val (mergedSources, people) = withContext(Dispatchers.Default) {
                normalizeAndMergeSources(rawSources, epNames) to
                    (details.directors + details.cast).distinctBy { it.id }.toList()
            }
            val initialTorrentQuery = details.originalTitle?.takeIf { it.isNotBlank() } ?: details.title
            val launchedTorrents = settingsDataStore.getLaunchedTorrentsAsync(movieId)
            val lastTorrent = settingsDataStore.getLastTorrentKeyAsync(movieId)
            val lastRootVoice = settingsDataStore.getLastVoiceKeyAsync(movieId, 0, 0)

            _uiState.update { cur ->
                cur.copy(
                    isLoading = false,
                    movie = details,
                    people = people,
                    sources = mergedSources,
                    torrents = torrents,
                    torrentSearchQuery = cur.torrentSearchQuery.ifBlank { initialTorrentQuery },
                    launchedTorrentKeys = launchedTorrents,
                    lastTorrentKey = lastTorrent,
                    lastRootVoiceKey = lastRootVoice,
                    selectedSeason = mergedSources.seasons.firstOrNull()?.season ?: 1
                )
            }
        }
    }

    private fun normalizeAndMergeSources(
        bundle: VideoSourcesBundle,
        names: List<EpisodeNameInfo>
    ): VideoSourcesBundle {
        val groupedRootVoices = StreamVoiceGrouping.groupVoices(bundle.voices)
        val nameMap = names.associateBy { "${it.season}|${it.episode}" }
        val updatedSeasons = bundle.seasons.map { s ->
            s.copy(
                episodes = s.episodes.map { ep ->
                    val info = nameMap["${ep.season}|${ep.episode}"]
                    val groupedEpVoices = StreamVoiceGrouping.groupVoices(
                        ep.voices.map { v ->
                            if (v.season == null || v.episode == null) {
                                v.copy(season = ep.season, episode = ep.episode)
                            } else {
                                v
                            }
                        }
                    )
                    ep.copy(
                        title = info?.title?.takeIf { it.isNotBlank() } ?: ep.title,
                        overview = info?.overview ?: ep.overview,
                        voices = groupedEpVoices
                    )
                }
            )
        }
        return bundle.copy(
            voices = groupedRootVoices,
            seasons = updatedSeasons
        )
    }

    fun selectSeason(season: Int) {
        _uiState.update { it.copy(selectedSeason = season) }
    }

    fun selectPreferredQuality(quality: String) {
        _uiState.update { it.copy(preferredQuality = quality) }
        viewModelScope.launch {
            settingsDataStore.setPreferredStreamQuality(quality)
        }
    }

    fun openMovieSourcePicker() {
        val state = _uiState.value
        val movie = state.movie ?: return
        if (state.sources.voices.isNotEmpty()) {
            viewModelScope.launch {
                val lastKey = settingsDataStore.getLastVoiceKeyAsync(movie.id, 0, 0)
                _uiState.update {
                    it.copy(
                        streamErrorNotice = null,
                        activeSourcePicker = SourcePickerState(
                            headerTitle = movie.title,
                            voices = state.sources.voices.toList(),
                            season = 0,
                            episode = 0,
                            lastPlayedVoiceKey = lastKey
                        )
                    )
                }
            }
            return
        }
        val activeSeason = state.sources.seasons.firstOrNull { it.season == state.selectedSeason }
            ?: state.sources.seasons.firstOrNull()
        val firstEpisode = activeSeason?.episodes?.firstOrNull()
        if (firstEpisode != null) {
            openEpisodeSourcePicker(firstEpisode)
        }
    }

    fun openEpisodeSourcePicker(episode: StreamEpisodeOption) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            val epSub = episode.title.trim().takeIf {
                it.isNotBlank() &&
                    !it.equals("Серия ${episode.episode}", ignoreCase = true) &&
                    !it.equals("${episode.episode} серия", ignoreCase = true)
            }
            val voices = withContext(Dispatchers.Default) {
                StreamVoiceGrouping.groupVoices(
                    episode.voices.map { v -> v.copy(season = episode.season, episode = episode.episode) }
                ).toList()
            }
            val lastKey = settingsDataStore.getLastVoiceKeyAsync(movie.id, episode.season, episode.episode)
            _uiState.update {
                it.copy(
                    streamErrorNotice = null,
                    activeSourcePicker = SourcePickerState(
                        headerTitle = "${movie.title} / Сезон ${episode.season} / Серия ${episode.episode}",
                        subtitle = epSub,
                        voices = voices,
                        season = episode.season,
                        episode = episode.episode,
                        lastPlayedVoiceKey = lastKey
                    )
                )
            }
        }
    }

    fun dismissSourcePicker() {
        _uiState.update { it.copy(activeSourcePicker = null) }
    }

    fun continueEpisode(episode: StreamEpisodeOption) {
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            val lastKey = settingsDataStore.getLastVoiceKeyAsync(movie.id, episode.season, episode.episode)
            val matched = if (!lastKey.isNullOrBlank()) {
                episode.voices.firstOrNull { v ->
                    voiceIdentity(v) == lastKey ||
                        v.playbackKey == lastKey ||
                        v.qualityPlaybackKeys.values.any { it == lastKey }
                }
            } else null
            val voice = matched
                ?: episode.voices.firstOrNull { !it.isLocked }
                ?: episode.voices.firstOrNull()
            if (voice == null) {
                _effects.send(MovieDetailEffect.Toast("Нет доступных озвучек для серии"))
                return@launch
            }
            playVoice(voice.copy(season = episode.season, episode = episode.episode))
        }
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

    fun onTorrentSearchQueryChange(query: String) {
        _uiState.update { it.copy(torrentSearchQuery = query) }
    }

    fun searchTorrents(overrideQuery: String? = null) {
        val movie = _uiState.value.movie ?: return
        val query = (overrideQuery ?: _uiState.value.torrentSearchQuery).trim()
            .ifBlank { movie.originalTitle?.takeIf { it.isNotBlank() } ?: movie.title }
        torrentSearchJob?.cancel()
        torrentSearchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingTorrents = true, torrentSearchQuery = query) }
            val hideScreen = _uiState.value.hideScreenOnly
            val baseTorrents = repository.searchTorrents(
                query = query,
                includeScreen = !hideScreen
            ).getOrDefault(emptyList())
            val aggregated = directTorrentAggregator.aggregate(
                compatTorrents = baseTorrents,
                query = query,
                includeScreen = !hideScreen
            ).items.toList()
            _uiState.update {
                it.copy(
                    isSearchingTorrents = false,
                    torrents = aggregated
                )
            }
        }
    }

    fun toggleHideScreenOnly(hide: Boolean) {
        toggleScreenJob?.cancel()
        toggleScreenJob = viewModelScope.launch {
            settingsDataStore.setHideScreenOnly(hide)
            val movie = _uiState.value.movie ?: return@launch
            val rawTorrents = repository.getTorrents(
                movieId = movie.id,
                type = movie.mediaType.apiValue,
                includeScreen = !hide
            ).getOrDefault(_uiState.value.torrents)
            val query = _uiState.value.torrentSearchQuery.ifBlank {
                movie.originalTitle?.takeIf { it.isNotBlank() } ?: movie.title
            }
            val aggregated = directTorrentAggregator.aggregate(
                compatTorrents = rawTorrents,
                query = query,
                includeScreen = !hide
            ).items.toList()
            _uiState.update { it.copy(torrents = aggregated) }
        }
    }

    fun onTorrentsTabOpened() {
        // Lazy TorrServer start: only check availability without launching the process on tab open.
        viewModelScope.launch {
            val warning = torrServeManager.checkLocalAvailabilityWithoutStart()
            _uiState.update { it.copy(torrServerWarning = warning) }
        }
    }

    fun playVoice(voice: StreamVoiceOption, qualityOverride: String? = null) {
        val movie = _uiState.value.movie ?: return
        val selectedQuality = (qualityOverride ?: _uiState.value.preferredQuality).takeIf { it.isNotBlank() }
        val effectivePlaybackKey = voice.playbackKeyForQuality(selectedQuality)
        val season = voice.season ?: 0
        val episode = voice.episode ?: 0

        val identity = voiceIdentity(voice)
        _uiState.update { cur ->
            cur.copy(
                lastRootVoiceKey = if (season == 0 && episode == 0) identity else cur.lastRootVoiceKey,
                activeSourcePicker = cur.activeSourcePicker?.copy(lastPlayedVoiceKey = identity)
            )
        }

        viewModelScope.launch {
            settingsDataStore.saveLastVoiceKeyAsync(movie.id, season, episode, identity)
            _uiState.update { it.copy(isResolvingStream = true, streamErrorNotice = null) }
            val res = repository.resolveStream(
                playbackKey = effectivePlaybackKey,
                qualityLabel = selectedQuality
            )
            _uiState.update { it.copy(isResolvingStream = false) }

            res.fold(
                onSuccess = { resolved ->
                    _uiState.update { it.copy(activeSourcePicker = null) }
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
                                    season = season,
                                    episode = episode,
                                    playbackKey = effectivePlaybackKey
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
                                failedPlaybackKey = effectivePlaybackKey,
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
        openEpisodeSourcePicker(episode)
    }

    fun downloadVoice(voice: StreamVoiceOption, qualityOverride: String? = null) {
        val movie = _uiState.value.movie ?: return
        val selectedQuality = (qualityOverride ?: _uiState.value.preferredQuality).takeIf { it.isNotBlank() }
        val effectivePlaybackKey = voice.playbackKeyForQuality(selectedQuality)
        viewModelScope.launch {
            offlineDownloader.enqueue(
                movieId = movie.id,
                title = movie.title,
                posterUrl = movie.posterUrl,
                mediaType = movie.mediaType.apiValue,
                season = voice.season ?: 0,
                episode = voice.episode ?: 0,
                voiceLabel = voice.label,
                playbackKey = effectivePlaybackKey,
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
            _uiState.update { it.copy(isResolvingStream = true, torrServerWarning = null) }
            val ready = withContext(Dispatchers.IO) { torrServeManager.ensureReady() }
            if (ready.isFailure) {
                val msg = ready.exceptionOrNull()?.message ?: "TorrServer недоступен"
                _uiState.update { it.copy(isResolvingStream = false, torrServerWarning = msg) }
                _effects.send(MovieDetailEffect.Toast(msg))
                return@launch
            }

            val tKey = torrent.infoHash?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
                ?: torrent.magnetOrUrl.trim()
            val updatedKeys = settingsDataStore.markTorrentLaunchedAsync(movie.id, tKey)
            _uiState.update {
                it.copy(
                    launchedTorrentKeys = updatedKeys,
                    lastTorrentKey = tKey
                )
            }

            val settings = settingsDataStore.settingsFlow.first()
            if (settings.useExternalPlayer) {
                val client = torrServeManager.client
                val addResult = client.addTorrent(torrent.magnetOrUrl, movie.title, movie.posterUrl.orEmpty())
                if (addResult.isFailure) {
                    val errMsg = addResult.exceptionOrNull()?.message ?: "Не удалось добавить торрент в TorrServer"
                    _uiState.update { it.copy(isResolvingStream = false, torrServerWarning = errMsg) }
                    _effects.send(MovieDetailEffect.Toast(errMsg))
                    return@launch
                }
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
                            year = movie.year,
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

    private fun voiceIdentity(voice: StreamVoiceOption): String {
        return "${voice.label.trim().lowercase(Locale.ROOT)}|${voice.provider.trim().lowercase(Locale.ROOT)}"
    }

    private fun findVoiceByPlaybackKey(key: String): StreamVoiceOption? {
        _uiState.value.sources.voices.firstOrNull {
            it.playbackKey == key || it.qualityPlaybackKeys.values.any { k -> k == key }
        }?.let { return it }
        _uiState.value.sources.seasons.forEach { s ->
            s.episodes.forEach { e ->
                e.voices.firstOrNull {
                    it.playbackKey == key || it.qualityPlaybackKeys.values.any { k -> k == key }
                }?.let { return it }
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
            year = movie.year,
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
