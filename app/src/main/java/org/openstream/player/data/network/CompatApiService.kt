package org.openstream.player.data.network

import com.google.gson.JsonElement
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.openstream.player.core.model.AllohaKey
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

interface CompatApiService {

    @GET("catalogs")
    suspend fun getCatalogs(): JsonElement

    @GET("catalog/metadata")
    suspend fun getMetadata(): JsonElement

    @GET("catalog/{name}")
    suspend fun getCatalog(
        @Path("name") name: String,
        @Query("limit") limit: Int = 96,
        @Query("offset") offset: Int = 0,
        @Query("sort") sort: String = "popularity",
        @Query("year_from") yearFrom: Int? = null,
        @Query("year_to") yearTo: Int? = null,
        @Query("rating_from") ratingFrom: Float? = null,
        @Query("rating_to") ratingTo: Float? = null,
        @Query("countries") countries: String? = null,
        @Query("countries_exclude") countriesExclude: String? = null,
        @Query("genre_ids") genreIds: String? = null,
        @Query("age_min") ageMin: Int? = null,
        @Query("rating_source") ratingSource: String = "imdb"
    ): JsonElement

    @GET("alloha/catalog")
    suspend fun getAllohaCatalog(
        @Query("id") id: String,
        @Query("type") type: String?,
        @Header("X-Device-Id") deviceId: String,
        @Query("preview") preview: Int? = null,
        @Header("X-Premium-Recheck") recheck: String? = null
    ): Response<JsonElement>

    @GET("alloha/stream")
    suspend fun getAllohaStream(
        @Query("token_movie") tokenMovie: String,
        @Query("translation") translation: String? = null,
        @Query("season") season: Int? = null,
        @Query("episode") episode: Int? = null,
        @Query("quality") quality: String? = null,
        @Query("ipv4") ipv4: Int? = null,
        @Header("X-Device-Id") deviceId: String
    ): Response<JsonElement>

    @GET("movie/{id}?collaps_ads=1")
    suspend fun getMovie(
        @Path("id") id: String,
        @Query("type") type: String?,
        @Query("count_view") countView: Int = 0,
        @Query("skip") skip: String? = null
    ): JsonElement

    @GET("movie/{id}/torrents?health=2")
    suspend fun getTorrents(
        @Path("id") id: String,
        @Query("type") type: String?,
        @Query("sort") sort: String? = null,
        @Query("quality") quality: String? = null,
        @Query("include_screen") includeScreen: Int? = null,
        @Query("premium") premium: Boolean? = null,
        @Header("X-Device-Id") deviceId: String? = null
    ): JsonElement

    @GET("search/torrents?health=2")
    suspend fun searchTorrents(
        @Query("q") q: String,
        @Query("sort") sort: String? = null,
        @Query("quality") quality: String? = null,
        @Query("include_screen") includeScreen: Int? = null,
        @Query("premium") premium: Boolean? = null,
        @Header("X-Device-Id") deviceId: String? = null
    ): JsonElement

    @GET("screen-only")
    suspend fun getScreenOnly(): JsonElement

    @GET("search")
    suspend fun search(
        @Query("q") q: String,
        @Query("limit") limit: Int = 40,
        @Query("offset") offset: Int = 0,
        @Query("age_min") ageMin: Int? = null
    ): JsonElement

    @GET("tv/{id}/episode-names")
    suspend fun getEpisodeNames(@Path("id") id: String): JsonElement

    @GET("video-sources?collaps_ads=1")
    suspend fun getVideoSources(): JsonElement

    @GET("person/{id}")
    suspend fun getPerson(@Path("id") id: String): JsonElement

    @GET("person/{id}/credits")
    suspend fun getPersonCredits(
        @Path("id") id: String,
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("age_min") ageMin: Int? = null,
        @Query("rating_source") ratingSource: String = "imdb"
    ): JsonElement
}

object CompatApiFactory {
    fun create(
        baseUrl: String,
        dnsResolver: DohDnsResolver,
        mirrorSelector: MirrorSelector
    ): CompatApiService {
        val normalizedBase = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "compat-api").apply { isDaemon = true }
        }
        val dispatcher = Dispatcher(executor).apply {
            maxRequests = 24
            maxRequestsPerHost = 16
        }
        val client = OkHttpClient.Builder()
            .dns(dnsResolver)
            .addInterceptor(CommonHeadersInterceptor())
            .dispatcher(dispatcher)
            .addInterceptor(mirrorSelector.catalogInterceptor)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        return Retrofit.Builder()
            .baseUrl(normalizedBase)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(CompatApiService::class.java)
    }
}

object AllohaKeyParser {
    private const val PREFIX_LOCKED = "alloha|locked|"
    private const val PREFIX_OPEN = "alloha|"

    fun isAllohaKey(rawKey: String): Boolean {
        val trimmed = rawKey.trim()
        return trimmed.startsWith(PREFIX_LOCKED, ignoreCase = true) ||
            trimmed.startsWith(PREFIX_OPEN, ignoreCase = true)
    }

    fun parse(rawKey: String): AllohaKey? {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("collaps|", ignoreCase = true) ||
            trimmed.startsWith("hdvb|", ignoreCase = true) ||
            trimmed.startsWith("hdvb:", ignoreCase = true) ||
            trimmed.startsWith("veo:", ignoreCase = true)
        ) {
            return null
        }

        val isLocked: Boolean
        val payload: String
        when {
            trimmed.startsWith(PREFIX_LOCKED, ignoreCase = true) -> {
                isLocked = true
                payload = trimmed.substring(PREFIX_LOCKED.length)
            }
            trimmed.startsWith(PREFIX_OPEN, ignoreCase = true) -> {
                isLocked = false
                payload = trimmed.substring(PREFIX_OPEN.length)
            }
            else -> {
                isLocked = false
                payload = trimmed
            }
        }

        val parts = payload.split('|')
        val tokenMovie = parts.getOrNull(0)?.trim().orEmpty()
        if (tokenMovie.isBlank()) return null
        val translation = parts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        val season = parts.getOrNull(2)?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        val episode = parts.getOrNull(3)?.trim()?.toIntOrNull()?.takeIf { it > 0 }

        return AllohaKey(
            tokenMovie = tokenMovie,
            translation = translation,
            season = season,
            episode = episode,
            isLocked = isLocked
        )
    }
}

suspend fun CompatApiService.getAllohaStreamByKey(
    playbackKey: String,
    quality: String? = null,
    ipv4Only: Boolean = false,
    deviceId: String
): Response<JsonElement> {
    val parsed = AllohaKeyParser.parse(playbackKey)
        ?: throw IllegalArgumentException("Некорректный ключ Alloha: $playbackKey")
    return getAllohaStream(
        tokenMovie = parsed.tokenMovie,
        translation = parsed.translation,
        season = parsed.season,
        episode = parsed.episode,
        quality = quality,
        ipv4 = if (ipv4Only) 1 else null,
        deviceId = deviceId
    )
}
