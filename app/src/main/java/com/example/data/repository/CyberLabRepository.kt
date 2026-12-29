package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.data.local.CachedActivityEntity
import com.example.data.local.CachedAiContentEntity
import com.example.data.local.CachedMusicTrackEntity
import com.example.data.local.CachedRegisteredDeviceEntity
import com.example.data.local.CyberLabDao
import com.example.data.local.CyberLabDatabase
import com.example.data.local.DeviceFirmwareSnapshot
import com.example.data.local.DocSearchHistoryEntity
import com.example.data.local.UserAvatarEntity
import com.example.data.model.AiContentType
import com.example.data.model.CachedAiContentItem
import com.example.data.model.ContextualDocBundle
import com.example.data.model.DocSearchHistoryItem
import com.example.data.model.MusicTrack
import com.example.data.model.OfflineCacheStatus
import com.example.data.model.ProjectActivity
import com.example.data.model.RegisteredDevice
import com.example.data.model.UserProfile
import com.example.data.sync.CyberLabSyncScheduler
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

class CyberLabRepository(
    private val db: FirebaseFirestore,
    private val dao: CyberLabDao,
    private val auth: FirebaseAuth = Firebase.auth,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        dao = CyberLabDatabase.getInstance(context.applicationContext).cyberLabDao(),
        appContext = context.applicationContext
    )

    private val _lastCloudSyncEpochMs = MutableStateFlow<Long?>(null)
    private val _isSyncing = MutableStateFlow(false)

    private val _hasMoreActivities = MutableStateFlow(false)
    val hasMoreActivities: StateFlow<Boolean> = _hasMoreActivities.asStateFlow()
    private val _isLoadingMoreActivities = MutableStateFlow(false)
    val isLoadingMoreActivities: StateFlow<Boolean> = _isLoadingMoreActivities.asStateFlow()
    private var activitiesCursor: DocumentSnapshot? = null
    private var activitiesCursorUserId: String? = null
    private var activitiesPaginatedBeyondFirstPage: Boolean = false

    private val _hasMoreTracks = MutableStateFlow(false)
    val hasMoreTracks: StateFlow<Boolean> = _hasMoreTracks.asStateFlow()
    private val _isLoadingMoreTracks = MutableStateFlow(false)
    val isLoadingMoreTracks: StateFlow<Boolean> = _isLoadingMoreTracks.asStateFlow()
    private var tracksCursor: DocumentSnapshot? = null
    private var tracksCursorUserId: String? = null
    private var tracksPaginatedBeyondFirstPage: Boolean = false

    private fun requireMatchedUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Authenticated user mismatch; refusing cross-user access." }
        return uid
    }

    fun observeCacheStatus(userId: String): Flow<OfflineCacheStatus> {
        val localCountsFlow = combine(
            dao.observeActivities(userId),
            dao.observeTracks(userId),
            dao.observeCachedAiContent(userId),
            dao.observeRegisteredDevices(userId)
        ) { activities, tracks, aiContent, devices ->
            val pendingCount = activities.count { it.pendingSync } +
                tracks.count { it.pendingSync } +
                devices.count { it.pendingSync }
            LocalCacheCounts(
                activities = activities.size,
                tracks = tracks.size,
                aiContent = aiContent.size,
                devices = devices.size,
                pending = pendingCount
            )
        }
        return combine(
            localCountsFlow,
            _lastCloudSyncEpochMs,
            _isSyncing
        ) { counts, lastSync, syncing ->
            OfflineCacheStatus(
                isOnline = true,
                cachedActivitiesCount = counts.activities,
                cachedTracksCount = counts.tracks,
                cachedAiContentCount = counts.aiContent,
                registeredDevicesCount = counts.devices,
                pendingSyncCount = counts.pending,
                lastCloudSyncEpochMs = lastSync,
                isSyncing = syncing
            )
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        requireMatchedUserId(userId)
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(
        userId: String,
        displayName: String,
        email: String
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireMatchedUserId(userId)
            val docRef = db.collection("users").document(uid)
            val cached = runCatching { docRef.get(Source.CACHE).await() }.getOrNull()
            if (cached != null && cached.exists()) {
                return Result.success(Unit)
            }
            val existing = docRef.get(Source.SERVER).await()
            if (!existing.exists()) {
                val safeName = displayName.trim().ifBlank { "CyberLab Operator" }.take(60)
                val safeEmail = email.trim().take(120)
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "preferredTheme" to "CYBER_DARK",
                    "preferredLanguage" to "Kotlin",
                    "defaultMusicStyle" to "Synthwave",
                    "sidebarAutoFetch" to true,
                    "immersiveWeb" to false,
                    "passkeysAuthEnabled" to false,
                    "alwaysOnlineAccountServer" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAlwaysOnlineAccountServer(userId: String, enabled: Boolean): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireMatchedUserId(userId)
            withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                db.collection("users").document(uid).update(
                    mapOf(
                        "alwaysOnlineAccountServer" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setCloudNetworkEnabled(enabled: Boolean) {
        try {
            if (enabled) {
                db.enableNetwork().await()
            } else {
                db.disableNetwork().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to toggle Firestore network state (offline=$enabled)", e)
        }
    }

    fun observeActivities(userId: String): Flow<List<ProjectActivity>> = channelFlow {
        requireMatchedUserId(userId)
        val path = "users/$userId/activities"

        // Stream Room local cache immediately for instant offline-first dashboard rendering
        launch {
            dao.observeActivities(userId).collectLatest { entities ->
                send(entities.map { it.toDomain() })
            }
        }

        // Sync bounded live Firestore updates into Room whenever cloud connectivity is available
        launch {
            db.collection("users").document(userId).collection("activities")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(ACTIVITY_LIVE_LIMIT)
                .snapshots()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    // Keep Room cache active when offline/unavailable; propagate permission errors
                    if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        throw error
                    }
                    Log.w(TAG, "Serving cached Room activities while Firestore snapshot unavailable", error)
                }
                .collect { snapshot ->
                    val entities = snapshot.documents.mapNotNull { doc ->
                        val activity = doc.toObject(
                            ProjectActivity::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        activity?.let {
                            CachedActivityEntity.fromDomain(
                                activity = it,
                                pendingSync = doc.metadata.hasPendingWrites()
                            )
                        }
                    }
                    val isSameUser = activitiesCursorUserId == userId
                    if (!isSameUser) {
                        activitiesPaginatedBeyondFirstPage = false
                        activitiesCursor = null
                        activitiesCursorUserId = userId
                    }
                    val fromServer = !snapshot.metadata.isFromCache
                    val isTruncated = snapshot.documents.size >= ACTIVITY_LIVE_LIMIT.toInt()
                    if (fromServer && !activitiesPaginatedBeyondFirstPage) {
                        activitiesCursor = snapshot.documents.lastOrNull()
                        _hasMoreActivities.value = isTruncated
                    }
                    if (fromServer && !isTruncated && !activitiesPaginatedBeyondFirstPage) {
                        dao.syncCloudActivities(userId, entities)
                    } else if (entities.isNotEmpty()) {
                        dao.upsertActivities(entities)
                    }
                    if (fromServer) {
                        _lastCloudSyncEpochMs.value = System.currentTimeMillis()
                    }
                }
        }
    }

    suspend fun loadMoreActivities(userId: String): Result<Int> {
        if (_isLoadingMoreActivities.value || !_hasMoreActivities.value) return Result.success(0)
        _isLoadingMoreActivities.value = true
        val path = "users/$userId/activities"
        return try {
            val uid = requireMatchedUserId(userId)
            val cursor = activitiesCursor?.takeIf { activitiesCursorUserId == uid }
                ?: return Result.success(0).also { _hasMoreActivities.value = false }
            val snapshot = db.collection("users").document(uid).collection("activities")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .startAfter(cursor)
                .limit(ACTIVITY_PAGE_SIZE)
                .get(Source.SERVER)
                .await()
            val entities = snapshot.documents.mapNotNull { doc ->
                val activity = doc.toObject(
                    ProjectActivity::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                activity?.let { CachedActivityEntity.fromDomain(activity = it, pendingSync = false) }
            }
            if (entities.isNotEmpty()) {
                dao.upsertActivities(entities)
            }
            activitiesCursor = snapshot.documents.lastOrNull() ?: activitiesCursor
            activitiesCursorUserId = uid
            activitiesPaginatedBeyondFirstPage = true
            _hasMoreActivities.value = snapshot.documents.size >= ACTIVITY_PAGE_SIZE.toInt()
            _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            Result.success(entities.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        } finally {
            _isLoadingMoreActivities.value = false
        }
    }

    suspend fun logActivity(
        userId: String,
        actionType: String,
        title: String,
        detail: String,
        topic: String
    ): Result<Unit> {
        var docPath = "users/$userId/activities"
        return try {
            val uid = requireMatchedUserId(userId)
            val validAction = if (actionType in listOf("FILE_EDIT", "DOC_FETCH", "MUSIC_GEN", "AUTH_EVENT", "WEB_VISIT")) {
                actionType
            } else {
                "FILE_EDIT"
            }
            val safeTitle = title.trim().ifBlank { "Workspace Action" }.take(120)
            val safeDetail = detail.trim().take(400)
            val safeTopic = topic.trim().take(80)
            val nowMs = System.currentTimeMillis()

            val docRef = db.collection("users").document(uid).collection("activities").document()
            docPath = docRef.path

            // Cache immediately in Room so offline dashboards reflect the event right away
            val localEntity = CachedActivityEntity(
                id = docRef.id,
                userId = uid,
                actionType = validAction,
                title = safeTitle,
                detail = safeDetail,
                topic = safeTopic,
                createdAtEpochMs = nowMs,
                pendingSync = true
            )
            dao.upsertActivity(localEntity)

            val payload = mapOf(
                "userId" to uid,
                "actionType" to validAction,
                "title" to safeTitle,
                "detail" to safeDetail,
                "topic" to safeTopic,
                "createdAt" to FieldValue.serverTimestamp()
            )
            val committed = withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                docRef.set(payload).await()
                true
            } ?: false

            if (committed) {
                dao.markActivitySynced(uid, docRef.id)
                _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            } else {
                appContext?.let {
                    CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            if (isTransientFailure(e)) {
                auth.currentUser?.uid?.takeIf { it == userId }?.let { uid ->
                    appContext?.let {
                        CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                    }
                }
            }
            Result.failure(e)
        }
    }

    fun observeTracks(userId: String): Flow<List<MusicTrack>> = channelFlow {
        requireMatchedUserId(userId)
        val path = "users/$userId/tracks"

        // Stream Room local cache immediately for offline AI music metadata access
        launch {
            dao.observeTracks(userId).collectLatest { entities ->
                send(entities.map { it.toDomain() })
            }
        }

        // Sync bounded live Firestore track metadata updates into Room
        launch {
            db.collection("users").document(userId).collection("tracks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(TRACK_LIVE_LIMIT)
                .snapshots()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        throw error
                    }
                    Log.w(TAG, "Serving cached Room tracks while Firestore snapshot unavailable", error)
                }
                .collect { snapshot ->
                    val entities = snapshot.documents.mapNotNull { doc ->
                        val track = doc.toObject(
                            MusicTrack::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        track?.let {
                            CachedMusicTrackEntity.fromDomain(
                                track = it,
                                pendingSync = doc.metadata.hasPendingWrites()
                            )
                        }
                    }
                    val isSameUser = tracksCursorUserId == userId
                    if (!isSameUser) {
                        tracksPaginatedBeyondFirstPage = false
                        tracksCursor = null
                        tracksCursorUserId = userId
                    }
                    val fromServer = !snapshot.metadata.isFromCache
                    val isTruncated = snapshot.documents.size >= TRACK_LIVE_LIMIT.toInt()
                    if (fromServer && !tracksPaginatedBeyondFirstPage) {
                        tracksCursor = snapshot.documents.lastOrNull()
                        _hasMoreTracks.value = isTruncated
                    }
                    if (fromServer && !isTruncated && !tracksPaginatedBeyondFirstPage) {
                        dao.syncCloudTracks(userId, entities)
                    } else if (entities.isNotEmpty()) {
                        dao.upsertTracks(entities)
                    }
                    if (fromServer) {
                        _lastCloudSyncEpochMs.value = System.currentTimeMillis()
                    }
                }
        }
    }

    suspend fun loadMoreTracks(userId: String): Result<Int> {
        if (_isLoadingMoreTracks.value || !_hasMoreTracks.value) return Result.success(0)
        _isLoadingMoreTracks.value = true
        val path = "users/$userId/tracks"
        return try {
            val uid = requireMatchedUserId(userId)
            val cursor = tracksCursor?.takeIf { tracksCursorUserId == uid }
                ?: return Result.success(0).also { _hasMoreTracks.value = false }
            val snapshot = db.collection("users").document(uid).collection("tracks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .startAfter(cursor)
                .limit(TRACK_PAGE_SIZE)
                .get(Source.SERVER)
                .await()
            val entities = snapshot.documents.mapNotNull { doc ->
                val track = doc.toObject(
                    MusicTrack::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                track?.let { CachedMusicTrackEntity.fromDomain(track = it, pendingSync = false) }
            }
            if (entities.isNotEmpty()) {
                dao.upsertTracks(entities)
            }
            tracksCursor = snapshot.documents.lastOrNull() ?: tracksCursor
            tracksCursorUserId = uid
            tracksPaginatedBeyondFirstPage = true
            _hasMoreTracks.value = snapshot.documents.size >= TRACK_PAGE_SIZE.toInt()
            _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            Result.success(entities.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        } finally {
            _isLoadingMoreTracks.value = false
        }
    }

    suspend fun saveTrack(userId: String, track: MusicTrack): Result<Unit> {
        var docPath = "users/$userId/tracks"
        return try {
            val uid = requireMatchedUserId(userId)
            val docRef = db.collection("users").document(uid).collection("tracks").document()
            docPath = docRef.path

            val validCategory = if (track.category in listOf("SOUNDTRACK", "JINGLE", "BACKGROUND")) {
                track.category
            } else {
                "SOUNDTRACK"
            }
            val validPreset = if (track.instrumentPreset in listOf("SYNTH_WAVE", "CHIPTUNE", "AMBIENT_PAD", "PIANO_LOFI", "BASS_PULSE")) {
                track.instrumentPreset
            } else {
                "SYNTH_WAVE"
            }
            val safeTitle = track.title.trim().ifBlank { "Untitled Synth" }.take(100)
            val safeMood = track.mood.trim().ifBlank { "Ambient" }.take(60)
            val safePrompt = track.prompt.trim().ifBlank { "Custom prompt" }.take(400)
            val safeBpm = track.bpm.coerceIn(40L, 220L)
            val safeKey = track.keySignature.trim().ifBlank { "C Minor" }.take(24)
            val safeMelody = track.melodyNotes.take(64).ifEmpty { listOf(69L, 72L, 76L, 79L) }
            val safeBass = track.bassNotes.take(64).ifEmpty { listOf(45L, 45L, 48L, 48L) }
            val safeLinerNotes = track.linerNotes.trim().take(500)
            val nowMs = System.currentTimeMillis()

            // Persist track metadata immediately in Room so offline studio & dashboard work
            val cachedEntity = CachedMusicTrackEntity(
                id = docRef.id,
                userId = uid,
                title = safeTitle,
                category = validCategory,
                mood = safeMood,
                prompt = safePrompt,
                bpm = safeBpm,
                keySignature = safeKey,
                instrumentPreset = validPreset,
                melodyNotesCsv = safeMelody.joinToString(","),
                bassNotesCsv = safeBass.joinToString(","),
                linerNotes = safeLinerNotes,
                createdAtEpochMs = nowMs,
                pendingSync = true
            )
            dao.upsertTrack(cachedEntity)

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "category" to validCategory,
                "mood" to safeMood,
                "prompt" to safePrompt,
                "bpm" to safeBpm,
                "keySignature" to safeKey,
                "instrumentPreset" to validPreset,
                "melodyNotes" to safeMelody,
                "bassNotes" to safeBass,
                "linerNotes" to safeLinerNotes,
                "createdAt" to FieldValue.serverTimestamp()
            )
            val committed = withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                docRef.set(payload).await()
                true
            } ?: false

            if (committed) {
                dao.markTrackSynced(uid, docRef.id)
                _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            } else {
                appContext?.let {
                    CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            if (isTransientFailure(e)) {
                auth.currentUser?.uid?.takeIf { it == userId }?.let { uid ->
                    appContext?.let {
                        CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                    }
                }
            }
            Result.failure(e)
        }
    }

    suspend fun deleteTrack(userId: String, trackId: String): Result<Unit> {
        val docPath = "users/$userId/tracks/$trackId"
        return try {
            val uid = requireMatchedUserId(userId)
            require(trackId.isNotBlank()) { "Track ID must not be blank" }
            dao.deleteTrackById(uid, trackId)
            withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                db.collection("users").document(uid).collection("tracks").document(trackId).delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    fun observeRegisteredDevices(userId: String): Flow<List<RegisteredDevice>> = channelFlow {
        requireMatchedUserId(userId)
        val path = "users/$userId/devices"

        launch {
            dao.observeRegisteredDevices(userId).collectLatest { entities ->
                send(entities.map { it.toDomain() })
            }
        }

        launch {
            db.collection("users").document(userId).collection("devices")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(DEVICE_LIVE_LIMIT)
                .snapshots()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        throw error
                    }
                    Log.w(TAG, "Serving cached Room registered devices while Firestore snapshot unavailable", error)
                }
                .collect { snapshot ->
                    val entities = snapshot.documents.mapNotNull { doc ->
                        val device = doc.toObject(
                            RegisteredDevice::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        device?.let {
                            CachedRegisteredDeviceEntity.fromDomain(
                                device = it,
                                pendingSync = doc.metadata.hasPendingWrites()
                            )
                        }
                    }
                    val fromServer = !snapshot.metadata.isFromCache
                    val isTruncated = snapshot.documents.size >= DEVICE_LIVE_LIMIT.toInt()
                    if (fromServer && !isTruncated) {
                        dao.syncCloudRegisteredDevices(userId, entities)
                    } else if (entities.isNotEmpty()) {
                        dao.upsertRegisteredDevices(entities)
                    }
                    if (fromServer) {
                        _lastCloudSyncEpochMs.value = System.currentTimeMillis()
                    }
                }
        }
    }

    suspend fun syncDeviceRegistration(
        userId: String,
        snapshot: DeviceFirmwareSnapshot,
        alwaysOnlineEnabled: Boolean,
        biometricProtected: Boolean,
        passkeysReady: Boolean
    ): Result<RegisteredDevice> {
        var docPath = "users/$userId/devices/${snapshot.deviceId}"
        return try {
            val uid = requireMatchedUserId(userId)
            val safeDeviceId = sanitizeDocumentId(snapshot.deviceId, "dev_primary")
            val docRef = db.collection("users").document(uid).collection("devices").document(safeDeviceId)
            docPath = docRef.path

            val safeDeviceName = snapshot.deviceName.trim().ifBlank { "Android Device" }.take(100)
            val safeManufacturer = snapshot.manufacturer.trim().ifBlank { "Android" }.take(60)
            val safeModel = snapshot.model.trim().ifBlank { "Device" }.take(80)
            val safeOsVersion = snapshot.osVersion.trim().ifBlank { "Android" }.take(40)
            val safeSdkInt = snapshot.sdkInt.coerceIn(21L, 100L)
            val safePatch = snapshot.securityPatch.trim().take(32)
            val safeFirmware = snapshot.firmwareBuild.trim().ifBlank { "android-build" }.take(120)
            val safeAppVer = snapshot.appVersion.trim().ifBlank { "1.0" }.take(40)
            val desiredOnlineStatus = if (alwaysOnlineEnabled) "ONLINE_SYNCED" else "OFFLINE_PAUSED"
            val localStatus = if (alwaysOnlineEnabled) "FIRMWARE_PENDING" else "OFFLINE_PAUSED"

            val existingLocal = dao.getRegisteredDevice(uid, safeDeviceId)
            val nowMs = System.currentTimeMillis()
            val createdMs = existingLocal?.createdAtEpochMs ?: nowMs

            val domainDevice = RegisteredDevice(
                id = safeDeviceId,
                userId = uid,
                deviceName = safeDeviceName,
                manufacturer = safeManufacturer,
                model = safeModel,
                osVersion = safeOsVersion,
                sdkInt = safeSdkInt,
                securityPatch = safePatch,
                firmwareBuild = safeFirmware,
                appVersion = safeAppVer,
                syncStatus = localStatus,
                alwaysOnlineEnabled = alwaysOnlineEnabled,
                biometricProtected = biometricProtected,
                passkeysReady = passkeysReady,
                createdAt = Timestamp(Date(createdMs)),
                updatedAt = Timestamp(Date(nowMs))
            )

            dao.upsertRegisteredDevice(
                CachedRegisteredDeviceEntity.fromDomain(
                    device = domainDevice,
                    pendingSync = true
                )
            )

            val committed = deviceWriteMutex.withLock {
                withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                    try {
                        val updatePayload = mapOf(
                            "deviceName" to safeDeviceName,
                            "manufacturer" to safeManufacturer,
                            "model" to safeModel,
                            "osVersion" to safeOsVersion,
                            "sdkInt" to safeSdkInt,
                            "securityPatch" to safePatch,
                            "firmwareBuild" to safeFirmware,
                            "appVersion" to safeAppVer,
                            "syncStatus" to desiredOnlineStatus,
                            "alwaysOnlineEnabled" to alwaysOnlineEnabled,
                            "biometricProtected" to biometricProtected,
                            "passkeysReady" to passkeysReady,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        val createPayload = mapOf(
                            "userId" to uid,
                            "deviceName" to safeDeviceName,
                            "manufacturer" to safeManufacturer,
                            "model" to safeModel,
                            "osVersion" to safeOsVersion,
                            "sdkInt" to safeSdkInt,
                            "securityPatch" to safePatch,
                            "firmwareBuild" to safeFirmware,
                            "appVersion" to safeAppVer,
                            "syncStatus" to desiredOnlineStatus,
                            "alwaysOnlineEnabled" to alwaysOnlineEnabled,
                            "biometricProtected" to biometricProtected,
                            "passkeysReady" to passkeysReady,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        val needsReset = db.runTransaction { transaction ->
                            val remoteSnap = transaction.get(docRef)
                            if (remoteSnap.exists()) {
                                val existingCreatedAt = remoteSnap.get("createdAt") as? Timestamp
                                val existingUserId = remoteSnap.getString("userId")
                                if (existingCreatedAt == null || existingUserId != uid) {
                                    true
                                } else {
                                    transaction.update(docRef, updatePayload)
                                    false
                                }
                            } else {
                                transaction.set(docRef, createPayload)
                                false
                            }
                        }.await()
                        if (needsReset) {
                            docRef.delete().await()
                            db.runTransaction { transaction ->
                                if (!transaction.get(docRef).exists()) {
                                    transaction.set(docRef, createPayload)
                                }
                                null
                            }.await()
                        }
                        true
                    } catch (e: FirebaseFirestoreException) {
                        if (isTransientFailure(e)) {
                            Log.w(TAG, "Device registration deferred while Firestore server unavailable", e)
                            false
                        } else {
                            throw e
                        }
                    }
                } ?: false
            }

            if (committed) {
                val syncedNow = System.currentTimeMillis()
                dao.markRegisteredDeviceSynced(uid, safeDeviceId, desiredOnlineStatus, syncedNow)
                _lastCloudSyncEpochMs.value = syncedNow
                Result.success(domainDevice.copy(syncStatus = desiredOnlineStatus, updatedAt = Timestamp(Date(syncedNow))))
            } else {
                if (alwaysOnlineEnabled) {
                    appContext?.let {
                        CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                    }
                }
                Result.success(domainDevice)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            if (isTransientFailure(e) && alwaysOnlineEnabled) {
                auth.currentUser?.uid?.takeIf { it == userId }?.let { uid ->
                    appContext?.let {
                        CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                    }
                }
            }
            Result.failure(e)
        }
    }

    private fun buildActivityEntityAndPayload(
        uid: String,
        actionType: String,
        title: String,
        detail: String,
        topic: String,
        activityId: String
    ): Pair<CachedActivityEntity, Map<String, Any>> {
        val validAction = actionType.takeIf { it in VALID_ACTIVITY_ACTIONS } ?: "FILE_EDIT"
        val safeTitle = title.trim().ifBlank { "Workspace Action" }.take(120)
        val safeDetail = detail.trim().take(400)
        val safeTopic = topic.trim().take(80)
        val entity = CachedActivityEntity(
            id = activityId,
            userId = uid,
            actionType = validAction,
            title = safeTitle,
            detail = safeDetail,
            topic = safeTopic,
            createdAtEpochMs = System.currentTimeMillis(),
            pendingSync = true
        )
        val payload = mapOf(
            "userId" to uid,
            "actionType" to validAction,
            "title" to safeTitle,
            "detail" to safeDetail,
            "topic" to safeTopic,
            "createdAt" to FieldValue.serverTimestamp()
        )
        return entity to payload
    }

    suspend fun updatePreferencesAndLog(
        userId: String,
        displayName: String,
        preferredTheme: String,
        preferredLanguage: String,
        defaultMusicStyle: String,
        sidebarAutoFetch: Boolean,
        immersiveWeb: Boolean,
        jwtUsername: String? = null,
        activityTitle: String,
        activityDetail: String,
        activityTopic: String
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireMatchedUserId(userId)
            val safeTheme = if (preferredTheme in listOf("CYBER_DARK", "CYBER_LIGHT", "SYSTEM")) {
                preferredTheme
            } else {
                "CYBER_DARK"
            }
            val updates = mutableMapOf<String, Any>(
                "displayName" to displayName.trim().ifBlank { "CyberLab Operator" }.take(60),
                "preferredTheme" to safeTheme,
                "preferredLanguage" to preferredLanguage.trim().ifBlank { "Kotlin" }.take(30),
                "defaultMusicStyle" to defaultMusicStyle.trim().ifBlank { "Synthwave" }.take(40),
                "sidebarAutoFetch" to sidebarAutoFetch,
                "immersiveWeb" to immersiveWeb,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (jwtUsername != null) {
                updates["jwtUsername"] = jwtUsername.trim().take(40)
            }
            val userRef = db.collection("users").document(uid)
            val activityRef = userRef.collection("activities").document()
            val (localActivity, activityPayload) = buildActivityEntityAndPayload(
                uid = uid,
                actionType = "AUTH_EVENT",
                title = activityTitle,
                detail = activityDetail,
                topic = activityTopic,
                activityId = activityRef.id
            )
            dao.upsertActivity(localActivity)

            val batch = db.batch()
            batch.update(userRef, updates)
            batch.set(activityRef, activityPayload)
            batch.commit().await()

            dao.markActivitySynced(uid, activityRef.id)
            _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateJwtUsernameAndLog(
        userId: String,
        jwtUsername: String,
        activityTitle: String,
        activityDetail: String,
        activityTopic: String
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireMatchedUserId(userId)
            val userRef = db.collection("users").document(uid)
            val activityRef = userRef.collection("activities").document()
            val (localActivity, activityPayload) = buildActivityEntityAndPayload(
                uid = uid,
                actionType = "AUTH_EVENT",
                title = activityTitle,
                detail = activityDetail,
                topic = activityTopic,
                activityId = activityRef.id
            )
            dao.upsertActivity(localActivity)

            val batch = db.batch()
            batch.update(
                userRef,
                mapOf(
                    "jwtUsername" to jwtUsername.trim().take(40),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(activityRef, activityPayload)
            batch.commit().await()

            dao.markActivitySynced(uid, activityRef.id)
            _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePasskeysEnabledAndLog(
        userId: String,
        enabled: Boolean,
        activityTitle: String,
        activityDetail: String,
        activityTopic: String
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireMatchedUserId(userId)
            val userRef = db.collection("users").document(uid)
            val activityRef = userRef.collection("activities").document()
            val (localActivity, activityPayload) = buildActivityEntityAndPayload(
                uid = uid,
                actionType = "AUTH_EVENT",
                title = activityTitle,
                detail = activityDetail,
                topic = activityTopic,
                activityId = activityRef.id
            )
            dao.upsertActivity(localActivity)

            val committed = withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                val batch = db.batch()
                batch.update(
                    userRef,
                    mapOf(
                        "passkeysAuthEnabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(activityRef, activityPayload)
                batch.commit().await()
                true
            } ?: false

            if (committed) {
                dao.markActivitySynced(uid, activityRef.id)
                _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            } else {
                appContext?.let {
                    CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAlwaysOnlineAccountServerAndLog(
        userId: String,
        enabled: Boolean,
        activityTitle: String,
        activityDetail: String,
        activityTopic: String
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireMatchedUserId(userId)
            val userRef = db.collection("users").document(uid)
            val activityRef = userRef.collection("activities").document()
            val (localActivity, activityPayload) = buildActivityEntityAndPayload(
                uid = uid,
                actionType = "AUTH_EVENT",
                title = activityTitle,
                detail = activityDetail,
                topic = activityTopic,
                activityId = activityRef.id
            )
            dao.upsertActivity(localActivity)

            val committed = withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                val batch = db.batch()
                batch.update(
                    userRef,
                    mapOf(
                        "alwaysOnlineAccountServer" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(activityRef, activityPayload)
                batch.commit().await()
                true
            } ?: false

            if (committed) {
                dao.markActivitySynced(uid, activityRef.id)
                _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            } else {
                appContext?.let {
                    CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun unregisterDeviceAndLog(
        userId: String,
        deviceId: String
    ): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireMatchedUserId(userId)
            require(deviceId.isNotBlank()) { "Device ID must not be blank" }
            dao.deleteRegisteredDevice(uid, deviceId)

            val userRef = db.collection("users").document(uid)
            val deviceRef = userRef.collection("devices").document(deviceId)
            val activityRef = userRef.collection("activities").document()
            val (localActivity, activityPayload) = buildActivityEntityAndPayload(
                uid = uid,
                actionType = "AUTH_EVENT",
                title = "Unregistered Device",
                detail = "Removed device $deviceId from always-online account server",
                topic = "Registered Devices",
                activityId = activityRef.id
            )
            dao.upsertActivity(localActivity)

            val committed = withTimeoutOrNull(FIRESTORE_WRITE_TIMEOUT_MS) {
                val batch = db.batch()
                batch.delete(deviceRef)
                batch.set(activityRef, activityPayload)
                batch.commit().await()
                true
            } ?: false

            if (committed) {
                dao.markActivitySynced(uid, activityRef.id)
                _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            } else {
                appContext?.let {
                    CyberLabSyncScheduler.enqueueOfflineSync(it, uid, replaceExisting = true)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun getPendingSyncCount(userId: String): Int =
        dao.getPendingActivities(userId).size +
            dao.getPendingTracks(userId).size +
            dao.getPendingRegisteredDevices(userId).size

    suspend fun syncPendingWrites(userId: String): Result<Int> {
        if (_isSyncing.value) return Result.success(0)
        _isSyncing.value = true
        return try {
            val uid = requireMatchedUserId(userId)
            var syncedCount = 0
            var firstPermanentError: Exception? = null
            var lastTransientError: Exception? = null

            val pendingActivities = dao.getPendingActivities(uid)
            val validActivities = pendingActivities.filter { item ->
                if (!VALID_DOC_ID_REGEX.matches(item.id)) {
                    Log.w(TAG, "Skipping malformed local activity ID '${item.id}' during sync.")
                    dao.markActivitySynced(uid, item.id)
                    false
                } else {
                    true
                }
            }
            val activitiesCol = db.collection("users").document(uid).collection("activities")
            for (chunk in validActivities.chunked(MAX_BATCH_WRITES)) {
                val payloads = chunk.map { item ->
                    val validAction = item.actionType.takeIf { it in VALID_ACTIVITY_ACTIONS } ?: "FILE_EDIT"
                    val safeTitle = item.title.trim().ifBlank { "Workspace Action" }.take(120)
                    val safeDetail = item.detail.trim().take(400)
                    val safeTopic = item.topic.trim().take(80)
                    val payload = mapOf(
                        "userId" to uid,
                        "actionType" to validAction,
                        "title" to safeTitle,
                        "detail" to safeDetail,
                        "topic" to safeTopic,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    Triple(item.id, activitiesCol.document(item.id), payload)
                }
                try {
                    val committed = withTimeoutOrNull(FIRESTORE_SYNC_TIMEOUT_MS) {
                        val batch = db.batch()
                        payloads.forEach { (_, docRef, payload) ->
                            batch.set(docRef, payload)
                        }
                        batch.commit().await()
                        true
                    } ?: false
                    if (committed) {
                        dao.markActivitiesSynced(uid, payloads.map { it.first })
                        syncedCount += payloads.size
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        // One or more docs may already exist from a prior timed-out ACK (allow update: if false).
                        for ((id, docRef, payload) in payloads) {
                            try {
                                val committed = withTimeoutOrNull(FIRESTORE_SYNC_TIMEOUT_MS) {
                                    val existing = docRef.get(Source.SERVER).await()
                                    if (!existing.exists()) {
                                        docRef.set(payload).await()
                                    }
                                    true
                                } ?: false
                                if (committed) {
                                    dao.markActivitySynced(uid, id)
                                    syncedCount++
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (itemError: Exception) {
                                handleFirestoreError(itemError, OperationType.WRITE, docRef.path)
                                if (isTransientFailure(itemError)) {
                                    lastTransientError = itemError
                                } else if (firstPermanentError == null) {
                                    firstPermanentError = itemError
                                }
                            }
                        }
                    } else {
                        handleFirestoreError(e, OperationType.WRITE, activitiesCol.path)
                        if (isTransientFailure(e)) {
                            lastTransientError = e
                        } else if (firstPermanentError == null) {
                            firstPermanentError = e
                        }
                    }
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, activitiesCol.path)
                    if (isTransientFailure(e)) {
                        lastTransientError = e
                    } else if (firstPermanentError == null) {
                        firstPermanentError = e
                    }
                }
            }

            val pendingTracks = dao.getPendingTracks(uid)
            val validTracks = pendingTracks.filter { trackEntity ->
                if (!VALID_DOC_ID_REGEX.matches(trackEntity.id)) {
                    Log.w(TAG, "Skipping malformed local track ID '${trackEntity.id}' during sync.")
                    dao.markTrackSynced(uid, trackEntity.id)
                    false
                } else {
                    true
                }
            }
            val tracksCol = db.collection("users").document(uid).collection("tracks")
            for (chunk in validTracks.chunked(MAX_BATCH_WRITES)) {
                val payloads = chunk.map { trackEntity ->
                    val domain = trackEntity.toDomain()
                    val validCategory = domain.category.takeIf { it in VALID_TRACK_CATEGORIES } ?: "SOUNDTRACK"
                    val validPreset = domain.instrumentPreset.takeIf { it in VALID_TRACK_PRESETS } ?: "SYNTH_WAVE"
                    val safeTitle = domain.title.trim().ifBlank { "Untitled Synth" }.take(100)
                    val safeMood = domain.mood.trim().ifBlank { "Ambient" }.take(60)
                    val safePrompt = domain.prompt.trim().ifBlank { "Custom prompt" }.take(400)
                    val safeBpm = domain.bpm.coerceIn(40L, 220L)
                    val safeKey = domain.keySignature.trim().ifBlank { "C Minor" }.take(24)
                    val safeMelody = domain.melodyNotes.take(64).ifEmpty { listOf(69L, 72L, 76L, 79L) }
                    val safeBass = domain.bassNotes.take(64).ifEmpty { listOf(45L, 45L, 48L, 48L) }
                    val safeLinerNotes = domain.linerNotes.trim().take(500)
                    val payload = mapOf(
                        "userId" to uid,
                        "title" to safeTitle,
                        "category" to validCategory,
                        "mood" to safeMood,
                        "prompt" to safePrompt,
                        "bpm" to safeBpm,
                        "keySignature" to safeKey,
                        "instrumentPreset" to validPreset,
                        "melodyNotes" to safeMelody,
                        "bassNotes" to safeBass,
                        "linerNotes" to safeLinerNotes,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                    Triple(trackEntity.id, tracksCol.document(trackEntity.id), payload)
                }
                try {
                    val committed = withTimeoutOrNull(FIRESTORE_SYNC_TIMEOUT_MS) {
                        val batch = db.batch()
                        payloads.forEach { (_, docRef, payload) ->
                            batch.set(docRef, payload)
                        }
                        batch.commit().await()
                        true
                    } ?: false
                    if (committed) {
                        dao.markTracksSynced(uid, payloads.map { it.first })
                        syncedCount += payloads.size
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        for ((id, docRef, payload) in payloads) {
                            try {
                                val committed = withTimeoutOrNull(FIRESTORE_SYNC_TIMEOUT_MS) {
                                    val existing = docRef.get(Source.SERVER).await()
                                    if (!existing.exists()) {
                                        docRef.set(payload).await()
                                    }
                                    true
                                } ?: false
                                if (committed) {
                                    dao.markTrackSynced(uid, id)
                                    syncedCount++
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (itemError: Exception) {
                                handleFirestoreError(itemError, OperationType.WRITE, docRef.path)
                                if (isTransientFailure(itemError)) {
                                    lastTransientError = itemError
                                } else if (firstPermanentError == null) {
                                    firstPermanentError = itemError
                                }
                            }
                        }
                    } else {
                        handleFirestoreError(e, OperationType.WRITE, tracksCol.path)
                        if (isTransientFailure(e)) {
                            lastTransientError = e
                        } else if (firstPermanentError == null) {
                            firstPermanentError = e
                        }
                    }
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, tracksCol.path)
                    if (isTransientFailure(e)) {
                        lastTransientError = e
                    } else if (firstPermanentError == null) {
                        firstPermanentError = e
                    }
                }
            }

            val pendingDevices = dao.getPendingRegisteredDevices(uid)
            for (deviceEntity in pendingDevices) {
                val safeDeviceId = sanitizeDocumentId(deviceEntity.deviceId, "dev_primary")
                val docRef = db.collection("users").document(uid).collection("devices").document(safeDeviceId)
                try {
                    val safeDeviceName = deviceEntity.deviceName.trim().ifBlank { "Android Device" }.take(100)
                    val safeManufacturer = deviceEntity.manufacturer.trim().ifBlank { "Android" }.take(60)
                    val safeModel = deviceEntity.model.trim().ifBlank { "Device" }.take(80)
                    val safeOsVersion = deviceEntity.osVersion.trim().ifBlank { "Android" }.take(40)
                    val safeSdkInt = deviceEntity.sdkInt.coerceIn(21L, 100L)
                    val safePatch = deviceEntity.securityPatch.trim().take(32)
                    val safeFirmware = deviceEntity.firmwareBuild.trim().ifBlank { "android-build" }.take(120)
                    val safeAppVer = deviceEntity.appVersion.trim().ifBlank { "1.0" }.take(40)
                    val targetStatus = if (deviceEntity.alwaysOnlineEnabled) "ONLINE_SYNCED" else "OFFLINE_PAUSED"
                    val committed = deviceWriteMutex.withLock {
                        withTimeoutOrNull(FIRESTORE_SYNC_TIMEOUT_MS) {
                            val updatePayload = mapOf(
                                "deviceName" to safeDeviceName,
                                "manufacturer" to safeManufacturer,
                                "model" to safeModel,
                                "osVersion" to safeOsVersion,
                                "sdkInt" to safeSdkInt,
                                "securityPatch" to safePatch,
                                "firmwareBuild" to safeFirmware,
                                "appVersion" to safeAppVer,
                                "syncStatus" to targetStatus,
                                "alwaysOnlineEnabled" to deviceEntity.alwaysOnlineEnabled,
                                "biometricProtected" to deviceEntity.biometricProtected,
                                "passkeysReady" to deviceEntity.passkeysReady,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            val createPayload = mapOf(
                                "userId" to uid,
                                "deviceName" to safeDeviceName,
                                "manufacturer" to safeManufacturer,
                                "model" to safeModel,
                                "osVersion" to safeOsVersion,
                                "sdkInt" to safeSdkInt,
                                "securityPatch" to safePatch,
                                "firmwareBuild" to safeFirmware,
                                "appVersion" to safeAppVer,
                                "syncStatus" to targetStatus,
                                "alwaysOnlineEnabled" to deviceEntity.alwaysOnlineEnabled,
                                "biometricProtected" to deviceEntity.biometricProtected,
                                "passkeysReady" to deviceEntity.passkeysReady,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                            val needsReset = db.runTransaction { transaction ->
                                val existingDoc = transaction.get(docRef)
                                if (existingDoc.exists()) {
                                    val existingCreatedAt = existingDoc.get("createdAt") as? Timestamp
                                    val existingUserId = existingDoc.getString("userId")
                                    if (existingCreatedAt == null || existingUserId != uid) {
                                        true
                                    } else {
                                        transaction.update(docRef, updatePayload)
                                        false
                                    }
                                } else {
                                    transaction.set(docRef, createPayload)
                                    false
                                }
                            }.await()
                            if (needsReset) {
                                docRef.delete().await()
                                db.runTransaction { transaction ->
                                    if (!transaction.get(docRef).exists()) {
                                        transaction.set(docRef, createPayload)
                                    }
                                    null
                                }.await()
                            }
                            true
                        } ?: false
                    }
                    if (committed) {
                        dao.markRegisteredDeviceSynced(uid, deviceEntity.deviceId, targetStatus, System.currentTimeMillis())
                        syncedCount++
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.WRITE, docRef.path)
                    if (isTransientFailure(e)) {
                        lastTransientError = e
                    } else if (firstPermanentError == null) {
                        firstPermanentError = e
                    }
                }
            }

            if (syncedCount > 0 || (firstPermanentError == null && lastTransientError == null)) {
                _lastCloudSyncEpochMs.value = System.currentTimeMillis()
            }
            when {
                firstPermanentError != null -> Result.failure(firstPermanentError)
                syncedCount == 0 && lastTransientError != null -> Result.failure(lastTransientError)
                else -> Result.success(syncedCount)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Offline cache sync skipped or failed", e)
            Result.failure(e)
        } finally {
            _isSyncing.value = false
        }
    }

    fun observeDocSearchHistory(userId: String): Flow<List<DocSearchHistoryItem>> =
        dao.observeDocSearchHistory(userId).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeCachedAiContent(userId: String): Flow<List<CachedAiContentItem>> =
        dao.observeCachedAiContent(userId).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeCachedAiMusicTracks(userId: String): Flow<List<CachedAiContentItem>> =
        dao.observeCachedAiContentByType(userId, AiContentType.MUSIC_TRACK.name).map { entities ->
            entities.mapNotNull { entity ->
                entity.toDomain().takeIf { it.musicTrack != null }
            }
        }

    suspend fun cacheAiMusicTrack(userId: String, track: MusicTrack) {
        val now = System.currentTimeMillis()
        dao.upsertCachedAiContent(
            CachedAiContentEntity.fromMusicTrack(
                userId = userId,
                track = track,
                nowEpochMs = now
            )
        )
    }

    suspend fun findCachedAiMusicTrack(
        userId: String,
        category: String,
        promptText: String,
        moodHint: String
    ): CachedAiContentItem? {
        val cleanPrompt = promptText.trim()
        val cleanMood = moodHint.trim()
        val cleanCategory = category.trim().ifBlank { "SOUNDTRACK" }

        val exactEntity = cleanPrompt.takeIf { it.isNotBlank() }?.let { query ->
            dao.getCachedAiContentByKey(
                userId = userId,
                contentKey = CachedAiContentEntity.buildKey(
                    userId = userId,
                    contentType = AiContentType.MUSIC_TRACK,
                    contextLabel = cleanCategory,
                    promptOrQuery = query
                )
            ) ?: dao.getLatestAiContentByTypeAndQuery(userId, AiContentType.MUSIC_TRACK.name, query)
        } ?: cleanMood.takeIf { it.isNotBlank() }?.let { mood ->
            dao.getLatestAiContentByTypeAndQuery(userId, AiContentType.MUSIC_TRACK.name, mood)
        }

        val fallback = exactEntity
            ?: dao.getLatestAiContentByTypeAndContext(userId, AiContentType.MUSIC_TRACK.name, cleanCategory)
            ?: dao.getLatestAiContentByType(userId, AiContentType.MUSIC_TRACK.name)

        if (fallback != null) {
            dao.touchCachedAiContent(userId, fallback.contentKey, System.currentTimeMillis())
            return fallback.toDomain()
        }

        // Fall back to cached saved tracks in Room if no AI composer history exists yet
        return dao.getLatestTrack(userId)?.toDomain()?.let { savedTrack ->
            CachedAiContentItem(
                contentKey = savedTrack.id,
                userId = userId,
                contentType = AiContentType.MUSIC_TRACK,
                title = savedTrack.title,
                promptOrQuery = savedTrack.prompt,
                contextLabel = savedTrack.category,
                musicTrack = savedTrack,
                cachedAtEpochMs = savedTrack.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                lastAccessedEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun touchCachedAiContent(userId: String, contentKey: String) {
        dao.touchCachedAiContent(userId, contentKey, System.currentTimeMillis())
    }

    suspend fun deleteCachedAiContent(userId: String, contentKey: String) {
        dao.deleteCachedAiContent(userId, contentKey)
    }

    suspend fun clearCachedAiContent(userId: String) {
        dao.clearCachedAiContent(userId)
    }

    suspend fun saveTopicDocSearchHistory(
        userId: String,
        fileName: String,
        topic: String,
        language: String,
        bundle: ContextualDocBundle
    ) {
        if (topic.isBlank()) return
        val now = System.currentTimeMillis()
        dao.upsertDocSearchHistory(
            DocSearchHistoryEntity.fromTopicDocs(
                userId = userId,
                fileName = fileName,
                topic = topic,
                language = language,
                bundle = bundle,
                searchedAtEpochMs = now
            )
        )
        dao.upsertCachedAiContent(
            CachedAiContentEntity.fromDocBundle(
                userId = userId,
                fileName = fileName,
                topic = topic,
                language = language,
                bundle = bundle,
                nowEpochMs = now
            )
        )
    }

    suspend fun saveFollowUpSearchHistory(
        userId: String,
        fileName: String,
        language: String,
        question: String,
        answer: String
    ) {
        if (question.isBlank() || answer.isBlank()) return
        val now = System.currentTimeMillis()
        dao.upsertDocSearchHistory(
            DocSearchHistoryEntity.fromFollowUp(
                userId = userId,
                fileName = fileName,
                language = language,
                question = question,
                answer = answer,
                searchedAtEpochMs = now
            )
        )
        dao.upsertCachedAiContent(
            CachedAiContentEntity.fromFollowUp(
                userId = userId,
                fileName = fileName,
                language = language,
                question = question,
                answer = answer,
                nowEpochMs = now
            )
        )
    }

    suspend fun touchDocSearchHistory(userId: String, queryKey: String) {
        dao.touchDocSearchHistory(userId, queryKey, System.currentTimeMillis())
    }

    suspend fun deleteDocSearchHistoryItem(userId: String, queryKey: String) {
        dao.deleteDocSearchHistoryItem(userId, queryKey)
    }

    suspend fun getCachedDocs(
        userId: String,
        fileName: String,
        topic: String
    ): ContextualDocBundle? {
        val aiExactKey = CachedAiContentEntity.buildKey(
            userId = userId,
            contentType = AiContentType.DOC_BUNDLE,
            contextLabel = fileName,
            promptOrQuery = topic
        )
        val cachedAiEntity = dao.getCachedAiContentByKey(userId, aiExactKey)
            ?: topic.takeIf { it.isNotBlank() }?.let {
                dao.getLatestAiContentByTypeAndQuery(userId, AiContentType.DOC_BUNDLE.name, it.trim())
            }
            ?: fileName.takeIf { it.isNotBlank() }?.let {
                dao.getLatestAiContentByTypeAndContext(userId, AiContentType.DOC_BUNDLE.name, it.trim())
            }
        if (cachedAiEntity != null) {
            dao.touchCachedAiContent(userId, cachedAiEntity.contentKey, System.currentTimeMillis())
            cachedAiEntity.toDomain().docBundle?.let { return it }
        }

        val exactKey = DocSearchHistoryEntity.buildQueryKey(
            userId = userId,
            queryType = DocSearchHistoryEntity.QUERY_TYPE_TOPIC_DOCS,
            fileName = fileName,
            queryText = topic
        )
        val entity = dao.getDocSearchByKey(userId, exactKey)
            ?: topic.takeIf { it.isNotBlank() }?.let { dao.getLatestDocsByTopic(userId, it.trim()) }
            ?: fileName.takeIf { it.isNotBlank() }?.let { dao.getLatestDocsByFile(userId, it.trim()) }
        return entity?.toDomain()?.docBundle
    }

    suspend fun getCachedFollowUpAnswer(
        userId: String,
        fileName: String,
        question: String
    ): String? {
        if (question.isBlank()) return null
        val aiExactKey = CachedAiContentEntity.buildKey(
            userId = userId,
            contentType = AiContentType.FOLLOW_UP_QA,
            contextLabel = fileName,
            promptOrQuery = question
        )
        val cachedAi = dao.getCachedAiContentByKey(userId, aiExactKey)
            ?: dao.getLatestAiContentByTypeAndQuery(userId, AiContentType.FOLLOW_UP_QA.name, question.trim())
        if (cachedAi != null) {
            dao.touchCachedAiContent(userId, cachedAi.contentKey, System.currentTimeMillis())
            cachedAi.toDomain().followUpAnswer?.takeIf { it.isNotBlank() }?.let { return it }
        }

        val exactKey = DocSearchHistoryEntity.buildQueryKey(
            userId = userId,
            queryType = DocSearchHistoryEntity.QUERY_TYPE_FOLLOW_UP_QA,
            fileName = fileName,
            queryText = question
        )
        return dao.getDocSearchByKey(userId, exactKey)?.followUpAnswer
    }

    suspend fun clearDocSearchHistory(userId: String) {
        dao.clearDocSearchHistory(userId)
    }

    fun observeUserAvatarUri(userId: String): Flow<String?> =
        dao.observeUserAvatarUri(userId)

    suspend fun saveUserAvatarUri(userId: String, avatarUri: String) {
        dao.upsertUserAvatar(
            UserAvatarEntity(
                userId = userId,
                avatarUri = avatarUri.trim(),
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearUserAvatarUri(userId: String) {
        dao.deleteUserAvatar(userId)
    }

    private fun sanitizeDocumentId(rawId: String, fallback: String): String =
        rawId.trim()
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(128)
            .ifBlank { fallback }

    private fun isTransientFailure(error: Throwable): Boolean {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        return firestoreError?.code != FirebaseFirestoreException.Code.PERMISSION_DENIED &&
            firestoreError?.code != FirebaseFirestoreException.Code.UNAUTHENTICATED &&
            error !is IllegalStateException &&
            error !is SecurityException
    }

    private data class LocalCacheCounts(
        val activities: Int,
        val tracks: Int,
        val aiContent: Int,
        val devices: Int,
        val pending: Int
    )

    private companion object {
        const val TAG = "CyberLabRepo"
        const val ACTIVITY_LIVE_LIMIT = 50L
        const val ACTIVITY_PAGE_SIZE = 50L
        const val TRACK_LIVE_LIMIT = 30L
        const val TRACK_PAGE_SIZE = 30L
        const val DEVICE_LIVE_LIMIT = 25L
        const val MAX_BATCH_WRITES = 400
        const val FIRESTORE_WRITE_TIMEOUT_MS = 5_000L
        const val FIRESTORE_SYNC_TIMEOUT_MS = 5_000L
        val deviceWriteMutex = Mutex()
        val VALID_DOC_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")
        val VALID_ACTIVITY_ACTIONS = setOf("FILE_EDIT", "DOC_FETCH", "MUSIC_GEN", "AUTH_EVENT", "WEB_VISIT")
        val VALID_TRACK_CATEGORIES = setOf("SOUNDTRACK", "JINGLE", "BACKGROUND")
        val VALID_TRACK_PRESETS = setOf("SYNTH_WAVE", "CHIPTUNE", "AMBIENT_PAD", "PIANO_LOFI", "BASS_PULSE")
    }
}
