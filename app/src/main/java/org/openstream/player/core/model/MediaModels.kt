package org.openstream.player.core.model

import androidx.compose.runtime.Immutable
import java.util.Locale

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
    val audioIndex: Int? = null,
    val qualityPlaybackKeys: Map<Int, String> = emptyMap()
) {
    fun playbackKeyForQuality(qualityLabel: String?): String {
        val h = StreamVoiceGrouping.parseQualityHeight(qualityLabel)
        if (h != null) {
            qualityPlaybackKeys[h]?.let { return it }
        }
        return playbackKey
    }
}

object StreamVoiceGrouping {
    private val KNOWN_QUALITIES = listOf(2160, 1440, 1080, 720, 480, 360)

    fun canonicalBalancerName(rawProvider: String?, playbackKey: String = ""): String {
        val norm = rawProvider?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val key = playbackKey.trim().lowercase(Locale.ROOT)
        return when {
            norm.contains("hdvb") || key.startsWith("hdvb|") || key.startsWith("hdvb:") -> "HDVB"
            norm.contains("veo") || key.startsWith("veo:") -> "VeoVeo"
            norm.contains("alloha") || key.startsWith("alloha|") -> "Alloha"
            norm.contains("collaps") || key.startsWith("collaps|") -> "Collaps"
            norm.contains("cdn") || norm.contains("vk") -> "CdnVideoHub"
            rawProvider.isNullOrBlank() -> "CdnVideoHub"
            else -> rawProvider.trim()
        }
    }

    fun parseQualityHeight(raw: String?): Int? {
        val lower = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lower.isEmpty() || lower == "все" || lower == "all" || lower == "auto") return null
        return when {
            lower.contains("2160") || lower == "4k" || lower == "uhd" -> 2160
            lower.contains("1440") || lower == "2k" || lower == "qhd" -> 1440
            lower.contains("1080") || lower == "fullhd" || lower == "fhd" -> 1080
            lower.contains("720") || lower == "hd" || lower == "high" -> 720
            lower.contains("480") || lower == "sd" || lower == "medium" -> 480
            lower.contains("360") || lower == "low" -> 360
            else -> Regex("(\\d{3,4})p?").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }

    fun extractResolutions(voice: StreamVoiceOption): List<Int> {
        val set = LinkedHashSet<Int>()
        voice.resolutions.filter { it > 0 }.forEach { set.add(it) }
        voice.qualityPlaybackKeys.keys.filter { it > 0 }.forEach { set.add(it) }
        parseQualityHeight(voice.quality)?.let { set.add(it) }
        return set.sortedDescending()
    }

    fun groupVoices(voices: List<StreamVoiceOption>): List<StreamVoiceOption> {
        if (voices.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<Pair<String, String>, MutableList<StreamVoiceOption>>()
        for (voice in voices) {
            val balancer = canonicalBalancerName(voice.provider, voice.playbackKey)
            val voiceName = voice.label.trim().ifBlank { "Озвучка" }
            val key = voiceName.lowercase(Locale.ROOT) to balancer.lowercase(Locale.ROOT)
            grouped.getOrPut(key) { mutableListOf() }.add(voice.copy(label = voiceName, provider = balancer))
        }

        return grouped.values.map { variants ->
            val preferred = variants.firstOrNull { !it.isLocked } ?: variants.first()
            val mergedResolutions = variants
                .flatMap { extractResolutions(it) }
                .distinct()
                .sortedDescending()

            val qualityMap = linkedMapOf<Int, String>()
            // Prefer unlocked entries when mapping a quality height to its playback key.
            val orderedVariants = variants.sortedBy { if (it.isLocked) 1 else 0 }
            for (variant in orderedVariants) {
                variant.qualityPlaybackKeys.forEach { (h, k) ->
                    qualityMap.putIfAbsent(h, k)
                }
                val explicitHeight = parseQualityHeight(variant.quality)
                if (explicitHeight != null) {
                    qualityMap.putIfAbsent(explicitHeight, variant.playbackKey)
                } else {
                    variant.resolutions.filter { it > 0 }.forEach { h ->
                        qualityMap.putIfAbsent(h, variant.playbackKey)
                    }
                }
            }

            val bestQualityText = preferred.quality?.takeIf { it.isNotBlank() }
                ?: mergedResolutions.firstOrNull()?.let { "${it}p" }

            preferred.copy(
                resolutions = mergedResolutions,
                quality = bestQualityText,
                isLocked = variants.all { it.isLocked },
                kpId = variants.firstNotNullOfOrNull { it.kpId },
                season = preferred.season ?: variants.firstNotNullOfOrNull { it.season },
                episode = preferred.episode ?: variants.firstNotNullOfOrNull { it.episode },
                audioIndex = preferred.audioIndex ?: variants.firstNotNullOfOrNull { it.audioIndex },
                qualityPlaybackKeys = qualityMap
            )
        }
    }

    fun uniqueVoiceCount(voices: List<StreamVoiceOption>): Int {
        return groupVoices(voices)
            .distinctBy { it.label.trim().lowercase(Locale.ROOT) }
            .size
    }

    fun supportsQuality(voice: StreamVoiceOption, qualityLabel: String?): Boolean {
        val target = parseQualityHeight(qualityLabel) ?: return true
        val res = extractResolutions(voice)
        if (res.isEmpty()) return true
        return res.contains(target)
    }

    fun availableQualityLabels(voices: List<StreamVoiceOption>): List<String> {
        val standard = listOf("1080p", "720p", "480p", "360p")
        val present = voices.flatMap { extractResolutions(it) }.toSet()
        val extra = present.filter { it !in KNOWN_QUALITIES || it > 1080 }
            .sortedDescending()
            .map { "${it}p" }
        return (extra + standard).distinct()
    }
}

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
    val infoHash: String? = null,
    val publishedAt: String? = null,
    val publishedTimestamp: Long = 0L,
    val season: Int? = null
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
