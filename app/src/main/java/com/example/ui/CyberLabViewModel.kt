package com.example.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.CyberLabTab
import com.example.audio.CyberSynthEngine
import com.example.audio.SynthPlaybackState
import com.example.data.ai.CyberAiService
import com.example.data.auth.JwtAuthGateway
import com.example.data.diagnostics.AppErrorRecorder
import com.example.data.diagnostics.CapturedErrorEvent
import com.example.data.diagnostics.ErrorSeverity
import com.example.data.diagnostics.ErrorSource
import com.example.data.local.DeviceFirmwareSnapshot
import com.example.data.local.DeviceIdentityStore
import com.example.data.local.DeviceSyncPreferences
import com.example.data.local.DocSearchHistoryEntity
import com.example.data.model.CachedAiContentItem
import com.example.data.model.ContextualDocBundle
import com.example.data.model.DocSearchHistoryItem
import com.example.data.model.JwtDecodedView
import com.example.data.model.JwtEndpointResponse
import com.example.data.model.MusicTrack
import com.example.data.model.OfflineCacheStatus
import com.example.data.model.ProjectActivity
import com.example.data.model.RegisteredDevice
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.model.WorkspaceFile
import com.example.data.repository.CyberLabRepository
import com.example.data.sync.BackgroundSyncWorkSummary
import com.example.data.sync.EcosystemSyncService
import com.example.security.BiometricLockPreferences
import com.example.security.BiometricLockState
import com.example.security.BiometricReadiness
import com.example.security.CyberLabBiometricManager
import com.example.security.GooglePasskeyManager
import com.example.security.PasskeyRegistrationOutcome
import com.example.voice.CyberLabVoiceCommand
import com.example.voice.NavigationDirection
import com.example.voice.ServerVoiceAction
import com.example.voice.SidebarVoiceAction
import com.example.voice.VoiceCommandParser
import com.example.voice.WorkspaceModeVoiceTarget
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

enum class WorkspaceMode { LIVE_WEB, CODE_STUDIO }

enum class SyncPinDialogMode {
    SET_PIN,
    VERIFY_TO_UNLOCK,
    VERIFY_FOR_FIRMWARE_SYNC,
    VERIFY_TO_CLEAR
}

