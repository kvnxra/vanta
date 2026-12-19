package org.openstream.player.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM favorite_folders ORDER BY createdAt ASC")
    fun observeFolders(): Flow<List<FavoriteFolderEntity>>

    @Query("SELECT * FROM favorite_folders ORDER BY createdAt ASC")
    suspend fun getFoldersOnce(): List<FavoriteFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: FavoriteFolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolders(folders: List<FavoriteFolderEntity>)

    @Query("DELETE FROM favorite_folders WHERE id = :folderId AND id != 'default'")
    suspend fun deleteFolder(folderId: String)

    @Query("UPDATE favorites SET folderId = 'default' WHERE folderId = :folderId")
    suspend fun moveFavoritesToDefault(folderId: String)

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeFavorites(): Flow<List<FavoriteItemEntity>>

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    suspend fun getFavoritesOnce(): List<FavoriteItemEntity>

    @Query("SELECT * FROM favorites WHERE movieId = :movieId LIMIT 1")
    fun observeFavorite(movieId: String): Flow<FavoriteItemEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(item: FavoriteItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorites(items: List<FavoriteItemEntity>)

    @Query("DELETE FROM favorites WHERE movieId = :movieId")
    suspend fun removeFavorite(movieId: String)

    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC")
    fun observeHistory(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history ORDER BY watchedAt DESC")
    suspend fun getHistoryOnce(): List<WatchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(item: WatchHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistories(items: List<WatchHistoryEntity>)

    @Query("DELETE FROM watch_history WHERE movieId = :movieId")
    suspend fun deleteHistoryItem(movieId: String)

    @Query("DELETE FROM watch_history")
    suspend fun clearHistory()

    @Query("SELECT * FROM watch_progress WHERE movieId = :movieId ORDER BY updatedAt DESC")
    fun observeProgressForMovie(movieId: String): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE infoHash = :infoHash ORDER BY updatedAt DESC")
    fun observeProgressForTorrent(infoHash: String): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE movieId = :movieId AND infoHash != '' ORDER BY updatedAt DESC")
    fun observeTorrentProgressForMovie(movieId: String): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE infoHash = :infoHash AND fileId = :fileId LIMIT 1")
    suspend fun getTorrentFileProgress(infoHash: String, fileId: Int): WatchProgressEntity?

    @Query("SELECT * FROM watch_progress WHERE id = :id LIMIT 1")
    suspend fun getProgress(id: String): WatchProgressEntity?

    @Query("SELECT * FROM watch_progress ORDER BY updatedAt DESC")
    fun observeAllProgress(): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress ORDER BY updatedAt DESC")
    suspend fun getAllProgressOnce(): List<WatchProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: WatchProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgressList(list: List<WatchProgressEntity>)

    @Query("SELECT * FROM episode_watches WHERE movieId = :movieId")
    fun observeEpisodeWatches(movieId: String): Flow<List<EpisodeWatchEntity>>

    @Query("SELECT * FROM episode_watches WHERE infoHash = :infoHash")
    fun observeTorrentFileWatches(infoHash: String): Flow<List<EpisodeWatchEntity>>

    @Query("SELECT * FROM episode_watches WHERE movieId = :movieId AND infoHash != ''")
    fun observeTorrentWatchesForMovie(movieId: String): Flow<List<EpisodeWatchEntity>>

    @Query("SELECT * FROM episode_watches")
    suspend fun getAllEpisodeWatchesOnce(): List<EpisodeWatchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeWatch(watch: EpisodeWatchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeWatches(list: List<EpisodeWatchEntity>)

    @Query("DELETE FROM episode_watches WHERE id = :id")
    suspend fun deleteEpisodeWatch(id: String)

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 30")
    fun observeSearchHistory(): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC")
    suspend fun getSearchHistoryOnce(): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchQuery(item: SearchHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(items: List<SearchHistoryEntity>)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchQuery(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    @Query("SELECT delayMs FROM subtitle_delays WHERE delayKey = :key LIMIT 1")
    suspend fun getSubtitleDelayMs(key: String): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubtitleDelay(entity: SubtitleDelayEntity)

    @Query("DELETE FROM subtitle_delays WHERE delayKey = :key")
    suspend fun deleteSubtitleDelay(key: String)
}

@Dao
interface OfflineDownloadDao {

    @Query("SELECT * FROM offline_downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads WHERE status IN ('QUEUED', 'DOWNLOADING') ORDER BY createdAt ASC LIMIT 1")
    suspend fun nextPending(): OfflineDownloadEntity?

    @Query("SELECT * FROM offline_downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): OfflineDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OfflineDownloadEntity)

    @Query("UPDATE offline_downloads SET status = :status, errorMessage = :error WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, error: String? = null)

    @Query("UPDATE offline_downloads SET progressBytes = :progress, totalBytes = :total WHERE id = :id")
    suspend fun updateProgress(id: String, progress: Long, total: Long)

    @Query("UPDATE offline_downloads SET status = 'COMPLETED', localMediaPath = :localMediaPath, localPosterPath = :localPosterPath, subtitlesJson = :subtitlesJson, progressBytes = :bytes, totalBytes = :bytes, errorMessage = NULL WHERE id = :id")
    suspend fun markCompleted(
        id: String,
        localMediaPath: String,
        localPosterPath: String?,
        subtitlesJson: String?,
        bytes: Long
    )

    @Query("DELETE FROM offline_downloads WHERE id = :id")
    suspend fun deleteById(id: String)
}
