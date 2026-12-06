package com.example.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.biometricSecurityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cyberlab_biometric_prefs"
)

enum class BiometricReadiness {
    BIOMETRIC_READY,
    DEVICE_CREDENTIAL_ONLY,
    NOT_ENROLLED,
    HARDWARE_UNAVAILABLE
}

data class BiometricLockPreferences(
    val biometricLockEnabled: Boolean = true,
    val lockOnBackground: Boolean = true,
    val requireBiometricForProfileSettings: Boolean = true,
    val passkeysAuthEnabled: Boolean = false,
    val passkeyCredentialId: String? = null,
    val requireDeviceAuthForSecurityEdits: Boolean = true
)

data class BiometricLockState(
    val readiness: BiometricReadiness = BiometricReadiness.NOT_ENROLLED,
    val biometricLockEnabled: Boolean = true,
    val lockOnBackground: Boolean = true,
    val requireBiometricForProfileSettings: Boolean = true,
    val passkeysAuthEnabled: Boolean = false,
    val passkeyCredentialId: String? = null,
    val requireDeviceAuthForSecurityEdits: Boolean = true,
    val isUnlocked: Boolean = false,
    val isProfileSettingsUnlocked: Boolean = false,
    val lastUnlockedAtMs: Long? = null,
    val authErrorMessage: String? = null
) {
    val isDeviceProtected: Boolean
        get() = readiness == BiometricReadiness.BIOMETRIC_READY ||
            readiness == BiometricReadiness.DEVICE_CREDENTIAL_ONLY

    val isAccessGranted: Boolean
        get() = !biometricLockEnabled || isUnlocked

    val isProfileAccessGranted: Boolean
        get() = (!biometricLockEnabled && !requireBiometricForProfileSettings) || isProfileSettingsUnlocked
}

