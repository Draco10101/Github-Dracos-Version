package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.security.BiometricLockState
import com.example.security.BiometricReadiness
import com.example.security.CyberLabBiometricManager
import com.example.security.GooglePasskeyManager
import com.example.ui.profile.ProfileAvatarSection
import com.example.ui.profile.SecuritySettingsCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CyberLabSecuritySettingsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `GooglePasskeyManager builds valid WebAuthn create and get request JSON`() {
        val createJson = JSONObject(
            GooglePasskeyManager.buildCreatePasskeyRequestJson(
                userId = "uid-12345",
                email = "operator@cyberlab.dev",
                displayName = "CyberLab Operator"
            )
        )
        assertTrue(createJson.getString("challenge").isNotBlank())
        assertEquals(
            GooglePasskeyManager.DEFAULT_RP_ID,
            createJson.getJSONObject("rp").getString("id")
        )
        val userObj = createJson.getJSONObject("user")
        assertEquals("operator@cyberlab.dev", userObj.getString("name"))
        assertEquals("CyberLab Operator", userObj.getString("displayName"))
        assertEquals(2, createJson.getJSONArray("pubKeyCredParams").length())
        assertEquals(
            "required",
            createJson.getJSONObject("authenticatorSelection").getString("userVerification")
        )

        val getJson = JSONObject(GooglePasskeyManager.buildGetPasskeyRequestJson())
        assertTrue(getJson.getString("challenge").isNotBlank())
        assertEquals(GooglePasskeyManager.DEFAULT_RP_ID, getJson.getString("rpId"))
        assertEquals("required", getJson.getString("userVerification"))
    }

    @Test
    fun `CyberLabBiometricManager persists passkey settings and device auth for security edits`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = CyberLabBiometricManager(context)
        val userId = "sec-user-${System.nanoTime()}"

        val defaults = manager.observePreferences(userId).first()
        assertFalse(defaults.passkeysAuthEnabled)
        assertEquals(null, defaults.passkeyCredentialId)
        assertTrue(defaults.requireDeviceAuthForSecurityEdits)

        manager.setPasskeysAuthEnabled(userId, true, credentialId = "cred_abc_123")
        manager.setRequireDeviceAuthForSecurityEdits(userId, false)

        val updated = manager.observePreferences(userId).first()
        assertTrue(updated.passkeysAuthEnabled)
        assertEquals("cred_abc_123", updated.passkeyCredentialId)
        assertFalse(updated.requireDeviceAuthForSecurityEdits)
    }

    @Test
    fun `SecuritySettingsCard renders offline toggle, Google Passkeys, and device auth guard`() {
        var offlineToggled: Boolean? = null
        var passkeyToggled: Boolean? = null
        var deviceAuthToggled: Boolean? = null
        var profileBiometricToggled: Boolean? = null
        var passkeyCreateClicked = false

        val state = BiometricLockState(
            readiness = BiometricReadiness.BIOMETRIC_READY,
            biometricLockEnabled = true,
            lockOnBackground = true,
            requireBiometricForProfileSettings = true,
            passkeysAuthEnabled = true,
            passkeyCredentialId = "passkey_998877",
            requireDeviceAuthForSecurityEdits = true,
            isUnlocked = true,
            isProfileSettingsUnlocked = true
        )

        composeRule.setContent {
            MaterialTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SecuritySettingsCard(
                        biometricState = state,
                        manualOfflineMode = false,
                        hasSystemNetwork = true,
                        isPasskeyCreationInFlight = false,
                        onToggleManualOfflineMode = { offlineToggled = it },
                        onTogglePasskeysAuth = { passkeyToggled = it },
                        onCreateGooglePasskey = { passkeyCreateClicked = true },
                        onToggleDeviceAuthForSecurityEdits = { deviceAuthToggled = it },
                        onToggleBiometricLock = {},
                        onToggleRequireBiometricForProfileSettings = { profileBiometricToggled = it },
                        onToggleLockOnBackground = {},
                        onLockVaultNow = {},
                        onOpenBiometricEnrollment = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("manual_offline_mode_toggle").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("security_passkeys_toggle").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("security_device_auth_edits_toggle").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("biometric_profile_settings_toggle").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("create_google_passkey_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("passkey_credential_badge").performScrollTo().assertIsDisplayed()

        assertEquals(true, offlineToggled)
        assertEquals(false, passkeyToggled)
        assertEquals(false, deviceAuthToggled)
        assertEquals(false, profileBiometricToggled)
        assertTrue(passkeyCreateClicked)
    }

    @Test
    fun `ProfileAvatarSection shows placeholder when unset and Room badge with Remove when avatarUri exists`() {
        var removedCalled = false

        composeRule.setContent {
            MaterialTheme {
                ProfileAvatarSection(
                    avatarUri = "content://com.aistudio.cyberlab.drxkpq.fileprovider/profile_avatars/test.jpg",
                    displayName = "Ada Lovelace",
                    email = "ada@cyberlab.dev",
                    onBeforeExternalFlow = {},
                    onAvatarCaptured = {},
                    onRemoveAvatar = { removedCalled = true },
                    onSignOut = {}
                )
            }
        }

        composeRule.onNodeWithTag("profile_avatar_section").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_avatar_room_uri_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("take_avatar_photo_button").assertIsDisplayed()
        composeRule.onNodeWithTag("remove_avatar_photo_button").assertIsDisplayed().performClick()

        assertTrue(removedCalled)
    }

    @Test
    fun `DeviceIdentityStore and OfflineModeStore maintain persistent device ID and always-online policy`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val firstId = com.example.data.local.DeviceIdentityStore.getOrCreateDeviceId(context)
        val secondId = com.example.data.local.DeviceIdentityStore.getOrCreateDeviceId(context)
        assertEquals(firstId, secondId)
        assertTrue(firstId.startsWith("dev_"))

        val snapshot = com.example.data.local.DeviceIdentityStore.captureFirmwareSnapshot(context)
        assertEquals(firstId, snapshot.deviceId)
        assertTrue(snapshot.sdkInt >= 21L)
        assertTrue(snapshot.firmwareBuild.isNotBlank())

        val userId = "always-online-${System.nanoTime()}"
        // Defaults to always-online on setup for registered devices
        assertTrue(com.example.data.local.OfflineModeStore.isAlwaysOnlineAccountServer(context, userId))

        // Enabling manual offline mode pauses always-online server sync
        com.example.data.local.OfflineModeStore.setManualOfflineMode(context, userId, true)
        assertFalse(com.example.data.local.OfflineModeStore.isAlwaysOnlineAccountServer(context, userId))

        // Re-enabling always-online clears manual offline mode
        com.example.data.local.OfflineModeStore.setAlwaysOnlineAccountServer(context, userId, true)
        assertTrue(com.example.data.local.OfflineModeStore.isAlwaysOnlineAccountServer(context, userId))
        assertFalse(com.example.data.local.OfflineModeStore.isManualOfflineMode(context, userId))
    }

    @Test
    fun `DeviceFirmwareSyncCard renders registered devices, firmware details, and handles actions`() {
        var toggleState: Boolean? = null
        var syncClicked = false
        var removedDeviceId: String? = null

        val currentDevice = com.example.data.model.RegisteredDevice(
            id = "dev_primary",
            userId = "uid-1",
            deviceName = "Google Pixel 9 Pro",
            manufacturer = "Google",
            model = "Pixel 9 Pro",
            osVersion = "Android 16",
            sdkInt = 36L,
            securityPatch = "2026-12-01",
            firmwareBuild = "BP2A.261201.001",
            appVersion = "1.0",
            syncStatus = "ONLINE_SYNCED",
            alwaysOnlineEnabled = true,
            biometricProtected = true,
            passkeysReady = true
        )
        val secondaryDevice = currentDevice.copy(
            id = "dev_tablet_2",
            deviceName = "Pixel Tablet",
            model = "Pixel Tablet"
        )

        composeRule.setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    com.example.ui.profile.DeviceFirmwareSyncCard(
                        alwaysOnlineEnabled = true,
                        isOnline = true,
                        hasSystemNetwork = true,
                        currentDeviceId = "dev_primary",
                        currentFirmwareSummary = "Android 16 (SDK 36) • BP2A.261201.001",
                        devicesState = com.example.data.model.UiState.Success(listOf(currentDevice, secondaryDevice)),
                        isSyncInFlight = false,
                        onToggleAlwaysOnlineServer = { toggleState = it },
                        onSyncFirmwareNow = { syncClicked = true },
                        onRemoveDevice = { removedDeviceId = it }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("registered_devices_server_card").assertIsDisplayed()
        composeRule.onNodeWithTag("always_online_server_status_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("registered_device_card_dev_primary").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("current_device_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("registered_device_card_dev_tablet_2").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("always_online_account_server_toggle").performScrollTo().performClick()
        composeRule.onNodeWithTag("sync_device_firmware_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("remove_registered_device_dev_tablet_2").performScrollTo().performClick()

        assertEquals(false, toggleState)
        assertTrue(syncClicked)
        assertEquals("dev_tablet_2", removedDeviceId)
    }
}

