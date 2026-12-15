package org.openstream.player.ui.screens.inspector

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.core.model.StreamFallbackException
import org.openstream.player.core.model.StreamVoiceOption
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.network.AllohaKeyParser
import org.openstream.player.data.repository.CompatMediaRepository
import org.openstream.player.data.repository.DirectTorrentAggregator
import org.openstream.player.data.repository.MediaRepository
import org.openstream.player.data.resolver.AllohaVeoResolver
import org.openstream.player.data.resolver.CdnVideoHubResolver
import org.openstream.player.data.resolver.CollapsResolver
import org.openstream.player.data.resolver.HdvbResolver
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.player.PlayerExternalSubEntry
import org.openstream.player.player.PlayerLaunchRequest

enum class InspectorParserType(val title: String) {
    AUTO("Авто"),
    ALLOHA("Alloha"),
    VEOVEO("VeoVeo"),
    COLLAPS("Collaps"),
    HDVB("HDVB"),
    CDN_VIDEO_HUB("CdnVideoHub"),
    TORRENTS("Torrents")
}

data class SourceInspectorUiState(
    val movieIdInput: String = "",
    val mediaTypeInput: String = "movie",
    val movieTitle: String = "",
    val playbackKeyInput: String = "",
    val torrentQueryInput: String = "",
    val selectedParser: InspectorParserType = InspectorParserType.AUTO,
    val currentDeviceId: String = "",
    val lastLimit: Int? = null,
    val extendedTorrentsEnabled: Boolean = true,
    val hideScreenOnly: Boolean = true,
    val indexerUrlInput: String = "",
    val indexerApiKeyInput: String = "",
    val isLoadingContext: Boolean = false,
    val isTesting: Boolean = false,
    val loadedVoices: List<StreamVoiceOption> = emptyList(),
    val httpStatusSummary: String? = null,
    val catalogStatusSummary: String? = null,
    val resolvedStream: ResolvedStream? = null,
    val alternativeProviders: List<String> = emptyList(),
    val torrents: List<TorrentEntry> = emptyList(),
    val torrentStatusSummary: String? = null,
    val errorMessage: String? = null
)

sealed interface SourceInspectorEffect {
    data class LaunchPlayer(val request: PlayerLaunchRequest) : SourceInspectorEffect
    data class CopyUrl(val url: String) : SourceInspectorEffect
    data class Toast(val message: String) : SourceInspectorEffect
}

