package org.openstream.player.data.local

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Locale

@Immutable
@Entity(tableName = "favorite_folders")
data class FavoriteFolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "favorites")
data class FavoriteItemEntity(
    @PrimaryKey val movieId: String,
    val folderId: String = DEFAULT_FOLDER_ID,
    val mediaType: String,
    val title: String,
    val posterUrl: String? = null,
    val year: Int? = null,
    val imdbRating: Float? = null,
    val addedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_FOLDER_ID = "default"
    }
}

@Immutable
@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val movieId: String,
    val mediaType: String,
    val title: String,
    val posterUrl: String? = null,
    val year: Int? = null,
    val imdbRating: Float? = null,
    val watchedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "watch_progress")
data class WatchProgressEntity(
    @PrimaryKey val id: String,
    val movieId: String,
    val mediaType: String,
    val sourceType: String,
    val season: Int = 0,
    val episode: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''") val infoHash: String = "",
    @ColumnInfo(defaultValue = "0") val fileId: Int = 0
) {
    companion object {
        fun buildId(movieId: String, sourceType: String, season: Int, episode: Int): String =
            "$movieId|$sourceType|$season|$episode"

        fun buildTorrentId(infoHash: String, fileId: Int): String =
            "torrent|${infoHash.trim().lowercase(Locale.ROOT)}|$fileId"
    }
}

@Immutable
@Entity(tableName = "episode_watches")
data class EpisodeWatchEntity(
    @PrimaryKey val id: String,
    val movieId: String,
    val season: Int,
    val episode: Int,
    val watchedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''") val infoHash: String = "",
    @ColumnInfo(defaultValue = "0") val fileId: Int = 0
) {
    companion object {
        fun buildId(movieId: String, season: Int, episode: Int): String = "$movieId|$season|$episode"

        fun buildTorrentId(infoHash: String, fileId: Int): String =
            "torrent|${infoHash.trim().lowercase(Locale.ROOT)}|$fileId"
    }
}

@Immutable
@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAt: Long = System.currentTimeMillis()
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class DownloadSourceType {
    STREAM,
    TORRENT
}

@Immutable
@Entity(tableName = "offline_downloads")
data class OfflineDownloadEntity(
    @PrimaryKey val id: String,
    val movieId: String,
    val title: String,
    val posterUrl: String? = null,
    val mediaType: String,
    val season: Int = 0,
    val episode: Int = 0,
    val voiceLabel: String = "",
    val playbackKey: String,
    val sourceType: String = DownloadSourceType.STREAM.name,
    val storageDir: String,
    val localMediaPath: String? = null,
    val localPosterPath: String? = null,
    val subtitlesJson: String? = null,
    val status: String = DownloadStatus.QUEUED.name,
    val progressBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "subtitle_delays")
data class SubtitleDelayEntity(
    @PrimaryKey val delayKey: String,
    val delayMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        fun buildTorrentKey(infoHash: String, fileId: Int): String =
            "torrent|${infoHash.trim().lowercase(Locale.ROOT)}|$fileId"

        fun buildMovieKey(movieId: String): String =
            "movie|${movieId.trim()}"
    }
}
