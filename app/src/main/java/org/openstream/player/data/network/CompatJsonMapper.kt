package org.openstream.player.data.network

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogPage
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.core.model.CountryInfo
import org.openstream.player.core.model.EpisodeNameInfo
import org.openstream.player.core.model.GenreInfo
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.PersonCreditBrief
import org.openstream.player.core.model.PersonDetails
import org.openstream.player.core.model.SearchResultBundle
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamSeasonOption
import org.openstream.player.core.model.StreamVoiceOption
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle

class CompatJsonMapper(
    private val mirrorSelector: MirrorSelector
) {
    fun parseCatalogs(root: JsonElement): List<CatalogSection> {
        val arr = extractArray(root, "catalogs", "items", "sections", "data")
            ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.asObj() ?: return@mapNotNull null
            val id = obj.str("id", "name", "slug", "key") ?: return@mapNotNull null
            val title = obj.str("title", "label", "name") ?: id
            val type = obj.str("type", "media_type", "mediaType") ?: "all"
            CatalogSection(id = id, title = title, mediaType = type)
        }
    }

    fun parseMetadata(root: JsonElement): CatalogMetadata {
        val obj = root.asObj() ?: return CatalogMetadata()
        val genres = extractArray(obj, "genres").orEmpty().mapNotNull { g ->
            val go = g.asObj() ?: return@mapNotNull null
            val id = go.intVal("id") ?: return@mapNotNull null
            val name = go.str("name", "title") ?: return@mapNotNull null
            GenreInfo(id, name)
        }
        val countries = extractArray(obj, "countries").orEmpty().mapNotNull { c ->
            when {
                c.isJsonPrimitive -> {
                    val code = c.asString.trim()
                    if (code.isEmpty()) null else CountryInfo(code, code)
                }
                c.isJsonObject -> {
                    val co = c.asJsonObject
                    val code = co.str("code", "iso", "id", "name") ?: return@mapNotNull null
                    val name = co.str("name", "title", "label") ?: code
                    CountryInfo(code, name)
                }
                else -> null
            }
        }
        return CatalogMetadata(genres = genres, countries = countries)
    }

    fun parseCatalogPage(root: JsonElement, limit: Int): CatalogPage {
        val obj = root.asObj()
        val arr = if (obj != null) {
            extractArray(obj, "items", "results", "movies", "data")
        } else {
            root.takeIf { it.isJsonArray }?.asJsonArray
        } ?: JsonArray()

        val items = arr.mapNotNull { parseCatalogItem(it.asObj() ?: return@mapNotNull null) }
        val total = obj?.intVal("total", "count") ?: items.size
        val hasMore = obj?.boolVal("has_more", "hasMore") ?: (items.size >= limit)
        return CatalogPage(items = items, total = total, hasMore = hasMore)
    }

    fun parseCatalogItem(obj: JsonObject): CatalogItem? {
        val id = obj.str("id", "movie_id", "tmdb_id") ?: return null
        val title = obj.str("title", "name", "ru_title", "original_title") ?: return null
        val original = obj.str("original_title", "originalTitle", "original_name")
        val type = MediaType.fromRaw(obj.str("media_type", "mediaType", "type"))
        val year = obj.intVal("year") ?: obj.str("release_date", "first_air_date")
            ?.take(4)?.toIntOrNull()
        val poster = resolveImageUrl(obj.str("poster", "poster_url", "posterPath", "poster_path"))
        val imdb = obj.floatVal("imdb_rating", "imdbRating", "rating_imdb")
        val tmdb = obj.floatVal("tmdb_rating", "tmdbRating", "vote_average", "rating")
        val kp = obj.floatVal("kp_rating", "kpRating", "kinopoisk_rating")
        val age = obj.intVal("age_rating", "ageRating", "age", "age_min")
            ?: obj.str("age_rating", "certification")?.filter { it.isDigit() }?.toIntOrNull()

        return CatalogItem(
            id = id,
            title = title,
            originalTitle = original,
            mediaType = type,
            year = year,
            posterUrl = poster,
            imdbRating = imdb,
            tmdbRating = tmdb,
            kpRating = kp,
            ageRating = age,
            countries = obj.strList("countries"),
            genres = obj.strList("genres")
        )
    }

    fun parseMovieDetails(root: JsonElement, fallbackId: String): MovieDetails {
        val outer = root.asObj() ?: return MovieDetails(id = fallbackId, title = fallbackId)
        val obj = outer.getAsJsonObject("movie") ?: outer.getAsJsonObject("item") ?: outer
        val id = obj.str("id", "movie_id", "tmdb_id") ?: fallbackId
        val title = obj.str("title", "name") ?: id
        val original = obj.str("original_title", "originalTitle", "original_name")
        val overview = obj.str("overview", "description", "plot")
        val poster = resolveImageUrl(obj.str("poster", "poster_url", "posterPath", "poster_path"))
        val backdrop = resolveImageUrl(
            obj.str("backdrop", "backdrop_url", "backdropPath", "backdrop_path"),
            size = "w780"
        )
        val year = obj.intVal("year") ?: obj.str("release_date", "first_air_date")
            ?.take(4)?.toIntOrNull()
        val runtime = obj.intVal("runtime", "duration", "episode_run_time")
        val mediaType = MediaType.fromRaw(obj.str("media_type", "mediaType", "type"))
        val imdb = obj.floatVal("imdb_rating", "imdbRating", "rating_imdb")
        val tmdb = obj.floatVal("tmdb_rating", "tmdbRating", "vote_average")
        val kp = obj.floatVal("kp_rating", "kpRating", "kinopoisk_rating")
        val age = obj.intVal("age_rating", "ageRating", "age", "age_min")
            ?: obj.str("age_rating", "certification")?.filter { it.isDigit() }?.toIntOrNull()
        val kpId = obj.str("kp_id", "kinopoisk_id", "kpId", "kinopoiskId")
        val imdbId = obj.str("imdb_id", "imdbId")
        val trailer = obj.str("trailer_key", "trailerKey", "trailer", "youtube_key")

        val castArr = extractArray(obj, "cast", "actors")
            ?: extractArray(obj.get("credits"), "cast")
            ?: extractArray(outer, "cast")
        val cast = castArr.orEmpty().mapNotNull { parsePersonBrief(it.asObj()) }

        val dirArr = extractArray(obj, "directors", "crew")
            ?: extractArray(obj.get("credits"), "crew")
            ?: extractArray(outer, "directors")
        val directors = dirArr.orEmpty().mapNotNull { parsePersonBrief(it.asObj()) }
            .filter { it.role.isNullOrBlank() || it.role.equals("Director", true) || it.role.contains("режисс", true) }

        val similarArr = extractArray(obj, "similar", "recommendations")
            ?: extractArray(outer, "similar", "recommendations")
        val similar = similarArr.orEmpty().mapNotNull { parseCatalogItem(it.asObj() ?: return@mapNotNull null) }

        val seasonsCount = obj.intVal("seasons_count", "number_of_seasons", "seasonsCount") ?: 0

        return MovieDetails(
            id = id,
            title = title,
            originalTitle = original,
            overview = overview,
            posterUrl = poster,
            backdropUrl = backdrop,
            year = year,
            runtimeMinutes = runtime,
            mediaType = mediaType,
            imdbRating = imdb,
            tmdbRating = tmdb,
            kpRating = kp,
            ageRating = age,
            countries = obj.strList("countries"),
            genres = obj.strList("genres"),
            trailerKey = trailer,
            kinopoiskId = kpId,
            imdbId = imdbId,
            cast = cast,
            directors = directors,
            seasonsCount = seasonsCount,
            similar = similar
        )
    }

    fun parseEpisodeNames(root: JsonElement): List<EpisodeNameInfo> {
        val result = mutableListOf<EpisodeNameInfo>()
        when {
            root.isJsonArray -> {
                root.asJsonArray.forEach { el ->
                    val o = el.asObj() ?: return@forEach
                    val s = o.intVal("season", "season_number") ?: return@forEach
                    val e = o.intVal("episode", "episode_number") ?: return@forEach
                    val title = o.str("title", "name") ?: "Серия $e"
                    result.add(EpisodeNameInfo(s, e, title, o.str("overview", "description")))
                }
            }
            root.isJsonObject -> {
                val obj = root.asJsonObject
                val arr = extractArray(obj, "episodes", "items", "data")
                if (arr != null) {
                    return parseEpisodeNames(arr)
                }
                for ((key, value) in obj.entrySet()) {
                    val parts = key.split(':', '|', '-', 'x')
                    if (parts.size == 2) {
                        val s = parts[0].toIntOrNull()
                        val e = parts[1].toIntOrNull()
                        val t = if (value.isJsonPrimitive) value.asString else value.asObj()?.str("title", "name")
                        if (s != null && e != null && !t.isNullOrBlank()) {
                            result.add(EpisodeNameInfo(s, e, t))
                        }
                    } else if (value.isJsonObject) {
                        val sNum = key.filter { it.isDigit() }.toIntOrNull() ?: continue
                        value.asJsonObject.entrySet().forEach { (epKey, epVal) ->
                            val eNum = epKey.filter { it.isDigit() }.toIntOrNull() ?: return@forEach
                            val t = if (epVal.isJsonPrimitive) epVal.asString else epVal.asObj()?.str("title", "name")
                            if (!t.isNullOrBlank()) {
                                result.add(EpisodeNameInfo(sNum, eNum, t))
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    fun parseVideoSources(root: JsonElement): VideoSourcesBundle {
        val obj = root.asObj() ?: return VideoSourcesBundle()
        val kpId = obj.longVal("kp_id", "kinopoisk_id", "kpId")
        val voicesArr = extractArray(obj, "voices", "sources", "items", "translations")
        val voices = voicesArr.orEmpty().mapNotNull { parseVoiceOption(it.asObj()) }
        val seasonsArr = extractArray(obj, "seasons")
        val seasons = seasonsArr.orEmpty().mapNotNull { parseSeasonOption(it.asObj()) }
        val hasLocked = voices.any { it.isLocked } ||
            seasons.any { s -> s.episodes.any { e -> e.voices.any { it.isLocked } } }
        return VideoSourcesBundle(
            voices = voices,
            seasons = seasons,
            isSeries = seasons.isNotEmpty(),
            hasLockedAlloha = hasLocked,
            kpId = kpId
        )
    }

    fun parseAllohaCatalog(root: JsonElement): VideoSourcesBundle = parseVideoSources(root)

    private fun parseSeasonOption(obj: JsonObject?): StreamSeasonOption? {
        obj ?: return null
        val seasonNum = obj.intVal("season", "season_number", "number", "id") ?: return null
        val title = obj.str("title", "name") ?: "Сезон $seasonNum"
        val epsArr = extractArray(obj, "episodes", "items") ?: return null
        val episodes = epsArr.mapNotNull { epEl ->
            val eo = epEl.asObj() ?: return@mapNotNull null
            val epNum = eo.intVal("episode", "episode_number", "number", "id") ?: return@mapNotNull null
            val epTitle = eo.str("title", "name") ?: "Серия $epNum"
            val epVoices = extractArray(eo, "voices", "sources", "translations").orEmpty()
                .mapNotNull { parseVoiceOption(it.asObj()) }
            StreamEpisodeOption(
                season = seasonNum,
                episode = epNum,
                title = epTitle,
                overview = eo.str("overview"),
                voices = epVoices
            )
        }
        return StreamSeasonOption(season = seasonNum, title = title, episodes = episodes)
    }

    private fun parseVoiceOption(obj: JsonObject?): StreamVoiceOption? {
        obj ?: return null
        val key = obj.str("playback_key", "playbackKey", "key", "vk_id", "vkId", "url")
            ?: return null
        val label = obj.str("label", "name", "translator", "voice", "title") ?: "Озвучка"
        val provider = obj.str("provider", "balancer", "source") ?: inferProviderFromKey(key)
        val locked = obj.boolVal("locked", "is_locked", "premium") == true ||
            key.startsWith("alloha|locked|", ignoreCase = true)
        val parsedAlloha = if (AllohaKeyParser.isAllohaKey(key)) AllohaKeyParser.parse(key) else null
        val resolutions = extractArray(obj, "resolutions", "qualities").orEmpty()
            .mapNotNull { if (it.isJsonPrimitive) it.asString.filter { c -> c.isDigit() }.toIntOrNull() else null }
        return StreamVoiceOption(
            label = label,
            playbackKey = key,
            provider = provider,
            quality = obj.str("quality"),
            isLocked = locked,
            kpId = obj.longVal("kp_id", "kpId"),
            resolutions = resolutions,
            season = obj.intVal("season") ?: parsedAlloha?.season,
            episode = obj.intVal("episode") ?: parsedAlloha?.episode,
            audioIndex = obj.intVal("audio_index", "audioIndex")
        )
    }

    fun parseTorrents(root: JsonElement): List<TorrentEntry> {
        val arr = extractArray(root, "torrents", "items", "results", "data") ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.asObj() ?: return@mapNotNull null
            val link = o.str("magnet", "link", "url", "torrent_url") ?: return@mapNotNull null
            val title = o.str("title", "name") ?: return@mapNotNull null
            val sizeBytes = o.longVal("size_bytes", "sizeBytes", "size") ?: 0L
            val sizeText = o.str("size_text", "sizeText", "size_str")
                ?: if (sizeBytes > 0) formatBytes(sizeBytes) else ""
            val isScreen = o.boolVal("is_screen", "isScreen", "camrip", "screen") == true ||
                title.contains("TS", ignoreCase = false) ||
                title.contains("CAMRip", ignoreCase = true)
            val explicitHash = o.str("info_hash", "infoHash", "hash")
                ?: Regex("btih:([0-9a-fA-F]{40}|[A-Za-z2-7]{32})", RegexOption.IGNORE_CASE)
                    .find(link)?.groupValues?.getOrNull(1)
            TorrentEntry(
                title = title,
                magnetOrUrl = link,
                sizeBytes = sizeBytes,
                sizeText = sizeText,
                seeders = o.intVal("seeders", "seeds") ?: 0,
                peers = o.intVal("peers", "leechers") ?: 0,
                quality = o.str("quality"),
                voice = o.str("voice", "translator", "audio"),
                tracker = o.str("tracker", "source"),
                isScreen = isScreen,
                infoHash = explicitHash?.lowercase()
            )
        }
    }

    fun parseScreenOnlyIds(root: JsonElement): Set<String> {
        val arr = extractArray(root, "ids", "items", "data") ?: return emptySet()
        return arr.mapNotNull {
            if (it.isJsonPrimitive) it.asString else it.asObj()?.str("id", "movie_id")
        }.toSet()
    }

    fun parseSearchResults(root: JsonElement): SearchResultBundle {
        val obj = root.asObj()
        if (obj == null) {
            val arr = root.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
            val movies = arr.mapNotNull { parseCatalogItem(it.asObj() ?: return@mapNotNull null) }
            return SearchResultBundle(movies = movies)
        }
        val movies = extractArray(obj, "items", "movies", "results", "data").orEmpty()
            .mapNotNull { parseCatalogItem(it.asObj() ?: return@mapNotNull null) }
        val persons = extractArray(obj, "persons", "people").orEmpty()
            .mapNotNull { parsePersonBrief(it.asObj()) }
        return SearchResultBundle(movies = movies, persons = persons)
    }

    fun parsePerson(personRoot: JsonElement, creditsRoot: JsonElement?): PersonDetails {
        val outer = personRoot.asObj() ?: JsonObject()
        val obj = outer.getAsJsonObject("person") ?: outer
        val id = obj.str("id", "person_id") ?: ""
        val creditsArr = creditsRoot?.let { extractArray(it, "items", "credits", "cast", "movies", "results") }
            ?: extractArray(obj, "credits", "movies")
        val credits = creditsArr.orEmpty().mapNotNull { parseCatalogItem(it.asObj() ?: return@mapNotNull null) }

        return PersonDetails(
            id = id,
            name = obj.str("name", "title") ?: id,
            originalName = obj.str("original_name", "originalName"),
            biography = obj.str("biography", "bio", "description"),
            birthday = obj.str("birthday", "birth_date"),
            deathday = obj.str("deathday", "death_date"),
            placeOfBirth = obj.str("place_of_birth", "placeOfBirth"),
            photoUrl = resolveImageUrl(obj.str("photo", "photo_url", "profile_path", "avatar")),
            knownFor = obj.str("known_for_department", "knownFor", "profession"),
            credits = credits
        )
    }

    private fun parsePersonBrief(obj: JsonObject?): PersonCreditBrief? {
        obj ?: return null
        val id = obj.str("id", "person_id") ?: return null
        val name = obj.str("name", "title") ?: return null
        return PersonCreditBrief(
            id = id,
            name = name,
            role = obj.str("job", "role", "department"),
            character = obj.str("character"),
            photoUrl = resolveImageUrl(obj.str("photo", "photo_url", "profile_path", "avatar"))
        )
    }

    fun resolveImageUrl(raw: String?, size: String = "w300"): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return mirrorSelector.rewriteCatalogUrl(trimmed)
        }
        val host = mirrorSelector.activeCatalogHost()
        return when {
            trimmed.startsWith("/api/") -> "https://$host$trimmed"
            trimmed.startsWith("/images/") -> "https://$host/api$trimmed"
            trimmed.startsWith("/") -> "https://$host/api/images/$size$trimmed"
            else -> "https://$host/api/images/$size/$trimmed"
        }
    }

    private fun inferProviderFromKey(key: String): String = when {
        key.startsWith("collaps|") -> "Collaps"
        key.startsWith("hdvb|") || key.startsWith("hdvb:") -> "HDVB"
        key.startsWith("alloha|") -> "Alloha"
        key.startsWith("veo:") -> "VeoVeo"
        else -> "CdnVideoHub"
    }

    private fun extractArray(el: JsonElement?, vararg keys: String): JsonArray? {
        if (el == null || el.isJsonNull) return null
        if (el.isJsonArray) return el.asJsonArray
        if (!el.isJsonObject) return null
        val obj = el.asJsonObject
        for (key in keys) {
            val child = obj.get(key) ?: continue
            if (child.isJsonArray) return child.asJsonArray
        }
        return null
    }

    private fun JsonElement.asObj(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (v.isJsonPrimitive) {
                val s = v.asString.trim()
                if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
            }
        }
        return null
    }

    private fun JsonObject.intVal(vararg keys: String): Int? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (v.isJsonPrimitive) {
                runCatching { v.asDouble.toInt() }.getOrNull()?.let { return it }
                v.asString.trim().toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JsonObject.longVal(vararg keys: String): Long? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (v.isJsonPrimitive) {
                runCatching { v.asLong }.getOrNull()?.let { return it }
                v.asString.trim().toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JsonObject.floatVal(vararg keys: String): Float? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (v.isJsonPrimitive) {
                runCatching { v.asFloat }.getOrNull()?.let { if (it > 0f) return it }
                v.asString.trim().toFloatOrNull()?.let { if (it > 0f) return it }
            }
        }
        return null
    }

    private fun JsonObject.boolVal(vararg keys: String): Boolean? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (v.isJsonPrimitive) {
                if (v.asJsonPrimitive.isBoolean) return v.asBoolean
                if (v.asJsonPrimitive.isNumber) return v.asInt != 0
                val s = v.asString.trim().lowercase()
                if (s == "true" || s == "1") return true
                if (s == "false" || s == "0") return false
            }
        }
        return null
    }

    private fun JsonObject.strList(key: String): List<String> {
        val arr = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            when {
                item.isJsonPrimitive -> item.asString.trim().takeIf { it.isNotEmpty() }
                item.isJsonObject -> item.asJsonObject.str("name", "title", "code")
                else -> null
            }
        }
    }

    private fun formatBytes(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) String.format("%.2f ГБ", gb)
        else String.format("%.0f МБ", bytes / (1024.0 * 1024.0))
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList() ?: emptyList()
}
