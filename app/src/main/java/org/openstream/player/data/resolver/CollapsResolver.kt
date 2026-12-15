package org.openstream.player.data.resolver

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.core.model.AdSkipInterval
import org.openstream.player.core.model.ExternalSubtitle
import org.openstream.player.core.model.QualityUrl
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.core.model.StreamEpisodeOption
import org.openstream.player.core.model.StreamSeasonOption
import org.openstream.player.core.model.StreamVoiceOption
import org.openstream.player.core.model.VideoSourcesBundle
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

data class CollapsMedia(
    val hls: String?,
    val dash: String?,
    val dasha: String?,
    val audio: Map<Int, String>,
    val subtitles: List<ExternalSubtitle>,
    val adSkips: List<AdSkipInterval>
)

class CollapsResolver(
    private val client: OkHttpClient
) {
    private val embedCache = ConcurrentHashMap<String, Pair<Long, Map<String, CollapsMedia>>>()
    private val resolvedCache = ConcurrentHashMap<String, Pair<Long, ResolvedStream>>()

    fun resolveFromKey(payload: String, forceRefresh: Boolean = false): ResolvedStream {
        val parts = payload.split('|')
        val kp = parts.getOrNull(0)?.trim().orEmpty()
        if (kp.isEmpty() || kp == "0") {
            error("Collaps: отсутствует Kinopoisk/IMDb ID")
        }
        val season = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
        val episode = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
        val cacheKey = "$kp|$season|$episode"

        if (!forceRefresh) {
            resolvedCache[cacheKey]?.let { (ts, value) ->
                if (System.currentTimeMillis() - ts < CACHE_MS) return value
            }
        }

        val media = resolveMedia(kp, season, episode, forceRefresh)
        val hls = media.hls
        val preferredDash = if (VideoCodecSupport.hasHardwareAv1(1080)) media.dasha else null
        val dash = preferredDash ?: media.dash ?: media.dasha
        if (hls == null && dash == null) {
            error("Collaps: поток не найден")
        }

        val directUrls = buildList {
            if (dash != null) {
                add(QualityUrl("FullHD", dash))
                add(QualityUrl("Auto", dash))
            }
            if (hls != null) {
                add(QualityUrl("High", hls))
                add(QualityUrl("720p", hls))
            }
        }

        val resolved = ResolvedStream(
            hlsUrl = hls ?: dash,
            dashUrl = dash,
            directUrls = directUrls,
            headers = mapOf("User-Agent" to UA),
            subtitles = media.subtitles,
            audioLabels = media.audio,
            adSkips = media.adSkips,
            providerName = "Collaps"
        )
        if (resolvedCache.size > 500) resolvedCache.clear()
        resolvedCache[cacheKey] = System.currentTimeMillis() to resolved
        return resolved
    }

    fun catalog(id: String, isSeries: Boolean): VideoSourcesBundle? {
        val allMap = loadAll(id, fresh = false)
        if (allMap.isEmpty()) return null
        val movieMedia = allMap["0|0"]
        if (movieMedia != null && !isSeries) {
            val voices = buildVoices(movieMedia, id, 0, 0, listOf(1080, 720))
            if (voices.isNotEmpty()) {
                return VideoSourcesBundle(voices = voices, isSeries = false, kpId = id.toLongOrNull())
            }
        }
        if (isSeries) {
            val grouped = linkedMapOf<Int, MutableList<Pair<Int, CollapsMedia>>>()
            for ((key, media) in allMap) {
                val segs = key.split('|').mapNotNull { it.toIntOrNull() }
                if (segs.size != 2 || segs[0] <= 0) continue
                grouped.getOrPut(segs[0]) { mutableListOf() }.add(segs[1] to media)
            }
            val seasons = grouped.keys.sorted().mapNotNull { sNum ->
                val eps = grouped[sNum].orEmpty()
                    .sortedBy { it.first }
                    .mapNotNull { (eNum, m) ->
                        val voices = buildVoices(m, id, sNum, eNum, listOf(1080, 720))
                        if (voices.isEmpty()) null else {
                            StreamEpisodeOption(
                                season = sNum,
                                episode = eNum,
                                title = "Серия $eNum",
                                voices = voices
                            )
                        }
                    }
                if (eps.isEmpty()) null else StreamSeasonOption(sNum, "Сезон $sNum", eps)
            }
            if (seasons.isNotEmpty()) {
                return VideoSourcesBundle(seasons = seasons, isSeries = true, kpId = id.toLongOrNull())
            }
        }
        return null
    }

    private fun buildVoices(
        media: CollapsMedia,
        id: String,
        season: Int,
        episode: Int,
        resolutions: List<Int>
    ): List<StreamVoiceOption> {
        return media.audio.map { (audioIndex, label) ->
            StreamVoiceOption(
                label = label,
                playbackKey = "collaps|$id|$season|$episode|$audioIndex",
                provider = "Collaps",
                kpId = id.toLongOrNull(),
                resolutions = resolutions,
                season = season,
                episode = episode,
                audioIndex = audioIndex
            )
        }
    }

    private fun resolveMedia(kp: String, season: Int, episode: Int, fresh: Boolean): CollapsMedia {
        val map = loadAll(kp, fresh)
        map["$season|$episode"]?.let { return it }
        if (season <= 0) {
            map["0|0"]?.let { return it }
        }
        error("Collaps: серия S${season}E${episode} не найдена")
    }

    private fun loadAll(kp: String, fresh: Boolean): Map<String, CollapsMedia> {
        if (!fresh) {
            embedCache[kp]?.let { (ts, cached) ->
                if (System.currentTimeMillis() - ts < CACHE_MS) return cached
            }
        }
        val kind = if (kp.startsWith("tt", ignoreCase = false)) "imdb" else "kp"
        val req = Request.Builder()
            .url("$EMBED_BASE/embed/$kind/$kp")
            .header("User-Agent", UA)
            .header("Accept", "text/html")
            .build()

        val html = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Collaps: HTTP ${resp.code}")
            resp.body?.string().orEmpty()
        }

        val parsed = parseHtml(html)
        if (parsed.isEmpty()) error("Collaps: поток отсутствует в ответе")
        if (embedCache.size > 200) embedCache.clear()
        embedCache[kp] = System.currentTimeMillis() to parsed
        return parsed
    }

    fun parseHtml(html: String): Map<String, CollapsMedia> {
        val playerIdx = html.indexOf("makePlayer(")
        if (playerIdx < 0) return emptyMap()

        val seasonsEl = jsonAfter(html, "seasons:", playerIdx)
        val seasonsArr = seasonsEl?.takeIf { it.isJsonArray }?.asJsonArray
        if (seasonsArr != null && seasonsArr.size() > 0) {
            val map = LinkedHashMap<String, CollapsMedia>()
            for (seasonEl in seasonsArr) {
                val seasonObj = seasonEl.asObjOrNull() ?: continue
                if (seasonObj.get("blocked")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) continue
                val seasonNum = seasonObj.get("season")?.asPositiveIntOrNull() ?: continue
                val epsArr = seasonObj.get("episodes")?.takeIf { it.isJsonArray }?.asJsonArray ?: continue
                for (epEl in epsArr) {
                    val epObj = epEl.asObjOrNull() ?: continue
                    val epNum = epObj.get("episode")?.asPositiveIntOrNull() ?: continue
                    val media = buildMedia(
                        hls = epObj.httpUrl("hls"),
                        dash = epObj.httpUrl("dash"),
                        dasha = epObj.httpUrl("dasha"),
                        audio = epObj.get("audio"),
                        cc = epObj.get("cc"),
                        sections = epObj.get("sections")
                    )
                    if (media != null) {
                        map["$seasonNum|$epNum"] = media
                    }
                }
            }
            return map
        }

        val sourceIdx = html.indexOf("source:", playerIdx)
        if (sourceIdx >= 0) {
            val single = buildMedia(
                hls = stringAfter(html, "hls", sourceIdx),
                dash = stringAfter(html, "dash", sourceIdx),
                dasha = stringAfter(html, "dasha", sourceIdx),
                audio = jsonAfter(html, "audio:", sourceIdx),
                cc = jsonAfter(html, "cc:", sourceIdx),
                sections = jsonAfter(html, "sections:", sourceIdx)
            )
            if (single != null) {
                return mapOf("0|0" to single)
            }
        }
        return emptyMap()
    }

    private fun buildMedia(
        hls: String?,
        dash: String?,
        dasha: String?,
        audio: JsonElement?,
        cc: JsonElement?,
        sections: JsonElement?
    ): CollapsMedia? {
        if (hls == null && dash == null && dasha == null) return null
        return CollapsMedia(
            hls = hls,
            dash = dash,
            dasha = dasha,
            audio = parseAudioLabels(audio),
            subtitles = parseSubtitles(cc),
            adSkips = parseAdSkips(sections)
        )
    }

    private fun parseAudioLabels(audio: JsonElement?): Map<Int, String> {
        val obj = audio?.asObjOrNull() ?: return emptyMap()
        val namesArr = obj.get("names")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyMap()
        val defaultIndices = (0 until namesArr.size()).toList()
        val orderArr = obj.get("order")?.takeIf { it.isJsonArray }?.asJsonArray
        val orderedIndices = if (orderArr != null) {
            orderArr.mapNotNull { it.asStringOrNull()?.trim()?.toIntOrNull() }
                .ifEmpty { defaultIndices }
        } else {
            defaultIndices
        }

        val map = LinkedHashMap<Int, String>()
        val seenNames = HashSet<String>()
        for (idx in orderedIndices) {
            if (idx !in 0 until namesArr.size()) continue
            val label = namesArr.get(idx)?.asStringOrNull()?.trim().orEmpty()
            if (label.isNotBlank() && !label.equals("delete", ignoreCase = true) && seenNames.add(label)) {
                map[idx] = label
            }
        }
        return map
    }

    private fun parseSubtitles(cc: JsonElement?): List<ExternalSubtitle> {
        val arr = cc?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = mutableListOf<ExternalSubtitle>()
        for (el in arr) {
            val obj = el.asObjOrNull() ?: continue
            val url = obj.httpUrl("url") ?: continue
            val rawName = obj.get("name")?.asStringOrNull().orEmpty()
            val cleanName = TRAILING_INDEX_REGEX.matcher(rawName).replaceAll("").trim()
            list.add(ExternalSubtitle(label = cleanName.ifEmpty { "Субтитры" }, language = "", url = url, isDefault = false))
        }
        return list
    }

    private fun parseAdSkips(sections: JsonElement?): List<AdSkipInterval> {
        val arr = sections?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val result = mutableListOf<AdSkipInterval>()
        for (el in arr) {
            val obj = el.asObjOrNull() ?: continue
            val type = obj.get("type")?.asStringOrNull() ?: continue
            if (type != "ads") continue
            val startSec = obj.get("start")?.asStringOrNull()?.toDoubleOrNull() ?: continue
            val endSec = obj.get("end")?.asStringOrNull()?.toDoubleOrNull() ?: continue
            if (endSec > startSec) {
                result.add(AdSkipInterval((startSec * 1000.0).toLong(), (endSec * 1000.0).toLong()))
            }
        }
        return result
    }

    private fun stringAfter(text: String, key: String, from: Int): String? {
        val matcher = Pattern.compile("\\b$key:\\s*\"([^\"]+)\"").matcher(text)
        if (!matcher.find(from)) return null
        val value = matcher.group(1)?.trim().orEmpty()
        return value.takeIf { it.startsWith("http") }
    }

    private fun jsonAfter(text: String, marker: String, from: Int): JsonElement? {
        val markerIdx = text.indexOf(marker, from)
        if (markerIdx < 0) return null
        var start = markerIdx + marker.length
        while (start < text.length && text[start] != '[' && text[start] != '{') {
            start++
        }
        val slice = sliceJson(text, start) ?: return null
        return runCatching { JsonParser.parseString(slice) }.getOrNull()
    }

    private fun sliceJson(text: String, start: Int): String? {
        if (start >= text.length) return null
        val open = text[start]
        if (open != '[' && open != '{') return null
        val close = if (open == '[') ']' else '}'
        var i = start
        var inQuotes = false
        var depth = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') inQuotes = false else if (ch == '\\') i++
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return text.substring(start, i + 1)
                    }
                }
            }
            i++
        }
        return null
    }

    private fun JsonElement.asObjOrNull(): JsonObject? = if (isJsonObject) asJsonObject else null
    private fun JsonElement.asStringOrNull(): String? = if (isJsonPrimitive) asString else null
    private fun JsonElement.asPositiveIntOrNull(): Int? =
        asStringOrNull()?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    private fun JsonObject.httpUrl(key: String): String? {
        val value = get(key)?.asStringOrNull()?.trim() ?: return null
        return value.takeIf { it.startsWith("http") }
    }

    companion object {
        private const val EMBED_BASE = "https://api.nextembed.ws"
        private const val CACHE_MS = 1_200_000L
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0 Safari/537.36"
        private val TRAILING_INDEX_REGEX = Pattern.compile("\\s*-\\s*\\d+\\s*$")
    }
}
