package org.openstream.player.data.offline

import android.content.Context
import android.os.Environment
import android.os.StatFs
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.core.model.ExternalSubtitle
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.DownloadStatus
import org.openstream.player.data.local.OfflineDownloadDao
import org.openstream.player.data.local.OfflineDownloadEntity
import org.openstream.player.data.repository.MediaRepository
import org.openstream.player.data.torrserver.TorrServeManager
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class OfflineLinkExpiredException(message: String) : IOException(message)

data class StorageVolumeInfo(
    val dir: File,
    val label: String,
    val freeBytes: Long,
    val isRemovable: Boolean
)

class OfflineDownloader(
    private val context: Context,
    private val dao: OfflineDownloadDao,
    private val httpClient: OkHttpClient,
    private val mediaRepository: MediaRepository,
    private val torrServeManager: TorrServeManager,
    private val gson: Gson = Gson()
) {
    fun listStorageVolumes(): List<StorageVolumeInfo> {
        val result = mutableListOf<StorageVolumeInfo>()
        val internalDir = File(context.filesDir, "offline").apply { mkdirs() }
        result.add(
            StorageVolumeInfo(
                dir = internalDir,
                label = "Внутренняя память",
                freeBytes = freeBytes(internalDir),
                isRemovable = false
            )
        )
        context.getExternalFilesDirs(null).orEmpty().filterNotNull().forEachIndexed { idx, root ->
            val removable = runCatching { Environment.isExternalStorageRemovable(root) }.getOrDefault(idx > 0)
            val offDir = File(root, "offline").apply { mkdirs() }
            if (offDir.absolutePath != internalDir.absolutePath) {
                result.add(
                    StorageVolumeInfo(
                        dir = offDir,
                        label = if (removable) "SD / USB #$idx" else "Внешнее хранилище",
                        freeBytes = freeBytes(offDir),
                        isRemovable = removable
                    )
                )
            }
        }
        return result
    }

    suspend fun listStorageVolumesAsync(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        listStorageVolumes()
    }

    fun hasRoomToStart(targetDir: File, isRemovable: Boolean = false): Boolean {
        val reserve = if (isRemovable) RESERVE_REMOVABLE_BYTES else RESERVE_INTERNAL_BYTES
        return freeBytes(targetDir) > reserve
    }

    suspend fun enqueue(
        movieId: String,
        title: String,
        posterUrl: String?,
        mediaType: String,
        season: Int = 0,
        episode: Int = 0,
        voiceLabel: String = "",
        playbackKey: String,
        sourceType: DownloadSourceType = DownloadSourceType.STREAM,
        storageDir: File? = null
    ): Result<OfflineDownloadEntity> = withContext(Dispatchers.IO) {
        val dir = storageDir ?: listStorageVolumes().first().dir
        val removable = runCatching { Environment.isExternalStorageRemovable(dir) }.getOrDefault(false)
        if (!hasRoomToStart(dir, removable)) {
            return@withContext Result.failure(IllegalStateException("Недостаточно свободного места на накопителе"))
        }

        val id = buildTaskId(movieId, season, episode, playbackKey)
        val entity = OfflineDownloadEntity(
            id = id,
            movieId = movieId,
            title = title,
            posterUrl = posterUrl,
            mediaType = mediaType,
            season = season,
            episode = episode,
            voiceLabel = voiceLabel,
            playbackKey = playbackKey,
            sourceType = sourceType.name,
            storageDir = File(dir, sanitizeFileName(id)).absolutePath,
            status = DownloadStatus.QUEUED.name
        )
        dao.upsert(entity)
        OfflineDownloadWorker.start(context)
        Result.success(entity)
    }

    suspend fun retry(entity: OfflineDownloadEntity) {
        dao.updateStatus(entity.id, DownloadStatus.QUEUED.name, null)
        OfflineDownloadWorker.start(context)
    }

    suspend fun remove(entity: OfflineDownloadEntity) = withContext(Dispatchers.IO) {
        dao.deleteById(entity.id)
        File(entity.storageDir).deleteRecursively()
    }

    suspend fun executeTask(
        entity: OfflineDownloadEntity,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val taskDir = File(entity.storageDir).apply { mkdirs() }
            dao.updateStatus(entity.id, DownloadStatus.DOWNLOADING.name, null)

            val localPoster = entity.posterUrl?.let { url ->
                val target = File(taskDir, "poster.jpg")
                if (runCatching { downloadSingleFile(url, emptyMap(), target, null) }.isSuccess && target.exists()) {
                    target.absolutePath
                } else {
                    null
                }
            }

            if (entity.sourceType == DownloadSourceType.TORRENT.name) {
                downloadTorrent(entity, taskDir, localPoster, onProgress)
            } else {
                downloadStreamWithRefresh(entity, taskDir, localPoster, onProgress)
            }
        }.onFailure { err ->
            dao.updateStatus(entity.id, DownloadStatus.FAILED.name, err.message ?: "Ошибка загрузки")
        }
    }

    private suspend fun downloadTorrent(
        entity: OfflineDownloadEntity,
        taskDir: File,
        localPoster: String?,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        torrServeManager.ensureReady().getOrThrow()
        val client = torrServeManager.client
        val (torrentLink, requestedFileId) = parseTorrentPlaybackKey(entity.playbackKey)
        val hash = client.addTorrent(torrentLink, entity.title, entity.posterUrl.orEmpty()).getOrThrow()
        val stat = client.getStreamStat(torrentLink).getOrThrow()
        val targetFile = (if (requestedFileId != null) stat.files.firstOrNull { it.id == requestedFileId } else null)
            ?: stat.files.maxByOrNull { it.length }
            ?: error("Видеофайлы в торренте не найдены")
        val streamUrl = client.buildStreamPlayUrl(hash.ifBlank { torrentLink }, targetFile.id)
        val ext = targetFile.fileName.substringAfterLast('.', "mp4").lowercase()
        val outFile = File(taskDir, "video.$ext")

        downloadSingleFile(
            url = streamUrl,
            headers = emptyMap(),
            targetFile = outFile,
            expectedBytes = targetFile.length
        ) { done, total ->
            dao.updateProgress(entity.id, done, total)
            onProgress(done, total)
        }
        client.cleanupPlaybackSession(hash)
        dao.markCompleted(
            id = entity.id,
            localMediaPath = outFile.absolutePath,
            localPosterPath = localPoster,
            subtitlesJson = null,
            bytes = outFile.length()
        )
    }

    private suspend fun downloadStreamWithRefresh(
        entity: OfflineDownloadEntity,
        taskDir: File,
        localPoster: String?,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        var resolved = mediaRepository.resolveStream(entity.playbackKey, forceRefresh = false).getOrThrow()
        try {
            downloadResolvedStream(entity, resolved, taskDir, localPoster, onProgress)
        } catch (_: OfflineLinkExpiredException) {
            resolved = mediaRepository.resolveStream(
                entity.playbackKey,
                forceRefresh = true,
                staleLink = true
            ).getOrThrow()
            downloadResolvedStream(entity, resolved, taskDir, localPoster, onProgress)
        }
    }

    private suspend fun downloadResolvedStream(
        entity: OfflineDownloadEntity,
        resolved: ResolvedStream,
        taskDir: File,
        localPoster: String?,
        onProgress: suspend (Long, Long) -> Unit
    ) {
        val localSubs = downloadSubtitles(resolved.subtitles, resolved.headers, taskDir)
        val subsJson = if (localSubs.isNotEmpty()) gson.toJson(localSubs) else null

        val primary = resolved.primaryUrl() ?: error("Поток недоступен для скачивания")
        val looksHls = resolved.isHlsPrimary() || primary.contains(".m3u8", ignoreCase = true)

        if (!looksHls) {
            val outFile = File(taskDir, "video.mp4")
            downloadSingleFile(primary, resolved.headers, outFile, null) { done, total ->
                dao.updateProgress(entity.id, done, total)
                onProgress(done, total)
            }
            dao.markCompleted(
                id = entity.id,
                localMediaPath = outFile.absolutePath,
                localPosterPath = localPoster,
                subtitlesJson = subsJson,
                bytes = outFile.length()
            )
            return
        }

        val masterText = fetchText(primary, resolved.headers)
        val (videoPlaylistUrl, audioPlaylistUrl) = pickHlsStreams(primary, masterText)

        val videoFile = File(taskDir, "video.m3u8")
        val totalBytesCounter = AtomicLong(0L)

        val videoParts = rewriteMedia(
            playlistUrl = videoPlaylistUrl,
            headers = resolved.headers,
            outDir = taskDir,
            prefix = "v",
            outPlaylistFile = videoFile
        )

        val audioFile = if (audioPlaylistUrl != null) File(taskDir, "audio.m3u8") else null
        val audioParts = if (audioPlaylistUrl != null && audioFile != null) {
            rewriteMedia(
                playlistUrl = audioPlaylistUrl,
                headers = resolved.headers,
                outDir = taskDir,
                prefix = "a",
                outPlaylistFile = audioFile
            )
        } else {
            emptyList()
        }

        val allParts = videoParts + audioParts
        val totalSegments = allParts.size.toLong().coerceAtLeast(1L)
        val doneSegments = AtomicLong(0L)
        val semaphore = Semaphore(4)

        coroutineScope {
            allParts.map { part ->
                async {
                    semaphore.withPermit {
                        if (!part.localFile.exists() || part.localFile.length() == 0L) {
                            downloadSingleFile(part.remoteUrl, resolved.headers, part.localFile, null)
                        }
                        totalBytesCounter.addAndGet(part.localFile.length())
                        val finished = doneSegments.incrementAndGet()
                        dao.updateProgress(entity.id, finished, totalSegments)
                        onProgress(finished, totalSegments)
                    }
                }
            }.awaitAll()
        }

        val entryManifest = if (audioFile != null) {
            val masterLocal = File(taskDir, "index.m3u8")
            masterLocal.writeText(
                buildString {
                    appendLine("#EXTM3U")
                    appendLine("#EXT-X-VERSION:3")
                    appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"Audio\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"")
                    appendLine("#EXT-X-STREAM-INF:BANDWIDTH=4000000,AUDIO=\"aud\"")
                    appendLine("video.m3u8")
                }
            )
            masterLocal
        } else {
            videoFile
        }

        dao.markCompleted(
            id = entity.id,
            localMediaPath = entryManifest.absolutePath,
            localPosterPath = localPoster,
            subtitlesJson = subsJson,
            bytes = totalBytesCounter.get()
        )
    }

    private data class MediaPart(val remoteUrl: String, val localFile: File)

    private fun pickHlsStreams(masterUrl: String, text: String): Pair<String, String?> {
        val lines = text.lines()
        if (!lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            return masterUrl to null
        }

        var bestBandwidth = -1L
        var bestVideoUrl: String? = null
        var bestAudioGroup: String? = null
        val audioGroups = mutableMapOf<String, String>()

        for (line in lines) {
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                val groupId = extractAttr(line, "GROUP-ID")
                val uri = extractAttr(line, "URI")
                if (!groupId.isNullOrBlank() && !uri.isNullOrBlank()) {
                    audioGroups.putIfAbsent(groupId, resolveUrl(masterUrl, uri))
                }
            }
        }

        for (i in lines.indices) {
            val line = lines[i].trim()
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue
            val bw = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val nextUrlLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                ?: continue
            if (bw >= bestBandwidth) {
                bestBandwidth = bw
                bestVideoUrl = resolveUrl(masterUrl, nextUrlLine)
                bestAudioGroup = extractAttr(line, "AUDIO")
            }
        }

        val videoUrl = bestVideoUrl ?: masterUrl
        val audioUrl = bestAudioGroup?.let { audioGroups[it] }
        return videoUrl to audioUrl
    }

    private fun rewriteMedia(
        playlistUrl: String,
        headers: Map<String, String>,
        outDir: File,
        prefix: String,
        outPlaylistFile: File
    ): List<MediaPart> {
        val text = fetchText(playlistUrl, headers)
        val parts = mutableListOf<MediaPart>()
        val outLines = mutableListOf<String>()
        var segIndex = 0

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = extractAttr(line, "METHOD")
                    if (method.equals("SAMPLE-AES", ignoreCase = true) ||
                        method.equals("SAMPLE-AES-CTR", ignoreCase = true)
                    ) {
                        error("Поток защищён DRM (SAMPLE-AES) и не поддерживается для офлайн-сохранения")
                    }
                    val uri = extractAttr(line, "URI")
                    if (!uri.isNullOrBlank()) {
                        val keyName = "${prefix}_key_${segIndex}.key"
                        parts.add(MediaPart(resolveUrl(playlistUrl, uri), File(outDir, keyName)))
                        outLines.add(line.replace(uri, keyName))
                    } else {
                        outLines.add(line)
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = extractAttr(line, "URI")
                    if (!uri.isNullOrBlank()) {
                        val initName = "${prefix}_init.mp4"
                        parts.add(MediaPart(resolveUrl(playlistUrl, uri), File(outDir, initName)))
                        outLines.add(line.replace(uri, initName))
                    } else {
                        outLines.add(line)
                    }
                }
                line.startsWith("#") -> outLines.add(line)
                else -> {
                    val remote = resolveUrl(playlistUrl, line)
                    val ext = line.substringBefore('?').substringAfterLast('.', "ts")
                        .takeIf { it.length in 2..4 } ?: "ts"
                    val segName = "${prefix}_seg_${segIndex++}.$ext"
                    parts.add(MediaPart(remote, File(outDir, segName)))
                    outLines.add(segName)
                }
            }
        }

        outPlaylistFile.writeText(outLines.joinToString("\n"))
        return parts
    }

    private suspend fun downloadSubtitles(
        subtitles: List<ExternalSubtitle>,
        headers: Map<String, String>,
        taskDir: File
    ): List<ExternalSubtitle> {
        val result = mutableListOf<ExternalSubtitle>()
        for ((idx, sub) in subtitles.withIndex()) {
            val ext = sub.url.substringBefore('?').substringAfterLast('.', "vtt")
                .takeIf { it.length in 2..4 } ?: "vtt"
            val target = File(taskDir, "sub_$idx.$ext")
            if (runCatching { downloadSingleFile(sub.url, headers, target, null) }.isSuccess && target.exists()) {
                result.add(sub.copy(url = target.toURI().toString()))
            }
        }
        return result
    }

    private fun fetchText(url: String, headers: Map<String, String>): String {
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw OfflineLinkExpiredException("Срок ссылки истёк (HTTP ${resp.code})")
            }
            if (!resp.isSuccessful) error("HTTP ${resp.code} при загрузке плейлиста")
            resp.body?.string().orEmpty()
        }
    }

    private suspend fun downloadSingleFile(
        url: String,
        headers: Map<String, String>,
        targetFile: File,
        expectedBytes: Long?,
        onProgress: (suspend (Long, Long) -> Unit)? = null
    ) {
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        val existingLen = if (partFile.exists()) partFile.length() else 0L

        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (existingLen > 0L) {
            reqBuilder.header("Range", "bytes=$existingLen-")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 403 || resp.code == 410) {
                throw OfflineLinkExpiredException("Срок ссылки истёк (HTTP ${resp.code})")
            }
            if (!resp.isSuccessful && resp.code != 206) {
                error("HTTP ${resp.code} при скачивании $url")
            }

            val append = resp.code == 206 && existingLen > 0L
            val contentLen = resp.body?.contentLength()?.takeIf { it > 0L }
            val total = expectedBytes ?: contentLen?.let { if (append) it + existingLen else it } ?: 0L
            var downloaded = if (append) existingLen else 0L
            var lastNotifyAt = 0L

            val bodyStream = resp.body?.byteStream() ?: error("Пустое тело ответа")
            java.io.FileOutputStream(partFile, append).use { fos ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = bodyStream.read(buf)
                    if (read <= 0) break
                    fos.write(buf, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (onProgress != null && now - lastNotifyAt >= 400L) {
                        lastNotifyAt = now
                        onProgress(downloaded, total)
                    }
                }
            }
            if (onProgress != null) onProgress(downloaded, total)
        }

        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
    }

    private fun resolveUrl(baseUrl: String, relative: String): String {
        if (relative.startsWith("http://") || relative.startsWith("https://")) return relative
        return baseUrl.toHttpUrlOrNull()?.resolve(relative)?.toString() ?: relative
    }

    private fun extractAttr(line: String, attr: String): String? {
        val quoted = Regex("$attr=\"([^\"]+)\"").find(line)?.groupValues?.getOrNull(1)
        if (quoted != null) return quoted
        return Regex("$attr=([^,\\s]+)").find(line)?.groupValues?.getOrNull(1)
    }

    private fun freeBytes(dir: File): Long = runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes
    }.getOrDefault(0L)

    private fun buildTaskId(movieId: String, season: Int, episode: Int, key: String): String {
        val keyHash = key.hashCode().toUInt().toString(16)
        return "${movieId}_s${season}_e${episode}_$keyHash"
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    companion object {
        private const val RESERVE_INTERNAL_BYTES = 300L * 1024L * 1024L
        private const val RESERVE_REMOVABLE_BYTES = 100L * 1024L * 1024L
        const val TORRENT_FILE_DELIMITER = "|fileId="

        fun buildTorrentPlaybackKey(link: String, fileId: Int): String =
            "$link$TORRENT_FILE_DELIMITER$fileId"

        fun parseTorrentPlaybackKey(raw: String): Pair<String, Int?> {
            val idx = raw.lastIndexOf(TORRENT_FILE_DELIMITER)
            if (idx <= 0) return raw to null
            val link = raw.substring(0, idx)
            val fileId = raw.substring(idx + TORRENT_FILE_DELIMITER.length).toIntOrNull()
            return if (fileId != null && fileId > 0) link to fileId else raw to null
        }
    }
}