class SourceInspectorViewModel(
    initialMovieId: String? = null,
    initialMediaType: String = "movie",
    initialTitle: String? = null,
    private val settingsDataStore: SettingsDataStore,
    private val sessionIdProvider: SessionIdProvider,
    private val compatRepository: CompatMediaRepository,
    private val mediaRepository: MediaRepository,
    private val allohaVeoResolver: AllohaVeoResolver,
    private val collapsResolver: CollapsResolver,
    private val hdvbResolver: HdvbResolver,
    private val cdnVideoHubResolver: CdnVideoHubResolver,
    private val directTorrentAggregator: DirectTorrentAggregator,
    private val torrServeManager: TorrServeManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SourceInspectorUiState(
            movieIdInput = initialMovieId.orEmpty(),
            mediaTypeInput = initialMediaType.ifBlank { "movie" },
            movieTitle = initialTitle.orEmpty(),
            torrentQueryInput = initialTitle.orEmpty(),
            currentDeviceId = sessionIdProvider.currentSessionId(),
            lastLimit = sessionIdProvider.lastReportedLimit()
        )
    )
    val uiState: StateFlow<SourceInspectorUiState> = _uiState.asStateFlow()

    private val _effects = Channel<SourceInspectorEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private var indexerInputsInitialized = false

    init {
        viewModelScope.launch {
            settingsDataStore.settingsFlow.collect { settings ->
                _uiState.update { cur ->
                    val shouldFillIndexer = !indexerInputsInitialized
                    if (shouldFillIndexer) indexerInputsInitialized = true
                    cur.copy(
                        extendedTorrentsEnabled = settings.extendedTorrentsEnabled,
                        hideScreenOnly = settings.hideScreenOnly,
                        indexerUrlInput = if (shouldFillIndexer) settings.torznabUrl else cur.indexerUrlInput,
                        indexerApiKeyInput = if (shouldFillIndexer) settings.torznabApiKey else cur.indexerApiKeyInput
                    )
                }
            }
        }
        if (!initialMovieId.isNullOrBlank()) {
            loadMovieContext(recheckAlloha = false)
        }
    }

    fun onMovieIdChange(value: String) {
        _uiState.update { it.copy(movieIdInput = value) }
    }

    fun onMediaTypeChange(value: String) {
        _uiState.update { it.copy(mediaTypeInput = value) }
    }

    fun onPlaybackKeyChange(value: String) {
        _uiState.update { it.copy(playbackKeyInput = value) }
    }

    fun onTorrentQueryChange(value: String) {
        _uiState.update { it.copy(torrentQueryInput = value) }
    }

    fun onSelectParser(parser: InspectorParserType) {
        _uiState.update { it.copy(selectedParser = parser) }
    }

    fun onIndexerUrlChange(value: String) {
        _uiState.update { it.copy(indexerUrlInput = value) }
    }

    fun onIndexerApiKeyChange(value: String) {
        _uiState.update { it.copy(indexerApiKeyInput = value) }
    }

    fun rotateDeviceIdNow() {
        val next = sessionIdProvider.rotateSessionId()
        _uiState.update {
            it.copy(
                currentDeviceId = next,
                lastLimit = sessionIdProvider.lastReportedLimit()
            )
        }
        viewModelScope.launch {
            _effects.send(SourceInspectorEffect.Toast("Новый X-Device-Id сгенерирован"))
        }
    }

    fun setExtendedTorrentsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setExtendedTorrentsEnabled(enabled)
        }
    }

    fun setHideScreenOnly(hide: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setHideScreenOnly(hide)
        }
    }

    fun saveIndexerSettings() {
        val state = _uiState.value
        viewModelScope.launch {
            settingsDataStore.setBackupIndexerConfig(state.indexerUrlInput, state.indexerApiKeyInput)
            _effects.send(SourceInspectorEffect.Toast("URL резервного индексатора сохранён"))
        }
    }

    fun selectVoiceAndInspect(voice: StreamVoiceOption) {
        val parser = when {
            voice.provider.equals("Alloha", ignoreCase = true) || AllohaKeyParser.isAllohaKey(voice.playbackKey) ->
                InspectorParserType.ALLOHA
            voice.provider.equals("VeoVeo", ignoreCase = true) || voice.playbackKey.startsWith("veo:") ->
                InspectorParserType.VEOVEO
            voice.provider.equals("Collaps", ignoreCase = true) || voice.playbackKey.startsWith("collaps|") ->
                InspectorParserType.COLLAPS
            voice.provider.equals("HDVB", ignoreCase = true) ||
                voice.playbackKey.startsWith("hdvb|") || voice.playbackKey.startsWith("hdvb:") ->
                InspectorParserType.HDVB
            else -> InspectorParserType.CDN_VIDEO_HUB
        }
        _uiState.update {
            it.copy(
                playbackKeyInput = voice.playbackKey,
                selectedParser = parser
            )
        }
        runManualTest(forceRefresh = false)
    }

    fun loadMovieContext(recheckAlloha: Boolean = false) {
        val movieId = _uiState.value.movieIdInput.trim()
        val mediaType = _uiState.value.mediaTypeInput.trim().ifBlank { "movie" }
        if (movieId.isEmpty()) {
            viewModelScope.launch {
                _effects.send(SourceInspectorEffect.Toast("Укажите ID фильма для загрузки источников"))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingContext = true, errorMessage = null) }

            val detailsDeferred = async { mediaRepository.getMovieDetails(movieId, mediaType).getOrNull() }
            val catalogRespDeferred = if (recheckAlloha) {
                async {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val apiBase = compatRepository.resolveApiBase()
                            allohaVeoResolver.fetchAllohaCatalog(
                                apiBase = apiBase,
                                movieId = movieId,
                                type = mediaType,
                                recheckCache = true
                            )
                        }.getOrNull()
                    }
                }
            } else null

            val details = detailsDeferred.await()
            val catalogResp = catalogRespDeferred?.await()
            val isSeries = details?.mediaType?.apiValue == "tv" ||
                (details?.seasonsCount ?: 0) > 0 ||
                mediaType.equals("tv", ignoreCase = true)

            val sources = mediaRepository.getVideoSources(
                movieId = movieId,
                type = details?.mediaType?.apiValue ?: mediaType,
                isSeries = isSeries,
                kpId = details?.kinopoiskId,
                imdbId = details?.imdbId,
                includeAlloha = true
            ).getOrDefault(VideoSourcesBundle(isSeries = isSeries))

            val allVoices = buildList {
                addAll(sources.voices)
                sources.seasons.firstOrNull()?.episodes?.firstOrNull()?.voices?.let { addAll(it) }
            }.distinctBy { it.playbackKey }

            val query = details?.title?.takeIf { it.isNotBlank() }
                ?: _uiState.value.torrentQueryInput
            val rawTorrents = mediaRepository.getTorrents(
                movieId = movieId,
                type = details?.mediaType?.apiValue ?: mediaType,
                includeScreen = !_uiState.value.hideScreenOnly
            ).getOrDefault(emptyList())
            val aggregated = directTorrentAggregator.aggregate(
                compatTorrents = rawTorrents,
                query = query,
                includeScreen = !_uiState.value.hideScreenOnly
            )

            _uiState.update { cur ->
                val catSummary = catalogResp?.let {
                    "alloha/catalog: HTTP ${it.statusCode} (повторов 429: ${it.retryCount}${it.reportedLimit?.let { l -> ", limit=$l" } ?: ""})"
                } ?: cur.catalogStatusSummary
                cur.copy(
                    isLoadingContext = false,
                    movieTitle = details?.title ?: cur.movieTitle,
                    torrentQueryInput = cur.torrentQueryInput.ifBlank { details?.title.orEmpty() },
                    loadedVoices = allVoices,
                    playbackKeyInput = cur.playbackKeyInput.ifBlank { allVoices.firstOrNull()?.playbackKey.orEmpty() },
                    torrents = aggregated.items,
                    torrentStatusSummary = formatTorrentSummary(aggregated.compatCount, aggregated.indexerCount, aggregated.indexerStatusCode, aggregated.indexerError),
                    catalogStatusSummary = catSummary,
                    currentDeviceId = sessionIdProvider.currentSessionId(),
                    lastLimit = sessionIdProvider.lastReportedLimit()
                )
            }
        }
    }

    fun runManualTest(forceRefresh: Boolean = true) {
        val state = _uiState.value
        val rawKey = state.playbackKeyInput.trim()
        val movieId = state.movieIdInput.trim()
        val query = state.torrentQueryInput.trim().ifBlank { state.movieTitle.trim() }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTesting = true,
                    errorMessage = null,
                    alternativeProviders = emptyList()
                )
            }

            if (state.selectedParser == InspectorParserType.TORRENTS || rawKey.isBlank()) {
                val baseTorrents = when {
                    movieId.isNotBlank() -> mediaRepository.getTorrents(
                        movieId = movieId,
                        type = state.mediaTypeInput,
                        includeScreen = !state.hideScreenOnly
                    ).getOrDefault(emptyList())
                    query.isNotBlank() -> mediaRepository.searchTorrents(
                        query = query,
                        includeScreen = !state.hideScreenOnly
                    ).getOrDefault(emptyList())
                    else -> emptyList()
                }
                val agg = directTorrentAggregator.aggregate(
                    compatTorrents = baseTorrents,
                    query = query,
                    includeScreen = !state.hideScreenOnly
                )
                _uiState.update {
                    it.copy(
                        isTesting = false,
                        torrents = agg.items,
                        torrentStatusSummary = formatTorrentSummary(
                            agg.compatCount,
                            agg.indexerCount,
                            agg.indexerStatusCode,
                            agg.indexerError
                        ),
                        httpStatusSummary = if (rawKey.isBlank() && state.selectedParser != InspectorParserType.TORRENTS) {
                            "Ключ потока пуст — выполнена проверка торрентов"
                        } else {
                            agg.indexerStatusCode?.let { code -> "Индексатор: HTTP $code" } ?: "Раздачи загружены"
                        },
                        currentDeviceId = sessionIdProvider.currentSessionId(),
                        lastLimit = sessionIdProvider.lastReportedLimit()
                    )
                }
                return@launch
            }

            val effectiveKey = normalizeKeyForParser(rawKey, state.selectedParser)
            val streamOutcome = withContext(Dispatchers.IO) {
                runCatching {
                    val apiBase = compatRepository.resolveApiBase()
                    when {
                        state.selectedParser == InspectorParserType.ALLOHA ||
                            (state.selectedParser == InspectorParserType.AUTO && AllohaKeyParser.isAllohaKey(effectiveKey)) -> {
                            val diag = allohaVeoResolver.resolveAllohaWithDiagnostics(
                                apiBase = apiBase,
                                payload = effectiveKey,
                                forceRefresh = forceRefresh,
                                staleLink = forceRefresh
                            )
                            Triple(
                                diag.stream,
                                "HTTP ${diag.httpStatusCode} (повторов 429: ${diag.retryCount}${if (diag.fromCache) ", кэш" else ""})",
                                emptyList<String>()
                            )
                        }
                        state.selectedParser == InspectorParserType.VEOVEO ||
                            effectiveKey.startsWith("veo:", ignoreCase = true) -> {
                            val stream = allohaVeoResolver.resolveVeoveo(
                                apiBase = apiBase,
                                payload = effectiveKey.removePrefix("veo:").trim()
                            )
                            Triple(stream, "HTTP ${stream.httpStatusCode ?: 200}", emptyList())
                        }
                        state.selectedParser == InspectorParserType.COLLAPS ||
                            effectiveKey.startsWith("collaps|", ignoreCase = true) -> {
                            val stream = collapsResolver.resolveFromKey(
                                payload = effectiveKey.removePrefix("collaps|").trim(),
                                forceRefresh = forceRefresh
                            )
                            Triple(stream, "HTTP 200 (Collaps)", emptyList())
                        }
                        state.selectedParser == InspectorParserType.HDVB ||
                            effectiveKey.startsWith("hdvb|", ignoreCase = true) ||
                            effectiveKey.startsWith("hdvb:", ignoreCase = true) -> {
                            val payload = effectiveKey.removePrefix("hdvb|").removePrefix("hdvb:").trim()
                            val stream = hdvbResolver.resolveFromKey(payload)
                            Triple(stream, "HTTP 200 (HDVB)", emptyList())
                        }
                        else -> {
                            val stream = cdnVideoHubResolver.resolve(
                                vkId = effectiveKey,
                                apiBase = apiBase,
                                forceRefresh = forceRefresh
                            )
                            Triple(stream, "HTTP 200 (CdnVideoHub)", emptyList())
                        }
                    }
                }
            }

            val torrentAgg = if (query.isNotBlank() || movieId.isNotBlank()) {
                val baseTorrents = if (movieId.isNotBlank()) {
                    mediaRepository.getTorrents(movieId, state.mediaTypeInput, includeScreen = !state.hideScreenOnly)
                        .getOrDefault(emptyList())
                } else {
                    mediaRepository.searchTorrents(query, includeScreen = !state.hideScreenOnly)
                        .getOrDefault(emptyList())
                }
                directTorrentAggregator.aggregate(
                    compatTorrents = baseTorrents,
                    query = query,
                    includeScreen = !state.hideScreenOnly
                )
            } else null

            streamOutcome.fold(
                onSuccess = { (stream, statusText, _) ->
                    _uiState.update { cur ->
                        cur.copy(
                            isTesting = false,
                            resolvedStream = stream,
                            httpStatusSummary = statusText,
                            errorMessage = null,
                            alternativeProviders = emptyList(),
                            torrents = torrentAgg?.items ?: cur.torrents,
                            torrentStatusSummary = torrentAgg?.let {
                                formatTorrentSummary(it.compatCount, it.indexerCount, it.indexerStatusCode, it.indexerError)
                            } ?: cur.torrentStatusSummary,
                            currentDeviceId = sessionIdProvider.currentSessionId(),
                            lastLimit = sessionIdProvider.lastReportedLimit()
                        )
                    }
                },
                onFailure = { err ->
                    val fallback = err as? StreamFallbackException
                    val statusText = buildString {
                        append("HTTP ${fallback?.httpStatusCode ?: "ERR"}")
                        fallback?.dailyLimit?.let { append(" • limit=$it") }
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            isTesting = false,
                            resolvedStream = null,
                            httpStatusSummary = statusText,
                            errorMessage = err.message ?: "Ошибка парсинга потока",
                            alternativeProviders = fallback?.alternativeProviders
                                ?: StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS,
                            torrents = torrentAgg?.items ?: cur.torrents,
                            torrentStatusSummary = torrentAgg?.let {
                                formatTorrentSummary(it.compatCount, it.indexerCount, it.indexerStatusCode, it.indexerError)
                            } ?: cur.torrentStatusSummary,
                            currentDeviceId = sessionIdProvider.currentSessionId(),
                            lastLimit = sessionIdProvider.lastReportedLimit()
                        )
                    }
                }
            )
        }
    }

    fun playStreamUrl(url: String, label: String) {
        val state = _uiState.value
        val resolved = state.resolvedStream
        val subs = resolved?.subtitles.orEmpty().map {
            PlayerExternalSubEntry(
                label = it.label,
                language = it.language,
                url = it.url,
                isDefault = it.isDefault
            )
        }
        val title = state.movieTitle.ifBlank { "Инспектор: $label" }
        viewModelScope.launch {
            _effects.send(
                SourceInspectorEffect.LaunchPlayer(
                    PlayerLaunchRequest(
                        movieId = state.movieIdInput.ifBlank { "inspector_${url.hashCode()}" },
                        title = title,
                        mediaType = state.mediaTypeInput,
                        sourceType = DownloadSourceType.STREAM.name,
                        initialPlaybackKey = state.playbackKeyInput,
                        externalSubtitles = subs,
                        directStreamUrl = url,
                        directReserveUrl = resolved?.reserveUrl,
                        directIpHint = resolved?.ipHint,
                        directHeaders = resolved?.headers.orEmpty()
                    )
                )
            )
        }
    }

    fun playTorrent(torrent: TorrentEntry) {
        val state = _uiState.value
        viewModelScope.launch {
            val ready = torrServeManager.ensureReady()
            if (ready.isFailure) {
                _effects.send(
                    SourceInspectorEffect.Toast(ready.exceptionOrNull()?.message ?: "TorrServer недоступен")
                )
                return@launch
            }
            _effects.send(
                SourceInspectorEffect.LaunchPlayer(
                    PlayerLaunchRequest(
                        movieId = state.movieIdInput.ifBlank { "torr_${torrent.magnetOrUrl.hashCode()}" },
                        title = torrent.title,
                        mediaType = state.mediaTypeInput,
                        sourceType = DownloadSourceType.TORRENT.name,
                        initialTorrentLink = torrent.magnetOrUrl
                    )
                )
            )
        }
    }

    fun copyUrl(url: String) {
        viewModelScope.launch {
            _effects.send(SourceInspectorEffect.CopyUrl(url))
        }
    }

    private fun normalizeKeyForParser(rawKey: String, parser: InspectorParserType): String {
        return when (parser) {
            InspectorParserType.ALLOHA -> if (AllohaKeyParser.isAllohaKey(rawKey)) rawKey else "alloha|$rawKey"
            InspectorParserType.VEOVEO -> if (rawKey.startsWith("veo:", ignoreCase = true)) rawKey else "veo:$rawKey"
            InspectorParserType.COLLAPS -> if (rawKey.startsWith("collaps|", ignoreCase = true)) rawKey else "collaps|$rawKey"
            InspectorParserType.HDVB -> if (rawKey.startsWith("hdvb|", ignoreCase = true) || rawKey.startsWith("hdvb:", ignoreCase = true)) rawKey else "hdvb|$rawKey"
            else -> rawKey
        }
    }

    private fun formatTorrentSummary(
        compatCount: Int,
        indexerCount: Int,
        statusCode: Int?,
        error: String?
    ): String = buildString {
        append("Compat: $compatCount • Индексатор: $indexerCount")
        statusCode?.let { append(" (HTTP $it)") }
        error?.let { append(" • $it") }
    }
}
