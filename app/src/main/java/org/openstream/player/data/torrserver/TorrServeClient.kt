package org.openstream.player.data.torrserver

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

data class TorrFileStat(
    val id: Int,
    val path: String,
    val length: Long
) {
    val fileName: String get() = path.substringAfterLast('/').substringAfterLast('\\')
    val extension: String get() = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
}

data class TorrentAddResult(
    val hash: String,
    val files: List<TorrFileStat> = emptyList()
)

data class ParsedEpisodeInfo(
    val seasonNumber: Int?,
    val episodeNumber: Int?
)

data class TorrentStat(
    val hash: String,
    val title: String,
    val torrentSize: Long,
    val files: List<TorrFileStat>,
    val activePeers: Int = 0,
    val totalPeers: Int = 0,
    val connectedSeeders: Int = 0,
    val preloadedBytes: Long = 0L,
    val preloadSize: Long = 0L,
    val loadedSize: Long = 0L,
    val downloadSpeed: Long = 0L
)

data class TorrCacheState(
    val hash: String,
    val capacityBytes: Long,
    val filledBytes: Long,
    val piecesLength: Long,
    val piecesCount: Int,
    val readersCount: Int
)

data class BufferProgress(
    val bufferedMb: Float,
    val percent: Int
)

class TorrServeClient(
    private val httpClient: OkHttpClient
) {
    @Volatile
    var baseUrl: String = TorrServeEngine.LOCAL_BASE_URL

    private fun cleanBase(): String = baseUrl.trim().trimEnd('/')

    suspend fun echo(targetUrl: String = cleanBase()): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("${targetUrl.trimEnd('/')}/echo").get().build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun addTorrentWithStats(
        link: String,
        title: String = "",
        poster: String = ""
    ): Result<TorrentAddResult> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject().apply {
                put("action", "add")
                put("link", link)
                if (title.isNotBlank()) put("title", title)
                if (poster.isNotBlank()) put("poster", poster)
                put("save_to_db", false)
            }
            val body = json.toString().toRequestBody(JSON_MEDIA_TYPE)
            val req = Request.Builder()
                .url("${cleanBase()}/torrents")
                .post(body)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("TorrServer /torrents HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                val hash = obj?.optString("hash")?.takeIf { it.isNotBlank() }
                    ?: extractInfoHashFromMagnet(link)
                    ?: ""
                val files = obj?.let(::parseFileStats).orEmpty()
                TorrentAddResult(
                    hash = hash,
                    files = filterAndSortVideoFiles(files)
                )
            }
        }
    }

    suspend fun addTorrent(
        link: String,
        title: String = "",
        poster: String = ""
    ): Result<String> = addTorrentWithStats(link, title, poster).map { it.hash }

    suspend fun removeTorrent(hash: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (hash.isBlank()) return@runCatching
            val json = JSONObject().apply {
                put("action", "rem")
                put("hash", hash)
            }
            val req = Request.Builder()
                .url("${cleanBase()}/torrents")
                .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    suspend fun getStreamStat(link: String): Result<TorrentStat> = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(link, StandardCharsets.UTF_8.name())
            val req = Request.Builder()
                .url("${cleanBase()}/stream?link=$encoded&stat")
                .get()
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("TorrServer /stream?stat HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                val obj = JSONObject(raw)
                val files = parseFileStats(obj)
                TorrentStat(
                    hash = obj.optString("hash"),
                    title = obj.optString("title"),
                    torrentSize = obj.optLong("torrent_size", 0L),
                    files = filterAndSortVideoFiles(files),
                    activePeers = obj.optInt("active_peers", 0),
                    totalPeers = obj.optInt("total_peers", 0),
                    connectedSeeders = obj.optInt("connected_seeders", 0),
                    preloadedBytes = obj.optLong("preloaded_bytes", 0L),
                    preloadSize = obj.optLong("preload_size", 0L),
                    loadedSize = obj.optLong("loaded_size", 0L),
                    downloadSpeed = obj.optLong("download_speed", 0L)
                )
            }
        }
    }

    fun buildStreamPlayUrl(link: String, fileIndex: Int): String {
        val encoded = URLEncoder.encode(link, StandardCharsets.UTF_8.name())
        return "${cleanBase()}/stream?link=$encoded&index=$fileIndex&play"
    }

    suspend fun getCacheState(hash: String): Result<TorrCacheState> = withContext(Dispatchers.IO) {
        runCatching {
            val json = JSONObject().apply {
                put("action", "get")
                put("hash", hash)
            }
            val req = Request.Builder()
                .url("${cleanBase()}/cache")
                .post(json.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("TorrServer /cache HTTP ${resp.code}")
                val obj = JSONObject(resp.body?.string().orEmpty())
                val torr = obj.optJSONObject("Torrent") ?: obj
                TorrCacheState(
                    hash = hash,
                    capacityBytes = obj.optLong("Capacity", 0L),
                    filledBytes = obj.optLong("Filled", 0L),
                    piecesLength = obj.optLong("PiecesLength", torr.optLong("PieceSize", 0L)),
                    piecesCount = obj.optInt("PiecesCount", 0),
                    readersCount = obj.optJSONArray("Readers")?.length() ?: 0
                )
            }
        }
    }

    suspend fun updateSettings(bufferSizeMb: Int, context: Context): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val clampedMb = bufferSizeMb.coerceIn(32, maxBufferSizeMb(context))
                val cacheBytes = clampedMb.toLong() * 1024L * 1024L

                val getReq = Request.Builder()
                    .url("${cleanBase()}/settings")
                    .post(JSONObject().put("action", "get").toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                val currentSets = runCatching {
                    httpClient.newCall(getReq).execute().use { resp ->
                        if (resp.isSuccessful) JSONObject(resp.body?.string().orEmpty()) else JSONObject()
                    }
                }.getOrDefault(JSONObject())

                currentSets.put("CacheSize", cacheBytes)
                currentSets.put("PreloadCache", 50)
                currentSets.put("ReaderReadAHead", 95)

                val payload = JSONObject().apply {
                    put("action", "set")
                    put("sets", currentSets)
                }
                val setReq = Request.Builder()
                    .url("${cleanBase()}/settings")
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(setReq).execute().close()
            }
        }

    suspend fun markViewed(hash: String) = withContext(Dispatchers.IO) {
        if (hash.isBlank()) return@withContext
        runCatching {
            val payload = JSONObject().apply {
                put("action", "set")
                put("hash", hash)
                put("file_index", 0)
            }
            val req = Request.Builder()
                .url("${cleanBase()}/viewed")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    suspend fun cleanupPlaybackSession(hash: String) {
        if (hash.isBlank()) return
        markViewed(hash)
        removeTorrent(hash)
    }

    fun withoutBluRayClips(files: List<TorrFileStat>): List<TorrFileStat> = filterVideoFiles(files)

    fun pieceRangeForFile(
        files: List<TorrFileStat>,
        fileIndex: Int,
        pieceLength: Long
    ): IntRange {
        if (pieceLength <= 0L) return IntRange.EMPTY
        var offset = 0L
        for (file in files) {
            if (file.id == fileIndex) {
                val start = (offset / pieceLength).toInt()
                val end = ((offset + file.length - 1).coerceAtLeast(offset) / pieceLength).toInt()
                return start..end
            }
            offset += file.length
        }
        return IntRange.EMPTY
    }

    fun readAheadBytes(cache: TorrCacheState, playbackPositionMs: Long, durationMs: Long, fileSize: Long): BufferProgress {
        val targetBytes = (cache.capacityBytes / 4L).coerceIn(16L * 1024L * 1024L, 128L * 1024L * 1024L)
        val estimatedFilePos = if (durationMs > 0L && fileSize > 0L) {
            (fileSize * playbackPositionMs) / durationMs
        } else {
            0L
        }
        val available = (cache.filledBytes - estimatedFilePos.coerceAtMost(cache.filledBytes / 2)).coerceAtLeast(0L)
        val mb = available / (1024f * 1024f)
        val pct = ((available.toFloat() / targetBytes.toFloat()) * 100f).toInt().coerceIn(0, 100)
        return BufferProgress(bufferedMb = mb, percent = pct)
    }

    private fun extractInfoHashFromMagnet(magnet: String): String? =
        BTIH_REGEX.find(magnet)?.groupValues?.getOrNull(1)

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val BTIH_REGEX = Regex("xt=urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})")
        val VIDEO_EXTENSIONS = setOf(
            "mkv", "mp4", "avi", "mov", "m2ts", "ts", "webm"
        )
        private val SAMPLE_REGEX = Regex("(?i)(?:^|[._\\s\\-\\[\\(])sample(?:$|[._\\s\\-\\]\\)])")
        private val EXTRAS_PATH_SEGMENTS = listOf("/extras/", "/extra/", "/featurettes/", "/trailers/", "/bonus/", "/sample/")
        private val SEASON_EPISODE_SXXEXX = Regex("(?i)(?:^|[^a-z0-9])S(\\d{1,2})[\\s._-]*E(\\d{1,3})(?!\\d)")
        private val SEASON_EPISODE_XXXY = Regex("(?i)(?<!\\d)(\\d{1,2})[xх](\\d{1,3})(?!\\d)")
        private val FOLDER_SEASON_REGEX = Regex("(?i)(?:season|сезон)[\\s._-]*(\\d{1,2})(?!\\d)")
        private val SHORT_FOLDER_SEASON_REGEX = Regex("(?i)^s(\\d{1,2})$")
        private val EXPLICIT_EPISODE_REGEX = Regex("(?i)(?:episode|ep|серия|сер)[\\s._-]*(\\d{1,3})(?!\\d)")
        private val NOISE_TOKEN_REGEX = Regex(
            "(?i)(?:\\b(?:2160|1440|1080|720|576|480|360)[pi]?\\b|\\b(?:x264|x265|h\\.?264|h\\.?265|hevc|avc|av1|vp9|10bit|8bit|hdr10\\+?|hdr|sdr|dv|web-?dl|webrip|bdrip|brrip|bluray|remux|aac|ac3|eac3|dts|flac|mp3|ddp?\\d\\.\\d|\\d\\.\\d)\\b|\\b(?:19|20)\\d{2}\\b)"
        )
        private val STANDALONE_NUMBER_REGEX = Regex("(?:^|[\\s._\\-\\[\\(])(\\d{1,3})(?:$|[\\s._\\-\\]\\)])")
        private const val MAIN_FEATURE_MIN_BYTES = 150L * 1024L * 1024L
        private const val BDMV_CLIP_MIN_BYTES = 60L * 1024L * 1024L
        private const val REGULAR_EXTRA_MIN_BYTES = 15L * 1024L * 1024L
        private const val SMALL_FILE_MIN_BYTES = 1L * 1024L * 1024L

        fun parseFileStats(obj: JSONObject): List<TorrFileStat> {
            val filesArr = obj.optJSONArray("file_stats") ?: return emptyList()
            return buildList {
                for (i in 0 until filesArr.length()) {
                    val fo = filesArr.optJSONObject(i) ?: continue
                    val path = fo.optString("path")
                    if (path.isBlank()) continue
                    add(
                        TorrFileStat(
                            id = fo.optInt("id", i + 1),
                            path = path,
                            length = fo.optLong("length", 0L)
                        )
                    )
                }
            }
        }

        fun filterVideoFiles(files: List<TorrFileStat>): List<TorrFileStat> {
            val videoFiles = files.filter { stat -> stat.extension in VIDEO_EXTENSIONS }
            if (videoFiles.isEmpty()) return emptyList()

            val nonSampleOrExtras = videoFiles.filterNot { isSampleOrExtra(it) }
            val candidates = nonSampleOrExtras.ifEmpty { videoFiles }

            val hasMainFeature = candidates.any { it.length >= MAIN_FEATURE_MIN_BYTES }
            if (!hasMainFeature) {
                val filteredSmall = candidates.filter { it.length == 0L || it.length >= SMALL_FILE_MIN_BYTES }
                return filteredSmall.ifEmpty { candidates }
            }

            val mainFiltered = candidates.filter { stat ->
                if (stat.length == 0L) return@filter true
                val normalizedPath = stat.path.replace('\\', '/')
                val isBdmvStream = normalizedPath.contains("BDMV/STREAM", ignoreCase = true) ||
                    stat.extension == "m2ts"
                if (isBdmvStream) {
                    stat.length >= BDMV_CLIP_MIN_BYTES
                } else {
                    stat.length >= REGULAR_EXTRA_MIN_BYTES
                }
            }
            return mainFiltered.ifEmpty { candidates }
        }

        private fun isSampleOrExtra(stat: TorrFileStat): Boolean {
            val normalizedPath = stat.path.replace('\\', '/').lowercase(Locale.ROOT)
            if (EXTRAS_PATH_SEGMENTS.any { normalizedPath.contains(it) }) return true
            val nameWithoutExt = stat.fileName.substringBeforeLast('.')
            return SAMPLE_REGEX.containsMatchIn(nameWithoutExt)
        }

        fun parseEpisodeInfo(path: String): ParsedEpisodeInfo {
            val normalizedPath = path.replace('\\', '/')
            val fileName = normalizedPath.substringAfterLast('/')
            val stem = fileName.substringBeforeLast('.')

            SEASON_EPISODE_SXXEXX.find(stem)?.let { m ->
                val s = m.groupValues[1].toIntOrNull()
                val e = m.groupValues[2].toIntOrNull()
                if (s != null && e != null && e > 0) {
                    return ParsedEpisodeInfo(seasonNumber = s, episodeNumber = e)
                }
            }

            SEASON_EPISODE_XXXY.find(stem)?.let { m ->
                val s = m.groupValues[1].toIntOrNull()
                val e = m.groupValues[2].toIntOrNull()
                if (s != null && e != null && e > 0) {
                    return ParsedEpisodeInfo(seasonNumber = s, episodeNumber = e)
                }
            }

            val folderParts = normalizedPath.split('/').dropLast(1)
            var seasonFromFolder: Int? = null
            for (part in folderParts.asReversed()) {
                val trimmed = part.trim()
                val m = FOLDER_SEASON_REGEX.find(trimmed) ?: SHORT_FOLDER_SEASON_REGEX.find(trimmed)
                val parsed = m?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (parsed != null && parsed >= 0) {
                    seasonFromFolder = parsed
                    break
                }
            }

            EXPLICIT_EPISODE_REGEX.find(stem)?.let { m ->
                val e = m.groupValues[1].toIntOrNull()
                if (e != null && e > 0) {
                    return ParsedEpisodeInfo(seasonNumber = seasonFromFolder, episodeNumber = e)
                }
            }

            val cleaned = NOISE_TOKEN_REGEX.replace(stem, " ")
            val numberMatch = STANDALONE_NUMBER_REGEX.find(cleaned)
            val fallbackEp = numberMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..999 }
            return ParsedEpisodeInfo(
                seasonNumber = seasonFromFolder,
                episodeNumber = fallbackEp
            )
        }

        fun filterAndSortVideoFiles(files: List<TorrFileStat>): List<TorrFileStat> {
            val filtered = filterVideoFiles(files)
            if (filtered.size <= 1) return filtered
            return filtered.sortedWith(
                compareBy<TorrFileStat>(
                    { parseEpisodeInfo(it.path).seasonNumber ?: Int.MAX_VALUE },
                    { parseEpisodeInfo(it.path).episodeNumber ?: Int.MAX_VALUE },
                    { it.path.lowercase(Locale.ROOT) }
                )
            )
        }

        fun containerFormatFromFileName(fileName: String): String? {
            return when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "mkv" -> "MKV"
                "mp4", "m4v" -> "MP4"
                "avi" -> "AVI"
                "mov" -> "MOV"
                "m2ts" -> "M2TS"
                "ts" -> "TS"
                "webm" -> "WEBM"
                else -> null
            }
        }

        fun maxBufferSizeMb(context: Context): Int {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalGb = memInfo.totalMem / (1024.0 * 1024.0 * 1024.0)
            return when {
                totalGb <= 2.2 -> 64
                totalGb <= 4.2 -> 128
                totalGb <= 6.5 -> 192
                else -> 256
            }
        }
    }
}
