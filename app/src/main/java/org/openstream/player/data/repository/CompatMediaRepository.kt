package org.openstream.player.data.repository

import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogPage
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.core.model.EpisodeNameInfo
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.PersonDetails
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.core.model.SearchResultBundle
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamSeasonOption
import org.openstream.player.core.model.StreamVoiceGrouping
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle
import org.openstream.player.data.network.CompatApiFactory
import org.openstream.player.data.network.CompatApiService
import org.openstream.player.data.network.CompatJsonMapper
import org.openstream.player.data.network.DohDnsResolver
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.network.MirrorSelector
import org.openstream.player.data.network.SimpleCache
import org.openstream.player.data.resolver.AllohaVeoResolver
import org.openstream.player.data.resolver.CollapsResolver
import org.openstream.player.data.resolver.StreamResolver

class CompatMediaRepository(
    private val dnsResolver: DohDnsResolver,
    private val mirrorSelector: MirrorSelector,
    private val sessionIdProvider: SessionIdProvider,
    private val streamResolver: StreamResolver,
    private val collapsResolver: CollapsResolver,
    private val extendedTorrentsProvider: () -> Boolean = { true }
) : MediaRepository {

    private val mapper = CompatJsonMapper(mirrorSelector)
    private val apiMutex = Mutex()

    @Volatile
    private var apiBaseUrl: String = mirrorSelector.defaultApiBase()

    @Volatile
    private var apiService: CompatApiService? = null

    private val catalogsCache = SimpleCache<String, List<CatalogSection>>(ttlMs = 3_600_000L)
    private val metadataCache = SimpleCache<String, CatalogMetadata>(ttlMs = 86_400_000L)
    private val catalogPageCache = SimpleCache<String, CatalogPage>(ttlMs = 600_000L)
    private val movieCache = SimpleCache<String, MovieDetails>(ttlMs = 900_000L)
    private val episodeNamesCache = SimpleCache<String, List<EpisodeNameInfo>>(ttlMs = 3_600_000L)
    private val videoSourcesCache = SimpleCache<String, VideoSourcesBundle>(ttlMs = 600_000L)
    private val movieSourcesCache = SimpleCache<String, VideoSourcesBundle>(ttlMs = 900_000L)
    private val personCache = SimpleCache<String, PersonDetails>(ttlMs = 3_600_000L)
    private val screenOnlyCache = SimpleCache<String, Set<String>>(ttlMs = 1_800_000L)
    private val prefetchSemaphore = Semaphore(2)

    private suspend fun ensureApi(): CompatApiService {
        apiService?.let { return it }
        return apiMutex.withLock {
            apiService?.let { return@withLock it }
            val resolved = runCatching {
                withTimeout(ATTEMPT_TIMEOUT_MS) { mirrorSelector.resolveRemoteApiBase() }
            }.getOrDefault(mirrorSelector.defaultApiBase())
            apiBaseUrl = resolved
            CompatApiFactory.create(resolved, dnsResolver, mirrorSelector).also {
                apiService = it
            }
        }
    }

    private suspend fun rotateMirrorAndRecreateApi(failedHost: String?): CompatApiService {
        return apiMutex.withLock {
            mirrorSelector.switchToNextMirror(failedHost)
            val nextBase = mirrorSelector.defaultApiBase()
            apiBaseUrl = nextBase
            CompatApiFactory.create(nextBase, dnsResolver, mirrorSelector).also {
                apiService = it
            }
        }
    }

    private suspend fun <T> withMirrorRetry(block: suspend (CompatApiService) -> T): T {
        val maxAttempts = MirrorSelector.CATALOG_MIRRORS.size.coerceAtLeast(1)
        var currentApi = ensureApi()
        var lastError: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            val activeHost = mirrorSelector.activeCatalogHost()
            try {
                return withTimeout(ATTEMPT_TIMEOUT_MS) {
                    block(currentApi)
                }
            } catch (e: CancellationException) {
                if (e is kotlinx.coroutines.TimeoutCancellationException) {
                    lastError = e
                    if (attempt < maxAttempts - 1) {
                        currentApi = rotateMirrorAndRecreateApi(activeHost)
                        continue
                    }
                }
                throw e
            } catch (t: Throwable) {
                lastError = t
                if (attempt < maxAttempts - 1 && mirrorSelector.isResetOrTimeoutError(t)) {
                    currentApi = rotateMirrorAndRecreateApi(activeHost)
                    continue
                }
                throw t
            }
        }
        throw lastError ?: IllegalStateException("Все зеркала недоступны")
    }

    private inline fun <T> safeRunCatching(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun activeApiBase(): String = apiBaseUrl

    suspend fun resolveApiBase(): String {
        ensureApi()
        return apiBaseUrl
    }

    fun applyNetworkSettings(
        preferredMirror: String?,
        dohMode: DohMode,
        clearCatalogCache: Boolean = true
    ) {
        dnsResolver.mode = dohMode
        mirrorSelector.setPinnedMirror(preferredMirror)
        apiBaseUrl = mirrorSelector.defaultApiBase()
        apiService = null
        if (clearCatalogCache) {
            catalogPageCache.clear()
            catalogsCache.clear()
            metadataCache.clear()
        }
    }

    fun refreshApiClient() {
        apiBaseUrl = mirrorSelector.defaultApiBase()
        apiService = null
        catalogPageCache.clear()
        catalogsCache.clear()
    }

    override suspend fun getCatalogs(): Result<List<CatalogSection>> = safeRunCatching {
        catalogsCache.getOrPut("catalogs", keep = { it.isNotEmpty() }) {
            val raw = withMirrorRetry { it.getCatalogs() }
            mapper.parseCatalogs(raw)
        }
    }

    suspend fun prefetchCatalogs(sections: List<CatalogSection>) = coroutineScope {
        sections.take(4).forEach { section ->
            async {
                prefetchSemaphore.withPermit {
                    runCatching { getCatalog(section.id, limit = 24, offset = 0) }
                }
            }
        }
    }

    override suspend fun getCatalog(
        name: String,
        limit: Int,
        offset: Int,
        filter: CatalogFilter
    ): Result<CatalogPage> = safeRunCatching {
        val key = "$name|$limit|$offset|$filter"
        catalogPageCache.getOrPut(key, keep = { it.items.isNotEmpty() }) {
            val raw = withMirrorRetry { api ->
                api.getCatalog(
                    name = name,
                    limit = limit,
                    offset = offset,
                    sort = filter.sort,
                    yearFrom = filter.yearFrom,
                    yearTo = filter.yearTo,
                    ratingFrom = filter.ratingFrom,
                    ratingTo = filter.ratingTo,
                    countries = filter.countries.takeIf { it.isNotEmpty() }?.joinToString(","),
                    countriesExclude = filter.countriesExclude.takeIf { it.isNotEmpty() }?.joinToString(","),
                    genreIds = filter.genreIds.takeIf { it.isNotEmpty() }?.joinToString(","),
                    ageMin = filter.ageMin,
                    ratingSource = filter.ratingSource
                )
            }
            mapper.parseCatalogPage(raw, limit)
        }
    }

    override suspend fun getCatalogMetadata(): Result<CatalogMetadata> = safeRunCatching {
        metadataCache.getOrPut("metadata", keep = { it.genres.isNotEmpty() || it.countries.isNotEmpty() }) {
            mapper.parseMetadata(withMirrorRetry { it.getMetadata() })
        }
    }

    override suspend fun search(
        query: String,
        limit: Int,
        offset: Int,
        ageMin: Int?
    ): Result<SearchResultBundle> = safeRunCatching {
        val raw = withMirrorRetry { it.search(q = query, limit = limit, offset = offset, ageMin = ageMin) }
        mapper.parseSearchResults(raw)
    }

    override suspend fun searchTorrents(
        query: String,
        sort: String?,
        includeScreen: Boolean
    ): Result<List<TorrentEntry>> = safeRunCatching {
        val raw = withMirrorRetry { api ->
            api.searchTorrents(
                q = query,
                sort = sort,
                quality = null,
                includeScreen = if (includeScreen) 1 else 0,
                premium = if (extendedTorrentsProvider()) true else null,
                deviceId = sessionIdProvider.currentSessionId()
            )
        }
        mapper.parseTorrents(raw).let { list ->
            if (includeScreen) list else list.filterNot { it.isScreen }
        }
    }

    override suspend fun getMovieDetails(
        id: String,
        type: String?,
        countView: Int
    ): Result<MovieDetails> = safeRunCatching {
        val key = "$id|${type.orEmpty()}"
        movieCache.getOrPut(key) {
            val raw = withMirrorRetry { it.getMovie(id = id, type = type, countView = countView) }
            val embeddedSources = mapper.parseMovieVideoSources(raw)
            if (embeddedSources.voices.isNotEmpty() || embeddedSources.seasons.isNotEmpty()) {
                movieSourcesCache.put(key, embeddedSources)
            }
            mapper.parseMovieDetails(raw, id)
        }
    }

    override suspend fun getEpisodeNames(id: String): Result<List<EpisodeNameInfo>> = safeRunCatching {
        episodeNamesCache.getOrPut(id) {
            mapper.parseEpisodeNames(withMirrorRetry { it.getEpisodeNames(id) })
        }
    }

    override suspend fun getVideoSources(
        movieId: String,
        type: String?,
        isSeries: Boolean,
        kpId: String?,
        imdbId: String?,
        includeAlloha: Boolean
    ): Result<VideoSourcesBundle> = safeRunCatching {
        val cacheKey = "$movieId|${type.orEmpty()}|$isSeries|${kpId.orEmpty()}|${imdbId.orEmpty()}|$includeAlloha"
        videoSourcesCache.getOrPut(cacheKey) {
            coroutineScope {
                val movieKey = "$movieId|${type.orEmpty()}"
                val movieSourcesDeferred = async {
                    movieSourcesCache.getIfValid(movieKey) ?: runCatching {
                        val rawMovie = withMirrorRetry { it.getMovie(id = movieId, type = type, countView = 0) }
                        mapper.parseMovieVideoSources(rawMovie).also { parsed ->
                            if (parsed.voices.isNotEmpty() || parsed.seasons.isNotEmpty()) {
                                movieSourcesCache.put(movieKey, parsed)
                            }
                        }
                    }.getOrNull()
                }
                val baseDeferred = async {
                    runCatching {
                        val rawVs = withMirrorRetry { it.getVideoSources() }
                        mapper.parseVideoSources(rawVs)
                    }.getOrNull()
                }
                val allohaDeferred = if (includeAlloha) {
                    async {
                        runCatching {
                            fetchAllohaCatalogBundle(movieId = movieId, type = type, recheck = false)
                        }.getOrNull()
                    }
                } else {
                    null
                }
                val collapsDeferred = async {
                    val lookupId = kpId?.takeIf { it.isNotBlank() } ?: imdbId?.takeIf { it.isNotBlank() }
                    if (lookupId != null) {
                        withContext(Dispatchers.IO) {
                            runCatching { collapsResolver.catalog(lookupId, isSeries) }.getOrNull()
                        }
                    } else {
                        null
                    }
                }

                mergeBundles(
                    listOfNotNull(
                        movieSourcesDeferred.await(),
                        baseDeferred.await(),
                        allohaDeferred?.await(),
                        collapsDeferred.await()
                    ),
                    isSeries = isSeries
                )
            }
        }
    }

    private fun mergeBundles(bundles: List<VideoSourcesBundle>, isSeries: Boolean): VideoSourcesBundle {
        if (bundles.isEmpty()) return VideoSourcesBundle(isSeries = isSeries)
        val mergedVoices = StreamVoiceGrouping.groupVoices(bundles.flatMap { it.voices })
        val seasonMap = linkedMapOf<Int, MutableMap<Int, StreamEpisodeOption>>()

        for (bundle in bundles) {
            for (season in bundle.seasons) {
                val epMap = seasonMap.getOrPut(season.season) { linkedMapOf() }
                for (ep in season.episodes) {
                    val existing = epMap[ep.episode]
                    if (existing == null) {
                        epMap[ep.episode] = ep.copy(voices = StreamVoiceGrouping.groupVoices(ep.voices))
                    } else {
                        epMap[ep.episode] = existing.copy(
                            title = existing.title.ifBlank { ep.title },
                            overview = existing.overview ?: ep.overview,
                            voices = StreamVoiceGrouping.groupVoices(existing.voices + ep.voices)
                        )
                    }
                }
            }
        }

        val mergedSeasons = seasonMap.keys.sorted().map { sNum ->
            val eps = seasonMap[sNum].orEmpty().values.sortedBy { it.episode }
            StreamSeasonOption(
                season = sNum,
                title = "Сезон $sNum",
                episodes = eps
            )
        }

        return VideoSourcesBundle(
            voices = mergedVoices,
            seasons = mergedSeasons,
            isSeries = isSeries || mergedSeasons.isNotEmpty(),
            hasLockedAlloha = bundles.any { it.hasLockedAlloha },
            kpId = bundles.firstNotNullOfOrNull { it.kpId }
        )
    }

    suspend fun fetchAllohaCatalogBundle(
        movieId: String,
        type: String?,
        preview: Int? = null,
        recheck: Boolean = false
    ): VideoSourcesBundle? {
        for (attempt in 0..AllohaVeoResolver.MAX_429_RETRIES) {
            val resp = withMirrorRetry { api ->
                api.getAllohaCatalog(
                    id = movieId,
                    type = type,
                    deviceId = sessionIdProvider.currentSessionId(),
                    preview = preview,
                    recheck = if (recheck) "1" else null
                )
            }
            if (resp.code() == 429) {
                val errBody = runCatching { resp.errorBody()?.string() }.getOrNull().orEmpty()
                val limit = runCatching {
                    JsonParser.parseString(errBody).asJsonObject.get("limit")?.asInt
                }.getOrNull()
                sessionIdProvider.recordLimit(limit)
                if (attempt < AllohaVeoResolver.MAX_429_RETRIES) {
                    sessionIdProvider.rotateSessionId()
                    delay(200L)
                    continue
                }
                return null
            }
            if (resp.isSuccessful) {
                return resp.body()?.let { mapper.parseAllohaCatalog(it) }
            }
            return null
        }
        return null
    }

    override suspend fun getTorrents(
        movieId: String,
        type: String?,
        sort: String?,
        quality: String?,
        includeScreen: Boolean
    ): Result<List<TorrentEntry>> = safeRunCatching {
        val raw = withMirrorRetry { api ->
            api.getTorrents(
                id = movieId,
                type = type,
                sort = sort,
                quality = quality,
                includeScreen = if (includeScreen) 1 else 0,
                premium = if (extendedTorrentsProvider()) true else null,
                deviceId = sessionIdProvider.currentSessionId()
            )
        }
        val list = mapper.parseTorrents(raw)
        if (includeScreen) list else list.filterNot { it.isScreen }
    }

    suspend fun getScreenOnlyIds(): Set<String> {
        return runCatching {
            screenOnlyCache.getOrPut("screen_only") {
                mapper.parseScreenOnlyIds(withMirrorRetry { it.getScreenOnly() })
            }
        }.getOrDefault(emptySet())
    }

    override suspend fun getPerson(personId: String): Result<PersonDetails> = safeRunCatching {
        personCache.getOrPut(personId) {
            coroutineScope {
                val personDeferred = async { withMirrorRetry { it.getPerson(personId) } }
                val creditsDeferred = async {
                    runCatching { withMirrorRetry { it.getPersonCredits(personId) } }.getOrNull()
                }
                mapper.parsePerson(personDeferred.await(), creditsDeferred.await())
            }
        }
    }

    override suspend fun resolveStream(
        playbackKey: String,
        forceRefresh: Boolean,
        qualityLabel: String?,
        staleLink: Boolean
    ): Result<ResolvedStream> = safeRunCatching {
        ensureApi()
        val maxAttempts = MirrorSelector.CATALOG_MIRRORS.size.coerceAtLeast(1)
        var lastErr: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            val activeHost = mirrorSelector.activeCatalogHost()
            try {
                return@safeRunCatching withTimeout(ATTEMPT_TIMEOUT_MS * 2) {
                    streamResolver.resolve(
                        apiBase = apiBaseUrl,
                        playbackKey = playbackKey,
                        forceRefresh = forceRefresh,
                        qualityLabel = qualityLabel,
                        staleLink = staleLink
                    )
                }
            } catch (ce: CancellationException) {
                if (ce is kotlinx.coroutines.TimeoutCancellationException) {
                    lastErr = ce
                    if (attempt < maxAttempts - 1) {
                        rotateMirrorAndRecreateApi(activeHost)
                        continue
                    }
                }
                throw ce
            } catch (t: Throwable) {
                lastErr = t
                if (attempt < maxAttempts - 1 && mirrorSelector.isResetOrTimeoutError(t)) {
                    rotateMirrorAndRecreateApi(activeHost)
                    continue
                }
                throw t
            }
        }
        throw lastErr ?: IllegalStateException("Поток недоступен")
    }

    companion object {
        private const val ATTEMPT_TIMEOUT_MS = 4000L
    }
}
