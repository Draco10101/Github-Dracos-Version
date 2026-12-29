package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface CyberLabDao {

    @Query("SELECT * FROM cached_activities WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun observeActivities(userId: String): Flow<List<CachedActivityEntity>>

    @Query("SELECT * FROM cached_activities WHERE userId = :userId AND pendingSync = 1 ORDER BY createdAtEpochMs ASC")
    suspend fun getPendingActivities(userId: String): List<CachedActivityEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivity(item: CachedActivityEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActivities(items: List<CachedActivityEntity>)

    @Query("UPDATE cached_activities SET pendingSync = 0 WHERE userId = :userId AND id = :id")
    suspend fun markActivitySynced(userId: String, id: String)

    @Query("UPDATE cached_activities SET pendingSync = 0 WHERE userId = :userId AND id IN (:ids)")
    suspend fun markActivitiesSynced(userId: String, ids: List<String>)

    @Query("DELETE FROM cached_activities WHERE userId = :userId AND pendingSync = 0")
    suspend fun clearSyncedActivities(userId: String)

    @Transaction
    suspend fun syncCloudActivities(userId: String, cloudItems: List<CachedActivityEntity>) {
        clearSyncedActivities(userId)
        if (cloudItems.isNotEmpty()) {
            upsertActivities(cloudItems)
        }
    }

    @Query("SELECT * FROM cached_tracks WHERE userId = :userId ORDER BY createdAtEpochMs DESC")
    fun observeTracks(userId: String): Flow<List<CachedMusicTrackEntity>>

    @Query("SELECT * FROM cached_tracks WHERE userId = :userId AND pendingSync = 1 ORDER BY createdAtEpochMs ASC")
    suspend fun getPendingTracks(userId: String): List<CachedMusicTrackEntity>

    @Query("SELECT * FROM cached_tracks WHERE userId = :userId ORDER BY createdAtEpochMs DESC LIMIT 1")
    suspend fun getLatestTrack(userId: String): CachedMusicTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: CachedMusicTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<CachedMusicTrackEntity>)

    @Query("UPDATE cached_tracks SET pendingSync = 0 WHERE userId = :userId AND id = :id")
    suspend fun markTrackSynced(userId: String, id: String)

    @Query("UPDATE cached_tracks SET pendingSync = 0 WHERE userId = :userId AND id IN (:ids)")
    suspend fun markTracksSynced(userId: String, ids: List<String>)

    @Query("DELETE FROM cached_tracks WHERE userId = :userId AND pendingSync = 0")
    suspend fun clearSyncedTracks(userId: String)

    @Query("DELETE FROM cached_tracks WHERE userId = :userId AND id = :trackId")
    suspend fun deleteTrackById(userId: String, trackId: String)

    @Transaction
    suspend fun syncCloudTracks(userId: String, cloudTracks: List<CachedMusicTrackEntity>) {
        clearSyncedTracks(userId)
        if (cloudTracks.isNotEmpty()) {
            upsertTracks(cloudTracks)
        }
    }

    @Query("SELECT * FROM doc_search_history WHERE userId = :userId ORDER BY searchedAtEpochMs DESC LIMIT :limit")
    fun observeDocSearchHistory(userId: String, limit: Int = 50): Flow<List<DocSearchHistoryEntity>>

    @Query("SELECT * FROM doc_search_history WHERE userId = :userId AND queryKey = :queryKey LIMIT 1")
    suspend fun getDocSearchByKey(userId: String, queryKey: String): DocSearchHistoryEntity?

    @Query("SELECT * FROM doc_search_history WHERE userId = :userId AND queryType = 'TOPIC_DOCS' AND LOWER(queryText) = LOWER(:topic) ORDER BY searchedAtEpochMs DESC LIMIT 1")
    suspend fun getLatestDocsByTopic(userId: String, topic: String): DocSearchHistoryEntity?

    @Query("SELECT * FROM doc_search_history WHERE userId = :userId AND queryType = 'TOPIC_DOCS' AND LOWER(fileName) = LOWER(:fileName) ORDER BY searchedAtEpochMs DESC LIMIT 1")
    suspend fun getLatestDocsByFile(userId: String, fileName: String): DocSearchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocSearchHistory(item: DocSearchHistoryEntity)

    @Query("UPDATE doc_search_history SET searchedAtEpochMs = :timestampMs WHERE userId = :userId AND queryKey = :queryKey")
    suspend fun touchDocSearchHistory(userId: String, queryKey: String, timestampMs: Long)

    @Query("DELETE FROM doc_search_history WHERE userId = :userId AND queryKey = :queryKey")
    suspend fun deleteDocSearchHistoryItem(userId: String, queryKey: String)

    @Query("DELETE FROM doc_search_history WHERE userId = :userId")
    suspend fun clearDocSearchHistory(userId: String)

    @Query("SELECT avatarUri FROM user_avatars WHERE userId = :userId LIMIT 1")
    fun observeUserAvatarUri(userId: String): Flow<String?>

    @Query("SELECT * FROM user_avatars WHERE userId = :userId LIMIT 1")
    suspend fun getUserAvatar(userId: String): UserAvatarEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserAvatar(avatar: UserAvatarEntity)

    @Query("DELETE FROM user_avatars WHERE userId = :userId")
    suspend fun deleteUserAvatar(userId: String)

    @Query("SELECT * FROM cached_ai_content WHERE userId = :userId ORDER BY lastAccessedEpochMs DESC LIMIT :limit")
    fun observeCachedAiContent(userId: String, limit: Int = 100): Flow<List<CachedAiContentEntity>>

    @Query("SELECT * FROM cached_ai_content WHERE userId = :userId AND contentType = :contentType ORDER BY lastAccessedEpochMs DESC LIMIT :limit")
    fun observeCachedAiContentByType(
        userId: String,
        contentType: String,
        limit: Int = 50
    ): Flow<List<CachedAiContentEntity>>

    @Query("SELECT * FROM cached_ai_content WHERE userId = :userId AND contentKey = :contentKey LIMIT 1")
    suspend fun getCachedAiContentByKey(userId: String, contentKey: String): CachedAiContentEntity?

    @Query("SELECT * FROM cached_ai_content WHERE userId = :userId AND contentType = :contentType AND LOWER(promptOrQuery) = LOWER(:query) ORDER BY lastAccessedEpochMs DESC LIMIT 1")
    suspend fun getLatestAiContentByTypeAndQuery(
        userId: String,
        contentType: String,
        query: String
    ): CachedAiContentEntity?

    @Query("SELECT * FROM cached_ai_content WHERE userId = :userId AND contentType = :contentType AND LOWER(contextLabel) = LOWER(:contextLabel) ORDER BY lastAccessedEpochMs DESC LIMIT 1")
    suspend fun getLatestAiContentByTypeAndContext(
        userId: String,
        contentType: String,
        contextLabel: String
    ): CachedAiContentEntity?

    @Query("SELECT * FROM cached_ai_content WHERE userId = :userId AND contentType = :contentType ORDER BY lastAccessedEpochMs DESC LIMIT 1")
    suspend fun getLatestAiContentByType(
        userId: String,
        contentType: String
    ): CachedAiContentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCachedAiContent(item: CachedAiContentEntity)

    @Query("UPDATE cached_ai_content SET lastAccessedEpochMs = :timestampMs WHERE userId = :userId AND contentKey = :contentKey")
    suspend fun touchCachedAiContent(userId: String, contentKey: String, timestampMs: Long)

    @Query("DELETE FROM cached_ai_content WHERE userId = :userId AND contentKey = :contentKey")
    suspend fun deleteCachedAiContent(userId: String, contentKey: String)

    @Query("DELETE FROM cached_ai_content WHERE userId = :userId")
    suspend fun clearCachedAiContent(userId: String)

    @Query("SELECT * FROM registered_devices WHERE userId = :userId ORDER BY updatedAtEpochMs DESC")
    fun observeRegisteredDevices(userId: String): Flow<List<CachedRegisteredDeviceEntity>>

    @Query("SELECT * FROM registered_devices WHERE userId = :userId AND pendingSync = 1 ORDER BY updatedAtEpochMs ASC")
    suspend fun getPendingRegisteredDevices(userId: String): List<CachedRegisteredDeviceEntity>

    @Query("SELECT * FROM registered_devices WHERE userId = :userId AND deviceId = :deviceId LIMIT 1")
    suspend fun getRegisteredDevice(userId: String, deviceId: String): CachedRegisteredDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegisteredDevice(device: CachedRegisteredDeviceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegisteredDevices(devices: List<CachedRegisteredDeviceEntity>)

    @Query("UPDATE registered_devices SET pendingSync = 0, syncStatus = :syncStatus, updatedAtEpochMs = :updatedAtMs WHERE userId = :userId AND deviceId = :deviceId")
    suspend fun markRegisteredDeviceSynced(
        userId: String,
        deviceId: String,
        syncStatus: String = "ONLINE_SYNCED",
        updatedAtMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM registered_devices WHERE userId = :userId AND pendingSync = 0")
    suspend fun clearSyncedRegisteredDevices(userId: String)

    @Query("DELETE FROM registered_devices WHERE userId = :userId AND deviceId = :deviceId")
    suspend fun deleteRegisteredDevice(userId: String, deviceId: String)

    @Transaction
    suspend fun syncCloudRegisteredDevices(
        userId: String,
        cloudDevices: List<CachedRegisteredDeviceEntity>
    ) {
        clearSyncedRegisteredDevices(userId)
        if (cloudDevices.isNotEmpty()) {
            upsertRegisteredDevices(cloudDevices)
        }
    }
}
