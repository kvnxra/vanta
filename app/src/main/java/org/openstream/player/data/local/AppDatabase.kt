package org.openstream.player.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        FavoriteFolderEntity::class,
        FavoriteItemEntity::class,
        WatchHistoryEntity::class,
        WatchProgressEntity::class,
        EpisodeWatchEntity::class,
        SearchHistoryEntity::class,
        OfflineDownloadEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao
    abstract fun offlineDownloadDao(): OfflineDownloadDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE watch_progress ADD COLUMN infoHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE watch_progress ADD COLUMN fileId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE episode_watches ADD COLUMN infoHash TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE episode_watches ADD COLUMN fileId INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): AppDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "openstream_player.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
