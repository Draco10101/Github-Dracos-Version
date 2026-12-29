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
import com.example.data.local.DeviceSyncPreferences
import com.example.data.local.DeviceSyncPreferencesStore
import com.example.data.model.RegisteredDevice
import com.example.data.model.UiState
import com.example.ui.SyncPinDialogMode
import com.example.ui.profile.DeviceFirmwareSyncCard
import com.example.ui.profile.DeviceSyncPinPadDialog
import com.example.voice.CyberLabVoiceCommand
import com.example.voice.SidebarVoiceAction
import com.example.voice.VoiceCommandParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
class CyberLabVoiceAndSyncPinTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `VoiceCommandParser handles music generation and hands-free sidebar navigation`() {
        val genCmd = VoiceCommandParser.parse("Generate music cyberpunk bassline")
        assertTrue(genCmd is CyberLabVoiceCommand.GenerateMusic)
        assertEquals("Cyberpunk bassline", (genCmd as CyberLabVoiceCommand.GenerateMusic).prompt)
        assertEquals("SOUNDTRACK", genCmd.category)

        val jingleCmd = VoiceCommandParser.parse("make a jingle for cyberlab")
        assertTrue(jingleCmd is CyberLabVoiceCommand.GenerateMusic)
        assertEquals("JINGLE", (jingleCmd as CyberLabVoiceCommand.GenerateMusic).category)

        val stopCmd = VoiceCommandParser.parse("stop music")
        assertEquals(CyberLabVoiceCommand.PlaybackControl(play = false), stopCmd)

