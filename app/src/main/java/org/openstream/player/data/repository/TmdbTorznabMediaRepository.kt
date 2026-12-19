package org.openstream.player.data.repository

import android.util.Xml
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogPage
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.core.model.EpisodeNameInfo
import org.openstream.player.core.model.GenreInfo
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.PersonCreditBrief
import org.openstream.player.core.model.PersonDetails
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.core.model.SearchResultBundle
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle
import org.openstream.player.data.network.TmdbApiService
import org.openstream.player.data.resolver.CollapsResolver
import org.openstream.player.data.resolver.StreamResolver
import org.xmlpull.v1.XmlPullParser
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.StringReader

class TmdbTorznabMediaRepository(
    private val httpClient: OkHttpClient,
    private val streamResolver: StreamResolver,
    private val collapsResolver: CollapsResolver,
    private val tmdbApiKeyProvider: () -> String,
    private val torznabUrlProvider: () -> String,
    private val torznabApiKeyProvider: () -> String
) : MediaRepository {

    private val tmdbApi: TmdbApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(httpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TmdbApiService::class.java)
    }

    override suspend fun getCatalogs(): Result<List<CatalogSection>> = Result.success(
        listOf(
            CatalogSection("trending", "В тренде", "all"),
            CatalogSection("movies", "Фильмы", "movie"),
            CatalogSection("series", "Сериалы", "tv")
        )
    )

    override suspend fun getCatalog(
        name: String,
        limit: Int,
        offset: Int,
        filter: CatalogFilter
    ): Result<CatalogPage> = runCatching {
        val key = tmdbApiKeyProvider().trim()
        require(key.isNotEmpty()) { "Укажите TMDB API ключ в Настройках для режима TMDB + Torznab" }
        val page = (offset / 20) + 1
        val sort = when (filter.sort) {
            "rating" -> "vote_average.desc"
            "year" -> "primary_release_date.desc"
            else -> "popularity.desc"
        }
        val dateGte = filter.yearFrom?.let { "$it-01-01" }
        val dateLte = filter.yearTo?.let { "$it-12-31" }
        val genres = filter.genreIds.takeIf { it.isNotEmpty() }?.joinToString(",")

        val raw = when (name) {
            "movies" -> tmdbApi.discoverMovies(key, page = page, sortBy = sort, dateGte = dateGte, dateLte = dateLte, ratingGte = filter.ratingFrom, genres = genres)
            "series" -> tmdbApi.discoverTv(key, page = page, sortBy = sort, dateGte = dateGte, dateLte = dateLte, ratingGte = filter.ratingFrom, genres = genres)
            else -> tmdbApi.getTrending(key, page = page)
        }
        parseTmdbPage(raw, defaultType = if (name == "series") MediaType.SERIES else MediaType.MOVIE)
    }

    override suspend fun getCatalogMetadata(): Result<CatalogMetadata> = runCatching {
        val key = tmdbApiKeyProvider().trim()
        if (key.isEmpty()) return@runCatching CatalogMetadata()
        val raw = tmdbApi.getMovieGenres(key)
        val genres = raw.asJsonObject.getAsJsonArray("genres")?.mapNotNull { el ->
            val o = el.asJsonObject
            GenreInfo(o.get("id").asInt, o.get("name").asString)
        }.orEmpty()
        CatalogMetadata(genres = genres)
    }

    override suspend fun search(
        query: String,
        limit: Int,
        offset: Int,
        ageMin: Int?
    ): Result<SearchResultBundle> = runCatching {
        val key = tmdbApiKeyProvider().trim()
        require(key.isNotEmpty()) { "Укажите TMDB API ключ в Настройках" }
        val raw = tmdbApi.searchMulti(key, query, page = (offset / 20) + 1)
        val arr = raw.asJsonObject.getAsJsonArray("results")
        val movies = mutableListOf<CatalogItem>()
        val persons = mutableListOf<PersonCreditBrief>()
        arr?.forEach { el ->
            val o = el.asJsonObject
            val mt = o.str("media_type")
            if (mt == "person") {
                val id = o.get("id")?.asString ?: return@forEach
                val name = o.str("name") ?: return@forEach
                persons.add(PersonCreditBrief(id, name, photoUrl = tmdbImage(o.str("profile_path"), "w185")))
            } else {
                parseTmdbItem(o, MediaType.fromRaw(mt))?.let { movies.add(it) }
            }
        }
        SearchResultBundle(movies = movies.toList(), persons = persons.toList())
    }

    override suspend fun searchTorrents(
        query: String,
        sort: String?,
        includeScreen: Boolean
    ): Result<List<TorrentEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = torznabUrlProvider().trim()
            if (base.isEmpty()) return@runCatching emptyList()
            val url = base.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("t", "search")
                ?.addQueryParameter("q", query)
                ?.apply {
                    val apiKey = torznabApiKeyProvider().trim()
                    if (apiKey.isNotEmpty()) addQueryParameter("apikey", apiKey)
                }
                ?.build() ?: error("Неверный URL Torznab")

            val xml = httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) error("Torznab HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            parseTorznabXml(xml).let { list ->
                if (includeScreen) list else list.filterNot { it.isScreen }
            }
        }
    }

    override suspend fun getMovieDetails(id: String, type: String?, countView: Int): Result<MovieDetails> = runCatching {
        val key = tmdbApiKeyProvider().trim()
        require(key.isNotEmpty()) { "Укажите TMDB API ключ в Настройках" }
        val isTv = MediaType.fromRaw(type) == MediaType.SERIES
        val raw = if (isTv) tmdbApi.getTvDetails(id, key) else tmdbApi.getMovieDetails(id, key)
        val obj = raw.asJsonObject
        val imdbId = obj.getAsJsonObject("external_ids")?.str("imdb_id") ?: obj.str("imdb_id")
        val credits = obj.getAsJsonObject("credits")
        val cast = credits?.getAsJsonArray("cast")?.take(20)?.mapNotNull { c ->
            val co = c.asJsonObject
            PersonCreditBrief(
                id = co.get("id")?.asString ?: return@mapNotNull null,
                name = co.str("name") ?: return@mapNotNull null,
                character = co.str("character"),
                photoUrl = tmdbImage(co.str("profile_path"), "w185")
            )
        }.orEmpty()
        val trailer = obj.getAsJsonObject("videos")?.getAsJsonArray("results")
            ?.firstOrNull { it.asJsonObject.str("site") == "YouTube" }
            ?.asJsonObject?.str("key")

        MovieDetails(
            id = id,
            title = obj.str("title", "name") ?: id,
            originalTitle = obj.str("original_title", "original_name"),
            overview = obj.str("overview"),
            posterUrl = tmdbImage(obj.str("poster_path"), "w500"),
            backdropUrl = tmdbImage(obj.str("backdrop_path"), "w780"),
            year = (obj.str("release_date", "first_air_date"))?.take(4)?.toIntOrNull(),
            runtimeMinutes = obj.get("runtime")?.takeIf { it.isJsonPrimitive }?.asInt,
            mediaType = if (isTv) MediaType.SERIES else MediaType.MOVIE,
            tmdbRating = obj.get("vote_average")?.takeIf { it.isJsonPrimitive }?.asFloat,
            genres = obj.getAsJsonArray("genres")?.mapNotNull { it.asJsonObject.str("name") }.orEmpty(),
            trailerKey = trailer,
            imdbId = imdbId,
            cast = cast,
            seasonsCount = obj.get("number_of_seasons")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        )
    }

    override suspend fun getEpisodeNames(id: String): Result<List<EpisodeNameInfo>> = runCatching {
        val key = tmdbApiKeyProvider().trim()
        if (key.isEmpty()) return@runCatching emptyList()
        val season1 = tmdbApi.getTvSeason(id, 1, key).asJsonObject
        season1.getAsJsonArray("episodes")?.mapNotNull { el ->
            val eo = el.asJsonObject
            EpisodeNameInfo(
                season = 1,
                episode = eo.get("episode_number")?.asInt ?: return@mapNotNull null,
                title = eo.str("name") ?: "",
                overview = eo.str("overview")
            )
        }.orEmpty()
    }

    override suspend fun getVideoSources(
        movieId: String,
        type: String?,
        isSeries: Boolean,
        kpId: String?,
        imdbId: String?,
        includeAlloha: Boolean
    ): Result<VideoSourcesBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val id = kpId ?: imdbId ?: return@runCatching VideoSourcesBundle(isSeries = isSeries)
            collapsResolver.catalog(id, isSeries) ?: VideoSourcesBundle(isSeries = isSeries)
        }
    }

    override suspend fun getTorrents(
        movieId: String,
        type: String?,
        sort: String?,
        quality: String?,
        includeScreen: Boolean
    ): Result<List<TorrentEntry>> {
        val title = getMovieDetails(movieId, type).getOrNull()?.title ?: return Result.success(emptyList())
        return searchTorrents(title, sort, includeScreen)
    }

    override suspend fun getPerson(personId: String): Result<PersonDetails> = runCatching {
        val key = tmdbApiKeyProvider().trim()
        require(key.isNotEmpty()) { "Укажите TMDB API ключ в Настройках" }
        val o = tmdbApi.getPersonDetails(personId, key).asJsonObject
        val credits = o.getAsJsonObject("combined_credits")?.getAsJsonArray("cast")
            ?.mapNotNull { parseTmdbItem(it.asJsonObject, MediaType.MOVIE) }
            .orEmpty()
        PersonDetails(
            id = personId,
            name = o.str("name") ?: personId,
            biography = o.str("biography"),
            birthday = o.str("birthday"),
            deathday = o.str("deathday"),
            placeOfBirth = o.str("place_of_birth"),
            photoUrl = tmdbImage(o.str("profile_path"), "w500"),
            knownFor = o.str("known_for_department"),
            credits = credits
        )
    }

    override suspend fun resolveStream(
        playbackKey: String,
        forceRefresh: Boolean,
        qualityLabel: String?,
        staleLink: Boolean
    ): Result<ResolvedStream> = runCatching {
        streamResolver.resolve("", playbackKey, forceRefresh, qualityLabel, staleLink)
    }

    private fun parseTmdbPage(root: JsonElement, defaultType: MediaType): CatalogPage {
        val o = root.asJsonObject
        val arr = o.getAsJsonArray("results")
        val items = arr?.mapNotNull { parseTmdbItem(it.asJsonObject, defaultType) }.orEmpty()
        val page = o.get("page")?.asInt ?: 1
        val totalPages = o.get("total_pages")?.asInt ?: 1
        val total = o.get("total_results")?.asInt ?: items.size
        return CatalogPage(items = items, total = total, hasMore = page < totalPages)
    }

    private fun parseTmdbItem(o: JsonObject, fallbackType: MediaType): CatalogItem? {
        val id = o.get("id")?.asString ?: return null
        val title = o.str("title", "name") ?: return null
        val mediaType = o.str("media_type")?.let { MediaType.fromRaw(it) } ?: fallbackType
        return CatalogItem(
            id = id,
            title = title,
            originalTitle = o.str("original_title", "original_name"),
            mediaType = mediaType,
            year = o.str("release_date", "first_air_date")?.take(4)?.toIntOrNull(),
            posterUrl = tmdbImage(o.str("poster_path"), "w342"),
            tmdbRating = o.get("vote_average")?.takeIf { it.isJsonPrimitive }?.asFloat?.takeIf { it > 0f }
        )
    }

    private fun parseTorznabXml(xml: String): List<TorrentEntry> {
        val entries = mutableListOf<TorrentEntry>()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))

        var event = parser.eventType
        var inItem = false
        var title = ""
        var link = ""
        var magnet: String? = null
        var sizeBytes = 0L
        var seeders = 0
        var peers = 0
        var tracker: String? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "item" -> {
                            inItem = true
                            title = ""
                            link = ""
                            magnet = null
                            sizeBytes = 0L
                            seeders = 0
                            peers = 0
                            tracker = null
                        }
                        "title" -> if (inItem) title = parser.nextText().trim()
                        "link" -> if (inItem) link = parser.nextText().trim()
                        "enclosure" -> if (inItem) {
                            if (link.isBlank()) link = parser.getAttributeValue(null, "url").orEmpty()
                            sizeBytes = parser.getAttributeValue(null, "length")?.toLongOrNull() ?: sizeBytes
                        }
                        "torznab:attr", "attr" -> if (inItem) {
                            val name = parser.getAttributeValue(null, "name")
                            val value = parser.getAttributeValue(null, "value")
                            when (name) {
                                "magneturl" -> magnet = value
                                "seeders" -> seeders = value?.toIntOrNull() ?: seeders
                                "peers" -> peers = value?.toIntOrNull() ?: peers
                                "size" -> sizeBytes = value?.toLongOrNull() ?: sizeBytes
                            }
                        }
                        "prowlarrindexer", "jackettindexer" -> if (inItem) {
                            tracker = parser.nextText().trim()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "item" && inItem) {
                        inItem = false
                        val finalUrl = magnet ?: link
                        if (title.isNotBlank() && finalUrl.isNotBlank()) {
                            entries.add(
                                TorrentEntry(
                                    title = title,
                                    magnetOrUrl = finalUrl,
                                    sizeBytes = sizeBytes,
                                    sizeText = if (sizeBytes > 0) "${sizeBytes / (1024 * 1024)} МБ" else "",
                                    seeders = seeders,
                                    peers = peers,
                                    tracker = tracker,
                                    isScreen = title.contains("CAMRip", ignoreCase = true) ||
                                        title.contains("TS", ignoreCase = false)
                                )
                            )
                        }
                    }
                }
            }
            event = parser.next()
        }
        return entries.toList()
    }

    private fun tmdbImage(path: String?, size: String): String? {
        val p = path?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return "https://image.tmdb.org/t/p/$size$p"
    }

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (!v.isJsonNull && v.isJsonPrimitive) {
                val s = v.asString.trim()
                if (s.isNotBlank()) return s
            }
        }
        return null
    }
}
