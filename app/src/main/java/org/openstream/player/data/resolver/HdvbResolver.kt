package org.openstream.player.data.resolver

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.openstream.player.core.model.ResolvedStream
import java.util.Locale
import java.util.regex.Pattern

class HdvbResolver(
    private val client: OkHttpClient
) {
    private data class IframeInit(val href: String, val key: String, val file: String)

    fun resolveFromKey(payload: String): ResolvedStream {
        val trimmed = payload.trim()
        if (trimmed.isEmpty()) error("HDVB: пустой ключ")

        val season: Int?
        val episode: Int?
        val translator: String?
        val iframe: String

        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            season = null
            episode = null
            translator = null
            iframe = trimmed
        } else {
            val parts = trimmed.split('|', limit = 4)
            if (parts.size < 4) error("HDVB: неверный формат ключа")
            season = parts[0].trim().toIntOrNull()
            episode = parts[1].trim().toIntOrNull()
            translator = parts[2].trim().takeIf { it.isNotEmpty() }
            iframe = parts[3].trim()
        }

        if (iframe.isBlank()) error("HDVB: пустой iframe URL")
        val origin = playerOrigin(iframe)
        if (origin.isBlank()) error("HDVB: не удалось определить origin")

        val m3u8 = if (season != null && episode != null && season > 0 && episode > 0) {
            resolveSeriesM3u8(iframe, season, episode, translator)
        } else {
            resolveMovieM3u8(iframe, translator)
        } ?: error("HDVB: ссылка m3u8 не найдена")

        return ResolvedStream(
            hlsUrl = m3u8,
            headers = playbackHeaders(origin),
            providerName = "HDVB"
        )
    }

    private fun resolveMovieM3u8(iframe: String, translator: String?): String? {
        val origin = playerOrigin(iframe)
        if (origin.isBlank()) return null
        val init = loadIframeInit(iframe, origin) ?: return null
        return followPlaylist(origin, init.href, init.key, init.file, null, null, translator, iframe)
    }

    private fun resolveSeriesM3u8(
        iframe: String,
        season: Int,
        episode: Int,
        translator: String?
    ): String? {
        val origin = playerOrigin(iframe)
        if (origin.isBlank()) return null
        val init = loadIframeInit(iframe, origin) ?: return null
        return followPlaylist(origin, init.href, init.key, init.file, season, episode, translator, iframe)
    }

    private fun loadIframeInit(iframe: String, origin: String): IframeInit? {
        val req = Request.Builder()
            .url(iframe)
            .header("User-Agent", UA)
            .header("Referer", "$origin/")
            .build()
        val html = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            resp.body?.string().orEmpty()
        }
        return parseIframeInit(html)
    }

    private fun parseIframeInit(html: String): IframeInit? {
        val href = extractRegexGroup(HREF_PATTERN, html)?.replace("\\/", "/") ?: return null
        val key = extractRegexGroup(KEY_PATTERN, html)?.replace("\\/", "/") ?: return null
        val rawFile = extractRegexGroup(FILE_PATTERN, html)?.replace("\\/", "/") ?: return null
        val file = cleanPlaylistFile(rawFile)
        return if (file.isBlank()) null else IframeInit(href, key, file)
    }

    private fun followPlaylist(
        origin: String,
        href: String,
        key: String,
        file: String,
        season: Int?,
        episode: Int?,
        translator: String?,
        iframe: String
    ): String? {
        var url = "https://$PLAYLIST_VID.$href/playlist/$file.txt"
        repeat(3) {
            val body = postPlaylist(origin, url, key) ?: return null
            extractM3u8(body)?.let { return it }

            if (body.trimStart().startsWith("[")) {
                val nextFile = if (season != null && episode != null && season > 0 && episode > 0) {
                    pickSerialVoiceFile(body, season, episode, translator, iframe)
                } else {
                    pickMovieVoiceFile(body, translator, iframe)
                } ?: return null
                return followPlaylist(origin, href, key, nextFile, null, null, null, iframe)
            }

            val nextRawFile = extractRegexGroup(FILE_PATTERN, body) ?: return null
            val cleanFile = cleanPlaylistFile(nextRawFile.replace("\\/", "/"))
            url = "https://$PLAYLIST_VID.$href/playlist/$cleanFile.txt"
        }
        return null
    }

    private fun postPlaylist(origin: String, url: String, key: String): String? {
        val req = Request.Builder()
            .url(url)
            .post("".toRequestBody(null as okhttp3.MediaType?))
            .header("User-Agent", UA)
            .header("Origin", origin)
            .header("Referer", "$origin/")
            .header("x-csrf-token", key)
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }

    private fun extractM3u8(body: String): String? {
        val found = M3U8_REGEX.find(body)?.value ?: return null
        return found.replace("\\", "").trim().takeIf { it.isNotEmpty() }
    }

    private fun pickMovieVoiceFile(body: String, translator: String?, iframe: String): String? {
        val arr = runCatching { JsonParser.parseString(body) }.getOrNull()
            ?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        if (arr.size() == 0) return null
        val contentHash = iframeContentHash(iframe)
        val first = arr.get(0)
        if (!first.isJsonObject || !first.asJsonObject.has("folder")) {
            return pickVoiceFromFolder(arr, translator, contentHash)
        }
        for (el in arr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val file = obj.get("file")?.takeIf { !it.isJsonNull }?.asString
                ?.let { cleanPlaylistFile(it) }?.takeIf { it.isNotBlank() }
            if (file != null && ((translator.isNullOrBlank() && contentHash.isNullOrBlank()) ||
                    voiceObjMatches(obj, file, translator, contentHash))
            ) {
                return file
            }
            val folder = obj.getAsJsonArray("folder")
            if (folder != null) {
                pickVoiceFromFolder(folder, translator, contentHash)?.let { return it }
            }
        }
        return null
    }

    private fun pickSerialVoiceFile(
        body: String,
        season: Int,
        episode: Int,
        translator: String?,
        iframe: String
    ): String? {
        val arr = runCatching { JsonParser.parseString(body) }.getOrNull()
            ?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val contentHash = iframeContentHash(iframe)

        for (seasonEl in arr) {
            if (!seasonEl.isJsonObject) continue
            val seasonObj = seasonEl.asJsonObject
            val seasonNum = seasonObj.get("id")?.takeIf { !it.isJsonNull }?.asInt
                ?: seasonObj.get("season")?.takeIf { !it.isJsonNull }?.asInt
                ?: continue
            if (seasonNum != season) continue

            val epsArr = seasonObj.getAsJsonArray("folder") ?: continue
            for (epEl in epsArr) {
                if (!epEl.isJsonObject) continue
                val epObj = epEl.asJsonObject
                val epNum = epObj.get("episode")?.takeIf { !it.isJsonNull }?.asInt ?: continue
                if (epNum != episode) continue

                val directFile = epObj.get("file")?.takeIf { !it.isJsonNull }?.asString
                    ?.let { cleanPlaylistFile(it) }?.takeIf { it.isNotBlank() }
                if (directFile != null) return directFile

                val voicesArr = epObj.getAsJsonArray("folder") ?: continue
                pickVoiceFromFolder(voicesArr, translator, contentHash)?.let { return it }
            }
        }
        return null
    }

    private fun pickVoiceFromFolder(
        voices: JsonArray,
        translator: String?,
        contentHash: String?
    ): String? {
        if (voices.size() == 0) return null
        if (voices.size() == 1) {
            val obj = voices.get(0).takeIf { it.isJsonObject }?.asJsonObject ?: return null
            return obj.get("file")?.takeIf { !it.isJsonNull }?.asString
                ?.let { cleanPlaylistFile(it) }?.takeIf { it.isNotBlank() }
        }

        var firstAvailable: String? = null
        for (el in voices) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val file = obj.get("file")?.takeIf { !it.isJsonNull }?.asString
                ?.let { cleanPlaylistFile(it) }?.takeIf { it.isNotBlank() } ?: continue
            if (firstAvailable == null) firstAvailable = file
            if (voiceObjMatches(obj, file, translator, contentHash)) {
                return file
            }
        }
        return if (translator.isNullOrBlank() && contentHash.isNullOrBlank()) firstAvailable else null
    }

    private fun voiceObjMatches(
        voiceObj: JsonObject,
        file: String,
        translator: String?,
        contentHash: String?
    ): Boolean {
        if (!contentHash.isNullOrBlank()) {
            val sb = StringBuilder().append(file).append(' ').append(voiceObjLabel(voiceObj))
            for ((k, v) in voiceObj.entrySet()) {
                if (!v.isJsonNull && (v.isJsonPrimitive || k.equals("id", ignoreCase = true))) {
                    sb.append(' ').append(v.asString)
                }
            }
            if (sb.toString().lowercase(Locale.ROOT).contains(contentHash)) return true
        }
        if (translator.isNullOrBlank()) return false
        return voiceLabelsMatch(translator, voiceObjLabel(voiceObj))
    }

    private fun voiceObjLabel(voiceObj: JsonObject): String {
        for (key in listOf("translator", "title", "label", "voice", "voice_name", "name")) {
            val v = voiceObj.get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }
                ?.asString?.trim()
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }

    private fun voiceLabelsMatch(label: String, candidate: String): Boolean {
        val a = normVoiceLabel(label)
        val b = normVoiceLabel(candidate)
        if (a.isBlank() || b.isBlank()) return false
        if (a == b || a.contains(b) || b.contains(a)) return true
        val wordsA = a.split(' ').filter { it.length >= 3 }
        val wordsB = b.split(' ').filter { it.length >= 3 }
        return (wordsA.isNotEmpty() && wordsA.all { b.contains(it) }) ||
            (wordsB.isNotEmpty() && wordsB.all { a.contains(it) })
    }

    private fun normVoiceLabel(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(Regex("[\\[\\]()«»\"'.,]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun iframeContentHash(iframe: String): String? =
        IFRAME_CONTENT_HASH.find(iframe)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)

    private fun cleanPlaylistFile(raw: String): String =
        raw.trim()
            .removePrefix("/playlist/")
            .removePrefix("/")
            .removeSuffix(".txt")

    fun playerOrigin(iframe: String): String =
        ORIGIN_REGEX.find(iframe.trim())?.groupValues?.getOrNull(1).orEmpty()

    fun playbackHeaders(playerOrigin: String): Map<String, String> {
        val clean = playerOrigin.trim().trimEnd('/')
        return if (clean.isBlank()) {
            mapOf("User-Agent" to UA)
        } else {
            mapOf(
                "User-Agent" to UA,
                "Referer" to "$clean/",
                "Origin" to clean
            )
        }
    }

    private fun extractRegexGroup(pattern: Pattern, input: String): String? {
        val m = pattern.matcher(input)
        return if (m.find()) m.group(1) else null
    }

    companion object {
        private const val PLAYLIST_VID = "vid11"
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

        private val M3U8_REGEX = Regex("https?://[^\\s\"'\\\\]+\\.m3u8")
        private val IFRAME_CONTENT_HASH = Regex("/(?:serial|movie)/([0-9a-f]{16,})/")
        private val ORIGIN_REGEX = Regex("(https?://[^/]+)")
        private val HREF_PATTERN = Pattern.compile("\"href\":\"([^\"]+)\"")
        private val KEY_PATTERN = Pattern.compile("\"key\":\"([^\"]+)\"")
        private val FILE_PATTERN = Pattern.compile("\"file\":\"([^\"]+)\"")
    }
}
