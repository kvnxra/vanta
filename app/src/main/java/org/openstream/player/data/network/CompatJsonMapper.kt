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
import org.openstream.player.core.model.StreamVoiceGrouping
import org.openstream.player.core.model.StreamVoiceOption
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CompatJsonMapper(
    private val mirrorSelector: MirrorSelector
) {
    fun parseCatalogs(root: JsonElement): List<CatalogSection> {
        val obj = root.asObj()
        val catalogsObj = obj?.get("catalogs")?.asObj()
        if (catalogsObj != null) {
            return catalogsObj.entrySet().mapNotNull { (key, value) ->
                val id = key.trim()
                if (id.isEmpty()) return@mapNotNull null
                val title = if (value.isJsonPrimitive) {
                    value.asString.trim().ifEmpty { id }
                } else {
                    value.asObj()?.str("title", "label", "name") ?: id
                }
                val type = if (value.isJsonObject) {
                    value.asObj()?.str("type", "media_type", "mediaType") ?: "all"
                } else {
                    "all"
                }
                CatalogSection(id = id, title = title, mediaType = type)
            }
        }
        val arr = extractArray(root, "catalogs", "items", "sections", "data")
            ?: return emptyList()
        return arr.mapNotNull { el ->
            val itemObj = el.asObj() ?: return@mapNotNull null
            val id = itemObj.str("id", "name", "slug", "key") ?: return@mapNotNull null
            val title = itemObj.str("title", "label", "name") ?: id
            val type = itemObj.str("type", "media_type", "mediaType") ?: "all"
            CatalogSection(id = id, title = title, mediaType = type)
        }
    }

    fun parseMetadata(root: JsonElement): CatalogMetadata {
        val obj = root.asObj() ?: return CatalogMetadata()
        val genresEl = obj.get("genres")
        val rawGenreElements = buildList<JsonElement> {
            when {
                genresEl == null || genresEl.isJsonNull -> Unit
                genresEl.isJsonArray -> addAll(genresEl.asJsonArray)
                genresEl.isJsonObject -> {
                    genresEl.asJsonObject.entrySet().forEach { (_, child) ->
                        if (child.isJsonArray) addAll(child.asJsonArray)
                    }
                }
            }
        }
        val genres = rawGenreElements.mapNotNull { g ->
            val go = g.asObj() ?: return@mapNotNull null
            val id = go.intVal("id") ?: return@mapNotNull null
            val name = go.str("name", "title") ?: return@mapNotNull null
            GenreInfo(id, name)
        }.distinctBy { it.id }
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
        val total = obj?.intVal("total", "count_available", "count") ?: items.size
        val hasMore = obj?.boolVal("has_more", "hasMore")
            ?: obj?.takeIf { it.has("next_offset") }?.let { !it.get("next_offset").isJsonNull && items.isNotEmpty() }
            ?: (items.size >= limit)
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
        val tmdb = obj.floatVal("tmdb_rating", "tmdbRating", "vote_average", "weighted_rating", "rating")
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
        val trailerObj = obj.get("trailer")?.asObj()
        val trailer = trailerObj?.str("key", "youtube_key")
            ?: trailerObj?.str("url")?.let(::extractYoutubeKey)
            ?: obj.str("trailer_key", "trailerKey", "trailer", "youtube_key")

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
                    val s = o.intVal("season", "season_number", "seasonNumber") ?: return@forEach
                    val e = o.intVal("episode", "episode_number", "episodeNumber") ?: return@forEach
                    val title = o.str("title", "name") ?: "Серия $e"
                    result.add(EpisodeNameInfo(s, e, title, o.str("overview", "description")))
                }
            }
            root.isJsonObject -> {
                val obj = root.asJsonObject
                obj.get("seasons")?.asObj()?.let { seasonsObj ->
                    parseEpisodeNamesMap(seasonsObj, result)
                    if (result.isNotEmpty()) return result.toList()
                }
                val arr = extractArray(obj, "episodes", "items", "data")
                if (arr != null) {
                    return parseEpisodeNames(arr)
                }
                parseEpisodeNamesMap(obj, result)
            }
        }
        return result.toList()
    }

    private fun parseEpisodeNamesMap(obj: JsonObject, out: MutableList<EpisodeNameInfo>) {
        for ((key, value) in obj.entrySet()) {
            val parts = key.split(':', '|', '-', 'x')
            if (parts.size == 2) {
                val s = parts[0].toIntOrNull()
                val e = parts[1].toIntOrNull()
                val t = if (value.isJsonPrimitive) value.asString else value.asObj()?.str("title", "name")
                if (s != null && e != null && !t.isNullOrBlank()) {
                    out.add(EpisodeNameInfo(s, e, t.trim()))
                }
            } else if (value.isJsonObject) {
                val sNum = key.filter { it.isDigit() }.toIntOrNull() ?: continue
                value.asJsonObject.entrySet().forEach { (epKey, epVal) ->
                    val eNum = epKey.filter { it.isDigit() }.toIntOrNull() ?: return@forEach
                    val t = if (epVal.isJsonPrimitive) epVal.asString else epVal.asObj()?.str("title", "name")
                    if (!t.isNullOrBlank()) {
                        out.add(EpisodeNameInfo(sNum, eNum, t.trim()))
                    }
                }
            }
        }
    }

    fun parseMovieVideoSources(root: JsonElement): VideoSourcesBundle {
        val outer = root.asObj() ?: return VideoSourcesBundle()
        val obj = outer.getAsJsonObject("movie") ?: outer.getAsJsonObject("item") ?: outer
        val kpId = obj.longVal("collaps_kp", "kp_id", "kinopoisk_id", "kpId")

        val bundles = mutableListOf<VideoSourcesBundle>()
        val catalogFields = listOf(
            "stream_lists" to null,
            "stream_lists_hdvb" to "HDVB",
            "stream_lists_veoveo" to "VeoVeo",
            "stream_lists_collaps" to "Collaps",
            "stream_lists_alloha" to "Alloha",
            "stream_catalog" to null
        )
        for ((field, defaultProvider) in catalogFields) {
            obj.get(field)?.asObj()?.let { catObj ->
                bundles.add(parsePlaylistCatalog(catObj, defaultProvider = defaultProvider, defaultLocked = false, fallbackKpId = kpId))
            }
        }
        if (bundles.isEmpty()) {
            bundles.add(parsePlaylistCatalog(obj, defaultProvider = null, defaultLocked = false, fallbackKpId = kpId))
        }
        return mergeParsedBundles(bundles, fallbackKpId = kpId)
    }

    fun parseVideoSources(root: JsonElement): VideoSourcesBundle {
        val obj = root.asObj() ?: return VideoSourcesBundle()
        val kpId = obj.longVal("collaps_kp", "kp_id", "kinopoisk_id", "kpId")
        val nested = listOfNotNull(
            obj.get("stream_lists")?.asObj()?.let { parsePlaylistCatalog(it, null, false, kpId) },
            obj.get("stream_lists_hdvb")?.asObj()?.let { parsePlaylistCatalog(it, "HDVB", false, kpId) },
            obj.get("stream_lists_veoveo")?.asObj()?.let { parsePlaylistCatalog(it, "VeoVeo", false, kpId) },
            obj.get("stream_lists_collaps")?.asObj()?.let { parsePlaylistCatalog(it, "Collaps", false, kpId) },
            obj.get("stream_lists_alloha")?.asObj()?.let {
                val rootLocked = obj.boolVal("locked", "is_locked") == true
                parsePlaylistCatalog(it, "Alloha", rootLocked, kpId)
            },
            obj.get("stream_catalog")?.asObj()?.let { parsePlaylistCatalog(it, null, false, kpId) }
        )
        if (nested.isNotEmpty()) {
            return mergeParsedBundles(nested, fallbackKpId = kpId)
        }
        return parsePlaylistCatalog(obj, defaultProvider = null, defaultLocked = false, fallbackKpId = kpId)
    }

    fun parseEnabledSourceNames(root: JsonElement): Set<String> {
        val obj = root.asObj() ?: return emptySet()
        val arr = extractArray(obj, "sources") ?: return emptySet()
        return arr.mapNotNull { el ->
            if (el.isJsonPrimitive) {
                StreamVoiceGrouping.canonicalBalancerName(el.asString)
            } else {
                null
            }
        }.toSet()
    }

    fun parseAllohaCatalog(root: JsonElement): VideoSourcesBundle {
        val obj = root.asObj() ?: return VideoSourcesBundle()
        val rootLocked = obj.boolVal("locked", "is_locked") == true
        val nested = obj.get("stream_lists_alloha")?.asObj() ?: obj.get("data")?.asObj()
        return if (nested != null) {
            parsePlaylistCatalog(nested, defaultProvider = "Alloha", defaultLocked = rootLocked, fallbackKpId = null)
        } else {
            parsePlaylistCatalog(obj, defaultProvider = "Alloha", defaultLocked = rootLocked, fallbackKpId = null)
        }
    }

    private fun parsePlaylistCatalog(
        obj: JsonObject,
        defaultProvider: String?,
        defaultLocked: Boolean,
        fallbackKpId: Long?
    ): VideoSourcesBundle {
        val kpId = obj.longVal("kp_id", "kinopoisk_id", "kpId", "contentId") ?: fallbackKpId
        val voicesArr = extractArray(obj, "movieVoices", "movie_voices", "voices", "sources", "items", "translations")
        val rawVoices = voicesArr.orEmpty().mapNotNull {
            parseVoiceOption(it.asObj(), defaultProvider = defaultProvider, defaultLocked = defaultLocked, fallbackKpId = kpId)
        }
        val voices = StreamVoiceGrouping.groupVoices(rawVoices)
        val seasonsArr = extractArray(obj, "seasons")
        val seasons = seasonsArr.orEmpty().mapNotNull {
            parseSeasonOption(it.asObj(), defaultProvider = defaultProvider, defaultLocked = defaultLocked, fallbackKpId = kpId)
        }
        val hasLocked = voices.any { it.isLocked } ||
            seasons.any { s -> s.episodes.any { e -> e.voices.any { it.isLocked } } }
        val isSeriesFlag = obj.boolVal("isSeries", "is_series") == true || seasons.isNotEmpty()
        return VideoSourcesBundle(
            voices = voices,
            seasons = seasons,
            isSeries = isSeriesFlag,
            hasLockedAlloha = hasLocked,
            kpId = kpId
        )
    }

    private fun mergeParsedBundles(bundles: List<VideoSourcesBundle>, fallbackKpId: Long?): VideoSourcesBundle {
        if (bundles.isEmpty()) return VideoSourcesBundle(kpId = fallbackKpId)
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
            StreamSeasonOption(
                season = sNum,
                title = "Сезон $sNum",
                episodes = seasonMap[sNum].orEmpty().values.sortedBy { it.episode }
            )
        }
        return VideoSourcesBundle(
            voices = mergedVoices,
            seasons = mergedSeasons,
            isSeries = bundles.any { it.isSeries } || mergedSeasons.isNotEmpty(),
            hasLockedAlloha = bundles.any { it.hasLockedAlloha },
            kpId = bundles.firstNotNullOfOrNull { it.kpId } ?: fallbackKpId
        )
    }

    private fun parseSeasonOption(
        obj: JsonObject?,
        defaultProvider: String? = null,
        defaultLocked: Boolean = false,
        fallbackKpId: Long? = null
    ): StreamSeasonOption? {
        obj ?: return null
        val seasonNum = obj.intVal("seasonNumber", "season_number", "season", "number", "id") ?: return null
        val title = obj.str("label", "title", "name") ?: "Сезон $seasonNum"
        val epsArr = extractArray(obj, "episodes", "items") ?: return null
        val episodes = epsArr.mapNotNull { epEl ->
            val eo = epEl.asObj() ?: return@mapNotNull null
            val epNum = eo.intVal("episodeNumber", "episode_number", "episode", "number", "id") ?: return@mapNotNull null
            val rawTitle = eo.str("title", "name")
            val rawLabel = eo.str("label")
            val epTitle = rawTitle ?: rawLabel ?: "Серия $epNum"
            val rawEpVoices = extractArray(eo, "voices", "sources", "translations").orEmpty()
                .mapNotNull {
                    parseVoiceOption(
                        it.asObj(),
                        defaultProvider = defaultProvider,
                        defaultLocked = defaultLocked,
                        fallbackKpId = fallbackKpId,
                        fallbackSeason = seasonNum,
                        fallbackEpisode = epNum
                    )
                }
            StreamEpisodeOption(
                season = seasonNum,
                episode = epNum,
                title = epTitle,
                overview = eo.str("overview"),
                voices = StreamVoiceGrouping.groupVoices(rawEpVoices)
            )
        }
        return StreamSeasonOption(season = seasonNum, title = title, episodes = episodes)
    }

    private fun parseVoiceOption(
        obj: JsonObject?,
        defaultProvider: String? = null,
        defaultLocked: Boolean = false,
        fallbackKpId: Long? = null,
        fallbackSeason: Int? = null,
        fallbackEpisode: Int? = null
    ): StreamVoiceOption? {
        obj ?: return null
        val rawProvider = obj.str("provider", "balancer", "source") ?: defaultProvider
        val kpId = obj.longVal("kp_id", "kpId") ?: fallbackKpId
        val season = obj.intVal("season", "seasonNumber", "season_number") ?: fallbackSeason
        val episode = obj.intVal("episode", "episodeNumber", "episode_number") ?: fallbackEpisode
        val audioIndex = obj.intVal("audio_index", "audioIndex")

        val explicitKey = obj.str("playback_key", "playbackKey", "key", "vk_id", "vkId", "url")
        val tokenMovie = obj.str("tokenMovie", "token_movie")
        val translationId = obj.str("translationId", "translation_id")
        val hdvbIframe = obj.str("iframe", "hdvbIframe")
        val veoContentId = obj.str("contentId", "content_id")

        var key = explicitKey?.trim().orEmpty()
        val locked = defaultLocked ||
            obj.boolVal("locked", "is_locked", "premium") == true ||
            key.startsWith("alloha|locked|", ignoreCase = true)

        if (key.isEmpty()) {
            key = when {
                !tokenMovie.isNullOrBlank() -> {
                    val prefix = if (locked) "alloha|locked|" else "alloha|"
                    "$prefix$tokenMovie|${translationId.orEmpty()}|${season ?: 0}|${episode ?: 0}"
                }
                !hdvbIframe.isNullOrBlank() -> {
                    "hdvb|${season ?: 0}|${episode ?: 0}||$hdvbIframe"
                }
                !veoContentId.isNullOrBlank() && rawProvider.equals("veoveo", ignoreCase = true) -> {
                    "veo:$veoContentId:${season ?: 0}:${episode ?: 0}"
                }
                audioIndex != null && kpId != null -> {
                    "collaps|$kpId|${season ?: 0}|${episode ?: 0}|$audioIndex"
                }
                else -> return null
            }
        } else if (locked && key.startsWith("alloha|", ignoreCase = true) && !key.startsWith("alloha|locked|", ignoreCase = true)) {
            key = "alloha|locked|" + key.substring("alloha|".length)
        }

        val label = obj.str("label", "name", "translator", "voice", "title") ?: "Озвучка"
        val provider = StreamVoiceGrouping.canonicalBalancerName(rawProvider ?: inferProviderFromKey(key), key)
        val parsedAlloha = if (AllohaKeyParser.isAllohaKey(key)) AllohaKeyParser.parse(key) else null
        val qualityStr = obj.str("quality")
        val resList = buildList {
            extractArray(obj, "resolutions", "qualities").orEmpty().forEach { el ->
                if (el.isJsonPrimitive) {
                    el.asString.filter { c -> c.isDigit() }.toIntOrNull()?.takeIf { it > 0 }?.let { add(it) }
                }
            }
            if (obj.boolVal("uhd") == true) add(2160)
            StreamVoiceGrouping.parseQualityHeight(qualityStr)?.let { add(it) }
        }.distinct().sortedDescending()

        val qualityMap = if (resList.isNotEmpty()) {
            resList.associateWith { key }
        } else {
            emptyMap()
        }

        return StreamVoiceOption(
            label = label,
            playbackKey = key,
            provider = provider,
            quality = qualityStr ?: resList.firstOrNull()?.let { "${it}p" },
            isLocked = locked,
            kpId = kpId,
            resolutions = resList,
            season = season ?: parsedAlloha?.season,
            episode = episode ?: parsedAlloha?.episode,
            audioIndex = audioIndex,
            qualityPlaybackKeys = qualityMap
        )
    }

    fun parseTorrents(root: JsonElement): List<TorrentEntry> {
        val obj = root.asObj()
        val result = mutableListOf<TorrentEntry>()
        val topArr = extractArray(root, "data", "torrents", "items", "results")
        if (topArr != null) {
            topArr.forEach { el ->
                parseTorrentObj(el.asObj(), fallbackSeason = null)?.let { result.add(it) }
            }
        }
        val seasonsArr = obj?.let { extractArray(it, "seasons") }
        if (seasonsArr != null) {
            seasonsArr.forEach { sEl ->
                val sObj = sEl.asObj() ?: return@forEach
                val sNum = sObj.intVal("season", "season_number")
                extractArray(sObj, "data", "torrents", "items").orEmpty().forEach { el ->
                    parseTorrentObj(el.asObj(), fallbackSeason = sNum)?.let { result.add(it) }
                }
            }
        }
        return result.toList()
    }

    private fun parseTorrentObj(o: JsonObject?, fallbackSeason: Int?): TorrentEntry? {
        o ?: return null
        val link = o.str("magnet", "link", "url", "torrent_url") ?: return null
        val title = o.str("title", "name") ?: return null
        val rawSizeEl = o.get("size_bytes") ?: o.get("sizeBytes") ?: o.get("size")
        val sizeBytes = parseSizeBytes(rawSizeEl) ?: 0L
        val sizeText = o.str("size_text", "sizeText", "size_str")
            ?: rawSizeEl?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()
                ?.takeIf { it.any { ch -> ch.isLetter() } }
            ?: if (sizeBytes > 0) formatBytes(sizeBytes) else ""
        val isScreen = o.boolVal("is_screen", "isScreen", "camrip", "screen") == true ||
            title.contains("TS", ignoreCase = false) ||
            title.contains("CAMRip", ignoreCase = true)
        val explicitHash = o.str("info_hash", "infoHash", "hash")
            ?: BTIH_REGEX.find(link)?.groupValues?.getOrNull(1)
        val rawQuality = o.str("quality")?.let { q ->
            val num = q.toIntOrNull()
            if (num != null) "${num}p" else q
        } ?: inferQualityFromTorrentTitle(title)
        val voicesList = o.strList("voices")
        val voice = o.str("voice", "translator", "audio")
            ?: voicesList.takeIf { it.isNotEmpty() }?.joinToString(", ")
        val dateTsRaw = o.longVal("date_ts", "dateTs", "published_ts") ?: 0L
        val dateTsMs = when {
            dateTsRaw in 1L..9_999_999_999L -> dateTsRaw * 1000L
            dateTsRaw > 9_999_999_999L -> dateTsRaw
            else -> 0L
        }
        val rawDateStr = o.str("date", "published_at", "pubDate")
        val formattedDate = formatTorrentDate(rawDateStr, dateTsMs)
        val parsedTs = if (dateTsMs > 0L) dateTsMs else parseDateStringToMillis(rawDateStr)
        val seasonNum = o.intVal("season") ?: fallbackSeason ?: inferSeasonFromTitle(title)

        return TorrentEntry(
            title = title,
            magnetOrUrl = link,
            sizeBytes = sizeBytes,
            sizeText = sizeText,
            seeders = o.intVal("seeders", "seeds") ?: 0,
            peers = o.intVal("peers", "leechers") ?: 0,
            quality = rawQuality,
            voice = voice,
            tracker = o.str("tracker", "source"),
            isScreen = isScreen,
            infoHash = explicitHash?.lowercase(),
            publishedAt = formattedDate,
            publishedTimestamp = parsedTs,
            season = seasonNum
        )
    }

    private fun parseSizeBytes(el: JsonElement?): Long? {
        if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        if (prim.isNumber) return runCatching { prim.asLong }.getOrNull()
        val raw = prim.asString.trim()
        raw.toLongOrNull()?.let { return it }
        val norm = raw.replace('\u00A0', ' ').replace(',', '.')
        val m = SIZE_REGEX.find(norm) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        val unit = m.groupValues[2].lowercase(Locale.ROOT).trimEnd('.')
        val mult = when {
            unit.startsWith("tb") || unit.startsWith("тб") -> 1024L * 1024L * 1024L * 1024L
            unit.startsWith("gb") || unit.startsWith("гб") -> 1024L * 1024L * 1024L
            unit.startsWith("mb") || unit.startsWith("мб") -> 1024L * 1024L
            unit.startsWith("kb") || unit.startsWith("кб") -> 1024L
            else -> return null
        }
        return (value * mult).toLong()
    }

    private fun inferQualityFromTorrentTitle(title: String): String? {
        val lower = title.lowercase(Locale.ROOT)
        return when {
            lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> "2160p"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") -> "480p"
            else -> null
        }
    }

    private fun inferSeasonFromTitle(title: String): Int? {
        val m = SEASON_PREFIX_REGEX.find(title) ?: SEASON_SUFFIX_REGEX.find(title)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..99 }
    }

    private fun formatTorrentDate(rawDate: String?, tsMs: Long): String? {
        val fmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
        if (tsMs > 0L) {
            return fmt.format(Date(tsMs))
        }
        val clean = rawDate?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val parsed = parseDateStringToMillis(clean)
        return if (parsed > 0L) fmt.format(Date(parsed)) else clean
    }

    private fun parseDateStringToMillis(raw: String?): Long {
        val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return 0L
        val patterns = listOf(
            "dd.MM.yyyy",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
            "EEE, dd MMM yyyy HH:mm:ss Z"
        )
        for (pattern in patterns) {
            val sdf = SimpleDateFormat(pattern, Locale.US)
            val parsed = runCatching { sdf.parse(clean)?.time }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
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
        val creditsArr = creditsRoot?.let { extractArray(it, "data", "items", "credits", "cast", "movies", "results") }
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
            photoUrl = resolveImageUrl(obj.str("photo", "photo_url", "profile_url", "profile_path", "avatar")),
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
            photoUrl = resolveImageUrl(obj.str("photo", "photo_url", "profile_url", "profile_path", "avatar"))
        )
    }

    private fun extractYoutubeKey(url: String): String? {
        val trimmed = url.trim()
        val watchKey = YOUTUBE_V_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (!watchKey.isNullOrBlank()) return watchKey
        return YOUTUBE_SHORT_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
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

    companion object {
        private val BTIH_REGEX = Regex("btih:([0-9a-fA-F]{40}|[A-Za-z2-7]{32})", RegexOption.IGNORE_CASE)
        private val SIZE_REGEX = Regex("^([\\d.]+)\\s*([A-Za-zА-Яа-яЁё.]+)$")
        private val SEASON_PREFIX_REGEX =
            Regex("(?:season|сезон|sezon|\\bs)\\s*[._-]?\\s*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
        private val SEASON_SUFFIX_REGEX =
            Regex("\\b(\\d{1,2})\\s*[._-]?\\s*(?:season|сезон|sezon)", RegexOption.IGNORE_CASE)
        private val YOUTUBE_V_REGEX = Regex("[?&]v=([A-Za-z0-9_-]{6,})")
        private val YOUTUBE_SHORT_REGEX = Regex("youtu\\.be/([A-Za-z0-9_-]{6,})")
    }
}
