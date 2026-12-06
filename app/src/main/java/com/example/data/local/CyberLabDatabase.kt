package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CachedActivityEntity::class,
        CachedMusicTrackEntity::class,
        DocSearchHistoryEntity::class,
        UserAvatarEntity::class,
        CachedAiContentEntity::class,
        CachedRegisteredDeviceEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class CyberLabDatabase : RoomDatabase() {

    abstract fun cyberLabDao(): CyberLabDao

    companion object {
        @Volatile
        private var instance: CyberLabDatabase? = null

        fun getInstance(context: Context): CyberLabDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CyberLabDatabase::class.java,
                    "cyberlab_offline_cache.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
