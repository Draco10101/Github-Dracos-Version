package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.audio.CyberSynthEngine
import com.example.data.ai.CyberAiService
import com.example.data.auth.JwtAuthGateway
import com.example.data.local.CyberLabDatabase
import com.example.data.local.DeviceIdentityStore
import com.example.data.local.DeviceSyncPreferencesStore
import com.example.data.local.OfflineModeStore
import com.example.data.local.observeNetworkAvailability
import com.example.data.model.UiState
import com.example.data.repository.CyberLabRepository
import com.example.data.sync.CyberLabSyncScheduler
import com.example.security.CyberLabBiometricManager
import com.example.security.configureAppCheck
import com.example.ui.CyberLabViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.haptics.rememberCyberLabHaptics
import com.example.ui.music.MusicStudioScreen
import com.example.ui.profile.ActivityAnalyticsScreen
import com.example.ui.profile.ProfileAuthScreen
import com.example.ui.security.BiometricVaultGate
import com.example.ui.security.findFragmentActivity
import com.example.ui.theme.CyberLabTheme
import com.example.ui.voice.VoiceCommandFab
import com.example.ui.voice.VoiceCommandHudBanner
import com.example.ui.voice.rememberVoiceMicTrigger
import com.example.ui.workspace.WorkspaceScreen
import com.example.voice.CyberLabSpeechRecognizerController
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

enum class CyberLabTab { WORKSPACE, MUSIC, ANALYTICS, PROFILE }

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            AppNavigation()
        }
    }
}

@Composable
fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        CyberLabTheme(themePreference = "CYBER_DARK") {
            AuthScreen(onAuthSuccess = {})
        }
    } else {
        key(user.uid) {
            AuthenticatedCyberLabShell(
                currentUserId = user.uid,
                onSignedOut = {}
            )
        }
    }
}