open class CyberLabBiometricManager(
    context: Context,
    private val readinessProvider: (() -> BiometricReadiness)? = null
) {
    private val appContext: Context = context.applicationContext

    open fun evaluateReadiness(): BiometricReadiness {
        readinessProvider?.let { return it() }

        val biometricManager = BiometricManager.from(appContext)
        val keyguardManager = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = keyguardManager?.isDeviceSecure == true
        val biometricAuthenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }

        return when (biometricManager.canAuthenticate(biometricAuthenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricReadiness.BIOMETRIC_READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                if (isDeviceSecure) {
                    BiometricReadiness.DEVICE_CREDENTIAL_ONLY
                } else {
                    BiometricReadiness.NOT_ENROLLED
                }
            }
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE,
            BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED,
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED,
            BiometricManager.BIOMETRIC_STATUS_UNKNOWN -> {
                if (isDeviceSecure) {
                    BiometricReadiness.DEVICE_CREDENTIAL_ONLY
                } else {
                    BiometricReadiness.HARDWARE_UNAVAILABLE
                }
            }
            else -> BiometricReadiness.HARDWARE_UNAVAILABLE
        }
    }

    open fun observePreferences(userId: String): Flow<BiometricLockPreferences> {
        val lockKey = lockEnabledKey(userId)
        val bgKey = lockOnBackgroundKey(userId)
        val profileGateKey = requireProfileBiometricKey(userId)
        val passkeysKey = passkeysEnabledKey(userId)
        val passkeyCredIdKey = passkeyCredIdKey(userId)
        val deviceAuthEditsKey = requireDeviceAuthEditsKey(userId)
        return appContext.biometricSecurityDataStore.data.map { prefs ->
            BiometricLockPreferences(
                biometricLockEnabled = prefs[lockKey] ?: true,
                lockOnBackground = prefs[bgKey] ?: true,
                requireBiometricForProfileSettings = prefs[profileGateKey] ?: true,
                passkeysAuthEnabled = prefs[passkeysKey] ?: false,
                passkeyCredentialId = prefs[passkeyCredIdKey],
                requireDeviceAuthForSecurityEdits = prefs[deviceAuthEditsKey] ?: true
            )
        }
    }

    open suspend fun setBiometricLockEnabled(userId: String, enabled: Boolean) {
        val lockKey = lockEnabledKey(userId)
        appContext.biometricSecurityDataStore.edit { prefs ->
            prefs[lockKey] = enabled
        }
    }

    open suspend fun setLockOnBackground(userId: String, enabled: Boolean) {
        val bgKey = lockOnBackgroundKey(userId)
        appContext.biometricSecurityDataStore.edit { prefs ->
            prefs[bgKey] = enabled
        }
    }

    open suspend fun setRequireBiometricForProfileSettings(userId: String, required: Boolean) {
        val profileGateKey = requireProfileBiometricKey(userId)
        appContext.biometricSecurityDataStore.edit { prefs ->
            prefs[profileGateKey] = required
        }
    }

    open suspend fun setPasskeysAuthEnabled(
        userId: String,
        enabled: Boolean,
        credentialId: String? = null
    ) {
        val passkeysKey = passkeysEnabledKey(userId)
        val credIdKey = passkeyCredIdKey(userId)
        appContext.biometricSecurityDataStore.edit { prefs ->
            prefs[passkeysKey] = enabled
            if (!credentialId.isNullOrBlank()) {
                prefs[credIdKey] = credentialId
            }
        }
    }

    open suspend fun setRequireDeviceAuthForSecurityEdits(userId: String, required: Boolean) {
        val key = requireDeviceAuthEditsKey(userId)
        appContext.biometricSecurityDataStore.edit { prefs ->
            prefs[key] = required
        }
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String = "CyberLab Security Vault",
        subtitle: String = "Verify your identity",
        description: String = "Use fingerprint, face unlock, or your device credential to access your profile settings and activity logs.",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    val friendlyMessage = when (errorCode) {
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED ->
                            "Verification canceled. Authenticate with fingerprint or face unlock to continue."
                        BiometricPrompt.ERROR_LOCKOUT,
                        BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                            "Biometric sensor temporarily locked after failed attempts. Try again or use device credential."
                        BiometricPrompt.ERROR_NO_BIOMETRICS,
                        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL ->
                            "No fingerprint, face unlock, or screen lock is configured on this device."
                        else -> errString.toString().ifBlank { "Biometric authentication failed." }
                    }
                    onError(friendlyMessage)
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    onError("Biometric not recognized. Please try again.")
                }
            }
        )

        val keyguardManager = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = keyguardManager?.isDeviceSecure == true

        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setDescription(description)
            .setConfirmationRequired(false)

        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (isDeviceSecure) {
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            } else {
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            }
        } else {
            if (isDeviceSecure) {
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            } else {
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            }
        }

        infoBuilder.setAllowedAuthenticators(authenticators)
        if (!isDeviceSecure) {
            infoBuilder.setNegativeButtonText("Cancel")
        }

        prompt.authenticate(infoBuilder.build())
    }

    fun buildEnrollmentIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val enrollIntent = Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(
                    Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            }
            if (enrollIntent.resolveActivity(appContext.packageManager) != null) {
                return enrollIntent
            }
        }
        return Intent(Settings.ACTION_SECURITY_SETTINGS)
    }

    private companion object {
        fun lockEnabledKey(userId: String) = booleanPreferencesKey("biometric_lock_enabled_$userId")
        fun lockOnBackgroundKey(userId: String) = booleanPreferencesKey("biometric_lock_on_bg_$userId")
        fun requireProfileBiometricKey(userId: String) = booleanPreferencesKey("biometric_profile_settings_$userId")
        fun passkeysEnabledKey(userId: String) = booleanPreferencesKey("passkeys_auth_enabled_$userId")
        fun passkeyCredIdKey(userId: String) = stringPreferencesKey("passkey_credential_id_$userId")
        fun requireDeviceAuthEditsKey(userId: String) = booleanPreferencesKey("device_auth_security_edits_$userId")
    }
}
