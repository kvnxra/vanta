package org.openstream.player.core.model

import androidx.compose.runtime.Immutable

enum class MediaType(val apiValue: String) {
    MOVIE("movie"),
    SERIES("tv"),
    CARTOON("cartoon"),
    ANIME("anime"),
    UNKNOWN("movie");

    companion object {
        fun fromRaw(raw: String?): MediaType {
            return when (raw?.trim()?.lowercase()) {
                "tv", "series", "serial" -> SERIES
                "cartoon", "mult" -> CARTOON
                "anime" -> ANIME
                "movie", "film" -> MOVIE
                else -> UNKNOWN
            }
        }
    }
}

@Immutable
data class CatalogSection(
    val id: String,
    val title: String,
    val mediaType: String = "all"
)

@Immutable
data class CatalogItem(
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val mediaType: MediaType = MediaType.MOVIE,
    val year: Int? = null,
    val posterUrl: String? = null,
    val imdbRating: Float? = null,
    val tmdbRating: Float? = null,
    val kpRating: Float? = null,
    val ageRating: Int? = null,
    val countries: List<String> = emptyList(),
    val genres: List<String> = emptyList()
) {
    fun displayRating(source: String = "imdb"): Float? {
        return when (source.lowercase()) {
            "tmdb" -> tmdbRating ?: imdbRating ?: kpRating
            "kp", "kinopoisk" -> kpRating ?: imdbRating ?: tmdbRating
            else -> imdbRating ?: tmdbRating ?: kpRating
        }
    }

    fun ageBadgeLabel(): String? {
        val age = ageRating ?: return null
        return if (age > 0) "${age}+" else null
    }
}

@Immutable
data class CatalogPage(
    val items: List<CatalogItem>,
    val total: Int = items.size,
    val hasMore: Boolean = false
)

@Immutable
data class CatalogFilter(
    val sort: String = DEFAULT_SORT,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val ratingFrom: Float? = null,
    val ratingTo: Float? = null,
    val countries: List<String> = emptyList(),
    val countriesExclude: List<String> = emptyList(),
    val genreIds: List<Int> = emptyList(),
    val ageMin: Int? = null,
    val ratingSource: String = "imdb"
) {
    companion object {
        const val DEFAULT_SORT = "popularity"
    }
}

@Immutable
data class GenreInfo(
    val id: Int,
    val name: String
)

@Immutable
data class CountryInfo(
    val code: String,
    val name: String
)

@Immutable
data class CatalogMetadata(
    val genres: List<GenreInfo> = emptyList(),
    val countries: List<CountryInfo> = emptyList()
)

@Immutable
data class PersonCreditBrief(
    val id: String,
    val name: String,
    val role: String? = null,
    val character: String? = null,
    val photoUrl: String? = null
)

@Immutable
data class MovieDetails(
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val overview: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val runtimeMinutes: Int? = null,
    val mediaType: MediaType = MediaType.MOVIE,
    val imdbRating: Float? = null,
    val tmdbRating: Float? = null,
    val kpRating: Float? = null,
    val ageRating: Int? = null,
    val countries: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val trailerKey: String? = null,
    val kinopoiskId: String? = null,
    val imdbId: String? = null,
    val cast: List<PersonCreditBrief> = emptyList(),
    val directors: List<PersonCreditBrief> = emptyList(),
    val seasonsCount: Int = 0,
    val similar: List<CatalogItem> = emptyList()
)

@Immutable
data class PersonDetails(
    val id: String,
    val name: String,
    val originalName: String? = null,
    val biography: String? = null,
    val birthday: String? = null,
    val deathday: String? = null,
    val placeOfBirth: String? = null,
    val photoUrl: String? = null,
    val knownFor: String? = null,
    val credits: List<CatalogItem> = emptyList()
)

@Immutable
data class EpisodeNameInfo(
    val season: Int,
    val episode: Int,
    val title: String,
    val overview: String? = null
)

@Immutable
data class StreamVoiceOption(
    val label: String,
    val playbackKey: String,
    val provider: String,
    val quality: String? = null,
    val isLocked: Boolean = false,
    val kpId: Long? = null,
    val resolutions: List<Int> = emptyList(),
    val season: Int? = null,
    val episode: Int? = null,
    val audioIndex: Int? = null
)

@Immutable
data class StreamEpisodeOption(
    val season: Int,
    val episode: Int,
    val title: String,
    val overview: String? = null,
    val voices: List<StreamVoiceOption> = emptyList()
)

@Immutable
data class StreamSeasonOption(
    val season: Int,
    val title: String,
    val episodes: List<StreamEpisodeOption> = emptyList()
)

@Immutable
data class VideoSourcesBundle(
    val voices: List<StreamVoiceOption> = emptyList(),
    val seasons: List<StreamSeasonOption> = emptyList(),
    val isSeries: Boolean = false,
    val hasLockedAlloha: Boolean = false,
    val kpId: Long? = null
)

@Immutable
data class TorrentEntry(
    val title: String,
    val magnetOrUrl: String,
    val sizeBytes: Long = 0L,
    val sizeText: String = "",
    val seeders: Int = 0,
    val peers: Int = 0,
    val quality: String? = null,
    val voice: String? = null,
    val tracker: String? = null,
    val isScreen: Boolean = false,
    val infoHash: String? = null
)

@Immutable
data class SearchResultBundle(
    val movies: List<CatalogItem> = emptyList(),
    val persons: List<PersonCreditBrief> = emptyList(),
    val torrents: List<TorrentEntry> = emptyList()
)

@Immutable
data class ExternalSubtitle(
    val label: String,
    val language: String,
    val url: String,
    val isDefault: Boolean = false
)

@Immutable
data class AdSkipInterval(
    val startMs: Long,
    val endMs: Long
)

@Immutable
data class QualityUrl(
    val label: String,
    val url: String
)

@Immutable
data class AllohaKey(
    val tokenMovie: String,
    val translation: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val isLocked: Boolean = false
) {
    fun toCacheKey(qualityLabel: String? = null): String {
        val q = qualityLabel?.trim()?.lowercase().orEmpty()
        return "$tokenMovie|${translation.orEmpty()}|${season ?: 0}|${episode ?: 0}|$q"
    }
}

@Immutable
data class ResolvedStream(
    val hlsUrl: String? = null,
    val dashUrl: String? = null,
    val directUrls: List<QualityUrl> = emptyList(),
    val expiresAtMs: Long? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<ExternalSubtitle> = emptyList(),
    val audioLabels: Map<Int, String> = emptyMap(),
    val adSkips: List<AdSkipInterval> = emptyList(),
    val ipHint: String? = null,
    val reserveUrl: String? = null,
    val providerName: String = "",
    val httpStatusCode: Int? = null
) {
    fun primaryUrl(): String? = hlsUrl ?: dashUrl ?: directUrls.firstOrNull()?.url ?: reserveUrl

    fun isHlsPrimary(): Boolean = hlsUrl != null && hlsUrl == primaryUrl()
}

class StreamFallbackException(
    message: String,
    val provider: String,
    val isDailyLimit: Boolean = false,
    val dailyLimit: Int? = null,
    val canRetryWithNewSessionId: Boolean = false,
    val httpStatusCode: Int? = null,
    val alternativeProviders: List<String> = DEFAULT_ALTERNATIVE_PROVIDERS
) : IllegalStateException(message) {
    companion object {
        val DEFAULT_ALTERNATIVE_PROVIDERS = listOf("Collaps", "HDVB", "CdnVideoHub")
    }
}
