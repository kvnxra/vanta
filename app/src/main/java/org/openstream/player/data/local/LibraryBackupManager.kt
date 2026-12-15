package org.openstream.player.data.local

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

data class LibraryBackupPayload(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val folders: List<FavoriteFolderEntity> = emptyList(),
    val favorites: List<FavoriteItemEntity> = emptyList(),
    val history: List<WatchHistoryEntity> = emptyList(),
    val progress: List<WatchProgressEntity> = emptyList(),
    val episodeWatches: List<EpisodeWatchEntity> = emptyList(),
    val searchHistory: List<SearchHistoryEntity> = emptyList()
)

data class BackupImportSummary(
    val foldersCount: Int,
    val favoritesCount: Int,
    val historyCount: Int,
    val progressCount: Int,
    val episodesCount: Int
)

class LibraryBackupManager(
    private val dao: LibraryDao,
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
) {
    suspend fun exportToJson(outputStream: OutputStream): Result<LibraryBackupPayload> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = LibraryBackupPayload(
                    folders = dao.getFoldersOnce(),
                    favorites = dao.getFavoritesOnce(),
                    history = dao.getHistoryOnce(),
                    progress = dao.getAllProgressOnce(),
                    episodeWatches = dao.getAllEpisodeWatchesOnce(),
                    searchHistory = dao.getSearchHistoryOnce()
                )
                outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    gson.toJson(payload, writer)
                }
                payload
            }
        }

    suspend fun importFromJson(inputStream: InputStream): Result<BackupImportSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val jsonText = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val payload = gson.fromJson(jsonText, LibraryBackupPayload::class.java)
                    ?: error("Пустой или некорректный файл резервной копии")

                if (payload.folders.isNotEmpty()) {
                    dao.upsertFolders(payload.folders)
                }
                if (payload.favorites.isNotEmpty()) {
                    val existingFavs = dao.getFavoritesOnce().associateBy { it.movieId }
                    val merged = payload.favorites.filter { inc ->
                        val cur = existingFavs[inc.movieId]
                        cur == null || inc.addedAt >= cur.addedAt
                    }
                    if (merged.isNotEmpty()) dao.upsertFavorites(merged)
                }
                if (payload.history.isNotEmpty()) {
                    val existingHist = dao.getHistoryOnce().associateBy { it.movieId }
                    val merged = payload.history.filter { inc ->
                        val cur = existingHist[inc.movieId]
                        cur == null || inc.watchedAt >= cur.watchedAt
                    }
                    if (merged.isNotEmpty()) dao.upsertHistories(merged)
                }
                if (payload.progress.isNotEmpty()) {
                    val existingProg = dao.getAllProgressOnce().associateBy { it.id }
                    val merged = payload.progress.filter { inc ->
                        val cur = existingProg[inc.id]
                        cur == null || inc.updatedAt >= cur.updatedAt
                    }
                    if (merged.isNotEmpty()) dao.upsertProgressList(merged)
                }
                if (payload.episodeWatches.isNotEmpty()) {
                    dao.upsertEpisodeWatches(payload.episodeWatches)
                }
                if (payload.searchHistory.isNotEmpty()) {
                    dao.upsertSearchHistory(payload.searchHistory)
                }

                BackupImportSummary(
                    foldersCount = payload.folders.size,
                    favoritesCount = payload.favorites.size,
                    historyCount = payload.history.size,
                    progressCount = payload.progress.size,
                    episodesCount = payload.episodeWatches.size
                )
            }
        }
}