@Composable
private fun AuthenticatedCyberLabShell(
    currentUserId: String,
    onSignedOut: () -> Unit
) {
    val viewModel: CyberLabViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as Application
                val dbId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(dbId)
                val dao = CyberLabDatabase.getInstance(app.applicationContext).cyberLabDao()
                CyberLabViewModel(
                    currentUserId = currentUserId,
                    repository = CyberLabRepository(
                        db = db,
                        dao = dao,
                        appContext = app.applicationContext
                    ),
                    aiService = CyberAiService(),
                    jwtGateway = JwtAuthGateway(app.applicationContext),
                    synthEngine = CyberSynthEngine(),
                    networkAvailabilityFlow = observeNetworkAvailability(app.applicationContext),
                    backgroundSyncStatusFlow = CyberLabSyncScheduler.observeSyncWorkStatus(
                        app.applicationContext,
                        currentUserId
                    ),
                    onEnqueueBackgroundSync = { replaceExisting ->
                        CyberLabSyncScheduler.enqueueOfflineSync(
                            context = app.applicationContext,
                            userId = currentUserId,
                            replaceExisting = replaceExisting
                        )
                    },
                    onSchedulePeriodicSync = {
                        CyberLabSyncScheduler.schedulePeriodicSync(
                            context = app.applicationContext,
                            userId = currentUserId
                        )
                    },
                    biometricManager = CyberLabBiometricManager(app.applicationContext),
                    manualOfflineModeFlow = OfflineModeStore.observeManualOfflineMode(
                        context = app.applicationContext,
                        userId = currentUserId
                    ),
                    onSetManualOfflineMode = { enabled ->
                        OfflineModeStore.setManualOfflineMode(
                            context = app.applicationContext,
                            userId = currentUserId,
                            enabled = enabled
                        )
                    },
                    onCancelPendingBackgroundSync = {
                        CyberLabSyncScheduler.cancelOfflineSync(
                            context = app.applicationContext,
                            userId = currentUserId
                        )
                    },
                    alwaysOnlineAccountServerFlow = OfflineModeStore.observeAlwaysOnlineAccountServer(
                        context = app.applicationContext,
                        userId = currentUserId
                    ),
                    onSetAlwaysOnlineAccountServer = { enabled ->
                        OfflineModeStore.setAlwaysOnlineAccountServer(
                            context = app.applicationContext,
                            userId = currentUserId,
                            enabled = enabled
                        )
                    },
                    deviceSnapshotProvider = {
                        DeviceIdentityStore.captureFirmwareSnapshot(app.applicationContext)
                    },
                    deviceSyncPreferencesFlow = DeviceSyncPreferencesStore.observe(
                        context = app.applicationContext,
                        userId = currentUserId
                    ),
                    onSetSyncPin = { pin ->
                        DeviceSyncPreferencesStore.setSyncPin(app.applicationContext, currentUserId, pin)
                    },
                    onVerifySyncPin = { candidate ->
                        DeviceSyncPreferencesStore.verifySyncPin(app.applicationContext, currentUserId, candidate)
                    },
                    onClearSyncPin = {
                        DeviceSyncPreferencesStore.clearSyncPin(app.applicationContext, currentUserId)
                    },
                    onSetPowerUsersEnabled = { enabled ->
                        DeviceSyncPreferencesStore.setPowerUsersEnabled(app.applicationContext, currentUserId, enabled)
                    },
                    onSetGoogleSyncEnabled = { enabled ->
                        DeviceSyncPreferencesStore.setGoogleSyncEnabled(app.applicationContext, currentUserId, enabled)
                    },
                    onSetWhatsAppSync = { enabled, syncedAt ->
                        DeviceSyncPreferencesStore.setWhatsAppSync(app.applicationContext, currentUserId, enabled, syncedAt)
                    },
                    onSetFacebookSync = { enabled, syncedAt ->
                        DeviceSyncPreferencesStore.setFacebookSync(app.applicationContext, currentUserId, enabled, syncedAt)
                    },
                    onSetGitHubSync = { enabled, username, repos, syncedAt ->
                        DeviceSyncPreferencesStore.setGitHubSync(
                            app.applicationContext,
                            currentUserId,
                            enabled,
                            username,
                            repos,
                            syncedAt
                        )
                    }
                )
            }
        }
    )

    val context = LocalContext.current
    val haptics = rememberCyberLabHaptics()
    val hostActivity = remember(context) { context.findFragmentActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, hostActivity, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.refreshBiometricReadiness()
                Lifecycle.Event.ON_STOP -> {
                    if (hostActivity?.isChangingConfigurations != true) {
                        viewModel.onAppBackgrounded()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val biometricState by viewModel.biometricState.collectAsStateWithLifecycle()
    val voiceStatusBanner by viewModel.voiceStatusBanner.collectAsStateWithLifecycle()
    val themePref = (profileState as? UiState.Success)?.data?.preferredTheme ?: "CYBER_DARK"
    var selectedTab by rememberSaveable { mutableStateOf(CyberLabTab.WORKSPACE) }

    LaunchedEffect(selectedTab) {
        if (selectedTab != CyberLabTab.PROFILE) {
            viewModel.onProfileSettingsExited()
        }
    }

    val speechController = remember(context, viewModel) {
        CyberLabSpeechRecognizerController(context) { command, _ ->
            haptics.confirm()
            viewModel.handleVoiceCommand(command, currentTab = selectedTab) { targetTab ->
                selectedTab = targetTab
            }
        }
    }
    DisposableEffect(speechController) {
        onDispose { speechController.destroy() }
    }
    val voiceState by speechController.state.collectAsStateWithLifecycle()
    var micPermissionErrorBanner by remember { mutableStateOf<String?>(null) }
    val triggerVoiceMic = rememberVoiceMicTrigger(
        isListening = voiceState.isListening,
        onStartListening = {
            micPermissionErrorBanner = null
            speechController.startListening()
        },
        onStopListening = { speechController.stopListening() },
        onPermissionDenied = {
            micPermissionErrorBanner = "Microphone permission denied. Enable Microphone in settings for hands-free voice commands."
        },
        haptics = haptics
    )

    CyberLabTheme(themePreference = themePref) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                floatingActionButton = {
                    VoiceCommandFab(
                        voiceState = voiceState,
                        onClickMic = triggerVoiceMic
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == CyberLabTab.WORKSPACE,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.WORKSPACE
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.WORKSPACE) Icons.Filled.Code else Icons.Outlined.Code,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_workspace)) },
                                modifier = Modifier.testTag("nav_workspace_tab")
                            )
                            NavigationBarItem(
                                selected = selectedTab == CyberLabTab.MUSIC,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.MUSIC
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.MUSIC) Icons.Filled.MusicNote else Icons.Outlined.MusicNote,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_music)) },
                                modifier = Modifier.testTag("nav_music_tab")
                            )
                            NavigationBarItem(
                                selected = selectedTab == CyberLabTab.ANALYTICS,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.ANALYTICS
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.ANALYTICS) Icons.Filled.BarChart else Icons.Outlined.BarChart,
                                        contentDescription = null
                                    )
                                },
                                label = { Text("Analytics") },
                                modifier = Modifier.testTag("nav_analytics_tab")
                            )
                            NavigationBarItem(
                                selected = selectedTab == CyberLabTab.PROFILE,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.PROFILE
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.PROFILE) Icons.Filled.Person else Icons.Outlined.Person,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_profile)) },
                                modifier = Modifier.testTag("nav_profile_tab")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(modifier = Modifier.fillMaxHeight()) {
                            NavigationRailItem(
                                selected = selectedTab == CyberLabTab.WORKSPACE,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.WORKSPACE
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.WORKSPACE) Icons.Filled.Code else Icons.Outlined.Code,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_workspace)) }
                            )
                            NavigationRailItem(
                                selected = selectedTab == CyberLabTab.MUSIC,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.MUSIC
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.MUSIC) Icons.Filled.MusicNote else Icons.Outlined.MusicNote,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_music)) }
                            )
                            NavigationRailItem(
                                selected = selectedTab == CyberLabTab.ANALYTICS,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.ANALYTICS
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.ANALYTICS) Icons.Filled.BarChart else Icons.Outlined.BarChart,
                                        contentDescription = null
                                    )
                                },
                                label = { Text("Analytics") }
                            )
                            NavigationRailItem(
                                selected = selectedTab == CyberLabTab.PROFILE,
                                onClick = {
                                    haptics.select()
                                    selectedTab = CyberLabTab.PROFILE
                                },
                                icon = {
                                    Icon(
                                        if (selectedTab == CyberLabTab.PROFILE) Icons.Filled.Person else Icons.Outlined.Person,
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_profile)) }
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        when (selectedTab) {
                            CyberLabTab.WORKSPACE -> WorkspaceScreen(
                                viewModel = viewModel,
                                onVoiceMicClick = triggerVoiceMic,
                                modifier = Modifier.fillMaxSize()
                            )
                            CyberLabTab.MUSIC -> MusicStudioScreen(
                                viewModel = viewModel,
                                onVoiceMicClick = triggerVoiceMic,
                                modifier = Modifier.fillMaxSize()
                            )
                        CyberLabTab.ANALYTICS -> {
                            if (biometricState.isAccessGranted) {
                                ActivityAnalyticsScreen(
                                    viewModel = viewModel,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                BiometricVaultGate(
                                    sectionKey = "analytics",
                                    sectionTitle = "Activity Telemetry & Logs",
                                    sectionDescription = "Verify with fingerprint or face unlock to view your activity logs, analytics charts, and CSV exports.",
                                    biometricState = biometricState,
                                    onRequestBiometricPrompt = { activity ->
                                        viewModel.requestBiometricUnlock(
                                            activity = activity,
                                            sectionLabel = "Activity Telemetry & Logs"
                                        )
                                    },
                                    onOpenEnrollmentSettings = {
                                        viewModel.buildBiometricEnrollmentIntent()?.let { enrollIntent ->
                                            viewModel.suppressNextBackgroundLock()
                                            context.startActivity(enrollIntent)
                                        }
                                    },
                                    onAcknowledgeUnenrolledSession = {
                                        viewModel.acknowledgeUnenrolledSessionUnlock()
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        CyberLabTab.PROFILE -> {
                            if (biometricState.isProfileAccessGranted) {
                                ProfileAuthScreen(
                                    viewModel = viewModel,
                                    onSignedOut = onSignedOut,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                BiometricVaultGate(
                                    sectionKey = "profile",
                                    sectionTitle = "Profile Settings Vault",
                                    sectionDescription = "Fingerprint or facial recognition is required to access your profile settings, security preferences, and account credentials.",
                                    biometricState = biometricState,
                                    isSectionUnlocked = biometricState.isProfileSettingsUnlocked,
                                    onRequestBiometricPrompt = { activity ->
                                        viewModel.requestBiometricUnlock(
                                            activity = activity,
                                            sectionLabel = "Profile Settings",
                                            forProfileSettings = true
                                        )
                                    },
                                    onOpenEnrollmentSettings = {
                                        viewModel.buildBiometricEnrollmentIntent()?.let { enrollIntent ->
                                            viewModel.suppressNextBackgroundLock()
                                            context.startActivity(enrollIntent)
                                        }
                                    },
                                    onAcknowledgeUnenrolledSession = {
                                        viewModel.acknowledgeUnenrolledSessionUnlock(forProfileSettings = true)
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        }

                        VoiceCommandHudBanner(
                            voiceState = if (micPermissionErrorBanner != null) {
                                voiceState.copy(errorMessage = micPermissionErrorBanner)
                            } else {
                                voiceState
                            },
                            statusBanner = voiceStatusBanner,
                            onQuickVoiceCommand = { phrase ->
                                micPermissionErrorBanner = null
                                speechController.simulateSpokenCommand(phrase)
                            },
                            onDismiss = {
                                micPermissionErrorBanner = null
                                speechController.clearBanner()
                                viewModel.clearVoiceBanner()
                            },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}
