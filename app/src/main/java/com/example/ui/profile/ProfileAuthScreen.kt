package com.example.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.UiState
import com.example.ui.CyberLabViewModel
import com.example.ui.auth.signOut
import com.example.ui.haptics.rememberCyberLabHaptics
import com.example.ui.security.findFragmentActivity
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileAuthScreen(
    viewModel: CyberLabViewModel,
    onSignedOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val haptics = rememberCyberLabHaptics()

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val activitiesState by viewModel.activitiesState.collectAsStateWithLifecycle()
    val activeJwt by viewModel.activeJwtToken.collectAsStateWithLifecycle()
    val firebaseJwt by viewModel.firebaseJwtDecoded.collectAsStateWithLifecycle()
    val customJwt by viewModel.customJwtDecoded.collectAsStateWithLifecycle()
    val endpointLogs by viewModel.endpointLogs.collectAsStateWithLifecycle()
    val profileSaveMessage by viewModel.profileSaveMessage.collectAsStateWithLifecycle()
    val biometricState by viewModel.biometricState.collectAsStateWithLifecycle()
    val cacheStatus by viewModel.cacheStatus.collectAsStateWithLifecycle()
    val manualOfflineMode by viewModel.manualOfflineMode.collectAsStateWithLifecycle()
    val alwaysOnlineServerEnabled by viewModel.alwaysOnlineServerEnabled.collectAsStateWithLifecycle()
    val registeredDevicesState by viewModel.registeredDevicesState.collectAsStateWithLifecycle()
    val currentDeviceId by viewModel.currentDeviceId.collectAsStateWithLifecycle()
    val isFirmwareSyncInFlight by viewModel.isFirmwareSyncInFlight.collectAsStateWithLifecycle()
    val deviceSyncPrefs by viewModel.deviceSyncPrefs.collectAsStateWithLifecycle()
    val isSyncPinUnlocked by viewModel.isSyncPinUnlocked.collectAsStateWithLifecycle()
    val syncPinDialogMode by viewModel.syncPinDialogMode.collectAsStateWithLifecycle()
    val syncPinError by viewModel.syncPinError.collectAsStateWithLifecycle()
    val isGitHubSyncInFlight by viewModel.isGitHubSyncInFlight.collectAsStateWithLifecycle()
    val avatarUri by viewModel.avatarUri.collectAsStateWithLifecycle()
    val isPasskeyCreationInFlight by viewModel.isPasskeyCreationInFlight.collectAsStateWithLifecycle()
    val hasMoreActivities by viewModel.hasMoreActivities.collectAsStateWithLifecycle()
    val isLoadingMoreActivities by viewModel.isLoadingMoreActivities.collectAsStateWithLifecycle()
    val fragmentActivity = remember(context) { context.findFragmentActivity() }

    val profile = (profileState as? UiState.Success)?.data
    val currentUser = Firebase.auth.currentUser

    syncPinDialogMode?.let { activePinMode ->
        DeviceSyncPinPadDialog(
            mode = activePinMode,
            errorMessage = syncPinError,
            onSubmitPin = { pin -> viewModel.submitSyncPin(pin) },
            onDismiss = { viewModel.dismissSyncPinDialog() },
            haptics = haptics
        )
    }

    // JWT Endpoint Console form state
    var authTab by remember { mutableStateOf(0) } // 0 = Register, 1 = Login, 2 = Protected Profile
    var jwtUsername by remember { mutableStateOf(profile?.jwtUsername ?: "") }
    var jwtEmail by remember { mutableStateOf(currentUser?.email ?: "") }
    var jwtPassword by remember { mutableStateOf("") }

    // Preferences form state
    var displayName by remember(profile?.displayName) {
        mutableStateOf(profile?.displayName ?: currentUser?.displayName ?: "CyberLab Operator")
    }
    var preferredTheme by remember(profile?.preferredTheme) {
        mutableStateOf(profile?.preferredTheme ?: "CYBER_DARK")
    }
    var preferredLanguage by remember(profile?.preferredLanguage) {
        mutableStateOf(profile?.preferredLanguage ?: "Kotlin")
    }
    var defaultMusicStyle by remember(profile?.defaultMusicStyle) {
        mutableStateOf(profile?.defaultMusicStyle ?: "Synthwave")
    }
    var sidebarAutoFetch by remember(profile?.sidebarAutoFetch) {
        mutableStateOf(profile?.sidebarAutoFetch ?: true)
    }
    var immersiveWeb by remember(profile?.immersiveWeb) {
        mutableStateOf(profile?.immersiveWeb ?: false)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val resolvedName = profile?.displayName ?: currentUser?.displayName ?: "CyberLab Operator"
            val resolvedEmail = currentUser?.email ?: "Authenticated via Google"

            ProfileAvatarSection(
                avatarUri = avatarUri,
                displayName = resolvedName,
                email = resolvedEmail,
                onBeforeExternalFlow = { viewModel.suppressNextBackgroundLock() },
                onAvatarCaptured = { uriString -> viewModel.saveUserAvatarUri(uriString) },
                onRemoveAvatar = { viewModel.clearUserAvatarUri() },
                onSignOut = {
                    signOut(credentialManager, scope, onSignOutComplete = onSignedOut)
                },
                haptics = haptics
            )

            SecuritySettingsCard(
                biometricState = biometricState,
                manualOfflineMode = manualOfflineMode,
                hasSystemNetwork = cacheStatus.hasSystemNetwork,
                isPasskeyCreationInFlight = isPasskeyCreationInFlight,
                onToggleManualOfflineMode = { enabled ->
                    viewModel.setManualOfflineMode(enabled)
                },
                onTogglePasskeysAuth = { enabled ->
                    viewModel.requestTogglePasskeysAuth(fragmentActivity, enabled)
                },
                onCreateGooglePasskey = {
                    if (fragmentActivity != null) {
                        viewModel.createGooglePasskey(
                            activity = fragmentActivity,
                            email = resolvedEmail,
                            displayName = resolvedName
                        )
                    }
                },
                onToggleDeviceAuthForSecurityEdits = { required ->
                    viewModel.requestToggleDeviceAuthForSecurityEdits(fragmentActivity, required)
                },
                onToggleBiometricLock = { enabled ->
                    viewModel.requestToggleBiometricLock(fragmentActivity, enabled)
                },
                onToggleRequireBiometricForProfileSettings = { required ->
                    viewModel.requestToggleRequireBiometricForProfileSettings(fragmentActivity, required)
                },
                onToggleLockOnBackground = { enabled ->
                    viewModel.requestToggleLockOnBackground(fragmentActivity, enabled)
                },
                onLockVaultNow = { viewModel.lockBiometricVault() },
                onOpenBiometricEnrollment = {
                    viewModel.buildBiometricEnrollmentIntent()?.let { enrollIntent ->
                        viewModel.suppressNextBackgroundLock()
                        context.startActivity(enrollIntent)
                    }
                },
                haptics = haptics
            )

            DeviceFirmwareSyncCard(
                alwaysOnlineEnabled = alwaysOnlineServerEnabled,
                isOnline = cacheStatus.isOnline,
                hasSystemNetwork = cacheStatus.hasSystemNetwork,
                currentDeviceId = currentDeviceId,
                currentFirmwareSummary = cacheStatus.currentDeviceFirmwareSummary,
                devicesState = registeredDevicesState,
                isSyncInFlight = isFirmwareSyncInFlight,
                onToggleAlwaysOnlineServer = { enabled ->
                    viewModel.requestToggleAlwaysOnlineServer(fragmentActivity, enabled)
                },
                onSyncFirmwareNow = {
                    viewModel.requestSyncDeviceFirmwareWithPinCheck()
                },
                onRemoveDevice = { deviceId ->
                    viewModel.removeRegisteredDevice(fragmentActivity, deviceId)
                },
                haptics = haptics,
                syncPrefs = deviceSyncPrefs,
                isPinUnlocked = isSyncPinUnlocked,
                googleEmail = resolvedEmail,
                isGitHubSyncInFlight = isGitHubSyncInFlight,
                onOpenSetPinDialog = { viewModel.openSetSyncPinDialog() },
                onOpenVerifyPinDialog = { viewModel.openVerifySyncPinDialog() },
                onLockPinSession = { viewModel.lockSyncPinSession() },
                onClearSyncPin = { viewModel.requestClearSyncPin() },
                onToggleGoogleSync = { enabled -> viewModel.toggleGoogleSync(enabled) },
                onToggleWhatsAppSync = { enabled ->
                    viewModel.syncWhatsAppChannel(context, enabledOnlyToggle = enabled)
                },
                onTriggerWhatsAppBridge = {
                    viewModel.suppressNextBackgroundLock()
                    viewModel.syncWhatsAppChannel(context)
                },
                onToggleFacebookSync = { enabled ->
                    viewModel.syncFacebookChannel(context, enabledOnlyToggle = enabled)
                },
                onTriggerFacebookBridge = {
                    viewModel.suppressNextBackgroundLock()
                    viewModel.syncFacebookChannel(context)
                },
                onSyncGitHubAccount = { username ->
                    viewModel.syncGitHubChannel(username)
                },
                onDisconnectGitHub = { viewModel.disconnectGitHubChannel() },
                onTogglePowerUsersMode = { enabled ->
                    viewModel.setPowerUsersEnabled(enabled)
                }
            )

            // JWT Auth Endpoints Console — Shown only in Power Users Mode
            if (deviceSyncPrefs.powerUsersEnabled) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
                        .testTag("power_users_jwt_console_card")
                ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "JWT Auth & Protected Profile API",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (activeJwt != null) "HS256 Bearer Token Active" else "No Bearer Token Issued Yet",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activeJwt != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("Register", "Login", "Protected").forEachIndexed { idx, label ->
                            SegmentedButton(
                                selected = authTab == idx,
                                onClick = {
                                    haptics.select()
                                    authTab = idx
                                },
                                shape = SegmentedButtonDefaults.itemShape(idx, 3),
                                modifier = Modifier.testTag("jwt_tab_$idx")
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }

                    when (authTab) {
                        0 -> {
                            OutlinedTextField(
                                value = jwtUsername,
                                onValueChange = { jwtUsername = it },
                                label = { Text("Username") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("jwt_register_username")
                            )
                            OutlinedTextField(
                                value = jwtEmail,
                                onValueChange = { jwtEmail = it },
                                label = { Text("Email") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("jwt_register_email")
                            )
                            OutlinedTextField(
                                value = jwtPassword,
                                onValueChange = { jwtPassword = it },
                                label = { Text("Password (min 6 chars)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("jwt_register_password")
                            )
                            Button(
                                onClick = {
                                    haptics.confirm()
                                    viewModel.registerJwtAccount(jwtUsername, jwtEmail, jwtPassword)
                                },
                                modifier = Modifier.fillMaxWidth().testTag("jwt_register_submit")
                            ) {
                                Text("POST /api/auth/register")
                            }
                        }

                        1 -> {
                            OutlinedTextField(
                                value = jwtUsername.ifBlank { jwtEmail },
                                onValueChange = { jwtUsername = it },
                                label = { Text("Username or Email") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("jwt_login_identity")
                            )
                            OutlinedTextField(
                                value = jwtPassword,
                                onValueChange = { jwtPassword = it },
                                label = { Text("Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("jwt_login_password")
                            )
                            Button(
                                onClick = {
                                    haptics.confirm()
                                    viewModel.loginJwtAccount(jwtUsername.ifBlank { jwtEmail }, jwtPassword)
                                },
                                modifier = Modifier.fillMaxWidth().testTag("jwt_login_submit")
                            ) {
                                Text("POST /api/auth/login")
                            }
                        }

                        2 -> {
                            Text(
                                text = "Verifies HMAC-SHA256 signature & expiration before returning protected user preferences and project activity.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    haptics.tap()
                                    viewModel.callProtectedProfileEndpoint()
                                },
                                modifier = Modifier.fillMaxWidth().testTag("jwt_call_protected_profile")
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("GET /api/profile (Protected)")
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        haptics.tap()
                                        viewModel.tamperJwtTokenForTest()
                                    },
                                    modifier = Modifier.weight(1f).testTag("jwt_tamper_button")
                                ) {
                                    Text("Tamper Token")
                                }
                                OutlinedButton(
                                    onClick = {
                                        haptics.reject()
                                        viewModel.requestClearJwtTokenWithSecurityCheck(fragmentActivity)
                                    },
                                    modifier = Modifier.weight(1f).testTag("jwt_clear_button")
                                ) {
                                    Text("Clear Bearer")
                                }
                            }
                        }
                    }

                    // Active Token Claims Inspector
                    val tokenToShow = customJwt ?: firebaseJwt
                    if (tokenToShow != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), MaterialTheme.shapes.small)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (customJwt != null) "Decoded HS256 Access Token" else "Decoded Firebase RS256 ID Token",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    Text(
                                        text = tokenToShow.payloadJson,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }

                    // Latest Endpoint Response Console
                    endpointLogs.firstOrNull()?.let { latest ->
                        val isOk = latest.statusCode in 200..299
                        Surface(
                            color = if (isOk) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${latest.route} → ${latest.statusText}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isOk) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                )
                                Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    Text(
                                        text = latest.payloadJson,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            // Protected User Preferences Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Protected User Preferences",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("Display Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("pref_display_name")
                    )

                    Text("Theme Mode", style = MaterialTheme.typography.labelMedium)
                    val themes = listOf("CYBER_DARK" to "Dark", "CYBER_LIGHT" to "Light", "SYSTEM" to "System")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        themes.forEachIndexed { idx, (key, label) ->
                            SegmentedButton(
                                selected = preferredTheme == key,
                                onClick = { preferredTheme = key },
                                shape = SegmentedButtonDefaults.itemShape(idx, themes.size)
                            ) {
                                Text(label)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = preferredLanguage,
                            onValueChange = { preferredLanguage = it },
                            label = { Text("Docs Language") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = defaultMusicStyle,
                            onValueChange = { defaultMusicStyle = it },
                            label = { Text("Music Style") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Fetch Contextual Docs", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Sync docs sidebar automatically on file/route change",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = sidebarAutoFetch,
                            onCheckedChange = { sidebarAutoFetch = it }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Immersive CyberLab Web", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Maximize viewport for draco10101-cyberlab.ai.studio",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = immersiveWeb,
                            onCheckedChange = { immersiveWeb = it }
                        )
                    }

                    if (!profileSaveMessage.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = profileSaveMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            haptics.confirm()
                            viewModel.saveUserPreferences(
                                displayName = displayName,
                                preferredTheme = preferredTheme,
                                preferredLanguage = preferredLanguage,
                                defaultMusicStyle = defaultMusicStyle,
                                sidebarAutoFetch = sidebarAutoFetch,
                                immersiveWeb = immersiveWeb
                            )
                        },
                        modifier = Modifier.fillMaxWidth().testTag("save_preferences_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save Preferences to Profile")
                    }
                }
            }

            // Past Project Activity Timeline
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Past Project Activity",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    when (val acts = activitiesState) {
                        is UiState.Loading -> Text("Loading activity...", style = MaterialTheme.typography.bodySmall)
                        is UiState.Error -> Text(acts.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        is UiState.Success -> {
                            if (acts.data.isEmpty()) {
                                Text(
                                    text = "Your file edits, contextual doc fetches, music generations, and JWT auth events will appear here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                acts.data.take(15).forEachIndexed { idx, act ->
                                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = act.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = act.actionType,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (act.detail.isNotBlank()) {
                                            Text(
                                                text = act.detail,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                if (hasMoreActivities) {
                                    Spacer(Modifier.height(4.dp))
                                    OutlinedButton(
                                        onClick = {
                                            haptics.tap()
                                            viewModel.loadMoreActivities()
                                        },
                                        enabled = !isLoadingMoreActivities,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("profile_load_more_activities_button")
                                    ) {
                                        if (isLoadingMoreActivities) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("Loading older activity...")
                                        } else {
                                            Text("Load Older Activity")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
