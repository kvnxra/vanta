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
}

data class TorrentStat(
    val hash: String,
    val title: String,
    val torrentSize: Long,
    val files: List<TorrFileStat>,
    val activePeers: Int = 0,
    val totalPeers: Int = 0,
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

    suspend fun addTorrent(
        link: String,
        title: String = "",
        poster: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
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
                obj?.optString("hash")?.takeIf { it.isNotBlank() }
                    ?: extractInfoHashFromMagnet(link)
                    ?: ""
            }
        }
    }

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
                val filesArr = obj.optJSONArray("file_stats")
                val files = buildList {
                    if (filesArr != null) {
                        for (i in 0 until filesArr.length()) {
                            val fo = filesArr.optJSONObject(i) ?: continue
                            add(
                                TorrFileStat(
                                    id = fo.optInt("id", i + 1),
                                    path = fo.optString("path"),
                                    length = fo.optLong("length", 0L)
                                )
                            )
                        }
                    }
                }
                TorrentStat(
                    hash = obj.optString("hash"),
                    title = obj.optString("title"),
                    torrentSize = obj.optLong("torrent_size", 0L),
                    files = withoutBluRayClips(files),
                    activePeers = obj.optInt("active_peers", 0),
                    totalPeers = obj.optInt("total_peers", 0),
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

    fun withoutBluRayClips(files: List<TorrFileStat>): List<TorrFileStat> {
        val videoFiles = files.filter { stat ->
            val ext = stat.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            ext in VIDEO_EXTENSIONS && !stat.path.contains("/extras/", ignoreCase = true)
        }
        if (videoFiles.isEmpty()) return files

        val hasMainFeature = videoFiles.any { it.length >= 150L * 1024L * 1024L }
        val filtered = videoFiles.filter { stat ->
            val isBdmvStream = stat.path.contains("BDMV/STREAM", ignoreCase = true) ||
                stat.fileName.endsWith(".m2ts", ignoreCase = true)
            if (isBdmvStream && hasMainFeature) {
                stat.length >= 60L * 1024L * 1024L
            } else if (hasMainFeature) {
                stat.length >= 15L * 1024L * 1024L
            } else {
                stat.length >= 1L * 1024L * 1024L
            }
        }
        return filtered.ifEmpty { videoFiles }
    }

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
        private val VIDEO_EXTENSIONS = setOf(
            "mkv", "mp4", "avi", "ts", "m2ts", "mov", "webm", "wmv", "flv", "mpg", "mpeg", "m4v"
        )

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