        val openSidebar = VoiceCommandParser.parse("open sidebar")
        assertEquals(
            CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.OPEN_SIDEBAR),
            openSidebar
        )

        val closeSidebar = VoiceCommandParser.parse("close sidebar")
        assertEquals(
            CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.CLOSE_SIDEBAR),
            closeSidebar
        )

        val showHistory = VoiceCommandParser.parse("show history")
        assertEquals(
            CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.SHOW_HISTORY),
            showHistory
        )

        val searchSidebar = VoiceCommandParser.parse("search docs for Room database")
        assertEquals(
            CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.SEARCH_DOCS, "Room database"),
            searchSidebar
        )

        val askSidebar = VoiceCommandParser.parse("ask what is passkey auth")
        assertEquals(
            CyberLabVoiceCommand.SidebarControl(SidebarVoiceAction.ASK_QUESTION, "what is passkey auth"),
            askSidebar
        )

        val navProfile = VoiceCommandParser.parse("open profile")
        assertEquals(CyberLabVoiceCommand.NavigateTab(CyberLabTab.PROFILE), navProfile)

        val openSync = VoiceCommandParser.parse("open device sync")
        assertEquals(CyberLabVoiceCommand.OpenDeviceSync, openSync)

        assertEquals(
            CyberLabVoiceCommand.MoveDirection(com.example.voice.NavigationDirection.RIGHT),
            VoiceCommandParser.parse("move right")
        )
        assertEquals(
            CyberLabVoiceCommand.MoveDirection(com.example.voice.NavigationDirection.LEFT),
            VoiceCommandParser.parse("move left")
        )
        assertEquals(
            CyberLabVoiceCommand.MoveDirection(com.example.voice.NavigationDirection.BACK),
            VoiceCommandParser.parse("go back")
        )
        assertEquals(
            CyberLabVoiceCommand.ServerControl(com.example.voice.ServerVoiceAction.KILL),
            VoiceCommandParser.parse("kill server")
        )
        assertEquals(
            CyberLabVoiceCommand.ServerControl(com.example.voice.ServerVoiceAction.START),
            VoiceCommandParser.parse("start server")
        )
        assertEquals(
            CyberLabVoiceCommand.ServerControl(com.example.voice.ServerVoiceAction.SYNC_NOW),
            VoiceCommandParser.parse("sync now")
        )
        assertEquals(
            CyberLabVoiceCommand.ServerControl(com.example.voice.ServerVoiceAction.STATUS),
            VoiceCommandParser.parse("server status")
        )
        assertEquals(
            CyberLabVoiceCommand.OpenDiagnosticsLab,
            VoiceCommandParser.parse("open bug lab")
        )
        assertEquals(
            CyberLabVoiceCommand.SwitchWorkspaceMode(com.example.voice.WorkspaceModeVoiceTarget.CODE_STUDIO),
            VoiceCommandParser.parse("switch to code studio")
        )
    }

    @Test
    fun `AppErrorRecorder redacts secrets and builds Markdown and JSON bug reports`() {
        com.example.data.diagnostics.AppErrorRecorder.clearAll()
        val ev = com.example.data.diagnostics.AppErrorRecorder.record(
            severity = com.example.data.diagnostics.ErrorSeverity.HIGH,
            source = com.example.data.diagnostics.ErrorSource.MANUAL_FINDING,
            title = "Auth header leak",
            detail = "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secret password=hunter2",
            targetPath = "/api/profile",
            category = "Auth/Security",
            reproSteps = "Call endpoint with verbose logging enabled."
        )
        assertFalse(ev.detail.contains("hunter2"))
        assertFalse(ev.detail.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(ev.detail.contains("[REDACTED]"))

        val md = com.example.data.diagnostics.AppErrorRecorder.buildMarkdownReport(
            events = listOf(ev),
            firmwareSummary = "Android 16",
            serverOnline = false,
            pendingSyncCount = 2
        )
        assertTrue(md.contains("STOPPED / OFFLINE"))
        assertTrue(md.contains("Auth header leak"))

        val json = com.example.data.diagnostics.AppErrorRecorder.buildJsonReport(
            events = listOf(ev),
            firmwareSummary = "Android 16",
            serverOnline = true,
            pendingSyncCount = 0
        )
        assertTrue(json.contains("\"findingsCount\": 1"))
        com.example.data.diagnostics.AppErrorRecorder.clearAll()
    }

    @Test
    fun `DeviceSyncPreferencesStore secures PIN hash, defaults Power Users off, and persists connected syncs`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val userId = "sync-pin-user-${System.nanoTime()}"

        val defaults = DeviceSyncPreferencesStore.get(context, userId)
        assertFalse(defaults.hasSyncPin)
        assertFalse(defaults.powerUsersEnabled)
        assertTrue(defaults.googleSyncEnabled)
        assertFalse(defaults.whatsappSyncEnabled)
        assertFalse(defaults.facebookSyncEnabled)
        assertFalse(defaults.githubSyncEnabled)

        DeviceSyncPreferencesStore.setSyncPin(context, userId, "4829")
        assertTrue(DeviceSyncPreferencesStore.get(context, userId).hasSyncPin)
        assertTrue(DeviceSyncPreferencesStore.verifySyncPin(context, userId, "4829"))
        assertFalse(DeviceSyncPreferencesStore.verifySyncPin(context, userId, "1111"))

        DeviceSyncPreferencesStore.setPowerUsersEnabled(context, userId, true)
        DeviceSyncPreferencesStore.setWhatsAppSync(context, userId, enabled = true, syncedAtMs = 123456L)
        DeviceSyncPreferencesStore.setFacebookSync(context, userId, enabled = true, syncedAtMs = 234567L)
        DeviceSyncPreferencesStore.setGitHubSync(
            context,
            userId,
            enabled = true,
            username = "octocat",
            publicRepos = 8,
            syncedAtMs = 345678L
        )

        val updated = DeviceSyncPreferencesStore.observe(context, userId).first()
        assertTrue(updated.powerUsersEnabled)
        assertTrue(updated.whatsappSyncEnabled)
        assertEquals(123456L, updated.whatsappLastSyncedMs)
        assertTrue(updated.facebookSyncEnabled)
        assertTrue(updated.githubSyncEnabled)
        assertEquals("octocat", updated.githubUsername)
        assertEquals(8, updated.githubPublicRepos)

        DeviceSyncPreferencesStore.clearSyncPin(context, userId)
        assertFalse(DeviceSyncPreferencesStore.get(context, userId).hasSyncPin)
    }

    @Test
    fun `DeviceSyncPinPadDialog submits 4-digit graphical keypad entry`() {
        var submittedPin: String? = null
        composeRule.setContent {
            MaterialTheme {
                DeviceSyncPinPadDialog(
                    mode = SyncPinDialogMode.SET_PIN,
                    errorMessage = null,
                    onSubmitPin = { submittedPin = it },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("device_sync_pin_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("pin_key_2").performClick()
        composeRule.onNodeWithTag("pin_key_5").performClick()
        composeRule.onNodeWithTag("pin_key_backspace").performClick()
        composeRule.onNodeWithTag("pin_key_7").performClick()
        composeRule.onNodeWithTag("pin_key_0").performClick()
        composeRule.onNodeWithTag("pin_key_9").performClick()

        assertEquals("2709", submittedPin)
    }

    @Test
    fun `DeviceFirmwareSyncCard displays graphical PIN, ecosystem channels, and hides dev firmware when Power Users is off`() {
        var powerUsersToggled: Boolean? = null
        var openPinClicked = false
        var whatsappClicked = false
        var facebookClicked = false

        val device = RegisteredDevice(
            id = "dev_main",
            userId = "uid-1",
            deviceName = "Pixel 9 Pro",
            manufacturer = "Google",
            model = "Pixel 9 Pro",
            osVersion = "Android 16",
            sdkInt = 36L,
            securityPatch = "2026-12-01",
            firmwareBuild = "BP2A.261201",
            appVersion = "1.0",
            syncStatus = "ONLINE_SYNCED"
        )

        composeRule.setContent {
            MaterialTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DeviceFirmwareSyncCard(
                        alwaysOnlineEnabled = true,
                        isOnline = true,
                        hasSystemNetwork = true,
                        currentDeviceId = "dev_main",
                        currentFirmwareSummary = "Android 16 (SDK 36) • BP2A.261201",
                        devicesState = UiState.Success(listOf(device)),
                        isSyncInFlight = false,
                        onToggleAlwaysOnlineServer = {},
                        onSyncFirmwareNow = {},
                        onRemoveDevice = {},
                        syncPrefs = DeviceSyncPreferences(
                            hasSyncPin = false,
                            powerUsersEnabled = false,
                            googleSyncEnabled = true,
                            whatsappSyncEnabled = false,
                            facebookSyncEnabled = false,
                            githubSyncEnabled = true,
                            githubUsername = "octocat",
                            githubPublicRepos = 8
                        ),
                        googleEmail = "operator@cyberlab.dev",
                        onOpenSetPinDialog = { openPinClicked = true },
                        onTriggerWhatsAppBridge = { whatsappClicked = true },
                        onTriggerFacebookBridge = { facebookClicked = true },
                        onTogglePowerUsersMode = { powerUsersToggled = it }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("device_sync_topology_graph").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("open_set_sync_pin_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("power_user_firmware_summary_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("sync_channel_google_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("sync_whatsapp_share_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("sync_facebook_share_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("sync_github_username_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("power_users_mode_toggle").performScrollTo().performClick()

        assertTrue(openPinClicked)
        assertTrue(whatsappClicked)
        assertTrue(facebookClicked)
        assertEquals(true, powerUsersToggled)
    }
}
