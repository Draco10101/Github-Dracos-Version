package com.example.ui.profile

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.BiometricLockState
import com.example.security.BiometricReadiness
import com.example.ui.haptics.CyberLabHaptics
import com.example.ui.haptics.rememberCyberLabHaptics

@Composable
fun SecuritySettingsCard(
    biometricState: BiometricLockState,
    manualOfflineMode: Boolean,
    hasSystemNetwork: Boolean,
    isPasskeyCreationInFlight: Boolean,
    onToggleManualOfflineMode: (Boolean) -> Unit,
    onTogglePasskeysAuth: (Boolean) -> Unit,
    onCreateGooglePasskey: () -> Unit,
    onToggleDeviceAuthForSecurityEdits: (Boolean) -> Unit,
    onToggleBiometricLock: (Boolean) -> Unit,
    onToggleLockOnBackground: (Boolean) -> Unit,
    onLockVaultNow: () -> Unit,
    onOpenBiometricEnrollment: () -> Unit,
    modifier: Modifier = Modifier,
    haptics: CyberLabHaptics = rememberCyberLabHaptics(),
    onToggleRequireBiometricForProfileSettings: (Boolean) -> Unit = {}
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                MaterialTheme.shapes.medium
            )
            .testTag("biometric_security_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Fingerprint,
                    contentDescription = stringResource(R.string.biometric_vault_title),
                    tint = MaterialTheme.colorScheme.secondary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.biometric_vault_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val readinessText = when (biometricState.readiness) {
                        BiometricReadiness.BIOMETRIC_READY -> "Fingerprint & Face Unlock Active"
                        BiometricReadiness.DEVICE_CREDENTIAL_ONLY -> "Device Lock Credential Active"
                        BiometricReadiness.NOT_ENROLLED -> "No Biometrics or Screen Lock Enrolled"
                        BiometricReadiness.HARDWARE_UNAVAILABLE -> "Biometric Sensor Unavailable"
                    }
                    Text(
                        text = readinessText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (biometricState.isDeviceProtected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        }
                    )
                }
            }

            // Manual Offline Mode Control
            SecurityToggleRow(
                icon = {
                    Icon(
                        imageVector = Icons.Default.CloudOff,
                        contentDescription = null,
                        tint = if (manualOfflineMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                },
                title = stringResource(R.string.manual_offline_mode_title),
                subtitle = if (manualOfflineMode) {
                    "Paused (Offline Mode) • Cloud syncing & network requests disabled"
                } else {
                    "Connected (${if (hasSystemNetwork) "Online" else "No System Network"}) • Cloud sync enabled"
                },
                checked = manualOfflineMode,
                onCheckedChange = { enabled ->
                    haptics.tap()
                    onToggleManualOfflineMode(enabled)
                },
                switchTestTag = "manual_offline_mode_toggle"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Passkeys Auth with Google
            SecurityToggleRow(
                icon = {
                    Icon(
                        imageVector = Icons.Default.VpnKey,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                },
                title = stringResource(R.string.passkeys_auth_title),
                subtitle = "Enable passwordless WebAuthn passkeys via Google Credential Manager",
                checked = biometricState.passkeysAuthEnabled,
                onCheckedChange = { enabled ->
                    haptics.tap()
                    onTogglePasskeysAuth(enabled)
                },
                switchTestTag = "security_passkeys_toggle"
            )

            if (!biometricState.passkeyCredentialId.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("passkey_credential_badge")
                ) {
                    Text(
                        text = "Registered Passkey ID: ${biometricState.passkeyCredentialId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            FilledTonalButton(
                onClick = {
                    haptics.tap()
                    onCreateGooglePasskey()
                },
                enabled = !isPasskeyCreationInFlight,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_google_passkey_button")
            ) {
                if (isPasskeyCreationInFlight) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Creating Google Passkey...")
                } else {
                    Icon(
                        imageVector = Icons.Default.VpnKey,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.create_google_passkey))
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Require Device Auth for Account Security Modifications
            SecurityToggleRow(
                icon = {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                },
                title = stringResource(R.string.device_auth_security_edits_title),
                subtitle = "Prompt fingerprint, face unlock, or screen lock before modifying passkeys, vault lock, or revoking tokens",
                checked = biometricState.requireDeviceAuthForSecurityEdits,
                onCheckedChange = { required ->
                    haptics.tap()
                    onToggleDeviceAuthForSecurityEdits(required)
                },
                switchTestTag = "security_device_auth_edits_toggle"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Biometric Vault Lock
            SecurityToggleRow(
                icon = null,
                title = "Require Biometric Lock",
                subtitle = "Protect Profile, JWT keys, and Activity Logs with fingerprint or face unlock",
                checked = biometricState.biometricLockEnabled,
                onCheckedChange = { shouldEnable ->
                    haptics.tap()
                    onToggleBiometricLock(shouldEnable)
                },
                switchTestTag = "biometric_lock_toggle"
            )

            // Require Biometric Lock on Profile Settings Access
            SecurityToggleRow(
                icon = null,
                title = stringResource(R.string.biometric_profile_settings_title),
                subtitle = "Require fingerprint or facial recognition whenever accessing Profile Settings",
                checked = biometricState.requireBiometricForProfileSettings,
                onCheckedChange = { required ->
                    haptics.tap()
                    onToggleRequireBiometricForProfileSettings(required)
                },
                switchTestTag = "biometric_profile_settings_toggle"
            )

            // Auto-Lock on Background
            SecurityToggleRow(
                icon = null,
                title = "Auto-Lock on Background",
                subtitle = "Re-lock Profile & Activity Logs when leaving CyberLab",
                checked = biometricState.lockOnBackground,
                enabled = biometricState.biometricLockEnabled || biometricState.requireBiometricForProfileSettings,
                onCheckedChange = { enabled ->
                    haptics.tap()
                    onToggleLockOnBackground(enabled)
                },
                switchTestTag = "biometric_relock_background_toggle"
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if ((biometricState.biometricLockEnabled || biometricState.requireBiometricForProfileSettings) &&
                    biometricState.isDeviceProtected
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.reject()
                            onLockVaultNow()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lock_vault_now_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.biometric_lock_now_action))
                    }
                } else if (!biometricState.isDeviceProtected) {
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onOpenBiometricEnrollment()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_enroll_biometrics_button")
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.biometric_enroll_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityToggleRow(
    icon: (@Composable () -> Unit)?,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String,
    enabled: Boolean = true
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (icon != null) {
            icon()
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTestTag)
        )
    }
}
