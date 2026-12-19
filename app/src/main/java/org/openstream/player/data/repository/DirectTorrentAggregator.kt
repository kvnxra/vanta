package org.openstream.player.data.repository

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.core.model.TorrentEntry
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

enum class TorrentSortMode {
    SEEDERS_AND_QUALITY,
    QUALITY_THEN_SEEDERS
}

data class TorrentAggregationResult(
    val items: List<TorrentEntry>,
    val compatCount: Int,
    val indexerCount: Int,
    val indexerStatusCode: Int? = null,
    val indexerError: String? = null
)

class DirectTorrentAggregator(
    private val httpClient: OkHttpClient,
    private val indexerUrlProvider: () -> String = { "" },
    private val indexerApiKeyProvider: () -> String = { "" }
) {

    suspend fun aggregate(
        compatTorrents: List<TorrentEntry>,
        query: String,
        includeScreen: Boolean,
        sortMode: TorrentSortMode = TorrentSortMode.SEEDERS_AND_QUALITY
    ): TorrentAggregationResult = withContext(Dispatchers.IO) {
        val baseUrl = indexerUrlProvider().trim()
        val apiKey = indexerApiKeyProvider().trim()
        var indexerEntries: List<TorrentEntry> = emptyList()
        var indexerStatus: Int? = null
        var indexerError: String? = null

        if (baseUrl.isNotBlank() && query.isNotBlank()) {
            val url = buildIndexerSearchUrl(baseUrl, query.trim(), apiKey)
            if (url == null) {
                indexerError = "Неверный URL индексатора"
            } else {
                runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "application/json, application/xml, text/xml, */*")
                        .get()
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        indexerStatus = resp.code
                        if (!resp.isSuccessful) {
                            error("Индексатор HTTP ${resp.code}")
                        }
                        val body = resp.body?.string().orEmpty().trim()
                        when {
                            body.startsWith("[") || body.startsWith("{") -> parseJacRedJson(body)
                            body.startsWith("<") -> parseTorznabXml(body)
                            else -> emptyList()
                        }
                    }
                }.onSuccess { list ->
                    indexerEntries = list
                }.onFailure { err ->
                    indexerError = err.message ?: "Ошибка опроса индексатора"
                }
            }
        }

        val merged = withContext(Dispatchers.Default) {
            mergeAndDeduplicate(
                entries = compatTorrents + indexerEntries,
                excludeCamRip = !includeScreen,
                sortMode = sortMode
            ).toList()
        }

        TorrentAggregationResult(
            items = merged,
            compatCount = compatTorrents.size,
            indexerCount = indexerEntries.size,
            indexerStatusCode = indexerStatus,
            indexerError = indexerError
        )
    }

    fun mergeAndDeduplicate(
        entries: List<TorrentEntry>,
        excludeCamRip: Boolean,
        sortMode: TorrentSortMode = TorrentSortMode.SEEDERS_AND_QUALITY
    ): List<TorrentEntry> {
        val filtered = if (excludeCamRip) {
            entries.filterNot { isCamOrTs(it) }
        } else {
            entries
        }

        val byKey = LinkedHashMap<String, TorrentEntry>()
        for (entry in filtered) {
            val hash = extractInfoHash(entry)
            val normalizedEntry = if (hash != null && entry.infoHash != hash) {
                entry.copy(infoHash = hash)
            } else {
                entry
            }
            val dedupKey = hash?.let { "hash:$it" } ?: fallbackDedupKey(normalizedEntry)
            val existing = byKey[dedupKey]
            if (existing == null) {
                byKey[dedupKey] = normalizedEntry
            } else {
                byKey[dedupKey] = pickBetterEntry(existing, normalizedEntry)
            }
        }

        val comparator = when (sortMode) {
            TorrentSortMode.SEEDERS_AND_QUALITY -> compareByDescending<TorrentEntry> { it.seeders }
                .thenByDescending { qualityRank(it) }
                .thenByDescending { it.sizeBytes }
            TorrentSortMode.QUALITY_THEN_SEEDERS -> compareByDescending<TorrentEntry> { qualityRank(it) }
                .thenByDescending { it.seeders }
                .thenByDescending { it.sizeBytes }
        }
        return byKey.values.sortedWith(comparator)
    }

    fun buildIndexerSearchUrl(baseUrl: String, query: String, apiKey: String): HttpUrl? {
        val parsed = baseUrl.trim().toHttpUrlOrNull() ?: return null
        val lower = baseUrl.lowercase(Locale.ROOT)
        val isJacRed = lower.contains("jacred") || lower.contains("/api/v1.0/torrents")
        return if (isJacRed) {
            val builder = if (parsed.encodedPath == "/" || parsed.encodedPath.isBlank()) {
                parsed.newBuilder().addPathSegments("api/v1.0/torrents")
            } else {
                parsed.newBuilder()
            }
            builder.addQueryParameter("search", query)
            if (apiKey.isNotBlank()) builder.addQueryParameter("apikey", apiKey)
            builder.build()
        } else {
            parsed.newBuilder()
                .addQueryParameter("t", "search")
                .addQueryParameter("q", query)
                .apply {
                    if (apiKey.isNotBlank()) addQueryParameter("apikey", apiKey)
                }
                .build()
        }
    }

    fun parseJacRedJson(rawJson: String): List<TorrentEntry> {
        val root = runCatching { JsonParser.parseString(rawJson) }.getOrNull() ?: return emptyList()
        val arr = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject -> {
                val obj = root.asJsonObject
                listOf("results", "torrents", "items", "data")
                    .firstNotNullOfOrNull { key -> obj.get(key)?.takeIf { it.isJsonArray }?.asJsonArray }
            }
            else -> null
        } ?: return emptyList()

        return arr.mapNotNull { el ->
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val title = obj.str("title", "name") ?: return@mapNotNull null
            val magnetOrUrl = obj.str("magnet", "magnetUri", "link", "url", "torrent_url")
                ?: return@mapNotNull null
            val sizeBytes = obj.longVal("sizeBytes", "size_bytes", "size") ?: 0L
            val sizeText = obj.str("sizeName", "size_text", "sizeText")
                ?: if (sizeBytes > 0L) formatBytes(sizeBytes) else ""
            val seeders = obj.intVal("sid", "seeders", "seeds") ?: 0
            val peers = obj.intVal("pir", "peers", "leechers") ?: 0
            val quality = obj.str("quality") ?: inferQualityFromTitle(title)
            val voice = obj.str("voice", "translator", "audio")
                ?: obj.get("voices")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.mapNotNull { v -> v.takeIf { it.isJsonPrimitive }?.asString?.trim() }
                    ?.filter { it.isNotBlank() }
                    ?.joinToString(", ")
                    ?.takeIf { it.isNotBlank() }
            val tracker = obj.str("tracker", "trackerName", "source") ?: "JacRed"
            val videotype = obj.str("videotype", "video_type").orEmpty()
            val explicitHash = obj.str("hash", "infoHash", "info_hash")
            val isScreen = obj.boolVal("is_screen", "isScreen", "camrip", "screen") == true ||
                CAM_TS_REGEX.containsMatchIn("$title $videotype ${quality.orEmpty()}")
            val tsRaw = obj.longVal("date_ts", "dateTs", "createTimeTs") ?: 0L
            val tsMs = if (tsRaw in 1L..9_999_999_999L) tsRaw * 1000L else tsRaw
            val rawDate = obj.str("date", "createTime", "published_at")
            val publishedTs = if (tsMs > 0L) tsMs else parseDateToMillis(rawDate)
            val publishedAt = formatDate(rawDate, publishedTs)
            val seasonNum = obj.intVal("season") ?: inferSeasonFromTitle(title)

            val entry = TorrentEntry(
                title = title,
                magnetOrUrl = magnetOrUrl,
                sizeBytes = sizeBytes,
                sizeText = sizeText,
                seeders = seeders,
                peers = peers,
                quality = quality,
                voice = voice,
                tracker = tracker,
                isScreen = isScreen,
                infoHash = explicitHash,
                publishedAt = publishedAt,
                publishedTimestamp = publishedTs,
                season = seasonNum
            )
            extractInfoHash(entry)?.let { entry.copy(infoHash = it) } ?: entry
        }
    }

    fun parseTorznabXml(xml: String): List<TorrentEntry> {
        if (xml.isBlank()) return emptyList()
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = runCatching {
            factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        }.getOrNull() ?: return emptyList()

        val items = doc.getElementsByTagName("item")
        val result = mutableListOf<TorrentEntry>()
        for (i in 0 until items.length) {
            val item = items.item(i) as? Element ?: continue
            val title = firstChildText(item, "title")?.trim().orEmpty()
            var link = firstChildText(item, "link")?.trim().orEmpty()
            var magnet: String? = null
            var infoHash: String? = null
            var sizeBytes = 0L
            var seeders = 0
            var peers = 0
            var tracker: String? = firstChildText(item, "prowlarrindexer")?.trim()
                ?: firstChildText(item, "jackettindexer")?.trim()

            val enclosures = item.getElementsByTagName("enclosure")
            if (enclosures.length > 0) {
                val enc = enclosures.item(0) as? Element
                if (enc != null) {
                    if (link.isBlank()) link = enc.getAttribute("url").trim()
                    sizeBytes = enc.getAttribute("length").toLongOrNull() ?: sizeBytes
                }
            }

            val childNodes = item.childNodes
            for (j in 0 until childNodes.length) {
                val attrEl = childNodes.item(j) as? Element ?: continue
                if (attrEl.tagName == "torznab:attr" || attrEl.tagName == "attr") {
                    val name = attrEl.getAttribute("name").lowercase(Locale.ROOT)
                    val value = attrEl.getAttribute("value").trim()
                    when (name) {
                        "magneturl" -> if (value.isNotBlank()) magnet = value
                        "infohash" -> if (value.isNotBlank()) infoHash = value
                        "seeders" -> seeders = value.toIntOrNull() ?: seeders
                        "peers" -> peers = value.toIntOrNull() ?: peers
                        "size" -> sizeBytes = value.toLongOrNull() ?: sizeBytes
                    }
                }
            }

            val finalUrl = magnet ?: link
            if (title.isBlank() || finalUrl.isBlank()) continue
            if (tracker.isNullOrBlank()) tracker = "Torznab"
            val pubDate = firstChildText(item, "pubDate")?.trim()
            val pubTs = parseDateToMillis(pubDate)

            val entry = TorrentEntry(
                title = title,
                magnetOrUrl = finalUrl,
                sizeBytes = sizeBytes,
                sizeText = if (sizeBytes > 0L) formatBytes(sizeBytes) else "",
                seeders = seeders,
                peers = peers,
                quality = inferQualityFromTitle(title),
                tracker = tracker,
                isScreen = CAM_TS_REGEX.containsMatchIn(title),
                infoHash = infoHash,
                publishedAt = formatDate(pubDate, pubTs),
                publishedTimestamp = pubTs,
                season = inferSeasonFromTitle(title)
            )
            result.add(extractInfoHash(entry)?.let { entry.copy(infoHash = it) } ?: entry)
        }
        return result.toList()
    }

    private fun pickBetterEntry(a: TorrentEntry, b: TorrentEntry): TorrentEntry {
        val primary = if (b.seeders > a.seeders || (b.seeders == a.seeders && qualityRank(b) > qualityRank(a))) b else a
        val secondary = if (primary === a) b else a
        return primary.copy(
            quality = primary.quality ?: secondary.quality,
            voice = primary.voice ?: secondary.voice,
            sizeBytes = if (primary.sizeBytes > 0L) primary.sizeBytes else secondary.sizeBytes,
            sizeText = primary.sizeText.ifBlank { secondary.sizeText },
            tracker = primary.tracker ?: secondary.tracker,
            infoHash = primary.infoHash ?: secondary.infoHash,
            publishedAt = primary.publishedAt ?: secondary.publishedAt,
            publishedTimestamp = if (primary.publishedTimestamp > 0L) primary.publishedTimestamp else secondary.publishedTimestamp,
            season = primary.season ?: secondary.season
        )
    }

    private fun fallbackDedupKey(entry: TorrentEntry): String {
        val normalizedUrl = entry.magnetOrUrl.trim().lowercase(Locale.ROOT)
        if (normalizedUrl.startsWith("http://") || normalizedUrl.startsWith("https://")) {
            return "url:$normalizedUrl"
        }
        return "title:${entry.title.trim().lowercase(Locale.ROOT)}|${entry.sizeBytes}"
    }

    private fun firstChildText(parent: Element, tagName: String): String? {
        val list = parent.getElementsByTagName(tagName)
        return if (list.length > 0) list.item(0)?.textContent else null
    }

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val v: JsonElement = get(k) ?: continue
            if (!v.isJsonNull && v.isJsonPrimitive) {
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

    private fun JsonObject.boolVal(vararg keys: String): Boolean? {
        for (k in keys) {
            val v = get(k) ?: continue
            if (v.isJsonPrimitive) {
                if (v.asJsonPrimitive.isBoolean) return v.asBoolean
                if (v.asJsonPrimitive.isNumber) return v.asInt != 0
                val s = v.asString.trim().lowercase(Locale.ROOT)
                if (s == "true" || s == "1") return true
                if (s == "false" || s == "0") return false
            }
        }
        return null
    }

    private fun formatBytes(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) String.format(Locale.US, "%.2f ГБ", gb)
        else String.format(Locale.US, "%.0f МБ", bytes / (1024.0 * 1024.0))
    }

    companion object {
        private val BTIH_HEX_REGEX = Regex("urn:btih:([0-9a-fA-F]{40})", RegexOption.IGNORE_CASE)
        private val BTIH_BASE32_REGEX = Regex("urn:btih:([A-Z2-7]{32})", RegexOption.IGNORE_CASE)
        private val CAM_TS_REGEX = Regex(
            "(?:^|[^\\p{L}0-9])(camrip|hdcam|cam|ts|telesync|telecine|hdts|dvdscr|screener|workprint|камрип|экранка)(?:$|[^\\p{L}0-9])",
            RegexOption.IGNORE_CASE
        )

        fun isCamOrTs(entry: TorrentEntry): Boolean {
            if (entry.isScreen) return true
            val combined = "${entry.title} ${entry.quality.orEmpty()}"
            return CAM_TS_REGEX.containsMatchIn(combined)
        }

        fun qualityRank(entry: TorrentEntry): Int {
            val text = "${entry.quality.orEmpty()} ${entry.title}".lowercase(Locale.ROOT)
            return when {
                text.contains("2160") || text.contains("4k") || text.contains("uhd") -> 2160
                text.contains("1440") || text.contains("2k") || text.contains("qhd") -> 1440
                text.contains("1080") || text.contains("fhd") || text.contains("fullhd") -> 1080
                text.contains("720") || text.contains("hdrip") || text.contains("bdrip") -> 720
                text.contains("480") -> 480
                else -> 0
            }
        }

        fun inferQualityFromTitle(title: String): String? {
            val lower = title.lowercase(Locale.ROOT)
            return when {
                lower.contains("2160") || lower.contains("4k") -> "2160p"
                lower.contains("1440") -> "1440p"
                lower.contains("1080") -> "1080p"
                lower.contains("720") -> "720p"
                lower.contains("480") -> "480p"
                else -> null
            }
        }

        private val SEASON_PREFIX_REGEX =
            Regex("(?:season|сезон|sezon|\\bs)\\s*[._-]?\\s*(\\d{1,2})\\b", RegexOption.IGNORE_CASE)
        private val SEASON_SUFFIX_REGEX =
            Regex("\\b(\\d{1,2})\\s*[._-]?\\s*(?:season|сезон|sezon)", RegexOption.IGNORE_CASE)

        fun inferSeasonFromTitle(title: String): Int? {
            val m = SEASON_PREFIX_REGEX.find(title) ?: SEASON_SUFFIX_REGEX.find(title)
            return m?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..99 }
        }

        fun parseDateToMillis(raw: String?): Long {
            val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return 0L
            val patterns = listOf(
                "dd.MM.yyyy",
                "yyyy-MM-dd'T'HH:mm:ss",
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd",
                "EEE, dd MMM yyyy HH:mm:ss Z"
            )
            for (pattern in patterns) {
                val parsed = runCatching { SimpleDateFormat(pattern, Locale.US).parse(clean)?.time }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
            return 0L
        }

        fun formatDate(raw: String?, tsMs: Long): String? {
            val fmt = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
            if (tsMs > 0L) return fmt.format(Date(tsMs))
            val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val parsed = parseDateToMillis(clean)
            return if (parsed > 0L) fmt.format(Date(parsed)) else clean
        }

        fun extractInfoHash(entry: TorrentEntry): String? {
            val rawExplicit = entry.infoHash?.trim()?.takeIf { it.isNotBlank() }
            if (rawExplicit != null) {
                if (rawExplicit.length == 40 && rawExplicit.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                    return rawExplicit.lowercase(Locale.ROOT)
                }
                if (rawExplicit.length == 32) {
                    base32ToHex(rawExplicit)?.let { return it }
                }
                return rawExplicit.lowercase(Locale.ROOT)
            }
            val magnet = entry.magnetOrUrl
            BTIH_HEX_REGEX.find(magnet)?.groupValues?.getOrNull(1)?.let {
                return it.lowercase(Locale.ROOT)
            }
            BTIH_BASE32_REGEX.find(magnet)?.groupValues?.getOrNull(1)?.let { b32 ->
                return base32ToHex(b32)
            }
            return null
        }

        private fun base32ToHex(base32: String): String? {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            var buffer = 0
            var bitsLeft = 0
            val out = ArrayList<Byte>(20)
            for (ch in base32.uppercase(Locale.ROOT)) {
                if (ch == '=') break
                val idx = alphabet.indexOf(ch)
                if (idx < 0) return null
                buffer = (buffer shl 5) or idx
                bitsLeft += 5
                if (bitsLeft >= 8) {
                    out.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
                    bitsLeft -= 8
                }
            }
            if (out.isEmpty()) return null
            return out.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }
        }
    }
}
