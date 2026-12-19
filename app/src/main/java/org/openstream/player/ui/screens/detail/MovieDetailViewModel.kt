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
import org.openstream.player.data.torrserver.TorrFileStat
import org.openstream.player.data.torrserver.TorrServeClient
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.player.PlayerEpisodeEntry
import org.openstream.player.player.PlayerLaunchRequest
import org.openstream.player.ui.components.StreamErrorNotice
import org.openstream.player.ui.components.TorrentFilterEngine
import kotlinx.coroutines.delay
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
data class TorrentLaunchStatus(
    val torrentKey: String,
    val stageText: String
)

@Immutable
data class TorrentFileUiItem(
    val fileId: Int,
    val path: String,
    val fileName: String,
    val lengthBytes: Long,
    val sizeLabel: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String = "",
    val containerFormat: String = ""
)

@Immutable
data class ActiveTorrentFilesState(
    val infoHash: String,
    val torrentKey: String,
    val torrentTitle: String,
    val torrentLink: String,
    val torrentVoice: String? = null,
    val torrentQuality: String? = null,
    val files: List<TorrentFileUiItem> = emptyList()
)

@Immutable
data class MovieDetailUiState(
    val isLoading: Boolean = true,
    val movie: MovieDetails? = null,
    val people: List<PersonCreditBrief> = emptyList(),
    val sources: VideoSourcesBundle = VideoSourcesBundle(),
    val episodeNames: List<EpisodeNameInfo> = emptyList(),
    val torrents: List<TorrentEntry> = emptyList(),
    val torrentSearchQuery: String = "",
    val isSearchingTorrents: Boolean = false,
    val torrentLaunchStatus: TorrentLaunchStatus? = null,
    val activeTorrentFiles: ActiveTorrentFilesState? = null,
    val launchedTorrentKeys: Set<String> = emptySet(),
    val watchedTorrentKeys: Set<String> = emptySet(),
    val lastTorrentKey: String? = null,
    val lastTorrentResumeLabel: String? = null,
    val watchedTorrentFileKeys: Set<String> = emptySet(),
    val torrentFileProgressRatios: Map<String, Float> = emptyMap(),
    val lastTorrentFileByHash: Map<String, Int> = emptyMap(),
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
    data object OpenTorrentFiles : MovieDetailEffect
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
    private var torrentLaunchJob: Job? = null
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
                .map { list ->
                    list.filter { it.infoHash.isBlank() }
                        .map { "${it.season}|${it.episode}" }
                        .toSet()
                }
                .flowOn(Dispatchers.Default)
                .collect { keys ->
                    _uiState.update { cur -> cur.copy(watchedEpisodeKeys = keys) }
                }
        }
        viewModelScope.launch {
            libraryDao.observeTorrentWatchesForMovie(movieId)
                .map { list ->
                    val fileKeys = list.map { "${it.infoHash.lowercase(Locale.ROOT)}|${it.fileId}" }.toSet()
                    val hashes = list.map { it.infoHash.lowercase(Locale.ROOT) }.toSet()
                    fileKeys to hashes
                }
                .flowOn(Dispatchers.Default)
                .collect { (fileKeys, hashes) ->
                    _uiState.update { cur ->
                        cur.copy(
                            watchedTorrentFileKeys = fileKeys,
                            watchedTorrentKeys = hashes
                        )
                    }
                }
        }
        viewModelScope.launch {
            libraryDao.observeProgressForMovie(movieId)
                .map { list ->
                    list.filter { it.infoHash.isBlank() && it.durationMs > 0L }
                        .associate { p ->
                            "${p.season}|${p.episode}" to (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f)
                        }
                }
                .flowOn(Dispatchers.Default)
                .collect { map ->
                    _uiState.update { it.copy(episodeProgressRatios = map) }
                }
        }
        viewModelScope.launch {
            libraryDao.observeTorrentProgressForMovie(movieId)
                .flowOn(Dispatchers.Default)
                .collect { list ->
                    val ratios = buildMap<String, Float> {
                        for (p in list) {
                            if (p.durationMs > 0L && p.positionMs > 0L) {
                                val hash = p.infoHash.lowercase(Locale.ROOT)
                                put("$hash|${p.fileId}", (p.positionMs.toFloat() / p.durationMs.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    val lastByHash = buildMap<String, Int> {
                        for (p in list) {
                            val hash = p.infoHash.lowercase(Locale.ROOT)
                            if (hash.isNotBlank() && p.fileId > 0 && !containsKey(hash)) {
                                put(hash, p.fileId)
                            }
                        }
                    }
                    val latest = list.firstOrNull()
                    _uiState.update { cur ->
                        val resumeLabel = latest?.let { p ->
                            when {
                                p.season > 0 && p.episode > 0 -> {
                                    val epName = cur.episodeNames
                                        .firstOrNull { it.season == p.season && it.episode == p.episode }
                                        ?.title
                                        ?.takeIf { it.isNotBlank() }
                                    if (epName != null) "С${p.season} Э${p.episode} «$epName»"
                                    else "Сезон ${p.season}, Серия ${p.episode}"
                                }
                                p.fileId > 0 -> "Файл #${p.fileId}"
                                else -> null
                            }
                        }
                        cur.copy(
                            torrentFileProgressRatios = ratios,
                            lastTorrentFileByHash = lastByHash,
                            lastTorrentResumeLabel = resumeLabel,
                            lastTorrentKey = cur.lastTorrentKey ?: latest?.infoHash?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
                        )
                    }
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
            val mergedEpisodeNames = if (epNames.isNotEmpty()) {
                epNames
            } else {
                mergedSources.seasons.flatMap { s ->
                    s.episodes.map { ep ->
                        EpisodeNameInfo(
                            season = ep.season,
                            episode = ep.episode,
                            title = ep.title,
                            overview = ep.overview
                        )
                    }
                }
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
                    episodeNames = mergedEpisodeNames,
                    torrents = torrents,
                    torrentSearchQuery = cur.torrentSearchQuery.ifBlank { initialTorrentQuery },
                    launchedTorrentKeys = launchedTorrents,
                    lastTorrentKey = lastTorrent ?: cur.lastTorrentKey,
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
        val tKey = TorrentFilterEngine.torrentKey(torrent)
        torrentLaunchJob?.cancel()
        torrentLaunchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    torrentLaunchStatus = TorrentLaunchStatus(tKey, "Запуск TorrServe..."),
                    torrServerWarning = null
                )
            }

            val ready = withContext(Dispatchers.IO) { torrServeManager.ensureReady() }
            if (ready.isFailure) {
                val msg = ready.exceptionOrNull()?.message ?: "TorrServer недоступен"
                _uiState.update { it.copy(torrentLaunchStatus = null, torrServerWarning = msg) }
                _effects.send(MovieDetailEffect.Toast(msg))
                return@launch
            }

            _uiState.update {
                it.copy(
                    torrentLaunchStatus = TorrentLaunchStatus(tKey, "Получение метаданных торрента...")
                )
            }

            val client = torrServeManager.client
            val metadataResult = withContext(Dispatchers.IO) {
                val addRes = client.addTorrentWithStats(
                    link = torrent.magnetOrUrl,
                    title = movie.title,
                    poster = movie.posterUrl.orEmpty()
                )
                if (addRes.isFailure) {
                    return@withContext Result.failure<Pair<String, List<TorrFileStat>>>(
                        addRes.exceptionOrNull() ?: IllegalStateException("Не удалось добавить торрент в TorrServer")
                    )
                }
                val added = addRes.getOrThrow()
                val resolvedHash = added.hash.ifBlank { torrent.infoHash.orEmpty() }.lowercase(Locale.ROOT)
                var videoFiles = added.files
                if (videoFiles.isEmpty()) {
                    val statLink = resolvedHash.ifBlank { torrent.magnetOrUrl }
                    for (attempt in 0 until 3) {
                        val stat = client.getStreamStat(statLink).getOrNull()
                            ?: client.getStreamStat(torrent.magnetOrUrl).getOrNull()
                        if (stat != null && stat.files.isNotEmpty()) {
                            videoFiles = TorrServeClient.filterAndSortVideoFiles(stat.files)
                            break
                        }
                        if (attempt < 2) delay(600L)
                    }
                }
                Result.success(resolvedHash to videoFiles)
            }

            val (resolvedHash, videoFiles) = metadataResult.getOrElse { err ->
                val errMsg = err.message ?: "Не удалось получить метаданные торрента"
                _uiState.update { it.copy(torrentLaunchStatus = null, torrServerWarning = errMsg) }
                _effects.send(MovieDetailEffect.Toast(errMsg))
                return@launch
            }

            if (videoFiles.isEmpty()) {
                val msg = "В раздаче не найдены видеофайлы"
                _uiState.update { it.copy(torrentLaunchStatus = null) }
                _effects.send(MovieDetailEffect.Toast(msg))
                return@launch
            }

            val updatedKeys = settingsDataStore.markTorrentLaunchedAsync(movie.id, tKey)
            _uiState.update {
                it.copy(
                    torrentLaunchStatus = null,
                    launchedTorrentKeys = updatedKeys,
                    lastTorrentKey = tKey
                )
            }

            val linkForStream = resolvedHash.ifBlank { torrent.magnetOrUrl }
            val settings = settingsDataStore.settingsFlow.first()

            if (videoFiles.size == 1) {
                val singleFile = videoFiles.first()
                val container = TorrServeClient.containerFormatFromFileName(singleFile.fileName).orEmpty()
                val streamUrl = client.buildStreamPlayUrl(linkForStream, singleFile.id)
                if (settings.useExternalPlayer) {
                    _effects.send(MovieDetailEffect.LaunchExternalPlayer(streamUrl, movie.title, emptyMap()))
                } else {
                    val parsed = TorrServeClient.parseEpisodeInfo(singleFile.path)
                    val epSeason = if (parsed.episodeNumber != null) (parsed.seasonNumber ?: 1) else 0
                    val epNum = parsed.episodeNumber ?: 0
                    val singleEntry = PlayerEpisodeEntry(
                        season = epSeason,
                        episode = epNum,
                        title = "",
                        playbackKey = torrent.magnetOrUrl,
                        torrentFileIndex = singleFile.id,
                        fileName = singleFile.fileName,
                        containerFormat = container
                    )
                    _effects.send(
                        MovieDetailEffect.LaunchInternalPlayer(
                            PlayerLaunchRequest(
                                movieId = movie.id,
                                title = movie.title,
                                year = movie.year,
                                mediaType = movie.mediaType.apiValue,
                                posterUrl = movie.posterUrl,
                                sourceType = DownloadSourceType.TORRENT.name,
                                initialSeason = epSeason,
                                initialEpisode = epNum,
                                initialTorrentLink = torrent.magnetOrUrl,
                                initialTorrentHash = resolvedHash,
                                initialTorrentFileIndex = singleFile.id,
                                initialContainerFormat = container,
                                initialVoiceLabel = torrent.voice,
                                directStreamUrl = streamUrl,
                                episodes = listOf(singleEntry)
                            )
                        )
                    )
                }
            } else {
                val nameMap = _uiState.value.episodeNames.associateBy { "${it.season}|${it.episode}" }
                val uiItems = videoFiles.map { file ->
                    val parsed = TorrServeClient.parseEpisodeInfo(file.path)
                    val lookupSeason = parsed.seasonNumber ?: 1
                    val epTitle = if (parsed.episodeNumber != null) {
                        nameMap["$lookupSeason|${parsed.episodeNumber}"]?.title.orEmpty()
                    } else {
                        ""
                    }
                    TorrentFileUiItem(
                        fileId = file.id,
                        path = file.path,
                        fileName = file.fileName,
                        lengthBytes = file.length,
                        sizeLabel = formatFileSizeBytes(file.length),
                        seasonNumber = parsed.seasonNumber,
                        episodeNumber = parsed.episodeNumber,
                        episodeTitle = epTitle,
                        containerFormat = TorrServeClient.containerFormatFromFileName(file.fileName).orEmpty()
                    )
                }
                _uiState.update {
                    it.copy(
                        activeTorrentFiles = ActiveTorrentFilesState(
                            infoHash = resolvedHash,
                            torrentKey = tKey,
                            torrentTitle = torrent.title,
                            torrentLink = torrent.magnetOrUrl,
                            torrentVoice = torrent.voice,
                            torrentQuality = torrent.quality,
                            files = uiItems
                        )
                    )
                }
                _effects.send(MovieDetailEffect.OpenTorrentFiles)
            }
        }
    }

    fun playTorrentFile(item: TorrentFileUiItem) {
        val active = _uiState.value.activeTorrentFiles ?: return
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            val linkForStream = active.infoHash.ifBlank { active.torrentLink }
            val streamUrl = torrServeManager.client.buildStreamPlayUrl(linkForStream, item.fileId)
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.useExternalPlayer) {
                val label = formatTorrentEpisodeSubtitle(item).ifBlank { item.fileName }
                _effects.send(MovieDetailEffect.LaunchExternalPlayer(streamUrl, "${movie.title} · $label", emptyMap()))
                return@launch
            }

            val episodeEntries = active.files.map { f ->
                val epSeason = if (f.episodeNumber != null) (f.seasonNumber ?: 1) else (f.seasonNumber ?: 0)
                val epNum = f.episodeNumber ?: 0
                PlayerEpisodeEntry(
                    season = epSeason,
                    episode = epNum,
                    title = f.episodeTitle,
                    playbackKey = active.torrentLink,
                    torrentFileIndex = f.fileId,
                    fileName = f.fileName,
                    containerFormat = f.containerFormat
                )
            }
            val selectedSeason = if (item.episodeNumber != null) (item.seasonNumber ?: 1) else (item.seasonNumber ?: 0)
            val selectedEp = item.episodeNumber ?: 0

            _effects.send(
                MovieDetailEffect.LaunchInternalPlayer(
                    PlayerLaunchRequest(
                        movieId = movie.id,
                        title = movie.title,
                        year = movie.year,
                        mediaType = movie.mediaType.apiValue,
                        posterUrl = movie.posterUrl,
                        sourceType = DownloadSourceType.TORRENT.name,
                        initialSeason = selectedSeason,
                        initialEpisode = selectedEp,
                        initialTorrentLink = active.torrentLink,
                        initialTorrentHash = active.infoHash,
                        initialTorrentFileIndex = item.fileId,
                        initialContainerFormat = item.containerFormat,
                        initialVoiceLabel = active.torrentVoice,
                        directStreamUrl = streamUrl,
                        episodes = episodeEntries
                    )
                )
            )
        }
    }

    fun downloadTorrentFile(item: TorrentFileUiItem) {
        val active = _uiState.value.activeTorrentFiles ?: return
        val movie = _uiState.value.movie ?: return
        viewModelScope.launch {
            val subtitle = formatTorrentEpisodeSubtitle(item)
            val downloadTitle = if (subtitle.isNotBlank()) "${movie.title} · $subtitle" else "${movie.title} · ${item.fileName}"
            val playbackKey = OfflineDownloader.buildTorrentPlaybackKey(active.torrentLink, item.fileId)
            offlineDownloader.enqueue(
                movieId = movie.id,
                title = downloadTitle,
                posterUrl = movie.posterUrl,
                mediaType = movie.mediaType.apiValue,
                season = if (item.episodeNumber != null) (item.seasonNumber ?: 1) else 0,
                episode = item.episodeNumber ?: 0,
                voiceLabel = active.torrentVoice.orEmpty(),
                playbackKey = playbackKey,
                sourceType = DownloadSourceType.TORRENT
            ).fold(
                onSuccess = { _effects.send(MovieDetailEffect.Toast("Серия добавлена в загрузки")) },
                onFailure = { _effects.send(MovieDetailEffect.Toast(it.message ?: "Ошибка загрузки")) }
            )
        }
    }

    fun cancelTorrentLaunch() {
        torrentLaunchJob?.cancel()
        torrentLaunchJob = null
        _uiState.update { it.copy(torrentLaunchStatus = null) }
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

private val RU_LOCALE = Locale.forLanguageTag("ru-RU")

fun formatFileSizeBytes(bytes: Long): String {
    if (bytes <= 0L) return ""
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        String.format(RU_LOCALE, "%.2f ГБ", gb)
    } else {
        val mb = bytes / (1024.0 * 1024.0)
        String.format(RU_LOCALE, "%.0f МБ", mb)
    }
}

fun formatTorrentEpisodeSubtitle(item: TorrentFileUiItem): String {
    val ep = item.episodeNumber
    val season = item.seasonNumber
    return when {
        ep != null -> {
            val effSeason = season ?: 1
            val base = "Сезон $effSeason, Серия $ep"
            if (item.episodeTitle.isNotBlank()) "$base «${item.episodeTitle}»" else base
        }
        season != null && season > 0 -> "Сезон $season"
        item.containerFormat.isNotBlank() -> item.containerFormat
        else -> ""
    }
}
