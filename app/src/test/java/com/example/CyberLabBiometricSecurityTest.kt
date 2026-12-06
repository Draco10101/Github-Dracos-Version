package com.example

import android.app.KeyguardManager
import android.content.Context
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.example.security.BiometricLockState
import com.example.security.BiometricReadiness
import com.example.security.CyberLabBiometricManager
import com.example.ui.security.BiometricVaultGate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CyberLabBiometricSecurityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `BiometricLockState enforces lock until unlocked unless disabled`() {
        val locked = BiometricLockState(
            readiness = BiometricReadiness.BIOMETRIC_READY,
            biometricLockEnabled = true,
            isUnlocked = false
        )
        assertTrue(locked.isDeviceProtected)
        assertFalse(locked.isAccessGranted)
        assertFalse(locked.isProfileAccessGranted)

        // Unlocking Analytics vault does not automatically grant Profile Settings access
        val analyticsOnlyUnlocked = locked.copy(isUnlocked = true, isProfileSettingsUnlocked = false)
        assertTrue(analyticsOnlyUnlocked.isAccessGranted)
        assertFalse(analyticsOnlyUnlocked.isProfileAccessGranted)

        val profileUnlocked = analyticsOnlyUnlocked.copy(isProfileSettingsUnlocked = true)
        assertTrue(profileUnlocked.isProfileAccessGranted)

        val disabled = locked.copy(
            biometricLockEnabled = false,
            requireBiometricForProfileSettings = false,
            isUnlocked = false,
            isProfileSettingsUnlocked = false
        )
        assertTrue(disabled.isAccessGranted)
        assertTrue(disabled.isProfileAccessGranted)
    }

    @Test
    fun `CyberLabBiometricManager persists per-user lock and background preferences`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = CyberLabBiometricManager(context)
        val userId = "bio-user-${System.nanoTime()}"

        val defaults = manager.observePreferences(userId).first()
        assertTrue(defaults.biometricLockEnabled)
        assertTrue(defaults.lockOnBackground)
        assertTrue(defaults.requireBiometricForProfileSettings)

        manager.setBiometricLockEnabled(userId, false)
        manager.setLockOnBackground(userId, false)
        manager.setRequireBiometricForProfileSettings(userId, false)

        val updated = manager.observePreferences(userId).first()
        assertFalse(updated.biometricLockEnabled)
        assertFalse(updated.lockOnBackground)
        assertFalse(updated.requireBiometricForProfileSettings)
    }

    @Test
    fun `CyberLabBiometricManager detects biometric ready, Keyguard fallback, and enrollment intent`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val frameworkBiometricManager =
            context.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val manager = CyberLabBiometricManager(context)

        val shadowBiometric = Shadow.extract<ShadowBiometricManager>(frameworkBiometricManager)

        // With biometric sensor enabled (Robolectric default or explicitly set true)
        shadowBiometric.setCanAuthenticate(true)
        assertEquals(BiometricReadiness.BIOMETRIC_READY, manager.evaluateReadiness())

        // Without biometric authentication enrolled/available, falls back to device credential if secure
        shadowBiometric.setCanAuthenticate(false)
        shadowOf(keyguardManager).setIsDeviceSecure(true)
        assertEquals(BiometricReadiness.DEVICE_CREDENTIAL_ONLY, manager.evaluateReadiness())

        // When neither biometric nor screen lock is set
        shadowOf(keyguardManager).setIsDeviceSecure(false)
        val unenrolledReadiness = manager.evaluateReadiness()
        assertTrue(
            unenrolledReadiness == BiometricReadiness.NOT_ENROLLED ||
                unenrolledReadiness == BiometricReadiness.HARDWARE_UNAVAILABLE
        )

        val enrollIntent = manager.buildEnrollmentIntent()
        assertTrue(
            enrollIntent.action == Settings.ACTION_BIOMETRIC_ENROLL ||
                enrollIntent.action == Settings.ACTION_SECURITY_SETTINGS
        )
    }

    @Test
    fun `BiometricVaultGate shows fingerprint unlock prompt and error banner when enrolled`() {
        val state = BiometricLockState(
            readiness = BiometricReadiness.BIOMETRIC_READY,
            biometricLockEnabled = true,
            requireBiometricForProfileSettings = true,
            isUnlocked = true,
            isProfileSettingsUnlocked = false,
            authErrorMessage = "Verification canceled."
        )

        composeRule.setContent {
            MaterialTheme {
                BiometricVaultGate(
                    sectionKey = "profile",
                    sectionTitle = "Profile Settings Vault",
                    sectionDescription = "Fingerprint or facial recognition is required to access your profile settings.",
                    biometricState = state,
                    isSectionUnlocked = state.isProfileSettingsUnlocked,
                    onRequestBiometricPrompt = {},
                    onOpenEnrollmentSettings = {},
                    onAcknowledgeUnenrolledSession = {}
                )
            }
        }

        composeRule.onNodeWithTag("biometric_vault_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("biometric_unlock_button").assertIsDisplayed()
        composeRule.onNodeWithTag("biometric_error_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Fingerprint & Face Unlock Ready").assertIsDisplayed()
    }

    @Test
    fun `BiometricVaultGate shows enrollment setup and fallback when no lock is configured`() {
        val state = BiometricLockState(
            readiness = BiometricReadiness.NOT_ENROLLED,
            biometricLockEnabled = true,
            isUnlocked = false
        )

        composeRule.setContent {
            MaterialTheme {
                BiometricVaultGate(
                    sectionKey = "analytics",
                    sectionTitle = "Activity Telemetry & Logs",
                    sectionDescription = "Protected activity dashboard.",
                    biometricState = state,
                    onRequestBiometricPrompt = {},
                    onOpenEnrollmentSettings = {},
                    onAcknowledgeUnenrolledSession = {}
                )
            }
        }

        composeRule.onNodeWithTag("biometric_enroll_button").assertIsDisplayed()
        composeRule.onNodeWithTag("biometric_fallback_continue_button").assertIsDisplayed()
    }
}