class CyberLabViewModel(
    private val currentUserId: String,
    private val repository: CyberLabRepository,
    private val aiService: CyberAiService,
    private val jwtGateway: JwtAuthGateway,
    private val synthEngine: CyberSynthEngine,
    private val networkAvailabilityFlow: Flow<Boolean> = flowOf(true),
    backgroundSyncStatusFlow: Flow<BackgroundSyncWorkSummary> = flowOf(BackgroundSyncWorkSummary()),
    private val onEnqueueBackgroundSync: (Boolean) -> Unit = {},
    private val onSchedulePeriodicSync: () -> Unit = {},
    private val biometricManager: CyberLabBiometricManager? = null,
    manualOfflineModeFlow: Flow<Boolean> = flowOf(false),
    private val onSetManualOfflineMode: suspend (Boolean) -> Unit = {},
    private val onCancelPendingBackgroundSync: () -> Unit = {},
    alwaysOnlineAccountServerFlow: Flow<Boolean> = flowOf(true),
    private val onSetAlwaysOnlineAccountServer: suspend (Boolean) -> Unit = {},
    private val deviceSnapshotProvider: suspend () -> DeviceFirmwareSnapshot = {
        DeviceIdentityStore.buildSnapshotForDeviceId("dev_local")
    },
    deviceSyncPreferencesFlow: Flow<DeviceSyncPreferences> = flowOf(DeviceSyncPreferences()),
    private val onSetSyncPin: suspend (String) -> Unit = {},
    private val onVerifySyncPin: suspend (String) -> Boolean = { true },
    private val onClearSyncPin: suspend () -> Unit = {},
    private val onSetPowerUsersEnabled: suspend (Boolean) -> Unit = {},
    private val onSetGoogleSyncEnabled: suspend (Boolean) -> Unit = {},
    private val onSetWhatsAppSync: suspend (Boolean, Long?) -> Unit = { _, _ -> },
    private val onSetFacebookSync: suspend (Boolean, Long?) -> Unit = { _, _ -> },
    private val onSetGitHubSync: suspend (Boolean, String, Int, Long?) -> Unit = { _, _, _, _ -> }
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Profile observation error", root)
            emit(UiState.Error(root.message ?: "Failed to load user profile"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val activitiesState: StateFlow<UiState<List<ProjectActivity>>> = repository.observeActivities(currentUserId)
        .map<List<ProjectActivity>, UiState<List<ProjectActivity>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Activity observation error", root)
            emit(UiState.Error(root.message ?: "Failed to load activity feed"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val tracksState: StateFlow<UiState<List<MusicTrack>>> = repository.observeTracks(currentUserId)
        .map<List<MusicTrack>, UiState<List<MusicTrack>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Tracks observation error", root)
            emit(UiState.Error(root.message ?: "Failed to load saved tracks"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val hasMoreActivities: StateFlow<Boolean> = repository.hasMoreActivities
    val isLoadingMoreActivities: StateFlow<Boolean> = repository.isLoadingMoreActivities
    val hasMoreTracks: StateFlow<Boolean> = repository.hasMoreTracks
    val isLoadingMoreTracks: StateFlow<Boolean> = repository.isLoadingMoreTracks

    val capturedErrors: StateFlow<List<CapturedErrorEvent>> = AppErrorRecorder.events
    private val _analyticsSubTab = MutableStateFlow(0) // 0 = Telemetry, 1 = Bug & Error Lab
    val analyticsSubTab: StateFlow<Int> = _analyticsSubTab.asStateFlow()
    private val _triagingEventIds = MutableStateFlow<Set<String>>(emptySet())
    val triagingEventIds: StateFlow<Set<String>> = _triagingEventIds.asStateFlow()
    private val _diagnosticsMessage = MutableStateFlow<String?>(null)
    val diagnosticsMessage: StateFlow<String?> = _diagnosticsMessage.asStateFlow()

    fun selectAnalyticsSubTab(index: Int) {
        _analyticsSubTab.value = index.coerceIn(0, 1)
    }

    fun recordManualBugFinding(
        title: String,
        severity: ErrorSeverity,
        category: String,
        targetPath: String,
        detail: String,
        reproSteps: String,
        runAiTriage: Boolean = false
    ) {
        val cleanTitle = title.trim().ifBlank { "Untitled Research Finding" }
        val event = AppErrorRecorder.record(
            severity = severity,
            source = ErrorSource.MANUAL_FINDING,
            title = cleanTitle,
            detail = detail,
            targetPath = targetPath,
            category = category,
            reproSteps = reproSteps
        )
        _diagnosticsMessage.value = "Logged ${severity.label} finding: $cleanTitle"
        viewModelScope.launch {
            repository.logActivity(
                userId = currentUserId,
                actionType = "FILE_EDIT",
                title = "Bug Finding: $cleanTitle",
                detail = "[${severity.label}] $category ${if (targetPath.isNotBlank()) "• $targetPath" else ""}".trim(),
                topic = "Bug & Error Lab"
            )
        }
        if (runAiTriage) {
            runAiTriageOnEvent(event)
        }
    }

    fun runAiTriageOnEvent(event: CapturedErrorEvent) {
        if (event.id in _triagingEventIds.value) return
        viewModelScope.launch {
            _triagingEventIds.value = _triagingEventIds.value + event.id
            val result = aiService.analyzeBugOrErrorReport(
                title = event.title,
                category = event.category,
                detail = event.detail,
                targetPath = event.targetPath,
                reproSteps = event.reproSteps,
                currentSeverity = event.severity.label
            )
            _triagingEventIds.value = _triagingEventIds.value - event.id
            result.fold(
                onSuccess = { analysis ->
                    AppErrorRecorder.attachAiTriage(event.id, analysis)
                    _diagnosticsMessage.value = "AI triage complete for \"${event.title}\" (${analysis.severity})."
                },
                onFailure = { err ->
                    _diagnosticsMessage.value = err.localizedMessage ?: "AI triage failed."
                }
            )
        }
    }

    fun removeCapturedError(eventId: String) {
        AppErrorRecorder.remove(eventId)
    }

    fun clearCapturedErrors() {
        AppErrorRecorder.clearAll()
        _diagnosticsMessage.value = "Cleared all captured errors and research findings."
    }

    fun clearDiagnosticsMessage() {
        _diagnosticsMessage.value = null
    }

    fun loadMoreActivities() {
        viewModelScope.launch {
            repository.loadMoreActivities(currentUserId)
                .onFailure { err ->
                    _profileSaveMessage.value = err.localizedMessage ?: "Failed to load older activity."
                }
        }
    }

    fun loadMoreTracks() {
        viewModelScope.launch {
            repository.loadMoreTracks(currentUserId)
                .onFailure { err ->
                    _musicActionMessage.value = err.localizedMessage ?: "Failed to load more tracks."
                }
        }
    }

    val synthPlaybackState: StateFlow<SynthPlaybackState> = synthEngine.playbackState

    private val _manualOfflineOverride = MutableStateFlow<Boolean?>(null)
    val manualOfflineMode: StateFlow<Boolean> = combine(
        manualOfflineModeFlow,
        _manualOfflineOverride
    ) { persisted, localOverride ->
        localOverride ?: persisted
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = false
    )

    private val _alwaysOnlineOverride = MutableStateFlow<Boolean?>(null)
    val alwaysOnlineServerEnabled: StateFlow<Boolean> = combine(
        alwaysOnlineAccountServerFlow,
        _alwaysOnlineOverride,
        manualOfflineMode
    ) { persisted, override, offline ->
        if (offline) false else (override ?: persisted)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = true
    )

    private val _currentDeviceId = MutableStateFlow("")
    val currentDeviceId: StateFlow<String> = _currentDeviceId.asStateFlow()

    private val _currentDeviceFirmwareSummary = MutableStateFlow("")
    private val _isFirmwareSyncInFlight = MutableStateFlow(false)
    val isFirmwareSyncInFlight: StateFlow<Boolean> = _isFirmwareSyncInFlight.asStateFlow()

    val registeredDevicesState: StateFlow<UiState<List<RegisteredDevice>>> =
        repository.observeRegisteredDevices(currentUserId)
            .map<List<RegisteredDevice>, UiState<List<RegisteredDevice>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Registered devices observation error", root)
                emit(UiState.Error(root.message ?: "Failed to load registered devices"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )

    val cacheStatus: StateFlow<OfflineCacheStatus> = combine(
        combine(
            repository.observeCacheStatus(currentUserId),
            networkAvailabilityFlow,
            backgroundSyncStatusFlow,
            manualOfflineMode,
            alwaysOnlineServerEnabled
        ) { status, systemOnline, workSummary, manualOffline, alwaysOnline ->
            status.copy(
                isOnline = systemOnline && !manualOffline,
                manualOfflineMode = manualOffline,
                hasSystemNetwork = systemOnline,
                alwaysOnlineServerEnabled = alwaysOnline,
                workState = workSummary.state,
                lastBackgroundSyncCount = workSummary.lastSyncedCount
            )
        },
        _currentDeviceFirmwareSummary
    ) { status, firmwareSummary ->
        status.copy(currentDeviceFirmwareSummary = firmwareSummary)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = OfflineCacheStatus()
    )

    val avatarUri: StateFlow<String?> = repository.observeUserAvatarUri(currentUserId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val docSearchHistory: StateFlow<List<DocSearchHistoryItem>> =
        repository.observeDocSearchHistory(currentUserId)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    val cachedAiContent: StateFlow<List<CachedAiContentItem>> =
        repository.observeCachedAiContent(currentUserId)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    val cachedAiMusicItems: StateFlow<List<CachedAiContentItem>> =
        repository.observeCachedAiMusicTracks(currentUserId)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = emptyList()
            )

    // Device Sync PIN, Connected Ecosystem Sync & Power Users Mode
    val deviceSyncPrefs: StateFlow<DeviceSyncPreferences> = deviceSyncPreferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = DeviceSyncPreferences()
        )

    private val _syncPinVerifiedSession = MutableStateFlow(false)
    val isSyncPinUnlocked: StateFlow<Boolean> = combine(
        deviceSyncPrefs,
        _syncPinVerifiedSession
    ) { prefs, verified ->
        !prefs.hasSyncPin || verified
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = true
    )

    private val _syncPinDialogMode = MutableStateFlow<SyncPinDialogMode?>(null)
    val syncPinDialogMode: StateFlow<SyncPinDialogMode?> = _syncPinDialogMode.asStateFlow()

    private val _syncPinError = MutableStateFlow<String?>(null)
    val syncPinError: StateFlow<String?> = _syncPinError.asStateFlow()

    private val _isGitHubSyncInFlight = MutableStateFlow(false)
    val isGitHubSyncInFlight: StateFlow<Boolean> = _isGitHubSyncInFlight.asStateFlow()

    // Workspace files, live web mode & hands-free sidebar navigation state
    private val _workspaceMode = MutableStateFlow(WorkspaceMode.LIVE_WEB)
    val workspaceMode: StateFlow<WorkspaceMode> = _workspaceMode.asStateFlow()

    private val _isSidebarOpen = MutableStateFlow(false)
    val isSidebarOpen: StateFlow<Boolean> = _isSidebarOpen.asStateFlow()

    private val _isSidebarHistoryVisible = MutableStateFlow(false)
    val isSidebarHistoryVisible: StateFlow<Boolean> = _isSidebarHistoryVisible.asStateFlow()

    private val _voiceStatusBanner = MutableStateFlow<String?>(null)
    val voiceStatusBanner: StateFlow<String?> = _voiceStatusBanner.asStateFlow()

    private val _files = MutableStateFlow(defaultWorkspaceFiles())
    val files: StateFlow<List<WorkspaceFile>> = _files.asStateFlow()

    private val _activeFileId = MutableStateFlow("f_jwt")
    val activeFileId: StateFlow<String> = _activeFileId.asStateFlow()

    private val _webPageTopic = MutableStateFlow("draco10101-cyberlab.ai.studio")
    val webPageTopic: StateFlow<String> = _webPageTopic.asStateFlow()

    private val _docsState = MutableStateFlow<UiState<ContextualDocBundle>>(UiState.Loading)
    val docsState: StateFlow<UiState<ContextualDocBundle>> = _docsState.asStateFlow()

    private val _followUpAnswer = MutableStateFlow<UiState<String>?>(null)
    val followUpAnswer: StateFlow<UiState<String>?> = _followUpAnswer.asStateFlow()

    private var docsJob: Job? = null
    private var followUpJob: Job? = null

    // Music studio state
    private val _composedTrackState = MutableStateFlow<UiState<MusicTrack>?>(null)
    val composedTrackState: StateFlow<UiState<MusicTrack>?> = _composedTrackState.asStateFlow()

    private val _composedTrackCachedAtMs = MutableStateFlow<Long?>(null)
    val composedTrackCachedAtMs: StateFlow<Long?> = _composedTrackCachedAtMs.asStateFlow()

    private val _musicActionMessage = MutableStateFlow<String?>(null)
    val musicActionMessage: StateFlow<String?> = _musicActionMessage.asStateFlow()

    // JWT Auth & Protected Profile Gateway state
    private val _activeJwtToken = MutableStateFlow<String?>(null)
    val activeJwtToken: StateFlow<String?> = _activeJwtToken.asStateFlow()

    private val _firebaseJwtDecoded = MutableStateFlow<JwtDecodedView?>(null)
    val firebaseJwtDecoded: StateFlow<JwtDecodedView?> = _firebaseJwtDecoded.asStateFlow()

    private val _customJwtDecoded = MutableStateFlow<JwtDecodedView?>(null)
    val customJwtDecoded: StateFlow<JwtDecodedView?> = _customJwtDecoded.asStateFlow()

    private val _endpointLogs = MutableStateFlow<List<JwtEndpointResponse>>(emptyList())
    val endpointLogs: StateFlow<List<JwtEndpointResponse>> = _endpointLogs.asStateFlow()

    private val _profileSaveMessage = MutableStateFlow<String?>(null)
    val profileSaveMessage: StateFlow<String?> = _profileSaveMessage.asStateFlow()

    private val _biometricReadiness = MutableStateFlow(BiometricReadiness.NOT_ENROLLED)
    private val _biometricUnlocked = MutableStateFlow(biometricManager == null)
    private val _profileSettingsUnlocked = MutableStateFlow(biometricManager == null)
    private val _biometricUnlockedAtMs = MutableStateFlow<Long?>(null)
    private val _biometricError = MutableStateFlow<String?>(null)
    private var suppressNextBgLock = false

    private val _isPasskeyCreationInFlight = MutableStateFlow(false)
    val isPasskeyCreationInFlight: StateFlow<Boolean> = _isPasskeyCreationInFlight.asStateFlow()

    val biometricState: StateFlow<BiometricLockState> = combine(
        _biometricReadiness,
        biometricManager?.observePreferences(currentUserId)
            ?: flowOf(
                BiometricLockPreferences(
                    biometricLockEnabled = false,
                    lockOnBackground = false,
                    requireBiometricForProfileSettings = false,
                    passkeysAuthEnabled = false,
                    requireDeviceAuthForSecurityEdits = false
                )
            ),
        combine(_biometricUnlocked, _profileSettingsUnlocked) { vaultUnlocked, profileUnlocked ->
            vaultUnlocked to profileUnlocked
        },
        _biometricUnlockedAtMs,
        _biometricError
    ) { readiness, prefs, (vaultUnlocked, profileUnlocked), unlockedAt, errorMsg ->
        BiometricLockState(
            readiness = readiness,
            biometricLockEnabled = prefs.biometricLockEnabled,
            lockOnBackground = prefs.lockOnBackground,
            requireBiometricForProfileSettings = prefs.requireBiometricForProfileSettings,
            passkeysAuthEnabled = prefs.passkeysAuthEnabled,
            passkeyCredentialId = prefs.passkeyCredentialId,
            requireDeviceAuthForSecurityEdits = prefs.requireDeviceAuthForSecurityEdits,
            isUnlocked = vaultUnlocked,
            isProfileSettingsUnlocked = profileUnlocked,
            lastUnlockedAtMs = unlockedAt,
            authErrorMessage = errorMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BiometricLockState(
            readiness = _biometricReadiness.value,
            biometricLockEnabled = biometricManager != null,
            lockOnBackground = biometricManager != null,
            requireBiometricForProfileSettings = biometricManager != null,
            requireDeviceAuthForSecurityEdits = biometricManager != null,
            isUnlocked = biometricManager == null,
            isProfileSettingsUnlocked = biometricManager == null
        )
    )

    private var lastLoadedDocsKey: String? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            biometricManager?.let {
                _biometricReadiness.value = it.evaluateReadiness()
            }
        }
        ensureProfileInitialized()
        refreshFirebaseJwtToken()
        onSchedulePeriodicSync()
        observePendingWritesForWorkManager()
        observeConnectivityForSync()
        observeManualOfflineForCloudNetwork()
        observeAlwaysOnlineFirmwareSync()
    }

    private fun observeManualOfflineForCloudNetwork() {
        viewModelScope.launch {
            manualOfflineMode.collect { offlineEnabled ->
                repository.setCloudNetworkEnabled(!offlineEnabled)
                if (offlineEnabled) {
                    onCancelPendingBackgroundSync()
                }
            }
        }
    }

    private fun observePendingWritesForWorkManager() {
        viewModelScope.launch {
            combine(
                repository.observeCacheStatus(currentUserId).map { it.pendingSyncCount > 0 },
                manualOfflineMode
            ) { hasPending, offline -> hasPending && !offline }
                .distinctUntilChanged()
                .collect { shouldEnqueue ->
                    if (shouldEnqueue) {
                        onEnqueueBackgroundSync(false)
                    }
                }
        }
    }

    private fun observeConnectivityForSync() {
        viewModelScope.launch {
            combine(networkAvailabilityFlow, manualOfflineMode) { online, manualOffline ->
                online && !manualOffline
            }.collect { effectiveOnline ->
                if (effectiveOnline) {
                    repository.syncPendingWrites(currentUserId)
                }
            }
        }
    }

    private fun observeAlwaysOnlineFirmwareSync() {
        viewModelScope.launch {
            val initialSnapshot = withContext(Dispatchers.Default) { deviceSnapshotProvider() }
            _currentDeviceId.value = initialSnapshot.deviceId
            _currentDeviceFirmwareSummary.value = initialSnapshot.compactFirmwareLabel()
            combine(
                alwaysOnlineServerEnabled,
                networkAvailabilityFlow,
                manualOfflineMode
            ) { alwaysOnline, hasNetwork, manualOffline ->
                alwaysOnline && hasNetwork && !manualOffline
            }.distinctUntilChanged().collect { shouldSync ->
                if (shouldSync) {
                    onSchedulePeriodicSync()
                    val snap = deviceSnapshotProvider()
                    _currentDeviceId.value = snap.deviceId
                    _currentDeviceFirmwareSummary.value = snap.compactFirmwareLabel()
                    syncCurrentDeviceInternal(
                        snapshot = snap,
                        alwaysOnlineEnabled = true,
                        logActivityEvent = false
                    )
                }
            }
        }
    }

    private suspend fun syncCurrentDeviceInternal(
        snapshot: DeviceFirmwareSnapshot,
        alwaysOnlineEnabled: Boolean,
        logActivityEvent: Boolean
    ): Result<RegisteredDevice> {
        val bio = biometricState.value
        val result = repository.syncDeviceRegistration(
            userId = currentUserId,
            snapshot = snapshot,
            alwaysOnlineEnabled = alwaysOnlineEnabled,
            biometricProtected = bio.isDeviceProtected && bio.biometricLockEnabled,
            passkeysReady = bio.passkeysAuthEnabled && !bio.passkeyCredentialId.isNullOrBlank()
        )
        if (logActivityEvent && result.isSuccess) {
            repository.logActivity(
                userId = currentUserId,
                actionType = "AUTH_EVENT",
                title = "Synced Device Firmware",
                detail = "${snapshot.deviceName} • ${snapshot.compactFirmwareLabel()}",
                topic = "Account Server Sync"
            )
        }
        return result
    }

    fun requestSyncDeviceFirmwareWithPinCheck() {
        if (deviceSyncPrefs.value.hasSyncPin && !_syncPinVerifiedSession.value) {
            _syncPinError.value = null
            _syncPinDialogMode.value = SyncPinDialogMode.VERIFY_FOR_FIRMWARE_SYNC
            return
        }
        syncDeviceFirmwareNow()
    }

    fun openSetSyncPinDialog() {
        _syncPinError.value = null
        _syncPinDialogMode.value = SyncPinDialogMode.SET_PIN
    }

    fun openVerifySyncPinDialog() {
        _syncPinError.value = null
        _syncPinDialogMode.value = SyncPinDialogMode.VERIFY_TO_UNLOCK
    }

    fun requestClearSyncPin() {
        if (deviceSyncPrefs.value.hasSyncPin && !_syncPinVerifiedSession.value) {
            _syncPinError.value = null
            _syncPinDialogMode.value = SyncPinDialogMode.VERIFY_TO_CLEAR
        } else {
            viewModelScope.launch {
                onClearSyncPin()
                _syncPinVerifiedSession.value = false
                _profileSaveMessage.value = "Device Sync PIN removed."
            }
        }
    }

    fun lockSyncPinSession() {
        _syncPinVerifiedSession.value = false
    }

    fun dismissSyncPinDialog() {
        _syncPinDialogMode.value = null
        _syncPinError.value = null
    }

    fun submitSyncPin(pin: String) {
        val mode = _syncPinDialogMode.value ?: return
        if (pin.length != 4 || !pin.all { it.isDigit() }) {
            _syncPinError.value = "Enter a valid 4-digit PIN."
            return
        }
        viewModelScope.launch {
            when (mode) {
                SyncPinDialogMode.SET_PIN -> {
                    onSetSyncPin(pin)
                    _syncPinVerifiedSession.value = true
                    _syncPinDialogMode.value = null
                    _syncPinError.value = null
                    _profileSaveMessage.value = "4-digit Device Sync PIN saved & active."
                    repository.logActivity(
                        userId = currentUserId,
                        actionType = "AUTH_EVENT",
                        title = "Configured Device Sync PIN",
                        detail = "Protected ecosystem & firmware device sync with 4-digit PIN",
                        topic = "Device Sync PIN"
                    )
                }
                SyncPinDialogMode.VERIFY_TO_UNLOCK -> {
                    if (onVerifySyncPin(pin)) {
                        _syncPinVerifiedSession.value = true
                        _syncPinDialogMode.value = null
                        _syncPinError.value = null
                        _profileSaveMessage.value = "Device Sync PIN verified."
                    } else {
                        _syncPinError.value = "Incorrect PIN. Try again."
                    }
                }
                SyncPinDialogMode.VERIFY_FOR_FIRMWARE_SYNC -> {
                    if (onVerifySyncPin(pin)) {
                        _syncPinVerifiedSession.value = true
                        _syncPinDialogMode.value = null
                        _syncPinError.value = null
                        syncDeviceFirmwareNow()
                    } else {
                        _syncPinError.value = "Incorrect PIN. Sync blocked."
                    }
                }
                SyncPinDialogMode.VERIFY_TO_CLEAR -> {
                    if (onVerifySyncPin(pin)) {
                        onClearSyncPin()
                        _syncPinVerifiedSession.value = false
                        _syncPinDialogMode.value = null
                        _syncPinError.value = null
                        _profileSaveMessage.value = "Device Sync PIN removed."
                    } else {
                        _syncPinError.value = "Incorrect PIN. Cannot remove PIN."
                    }
                }
            }
        }
    }

    fun setPowerUsersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            onSetPowerUsersEnabled(enabled)
            if (!enabled && _workspaceMode.value == WorkspaceMode.CODE_STUDIO) {
                _workspaceMode.value = WorkspaceMode.LIVE_WEB
            }
            _profileSaveMessage.value = if (enabled) {
                "Power Users Mode enabled — developer & compile tools visible."
            } else {
                "Standard mode active — compile & developer tools hidden."
            }
        }
    }

    fun toggleGoogleSync(enabled: Boolean) {
        viewModelScope.launch {
            onSetGoogleSyncEnabled(enabled)
            _profileSaveMessage.value = if (enabled) {
                "Google account cloud sync enabled."
            } else {
                "Google account sync paused."
            }
        }
    }

    fun syncWhatsAppChannel(context: Context, enabledOnlyToggle: Boolean? = null) {
        viewModelScope.launch {
            val prefs = deviceSyncPrefs.value
            if (enabledOnlyToggle != null) {
                onSetWhatsAppSync(enabledOnlyToggle, prefs.whatsappLastSyncedMs)
                return@launch
            }
            val currentDevice = (registeredDevicesState.value as? UiState.Success)
                ?.data?.firstOrNull { it.id == _currentDeviceId.value }
            val deviceName = currentDevice?.deviceName ?: "CyberLab Android"
            val firmwareLabel = currentDevice?.osVersion ?: _currentDeviceFirmwareSummary.value.ifBlank { "Android" }
            val tracksCount = (tracksState.value as? UiState.Success)?.data?.size ?: 0
            val launched = EcosystemSyncService.launchWhatsAppSyncBridge(
                context = context,
                deviceName = deviceName,
                firmwareLabel = firmwareLabel,
                trackCount = tracksCount
            )
            val now = System.currentTimeMillis()
            onSetWhatsAppSync(true, now)
            repository.logActivity(
                userId = currentUserId,
                actionType = "AUTH_EVENT",
                title = "Synced Status to WhatsApp",
                detail = "Shared device sync card for $deviceName",
                topic = "Connected Sync"
            )
            _profileSaveMessage.value = if (launched) {
                "WhatsApp sync bridge opened & recorded."
            } else {
                "WhatsApp link enabled for your account sync hub."
            }
        }
    }

    fun syncFacebookChannel(context: Context, enabledOnlyToggle: Boolean? = null) {
        viewModelScope.launch {
            val prefs = deviceSyncPrefs.value
            if (enabledOnlyToggle != null) {
                onSetFacebookSync(enabledOnlyToggle, prefs.facebookLastSyncedMs)
                return@launch
            }
            val currentDevice = (registeredDevicesState.value as? UiState.Success)
                ?.data?.firstOrNull { it.id == _currentDeviceId.value }
            val deviceName = currentDevice?.deviceName ?: "CyberLab Android"
            val launched = EcosystemSyncService.launchFacebookSyncBridge(
                context = context,
                deviceName = deviceName
            )
            val now = System.currentTimeMillis()
            onSetFacebookSync(true, now)
            repository.logActivity(
                userId = currentUserId,
                actionType = "AUTH_EVENT",
                title = "Synced Profile to Facebook",
                detail = "Shared CyberLab device status for $deviceName",
                topic = "Connected Sync"
            )
            _profileSaveMessage.value = if (launched) {
                "Facebook sync bridge opened & recorded."
            } else {
                "Facebook sync enabled on your account hub."
            }
        }
    }

    fun syncGitHubChannel(username: String) {
        val clean = username.trim().removePrefix("@")
        if (clean.isBlank()) {
            _profileSaveMessage.value = "Enter a GitHub handle to sync."
            return
        }
        viewModelScope.launch {
            _isGitHubSyncInFlight.value = true
            try {
                if (!cacheStatus.value.isOnline) {
                    onSetGitHubSync(true, clean, deviceSyncPrefs.value.githubPublicRepos, null)
                    _profileSaveMessage.value = "Offline — saved GitHub handle @$clean locally; repo sync pending network."
                    return@launch
                }
                val res = EcosystemSyncService.fetchGitHubAccountSummary(clean)
                res.fold(
                    onSuccess = { gh ->
                        val now = System.currentTimeMillis()
                        onSetGitHubSync(true, gh.username, gh.publicRepos, now)
                        repository.logActivity(
                            userId = currentUserId,
                            actionType = "AUTH_EVENT",
                            title = "Synced GitHub (@${gh.username})",
                            detail = "Linked ${gh.publicRepos} public repositories (${gh.displayName})",
                            topic = "Connected Sync"
                        )
                        _profileSaveMessage.value = "GitHub @${gh.username} synced (${gh.publicRepos} public repos)."
                    },
                    onFailure = { err ->
                        _profileSaveMessage.value = err.localizedMessage ?: "GitHub sync failed."
                    }
                )
            } finally {
                _isGitHubSyncInFlight.value = false
            }
        }
    }

    fun disconnectGitHubChannel() {
        viewModelScope.launch {
            onSetGitHubSync(false, "", 0, null)
            _profileSaveMessage.value = "GitHub sync disconnected."
        }
    }

    fun setSidebarOpen(open: Boolean) {
        _isSidebarOpen.value = open
        if (open) {
            ensureContextualDocsLoaded()
        }
    }

    fun setSidebarHistoryVisible(visible: Boolean) {
        _isSidebarHistoryVisible.value = visible
    }

    fun selectAdjacentFile(delta: Int) {
        val currentList = _files.value
        if (currentList.isEmpty()) return
        val currentIdx = currentList.indexOfFirst { it.id == _activeFileId.value }.coerceAtLeast(0)
        val nextIdx = (currentIdx + delta).mod(currentList.size)
        selectFile(currentList[nextIdx].id)
    }

    fun handleVoiceCommand(
        command: CyberLabVoiceCommand,
        currentTab: CyberLabTab = CyberLabTab.WORKSPACE,
        onNavigateTab: (CyberLabTab) -> Unit
    ) {
        val summary = VoiceCommandParser.describe(command)
        _voiceStatusBanner.value = summary
        when (command) {
            is CyberLabVoiceCommand.GenerateMusic -> {
                onNavigateTab(CyberLabTab.MUSIC)
                val defaultMood = (profileState.value as? UiState.Success)?.data?.defaultMusicStyle ?: "Synthwave"
                composeMusic(
                    category = command.category,
                    promptText = command.prompt,
                    moodHint = defaultMood,
                    imageBitmap = null
                )
            }
            is CyberLabVoiceCommand.PlaybackControl -> {
                if (!command.play) {
                    stopPlayback()
                } else {
                    val activeTrack = (composedTrackState.value as? UiState.Success)?.data
                        ?: (tracksState.value as? UiState.Success)?.data?.firstOrNull()
                        ?: cachedAiMusicItems.value.firstOrNull()?.musicTrack
                    if (activeTrack != null) {
                        playTrack(activeTrack)
                    } else {
                        onNavigateTab(CyberLabTab.MUSIC)
                        composeMusic(
                            category = "SOUNDTRACK",
                            promptText = "Cyberpunk hands-free synthwave track",
                            moodHint = "Synthwave",
                            imageBitmap = null
                        )
                    }
                }
            }
            is CyberLabVoiceCommand.NavigateTab -> {
                onNavigateTab(command.tab)
            }
            is CyberLabVoiceCommand.MoveDirection -> {
                val tabs = CyberLabTab.entries
                val currentIdx = tabs.indexOf(currentTab).coerceAtLeast(0)
                when (command.direction) {
                    NavigationDirection.RIGHT -> {
                        val next = tabs[(currentIdx + 1) % tabs.size]
                        onNavigateTab(next)
                        _voiceStatusBanner.value = "Moved right → ${next.name.lowercase().replaceFirstChar { it.titlecase() }}"
                    }
                    NavigationDirection.LEFT -> {
                        val prev = tabs[(currentIdx - 1 + tabs.size) % tabs.size]
                        onNavigateTab(prev)
                        _voiceStatusBanner.value = "Moved left ← ${prev.name.lowercase().replaceFirstChar { it.titlecase() }}"
                    }
                    NavigationDirection.BACK -> {
                        if (_isSidebarOpen.value) {
                            setSidebarOpen(false)
                            _voiceStatusBanner.value = "Closed sidebar"
                        } else if (currentIdx > 0) {
                            val prev = tabs[currentIdx - 1]
                            onNavigateTab(prev)
                            _voiceStatusBanner.value = "Moved back ← ${prev.name.lowercase().replaceFirstChar { it.titlecase() }}"
                        } else {
                            _voiceStatusBanner.value = "Already at Workspace home"
                        }
                    }
                }
            }
            is CyberLabVoiceCommand.ServerControl -> {
                when (command.action) {
                    ServerVoiceAction.KILL -> {
                        stopPlayback()
                        setManualOfflineMode(true)
                        _voiceStatusBanner.value = "Server stopped • Sync halted & offline mode active"
                    }
                    ServerVoiceAction.START -> {
                        setManualOfflineMode(false)
                        _voiceStatusBanner.value = "Server started • Online sync resumed"
                    }
                    ServerVoiceAction.SYNC_NOW -> {
                        syncOfflineCacheNow()
                        _voiceStatusBanner.value = "Syncing pending writes to account server"
                    }
                    ServerVoiceAction.STATUS -> {
                        val status = cacheStatus.value
                        val stateLabel = if (status.isOnline) "ONLINE" else "STOPPED/OFFLINE"
                        val errCount = capturedErrors.value.size
                        _voiceStatusBanner.value = "Server: $stateLabel • Pending: ${status.pendingSyncCount} • Errors: $errCount"
                    }
                }
            }
            is CyberLabVoiceCommand.SwitchWorkspaceMode -> {
                onNavigateTab(CyberLabTab.WORKSPACE)
                when (command.target) {
                    WorkspaceModeVoiceTarget.LIVE_WEB -> {
                        setWorkspaceMode(WorkspaceMode.LIVE_WEB)
                    }
                    WorkspaceModeVoiceTarget.CODE_STUDIO -> {
                        if (!deviceSyncPrefs.value.powerUsersEnabled) {
                            viewModelScope.launch {
                                onSetPowerUsersEnabled(true)
                                setWorkspaceMode(WorkspaceMode.CODE_STUDIO)
                            }
                            _voiceStatusBanner.value = "Enabled Power Users & switched to Code Studio"
                        } else {
                            setWorkspaceMode(WorkspaceMode.CODE_STUDIO)
                        }
                    }
                }
            }
            is CyberLabVoiceCommand.OpenDiagnosticsLab -> {
                selectAnalyticsSubTab(1)
                onNavigateTab(CyberLabTab.ANALYTICS)
                _voiceStatusBanner.value = "Opened Bug & Error Lab (${capturedErrors.value.size} items)"
            }
            is CyberLabVoiceCommand.SidebarControl -> {
                when (command.action) {
                    SidebarVoiceAction.OPEN_SIDEBAR -> {
                        onNavigateTab(CyberLabTab.WORKSPACE)
                        setSidebarOpen(true)
                    }
                    SidebarVoiceAction.CLOSE_SIDEBAR -> {
                        setSidebarOpen(false)
                    }
                    SidebarVoiceAction.SHOW_HISTORY -> {
                        onNavigateTab(CyberLabTab.WORKSPACE)
                        setSidebarOpen(true)
                        setSidebarHistoryVisible(true)
                    }
                    SidebarVoiceAction.CLOSE_HISTORY -> {
                        setSidebarHistoryVisible(false)
                    }
                    SidebarVoiceAction.REFRESH_DOCS -> {
                        onNavigateTab(CyberLabTab.WORKSPACE)
                        setSidebarOpen(true)
                        setSidebarHistoryVisible(false)
                        refreshContextualDocs(logEvent = true, forceNetworkRefresh = true)
                    }
                    SidebarVoiceAction.SEARCH_DOCS -> {
                        val query = command.query.orEmpty()
                        if (query.isNotBlank()) {
                            onNavigateTab(CyberLabTab.WORKSPACE)
                            setSidebarOpen(true)
                            setSidebarHistoryVisible(false)
                            searchCustomDocTopic(query)
                        }
                    }
                    SidebarVoiceAction.ASK_QUESTION -> {
                        val query = command.query.orEmpty()
                        if (query.isNotBlank()) {
                            onNavigateTab(CyberLabTab.WORKSPACE)
                            setSidebarOpen(true)
                            setSidebarHistoryVisible(false)
                            askSidebarQuestion(query)
                        }
                    }
                    SidebarVoiceAction.NEXT_FILE -> {
                        onNavigateTab(CyberLabTab.WORKSPACE)
                        setSidebarOpen(true)
                        selectAdjacentFile(1)
                    }
                    SidebarVoiceAction.PREVIOUS_FILE -> {
                        onNavigateTab(CyberLabTab.WORKSPACE)
                        setSidebarOpen(true)
                        selectAdjacentFile(-1)
                    }
                }
            }
            is CyberLabVoiceCommand.OpenDeviceSync -> {
                onNavigateTab(CyberLabTab.PROFILE)
            }
            is CyberLabVoiceCommand.Unknown -> Unit
        }
    }

    fun clearVoiceBanner() {
        _voiceStatusBanner.value = null
    }

    fun syncDeviceFirmwareNow() {
        viewModelScope.launch {
            if (_isFirmwareSyncInFlight.value) return@launch
            _isFirmwareSyncInFlight.value = true
            try {
                val snapshot = deviceSnapshotProvider()
                _currentDeviceId.value = snapshot.deviceId
                _currentDeviceFirmwareSummary.value = snapshot.compactFirmwareLabel()
                if (manualOfflineMode.value) {
                    _alwaysOnlineOverride.value = true
                    _manualOfflineOverride.value = false
                    onSetAlwaysOnlineAccountServer(true)
                    repository.setCloudNetworkEnabled(true)
                    repository.updateAlwaysOnlineAccountServer(currentUserId, true)
                }
                val res = syncCurrentDeviceInternal(
                    snapshot = snapshot,
                    alwaysOnlineEnabled = true,
                    logActivityEvent = true
                )
                repository.syncPendingWrites(currentUserId)
                _profileSaveMessage.value = res.fold(
                    onSuccess = { dev ->
                        if (dev.syncStatus == "ONLINE_SYNCED") {
                            "Device firmware (${dev.osVersion}) synced with always-online account server."
                        } else {
                            "Firmware snapshot staged in Room; WorkManager will finalize server sync."
                        }
                    },
                    onFailure = { it.localizedMessage ?: "Failed to sync device firmware." }
                )
            } finally {
                _isFirmwareSyncInFlight.value = false
            }
        }
    }

    fun requestToggleAlwaysOnlineServer(activity: FragmentActivity?, enabled: Boolean) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = if (enabled) {
                "Enable Always-Online Account Server"
            } else {
                "Pause Always-Online Account Server"
            },
            alwaysRequireOnDisable = !enabled
        ) {
            _alwaysOnlineOverride.value = enabled
            if (enabled) {
                _manualOfflineOverride.value = false
            }
            viewModelScope.launch {
                onSetAlwaysOnlineAccountServer(enabled)
                repository.setCloudNetworkEnabled(enabled)
                val snapshot = deviceSnapshotProvider()
                _currentDeviceId.value = snapshot.deviceId
                _currentDeviceFirmwareSummary.value = snapshot.compactFirmwareLabel()
                repository.updateAlwaysOnlineAccountServerAndLog(
                    userId = currentUserId,
                    enabled = enabled,
                    activityTitle = if (enabled) "Enabled Always-Online Server" else "Paused Always-Online Server",
                    activityDetail = "${snapshot.deviceName} • ${snapshot.compactFirmwareLabel()}",
                    activityTopic = "Account Server Sync"
                )
                syncCurrentDeviceInternal(
                    snapshot = snapshot,
                    alwaysOnlineEnabled = enabled,
                    logActivityEvent = false
                )
                if (enabled) {
                    onSchedulePeriodicSync()
                    repository.syncPendingWrites(currentUserId)
                    _profileSaveMessage.value = "Always-Online Account Server enabled for registered devices & firmware sync."
                } else {
                    onCancelPendingBackgroundSync()
                    _profileSaveMessage.value = "Always-Online Account Server paused."
                }
            }
        }
    }

    fun removeRegisteredDevice(activity: FragmentActivity?, deviceId: String) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = "Unregister device from account server",
            alwaysRequireOnDisable = true
        ) {
            viewModelScope.launch {
                val res = repository.unregisterDeviceAndLog(currentUserId, deviceId)
                _profileSaveMessage.value = res.fold(
                    onSuccess = { "Device removed from registered account list." },
                    onFailure = { it.localizedMessage ?: "Failed to remove registered device." }
                )
            }
        }
    }

    fun syncOfflineCacheNow() {
        viewModelScope.launch {
            if (manualOfflineMode.value) {
                _profileSaveMessage.value = "Manual offline mode is active. Turn it off to sync with Firestore."
                return@launch
            }
            if (!cacheStatus.value.isOnline) {
                onEnqueueBackgroundSync(true)
            } else {
                onEnqueueBackgroundSync(false)
                repository.syncPendingWrites(currentUserId)
            }
        }
    }

    fun setManualOfflineMode(enabled: Boolean) {
        _manualOfflineOverride.value = enabled
        if (enabled) {
            _alwaysOnlineOverride.value = false
        } else {
            _alwaysOnlineOverride.value = null
        }
        viewModelScope.launch {
            onSetManualOfflineMode(enabled)
            repository.setCloudNetworkEnabled(!enabled)
            if (enabled) {
                onCancelPendingBackgroundSync()
                _profileSaveMessage.value = "Manual offline mode enabled. Always-online server & syncing paused."
            } else {
                if (cacheStatus.value.pendingSyncCount > 0) {
                    if (cacheStatus.value.hasSystemNetwork) {
                        repository.syncPendingWrites(currentUserId)
                    } else {
                        onEnqueueBackgroundSync(false)
                    }
                }
                _profileSaveMessage.value = "Online mode restored. Cloud syncing resumed."
            }
        }
    }

    fun saveUserAvatarUri(uri: String) {
        if (uri.isBlank()) return
        viewModelScope.launch {
            repository.saveUserAvatarUri(currentUserId, uri)
            repository.logActivity(
                userId = currentUserId,
                actionType = "AUTH_EVENT",
                title = "Updated Profile Avatar",
                detail = "Captured photo via camera and stored URI in Room",
                topic = "User Profile"
            )
            _profileSaveMessage.value = "Profile avatar saved locally in Room database."
        }
    }

    fun clearUserAvatarUri() {
        viewModelScope.launch {
            repository.clearUserAvatarUri(currentUserId)
            _profileSaveMessage.value = "Profile avatar removed from Room database."
        }
    }

    // --- Biometric Vault Security ---

    fun refreshBiometricReadiness() {
        val manager = biometricManager ?: return
        _biometricReadiness.value = manager.evaluateReadiness()
    }

    fun requestBiometricUnlock(
        activity: FragmentActivity,
        sectionLabel: String = "Profile & Activity Logs",
        forProfileSettings: Boolean = false
    ) {
        val manager = biometricManager ?: run {
            if (forProfileSettings) {
                _profileSettingsUnlocked.value = true
            } else {
                _biometricUnlocked.value = true
            }
            return
        }
        _biometricError.value = null
        val promptTitle = if (forProfileSettings) {
            "Profile Settings Authentication"
        } else {
            "Unlock $sectionLabel"
        }
        val promptSubtitle = if (forProfileSettings) {
            "Fingerprint or facial recognition required"
        } else {
            "Biometric verification required"
        }
        val promptDescription = if (forProfileSettings) {
            "Use your fingerprint or face unlock (or screen lock) to access your CyberLab profile settings and account security."
        } else {
            "Confirm with fingerprint, face unlock, or device credential to view protected profile details and activity logs."
        }
        manager.authenticate(
            activity = activity,
            title = promptTitle,
            subtitle = promptSubtitle,
            description = promptDescription,
            onSuccess = {
                onBiometricAuthenticationSucceeded(
                    sectionLabel = sectionLabel,
                    forProfileSettings = forProfileSettings
                )
            },
            onError = { message ->
                onBiometricAuthenticationError(message)
            }
        )
    }

    fun onBiometricAuthenticationSucceeded(
        sectionLabel: String = "Profile & Activity Logs",
        forProfileSettings: Boolean = false
    ) {
        if (forProfileSettings) {
            _profileSettingsUnlocked.value = true
        } else {
            _biometricUnlocked.value = true
        }
        _biometricUnlockedAtMs.value = System.currentTimeMillis()
        _biometricError.value = null
        viewModelScope.launch {
            repository.logActivity(
                userId = currentUserId,
                actionType = "AUTH_EVENT",
                title = if (forProfileSettings) "Biometric Profile Unlock" else "Biometric Unlock",
                detail = "Verified identity to access $sectionLabel",
                topic = "Biometric Vault"
            )
        }
    }

    fun onBiometricAuthenticationError(message: String) {
        _biometricError.value = message
    }

    fun acknowledgeUnenrolledSessionUnlock(forProfileSettings: Boolean = false) {
        if (forProfileSettings) {
            _profileSettingsUnlocked.value = true
        } else {
            _biometricUnlocked.value = true
        }
        _biometricUnlockedAtMs.value = System.currentTimeMillis()
        _biometricError.value = null
    }

    fun suppressNextBackgroundLock() {
        suppressNextBgLock = true
    }

    fun onProfileSettingsExited() {
        if (biometricState.value.requireBiometricForProfileSettings) {
            _profileSettingsUnlocked.value = false
            _biometricError.value = null
        }
    }

    fun onAppBackgrounded() {
        if (suppressNextBgLock) {
            suppressNextBgLock = false
            return
        }
        val state = biometricState.value
        if (state.biometricLockEnabled && state.lockOnBackground) {
            _biometricUnlocked.value = false
        }
        if (state.requireBiometricForProfileSettings && state.lockOnBackground) {
            _profileSettingsUnlocked.value = false
        }
    }

    fun lockBiometricVault() {
        _biometricUnlocked.value = false
        _profileSettingsUnlocked.value = false
        _biometricError.value = null
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        val manager = biometricManager ?: return
        viewModelScope.launch {
            manager.setBiometricLockEnabled(currentUserId, enabled)
            if (!enabled) {
                _biometricUnlocked.value = true
                if (!biometricState.value.requireBiometricForProfileSettings) {
                    _profileSettingsUnlocked.value = true
                }
            }
        }
    }

    fun setBiometricLockOnBackground(enabled: Boolean) {
        val manager = biometricManager ?: return
        viewModelScope.launch {
            manager.setLockOnBackground(currentUserId, enabled)
        }
    }

    fun requestToggleRequireBiometricForProfileSettings(
        activity: FragmentActivity?,
        required: Boolean
    ) {
        if (required && !biometricState.value.requireDeviceAuthForSecurityEdits) {
            val manager = biometricManager ?: return
            viewModelScope.launch {
                manager.setRequireBiometricForProfileSettings(currentUserId, true)
                _profileSaveMessage.value = "Fingerprint or face unlock required when accessing Profile Settings."
            }
            return
        }
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = if (required) {
                "Require biometric auth on Profile Settings"
            } else {
                "Disable biometric prompt on Profile Settings"
            },
            alwaysRequireOnDisable = !required
        ) {
            val manager = biometricManager ?: return@verifyDeviceAuthThenRun
            viewModelScope.launch {
                manager.setRequireBiometricForProfileSettings(currentUserId, required)
                if (!required && !biometricState.value.biometricLockEnabled) {
                    _profileSettingsUnlocked.value = true
                }
                repository.logActivity(
                    userId = currentUserId,
                    actionType = "AUTH_EVENT",
                    title = if (required) {
                        "Enabled Profile Settings Biometric Gate"
                    } else {
                        "Disabled Profile Settings Biometric Gate"
                    },
                    detail = "Updated Profile Settings biometric entry policy",
                    topic = "Biometric Vault"
                )
                _profileSaveMessage.value = if (required) {
                    "Fingerprint or face unlock required when accessing Profile Settings."
                } else {
                    "Per-visit biometric prompt on Profile Settings disabled."
                }
            }
        }
    }

    private fun verifyDeviceAuthThenRun(
        activity: FragmentActivity?,
        actionLabel: String,
        alwaysRequireOnDisable: Boolean = false,
        onAuthorized: () -> Unit
    ) {
        val manager = biometricManager
        val state = biometricState.value
        val needsDeviceCheck = (state.requireDeviceAuthForSecurityEdits || alwaysRequireOnDisable) &&
            state.isDeviceProtected &&
            manager != null &&
            activity != null

        if (!needsDeviceCheck) {
            onAuthorized()
            return
        }

        _biometricError.value = null
        manager!!.authenticate(
            activity = activity!!,
            title = "Authorize Security Change",
            subtitle = actionLabel,
            description = "Confirm with fingerprint, face unlock, or device credential to modify account security settings.",
            onSuccess = {
                onAuthorized()
            },
            onError = { message ->
                _profileSaveMessage.value = message
            }
        )
    }

    fun verifyBiometricToDisableLock(activity: FragmentActivity) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = "Disable biometric lock",
            alwaysRequireOnDisable = true
        ) {
            setBiometricLockEnabled(false)
            _profileSaveMessage.value = "Biometric lock disabled for Profile & Activity Logs."
        }
    }

    fun requestToggleBiometricLock(activity: FragmentActivity?, enabled: Boolean) {
        if (enabled && !biometricState.value.requireDeviceAuthForSecurityEdits) {
            setBiometricLockEnabled(true)
            return
        }
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = if (enabled) "Enable biometric lock" else "Disable biometric lock",
            alwaysRequireOnDisable = !enabled
        ) {
            setBiometricLockEnabled(enabled)
            _profileSaveMessage.value = if (enabled) {
                "Biometric lock enabled for Profile & Activity Logs."
            } else {
                "Biometric lock disabled for Profile & Activity Logs."
            }
        }
    }

    fun requestToggleLockOnBackground(activity: FragmentActivity?, enabled: Boolean) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = if (enabled) "Enable auto-lock on background" else "Disable auto-lock on background"
        ) {
            setBiometricLockOnBackground(enabled)
            _profileSaveMessage.value = if (enabled) {
                "Background auto-lock enabled."
            } else {
                "Background auto-lock disabled."
            }
        }
    }

    fun requestToggleDeviceAuthForSecurityEdits(activity: FragmentActivity?, required: Boolean) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = if (required) {
                "Require device auth for security edits"
            } else {
                "Disable device auth for security edits"
            },
            alwaysRequireOnDisable = !required
        ) {
            val manager = biometricManager ?: return@verifyDeviceAuthThenRun
            viewModelScope.launch {
                manager.setRequireDeviceAuthForSecurityEdits(currentUserId, required)
                repository.logActivity(
                    userId = currentUserId,
                    actionType = "AUTH_EVENT",
                    title = if (required) "Enabled Device Auth Guard" else "Disabled Device Auth Guard",
                    detail = "Updated account security modification policy",
                    topic = "Account Security"
                )
                _profileSaveMessage.value = if (required) {
                    "Device authentication required for future security modifications."
                } else {
                    "Device authentication for security modifications disabled."
                }
            }
        }
    }

    fun requestTogglePasskeysAuth(activity: FragmentActivity?, enabled: Boolean) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = if (enabled) "Enable Google Passkeys Auth" else "Disable Google Passkeys Auth"
        ) {
            val manager = biometricManager ?: return@verifyDeviceAuthThenRun
            viewModelScope.launch {
                manager.setPasskeysAuthEnabled(currentUserId, enabled)
                repository.updatePasskeysEnabledAndLog(
                    userId = currentUserId,
                    enabled = enabled,
                    activityTitle = if (enabled) "Enabled Google Passkeys" else "Disabled Google Passkeys",
                    activityDetail = "Passkeys auth preference updated in account security settings",
                    activityTopic = "Passkeys Auth"
                )
                _profileSaveMessage.value = if (enabled) {
                    "Google Passkeys sign-in enabled."
                } else {
                    "Google Passkeys sign-in disabled."
                }
            }
        }
    }

    fun createGooglePasskey(
        activity: FragmentActivity,
        email: String,
        displayName: String
    ) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = "Create Passkey with Google"
        ) {
            viewModelScope.launch {
                _isPasskeyCreationInFlight.value = true
                suppressNextBackgroundLock()
                val outcome = GooglePasskeyManager.registerGooglePasskey(
                    activityContext = activity,
                    userId = currentUserId,
                    email = email,
                    displayName = displayName
                )
                _isPasskeyCreationInFlight.value = false
                when (outcome) {
                    is PasskeyRegistrationOutcome.Success -> {
                        biometricManager?.setPasskeysAuthEnabled(
                            userId = currentUserId,
                            enabled = true,
                            credentialId = outcome.credentialId
                        )
                        repository.updatePasskeysEnabledAndLog(
                            userId = currentUserId,
                            enabled = true,
                            activityTitle = "Registered Google Passkey",
                            activityDetail = "Credential ID ${outcome.credentialId.take(16)}...",
                            activityTopic = "Passkeys Auth"
                        )
                        _profileSaveMessage.value = "Google Passkey created and enabled for your account."
                    }
                    is PasskeyRegistrationOutcome.Canceled -> {
                        _profileSaveMessage.value = "Google Passkey setup canceled."
                    }
                    is PasskeyRegistrationOutcome.Failure -> {
                        _profileSaveMessage.value = outcome.message
                    }
                }
            }
        }
    }

    fun requestClearJwtTokenWithSecurityCheck(activity: FragmentActivity?) {
        verifyDeviceAuthThenRun(
            activity = activity,
            actionLabel = "Revoke active JWT Bearer token"
        ) {
            clearJwtToken()
            _profileSaveMessage.value = "Active JWT Bearer token revoked."
        }
    }

    fun buildBiometricEnrollmentIntent(): Intent? =
        biometricManager?.buildEnrollmentIntent()

    private fun ensureProfileInitialized() {
        val user = Firebase.auth.currentUser ?: return
        viewModelScope.launch {
            repository.ensureUserProfile(
                userId = currentUserId,
                displayName = user.displayName ?: "CyberLab Operator",
                email = user.email ?: ""
            )
        }
    }

    fun refreshFirebaseJwtToken() {
        val user = Firebase.auth.currentUser ?: return
        viewModelScope.launch {
            try {
                val result = user.getIdToken(false).await()
                _firebaseJwtDecoded.value = jwtGateway.decodeJwtForDisplay(result.token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not fetch Firebase ID token", e)
            }
        }
    }

    fun setWorkspaceMode(mode: WorkspaceMode) {
        _workspaceMode.value = mode
        if (mode == WorkspaceMode.CODE_STUDIO) {
            ensureContextualDocsLoaded()
        }
    }

    fun updateWebTopic(urlOrTitle: String) {
        if (urlOrTitle.isNotBlank() && urlOrTitle != _webPageTopic.value) {
            _webPageTopic.value = urlOrTitle.take(80)
        }
    }

    fun ensureContextualDocsLoaded() {
        val activeFile = _files.value.firstOrNull { it.id == _activeFileId.value }
        val key = if (_workspaceMode.value == WorkspaceMode.LIVE_WEB) {
            "WEB:${_webPageTopic.value}"
        } else {
            "FILE:${activeFile?.id}:${activeFile?.topic}"
        }
        if (lastLoadedDocsKey != key || _docsState.value is UiState.Error) {
            lastLoadedDocsKey = key
            refreshContextualDocs(logEvent = false)
        }
    }

    fun selectFile(fileId: String) {
        _activeFileId.value = fileId
        val autoFetch = (profileState.value as? UiState.Success)?.data?.sidebarAutoFetch ?: true
        if (autoFetch) {
            refreshContextualDocs(logEvent = true)
        }
    }

    fun updateActiveFileContent(newContent: String) {
        val id = _activeFileId.value
        _files.value = _files.value.map { file ->
            if (file.id == id) file.copy(content = newContent) else file
        }
    }

    fun updateActiveFileTopic(newTopic: String) {
        val id = _activeFileId.value
        _files.value = _files.value.map { file ->
            if (file.id == id) file.copy(topic = newTopic) else file
        }
    }

    fun createCustomFile(name: String, language: String, topic: String) {
        val cleanName = name.trim().ifBlank { "custom_module.kt" }
        val cleanLang = language.trim().ifBlank { "Kotlin" }
        val cleanTopic = topic.trim().ifBlank { cleanName }
        val newFile = WorkspaceFile(
            id = "f_${System.currentTimeMillis()}",
            name = cleanName,
            language = cleanLang,
            topic = cleanTopic,
            content = "// $cleanName — Topic: $cleanTopic\n"
        )
        _files.value = listOf(newFile) + _files.value
        _activeFileId.value = newFile.id
        _workspaceMode.value = WorkspaceMode.CODE_STUDIO
        viewModelScope.launch {
            repository.logActivity(
                userId = currentUserId,
                actionType = "FILE_EDIT",
                title = "Created $cleanName",
                detail = "New $cleanLang file for topic $cleanTopic",
                topic = cleanTopic
            )
        }
        refreshContextualDocs(logEvent = true)
    }

    fun insertExampleIntoActiveFile(codeExample: String) {
        val current = _files.value.firstOrNull { it.id == _activeFileId.value } ?: return
        val updated = buildString {
            append(current.content.trimEnd())
            appendLine()
            appendLine()
            appendLine("// --- Inserted from Contextual Docs ---")
            append(codeExample)
        }
        updateActiveFileContent(updated)
        _workspaceMode.value = WorkspaceMode.CODE_STUDIO
        viewModelScope.launch {
            repository.logActivity(
                userId = currentUserId,
                actionType = "FILE_EDIT",
                title = "Inserted example into ${current.name}",
                detail = "Applied AI documentation snippet",
                topic = current.topic
            )
        }
    }

    fun refreshContextualDocs(
        logEvent: Boolean = true,
        forceNetworkRefresh: Boolean = false
    ) {
        docsJob?.cancel()
        val activeFile = _files.value.firstOrNull { it.id == _activeFileId.value }
        val isWeb = _workspaceMode.value == WorkspaceMode.LIVE_WEB
        val fileName = if (isWeb) "draco10101-cyberlab.ai.studio" else (activeFile?.name ?: "workspace.kt")
        val topic = if (isWeb) _webPageTopic.value else (activeFile?.topic ?: "CyberLab Architecture")
        val language = if (isWeb) {
            (profileState.value as? UiState.Success)?.data?.preferredLanguage ?: "TypeScript"
        } else {
            activeFile?.language ?: "Kotlin"
        }
        val snippet = if (isWeb) "" else (activeFile?.content ?: "")

        val key = if (isWeb) "WEB:$topic" else "FILE:${activeFile?.id}:$topic"
        lastLoadedDocsKey = key

        docsJob = viewModelScope.launch {
            val cached = repository.getCachedDocs(currentUserId, fileName, topic)
            val isOnline = cacheStatus.value.isOnline

            if (cached != null && (!forceNetworkRefresh || !isOnline)) {
                _docsState.value = UiState.Success(cached)
                return@launch
            }

            if (!isOnline) {
                _docsState.value = UiState.Error(
                    "Offline — no cached AI docs found for \"$topic\" yet. Select a cached entry from History or reconnect to fetch."
                )
                return@launch
            }

            _docsState.value = UiState.Loading
            val result = aiService.fetchContextualDocs(
                fileName = fileName,
                topic = topic,
                language = language,
                codeSnippet = snippet
            )
            result.fold(
                onSuccess = { bundle ->
                    val fresh = bundle.copy(
                        isFromCache = false,
                        cachedAtEpochMs = System.currentTimeMillis()
                    )
                    _docsState.value = UiState.Success(fresh)
                    repository.saveTopicDocSearchHistory(
                        userId = currentUserId,
                        fileName = fileName,
                        topic = topic,
                        language = language,
                        bundle = fresh
                    )
                    if (logEvent) {
                        repository.logActivity(
                            userId = currentUserId,
                            actionType = "DOC_FETCH",
                            title = "Contextual docs: $fileName",
                            detail = "Fetched $language documentation for $topic",
                            topic = topic
                        )
                    }
                },
                onFailure = { err ->
                    _docsState.value = if (cached != null) {
                        UiState.Success(cached)
                    } else {
                        UiState.Error(err.localizedMessage ?: "Failed to load contextual documentation")
                    }
                }
            )
        }
    }

    fun searchCustomDocTopic(topicQuery: String) {
        val cleanTopic = topicQuery.trim()
        if (cleanTopic.isBlank()) return
        docsJob?.cancel()
        val activeFile = _files.value.firstOrNull { it.id == _activeFileId.value }
        val isWeb = _workspaceMode.value == WorkspaceMode.LIVE_WEB
        val fileName = if (isWeb) "draco10101-cyberlab.ai.studio" else (activeFile?.name ?: "workspace.kt")
        val language = if (isWeb) {
            (profileState.value as? UiState.Success)?.data?.preferredLanguage ?: "TypeScript"
        } else {
            activeFile?.language ?: "Kotlin"
        }
        val snippet = if (isWeb) "" else (activeFile?.content ?: "")

        lastLoadedDocsKey = "CUSTOM:$fileName:$cleanTopic"
        docsJob = viewModelScope.launch {
            val cached = repository.getCachedDocs(currentUserId, fileName, cleanTopic)
            val isOnline = cacheStatus.value.isOnline

            if (!isOnline) {
                _docsState.value = if (cached != null) {
                    UiState.Success(cached)
                } else {
                    UiState.Error(
                        "Offline — no cached AI docs found for \"$cleanTopic\". Check History for locally stored topics."
                    )
                }
                return@launch
            }

            _docsState.value = UiState.Loading
            val result = aiService.fetchContextualDocs(
                fileName = fileName,
                topic = cleanTopic,
                language = language,
                codeSnippet = snippet
            )
            result.fold(
                onSuccess = { bundle ->
                    val fresh = bundle.copy(
                        isFromCache = false,
                        cachedAtEpochMs = System.currentTimeMillis()
                    )
                    _docsState.value = UiState.Success(fresh)
                    repository.saveTopicDocSearchHistory(
                        userId = currentUserId,
                        fileName = fileName,
                        topic = cleanTopic,
                        language = language,
                        bundle = fresh
                    )
                    repository.logActivity(
                        userId = currentUserId,
                        actionType = "DOC_FETCH",
                        title = "Docs search: $cleanTopic",
                        detail = "Searched $language documentation in sidebar",
                        topic = cleanTopic
                    )
                },
                onFailure = { err ->
                    _docsState.value = if (cached != null) {
                        UiState.Success(cached)
                    } else {
                        UiState.Error(err.localizedMessage ?: "Failed to load documentation for \"$cleanTopic\"")
                    }
                }
            )
        }
    }

    fun askSidebarQuestion(question: String) {
        if (question.isBlank()) return
        followUpJob?.cancel()
        val activeFile = _files.value.firstOrNull { it.id == _activeFileId.value }
        val isWeb = _workspaceMode.value == WorkspaceMode.LIVE_WEB
        val fileName = if (isWeb) {
            "draco10101-cyberlab.ai.studio"
        } else {
            activeFile?.name ?: "workspace.kt"
        }
        val topic = if (isWeb) {
            _webPageTopic.value
        } else {
            activeFile?.topic ?: "CyberLab"
        }
        val language = if (isWeb) {
            (profileState.value as? UiState.Success)?.data?.preferredLanguage ?: "TypeScript"
        } else {
            activeFile?.language ?: "Kotlin"
        }
        val snippet = activeFile?.content ?: ""

        followUpJob = viewModelScope.launch {
            val cachedAnswer = repository.getCachedFollowUpAnswer(currentUserId, fileName, question)
            val isOnline = cacheStatus.value.isOnline

            if (!isOnline) {
                _followUpAnswer.value = if (!cachedAnswer.isNullOrBlank()) {
                    UiState.Success(cachedAnswer)
                } else {
                    UiState.Error("Offline — no cached answer for this question yet.")
                }
                return@launch
            }

            _followUpAnswer.value = UiState.Loading
            try {
                var finalAnswer = ""
                aiService.askSidebarFollowUp(fileName, topic, snippet, question).collect { partial ->
                    finalAnswer = partial
                    _followUpAnswer.value = UiState.Success(partial)
                }
                if (finalAnswer.isNotBlank()) {
                    repository.saveFollowUpSearchHistory(
                        userId = currentUserId,
                        fileName = fileName,
                        language = language,
                        question = question,
                        answer = finalAnswer
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Follow-up Q&A failed", e)
                _followUpAnswer.value = if (!cachedAnswer.isNullOrBlank()) {
                    UiState.Success(cachedAnswer)
                } else {
                    UiState.Error(e.localizedMessage ?: "Failed to answer question.")
                }
            }
        }
    }

    fun revisitDocSearchHistory(item: DocSearchHistoryItem) {
        docsJob?.cancel()
        followUpJob?.cancel()
        if (item.queryType == DocSearchHistoryEntity.QUERY_TYPE_TOPIC_DOCS && item.docBundle != null) {
            lastLoadedDocsKey = "HISTORY:${item.queryKey}"
            _docsState.value = UiState.Success(item.docBundle)
            _followUpAnswer.value = null
        } else if (item.queryType == DocSearchHistoryEntity.QUERY_TYPE_FOLLOW_UP_QA && !item.followUpAnswer.isNullOrBlank()) {
            _followUpAnswer.value = UiState.Success(item.followUpAnswer)
        } else {
            searchCustomDocTopic(item.queryText)
            return
        }
        viewModelScope.launch {
            repository.touchDocSearchHistory(currentUserId, item.queryKey)
        }
    }

    fun deleteDocSearchHistoryItem(queryKey: String) {
        viewModelScope.launch {
            repository.deleteDocSearchHistoryItem(currentUserId, queryKey)
        }
    }

    fun clearDocSearchHistory() {
        viewModelScope.launch {
            repository.clearDocSearchHistory(currentUserId)
        }
    }

    fun logWebVisit(url: String) {
        viewModelScope.launch {
            repository.logActivity(
                userId = currentUserId,
                actionType = "WEB_VISIT",
                title = "Loaded CyberLab Web",
                detail = url.take(200),
                topic = "draco10101-cyberlab.ai.studio"
            )
        }
    }

    // --- AI Music Generation ---

    fun composeMusic(
        category: String,
        promptText: String,
        moodHint: String,
        imageBitmap: Bitmap?
    ) {
        if (promptText.isBlank() && imageBitmap == null) {
            _composedTrackState.value = UiState.Error("Enter a text prompt or attach an image to compose.")
            return
        }
        viewModelScope.launch {
            _composedTrackState.value = UiState.Loading
            _composedTrackCachedAtMs.value = null
            _musicActionMessage.value = null

            val isOnline = cacheStatus.value.isOnline
            if (!isOnline) {
                val cachedItem = repository.findCachedAiMusicTrack(
                    userId = currentUserId,
                    category = category,
                    promptText = promptText,
                    moodHint = moodHint
                )
                val cachedTrack = cachedItem?.musicTrack
                if (cachedTrack != null) {
                    _composedTrackCachedAtMs.value = cachedItem.cachedAtEpochMs
                    _composedTrackState.value = UiState.Success(cachedTrack)
                    _musicActionMessage.value = "Offline mode — loaded cached AI composition \"${cachedTrack.title}\" from Room DB."
                    synthEngine.play(cachedTrack)
                } else {
                    _composedTrackState.value = UiState.Error(
                        "Offline — no cached AI music tracks stored in Room yet. Reconnect or disable Manual Offline Mode to compose with Gemini AI."
                    )
                }
                return@launch
            }

            val result = aiService.generateMusicTrack(
                userId = currentUserId,
                category = category,
                promptText = promptText,
                moodHint = moodHint,
                imageBitmap = imageBitmap
            )
            result.fold(
                onSuccess = { track ->
                    _composedTrackCachedAtMs.value = null
                    _composedTrackState.value = UiState.Success(track)
                    repository.cacheAiMusicTrack(currentUserId, track)
                    synthEngine.play(track)
                    repository.logActivity(
                        userId = currentUserId,
                        actionType = "MUSIC_GEN",
                        title = "Composed ${track.title}",
                        detail = "${track.category} • ${track.bpm} BPM • ${track.keySignature}",
                        topic = "AI Music Studio"
                    )
                },
                onFailure = { error ->
                    val fallbackItem = repository.findCachedAiMusicTrack(
                        userId = currentUserId,
                        category = category,
                        promptText = promptText,
                        moodHint = moodHint
                    )
                    val fallbackTrack = fallbackItem?.musicTrack
                    if (fallbackTrack != null) {
                        _composedTrackCachedAtMs.value = fallbackItem.cachedAtEpochMs
                        _composedTrackState.value = UiState.Success(fallbackTrack)
                        _musicActionMessage.value = "Network unavailable — served cached AI composition \"${fallbackTrack.title}\" from Room DB."
                    } else {
                        _composedTrackState.value = UiState.Error(error.localizedMessage ?: "Music generation failed")
                    }
                }
            )
        }
    }

    fun loadCachedAiMusicItem(item: CachedAiContentItem, autoPlay: Boolean = true) {
        val track = item.musicTrack ?: return
        _composedTrackCachedAtMs.value = item.cachedAtEpochMs
        _composedTrackState.value = UiState.Success(track)
        _musicActionMessage.value = "Loaded \"${track.title}\" from local Room AI cache."
        if (autoPlay) {
            synthEngine.play(track)
        }
        viewModelScope.launch {
            repository.touchCachedAiContent(currentUserId, item.contentKey)
        }
    }

    fun deleteCachedAiContentItem(contentKey: String) {
        viewModelScope.launch {
            repository.deleteCachedAiContent(currentUserId, contentKey)
        }
    }

    fun clearCachedAiContent() {
        viewModelScope.launch {
            repository.clearCachedAiContent(currentUserId)
            _musicActionMessage.value = "Cleared local Room AI content cache."
        }
    }

    fun playTrack(track: MusicTrack, bpmOverride: Int? = null, loop: Boolean = true) {
        synthEngine.play(track, bpmOverride = bpmOverride, loop = loop)
    }

    fun stopPlayback() {
        synthEngine.stop()
    }

    fun saveTrackToProfile(track: MusicTrack, customBpm: Int? = null) {
        viewModelScope.launch {
            val adjusted = if (customBpm != null) track.copy(bpm = customBpm.toLong()) else track
            val res = repository.saveTrack(currentUserId, adjusted)
            _musicActionMessage.value = res.fold(
                onSuccess = {
                    if (cacheStatus.value.isOnline) {
                        "Saved \"${adjusted.title}\" to your protected profile & Room cache."
                    } else {
                        "Saved \"${adjusted.title}\" offline to Room cache (syncs when online)."
                    }
                },
                onFailure = { it.localizedMessage ?: "Failed to save track." }
            )
        }
    }

    fun deleteTrack(trackId: String) {
        viewModelScope.launch {
            val res = repository.deleteTrack(currentUserId, trackId)
            res.onFailure {
                _musicActionMessage.value = it.localizedMessage ?: "Failed to delete track"
            }
        }
    }

    fun exportTrackWav(context: Context, track: MusicTrack, bpmOverride: Int? = null): Uri? {
        return try {
            synthEngine.exportWav(context, track, bpmOverride)
        } catch (e: Exception) {
            Log.e(TAG, "WAV export failed", e)
            _musicActionMessage.value = "Failed to export WAV: ${e.localizedMessage}"
            null
        }
    }

    fun clearMusicMessage() {
        _musicActionMessage.value = null
    }

    // --- JWT Auth & Protected Profile Endpoints ---

    fun registerJwtAccount(username: String, email: String, password: String) {
        viewModelScope.launch {
            val response = jwtGateway.register(username, email, password, currentUserId)
            if (response.token != null) {
                _activeJwtToken.value = response.token
                _customJwtDecoded.value = jwtGateway.decodeJwtForDisplay(response.token)
                repository.updateJwtUsernameAndLog(
                    userId = currentUserId,
                    jwtUsername = username,
                    activityTitle = "JWT Registered ($username)",
                    activityDetail = "Issued HS256 Bearer token via POST /api/auth/register",
                    activityTopic = "JWT Auth"
                )
            }
            _endpointLogs.value = (listOf(response) + _endpointLogs.value).take(10)
        }
    }

    fun loginJwtAccount(usernameOrEmail: String, password: String) {
        viewModelScope.launch {
            val response = jwtGateway.login(usernameOrEmail, password, currentUserId)
            if (response.token != null) {
                _activeJwtToken.value = response.token
                _customJwtDecoded.value = jwtGateway.decodeJwtForDisplay(response.token)
                repository.logActivity(
                    userId = currentUserId,
                    actionType = "AUTH_EVENT",
                    title = "JWT Login ($usernameOrEmail)",
                    detail = "Authenticated via POST /api/auth/login",
                    topic = "JWT Auth"
                )
            }
            _endpointLogs.value = (listOf(response) + _endpointLogs.value).take(10)
        }
    }

    fun callProtectedProfileEndpoint() {
        viewModelScope.launch {
            val bearer = _activeJwtToken.value?.let { "Bearer $it" }
            val currentProfile = (profileState.value as? UiState.Success)?.data
            val currentActivities = (activitiesState.value as? UiState.Success)?.data ?: emptyList()
            val response = jwtGateway.getProtectedProfile(bearer, currentProfile, currentActivities)
            _endpointLogs.value = (listOf(response) + _endpointLogs.value).take(10)
        }
    }

    fun tamperJwtTokenForTest() {
        val current = _activeJwtToken.value ?: "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0YW1wZXJlZCJ9.invalid"
        val tampered = if (current.endsWith("X")) current.dropLast(1) + "Y" else current.dropLast(1) + "X"
        _activeJwtToken.value = tampered
        _customJwtDecoded.value = jwtGateway.decodeJwtForDisplay(tampered)
    }

    fun clearJwtToken() {
        _activeJwtToken.value = null
        _customJwtDecoded.value = null
    }

    fun saveUserPreferences(
        displayName: String,
        preferredTheme: String,
        preferredLanguage: String,
        defaultMusicStyle: String,
        sidebarAutoFetch: Boolean,
        immersiveWeb: Boolean
    ) {
        viewModelScope.launch {
            val res = repository.updatePreferencesAndLog(
                userId = currentUserId,
                displayName = displayName,
                preferredTheme = preferredTheme,
                preferredLanguage = preferredLanguage,
                defaultMusicStyle = defaultMusicStyle,
                sidebarAutoFetch = sidebarAutoFetch,
                immersiveWeb = immersiveWeb,
                activityTitle = "Updated Profile Preferences",
                activityDetail = "Theme=$preferredTheme, Lang=$preferredLanguage, Music=$defaultMusicStyle",
                activityTopic = "User Preferences"
            )
            _profileSaveMessage.value = res.fold(
                onSuccess = { "Preferences synced to protected Firestore profile." },
                onFailure = { it.localizedMessage ?: "Failed to save preferences." }
            )
        }
    }

    fun clearProfileMessage() {
        _profileSaveMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        synthEngine.stop()
    }

    private companion object {
        const val TAG = "CyberLabVM"

        fun defaultWorkspaceFiles(): List<WorkspaceFile> = listOf(
            WorkspaceFile(
                id = "f_jwt",
                name = "auth_jwt_middleware.kt",
                language = "Kotlin",
                topic = "JWT HS256 Verification & Protected Profile Route",
                content = """
                    // Verify Bearer JWT and enforce protected /api/profile access
                    suspend fun verifyProtectedRequest(authHeader: String?): Boolean {
                        val token = authHeader?.removePrefix("Bearer ")?.trim() ?: return false
                        val parts = token.split(".")
                        if (parts.size != 3) return false
                        // Constant-time HMAC-SHA256 verification + exp claim check
                        return verifyHmacSha256(parts[0], parts[1], parts[2])
                    }
                """.trimIndent()
            ),
            WorkspaceFile(
                id = "f_routes",
                name = "cyberlab_routes.ts",
                language = "TypeScript",
                topic = "Express / REST Auth & Profile Endpoints",
                content = """
                    // Protected profile route storing user preferences and past activity
                    router.get('/api/profile', requireJwtMiddleware, async (req, res) => {
                      const user = await profileStore.findById(req.user.sub);
                      res.json({ preferences: user.preferences, activity: user.recentActivity });
                    });
                """.trimIndent()
            ),
            WorkspaceFile(
                id = "f_synth",
                name = "music_synth_dsp.kt",
                language = "Kotlin",
                topic = "Android AudioTrack PCM Music Synthesis",
                content = """
                    // Synthesize 16-bit 44.1kHz PCM audio from MIDI note sequence
                    fun midiToFrequency(midiNote: Int): Double {
                        return 440.0 * Math.pow(2.0, (midiNote - 69) / 12.0)
                    }
                """.trimIndent()
            ),
            WorkspaceFile(
                id = "f_rules",
                name = "firestore_security.rules",
                language = "Security Rules",
                topic = "Zero-Trust Firestore User Profile Isolation",
                content = """
                    match /users/{userId} {
                      allow get, list: if request.auth != null && request.auth.uid == userId;
                      allow update: if request.auth != null && request.auth.uid == userId
                                    && request.resource.data.createdAt == resource.data.createdAt;
                    }
                """.trimIndent()
            )
        )
    }
}
