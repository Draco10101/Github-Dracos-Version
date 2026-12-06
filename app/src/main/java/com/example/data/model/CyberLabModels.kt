package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val preferredTheme: String = "CYBER_DARK",
    val preferredLanguage: String = "Kotlin",
    val defaultMusicStyle: String = "Synthwave",
    val sidebarAutoFetch: Boolean = true,
    val immersiveWeb: Boolean = false,
    val jwtUsername: String = "",
    val passkeysAuthEnabled: Boolean = false,
    val alwaysOnlineAccountServer: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ProjectActivity(
    @DocumentId val id: String = "",
    val userId: String = "",
    val actionType: String = "FILE_EDIT",
    val title: String = "",
    val detail: String = "",
    val topic: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MusicTrack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val category: String = "SOUNDTRACK",
    val mood: String = "Cyberpunk Focus",
    val prompt: String = "",
    val bpm: Long = 120L,
    val keySignature: String = "A Minor",
    val instrumentPreset: String = "SYNTH_WAVE",
    val melodyNotes: List<Long> = listOf(69L, 72L, 76L, 79L, 76L, 72L, 69L, 64L),
    val bassNotes: List<Long> = listOf(45L, 45L, 48L, 48L, 52L, 52L, 43L, 43L),
    val linerNotes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RegisteredDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val manufacturer: String = "",
    val model: String = "",
    val osVersion: String = "",
    val sdkInt: Long = 0L,
    val securityPatch: String = "",
    val firmwareBuild: String = "",
    val appVersion: String = "",
    val syncStatus: String = "ONLINE_SYNCED",
    val alwaysOnlineEnabled: Boolean = true,
    val biometricProtected: Boolean = false,
    val passkeysReady: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class WorkspaceFile(
    val id: String,
    val name: String,
    val language: String,
    val topic: String,
    val content: String
)

data class ContextualDocBundle(
    val topic: String,
    val language: String,
    val summary: String,
    val keyConcepts: List<String>,
    val snippetTitle: String,
    val codeExample: String,
    val securityTip: String,
    val isFromCache: Boolean = false,
    val cachedAtEpochMs: Long? = null
)

data class JwtDecodedView(
    val rawToken: String,
    val headerJson: String,
    val payloadJson: String,
    val signaturePreview: String,
    val subject: String,
    val issuer: String,
    val expiresAtEpochSec: Long,
    val expired: Boolean
)

data class JwtEndpointResponse(
    val route: String,
    val statusCode: Int,
    val statusText: String,
    val token: String?,
    val payloadJson: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

enum class BackgroundSyncWorkState {
    IDLE,
    QUEUED_FOR_NETWORK,
    RUNNING,
    SUCCEEDED,
    RETRYING,
    FAILED
}

data class OfflineCacheStatus(
    val isOnline: Boolean = true,
    val manualOfflineMode: Boolean = false,
    val hasSystemNetwork: Boolean = true,
    val alwaysOnlineServerEnabled: Boolean = true,
    val registeredDevicesCount: Int = 0,
    val currentDeviceFirmwareSummary: String = "",
    val cachedActivitiesCount: Int = 0,
    val cachedTracksCount: Int = 0,
    val cachedAiContentCount: Int = 0,
    val pendingSyncCount: Int = 0,
    val lastCloudSyncEpochMs: Long? = null,
    val isSyncing: Boolean = false,
    val workState: BackgroundSyncWorkState = BackgroundSyncWorkState.IDLE,
    val lastBackgroundSyncCount: Int = 0
)

enum class AiContentType {
    DOC_BUNDLE,
    FOLLOW_UP_QA,
    MUSIC_TRACK
}

data class CachedAiContentItem(
    val contentKey: String,
    val userId: String,
    val contentType: AiContentType,
    val title: String,
    val promptOrQuery: String,
    val contextLabel: String,
    val docBundle: ContextualDocBundle? = null,
    val followUpAnswer: String? = null,
    val musicTrack: MusicTrack? = null,
    val cachedAtEpochMs: Long,
    val lastAccessedEpochMs: Long
)

data class DocSearchHistoryItem(
    val queryKey: String,
    val userId: String,
    val queryType: String, // "TOPIC_DOCS" or "FOLLOW_UP_QA"
    val queryText: String,
    val fileName: String,
    val language: String,
    val docBundle: ContextualDocBundle? = null,
    val followUpAnswer: String? = null,
    val searchedAtEpochMs: Long
)
