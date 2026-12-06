package com.example.ui.profile

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DeviceSyncPreferences
import com.example.data.model.RegisteredDevice
import com.example.data.model.UiState
import com.example.ui.haptics.CyberLabHaptics
import com.example.ui.haptics.rememberCyberLabHaptics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceFirmwareSyncCard(
    alwaysOnlineEnabled: Boolean,
    isOnline: Boolean,
    hasSystemNetwork: Boolean,
    currentDeviceId: String,
    currentFirmwareSummary: String,
    devicesState: UiState<List<RegisteredDevice>>,
    isSyncInFlight: Boolean,
    onToggleAlwaysOnlineServer: (Boolean) -> Unit,
    onSyncFirmwareNow: () -> Unit,
    onRemoveDevice: (String) -> Unit,
    modifier: Modifier = Modifier,
    haptics: CyberLabHaptics = rememberCyberLabHaptics(),
    syncPrefs: DeviceSyncPreferences = DeviceSyncPreferences(),
    isPinUnlocked: Boolean = true,
    googleEmail: String = "",
    isGitHubSyncInFlight: Boolean = false,
    onOpenSetPinDialog: () -> Unit = {},
    onOpenVerifyPinDialog: () -> Unit = {},
    onLockPinSession: () -> Unit = {},
    onClearSyncPin: () -> Unit = {},
    onToggleGoogleSync: (Boolean) -> Unit = {},
    onToggleWhatsAppSync: (Boolean) -> Unit = {},
    onTriggerWhatsAppBridge: () -> Unit = {},
    onToggleFacebookSync: (Boolean) -> Unit = {},
    onTriggerFacebookBridge: () -> Unit = {},
    onSyncGitHubAccount: (String) -> Unit = {},
    onDisconnectGitHub: () -> Unit = {},
    onTogglePowerUsersMode: (Boolean) -> Unit = {}
) {
    var githubInput by remember(syncPrefs.githubUsername) {
        mutableStateOf(syncPrefs.githubUsername)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                MaterialTheme.shapes.medium
            )
            .testTag("registered_devices_server_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Always-Online Toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (alwaysOnlineEnabled && isOnline) {
                        Icons.Default.CloudDone
                    } else {
                        Icons.Default.CloudOff
                    },
                    contentDescription = stringResource(R.string.always_online_server_title),
                    tint = if (alwaysOnlineEnabled && isOnline) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.always_online_server_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when {
                            isSyncInFlight -> "Syncing registered devices with account server..."
                            alwaysOnlineEnabled && isOnline -> "Active • Registered devices stay continuously synced"
                            alwaysOnlineEnabled && !hasSystemNetwork -> "Standby • Queued until network returns"
                            else -> "Paused • Enable to keep registered devices always online"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (alwaysOnlineEnabled && isOnline) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                        modifier = Modifier.testTag("always_online_server_status_badge")
                    )
                }
                Switch(
                    checked = alwaysOnlineEnabled,
                    onCheckedChange = { enabled ->
                        haptics.tap()
                        onToggleAlwaysOnlineServer(enabled)
                    },
                    modifier = Modifier.testTag("always_online_account_server_toggle")
                )
            }

            // Graphical Topology Map + User PIN Shield Visualization
            DeviceSyncTopologyCanvas(
                isOnline = isOnline && alwaysOnlineEnabled,
                hasSyncPin = syncPrefs.hasSyncPin,
                isPinUnlocked = isPinUnlocked,
                googleEnabled = syncPrefs.googleSyncEnabled,
                whatsappEnabled = syncPrefs.whatsappSyncEnabled,
                facebookEnabled = syncPrefs.facebookSyncEnabled,
                githubEnabled = syncPrefs.githubSyncEnabled && syncPrefs.githubUsername.isNotBlank(),
                powerUsersEnabled = syncPrefs.powerUsersEnabled
            )

            // User PIN Graphical Protection Control Bar
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (syncPrefs.hasSyncPin && !isPinUnlocked) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        },
                        MaterialTheme.shapes.small
                    )
                    .testTag("device_sync_pin_panel")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = when {
                                !syncPrefs.hasSyncPin -> Icons.Default.Pin
                                isPinUnlocked -> Icons.Default.LockOpen
                                else -> Icons.Default.Lock
                            },
                            contentDescription = stringResource(R.string.device_sync_pin_title),
                            tint = if (syncPrefs.hasSyncPin && !isPinUnlocked) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.device_sync_pin_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = when {
                                    !syncPrefs.hasSyncPin -> "Set a 4-digit graphical PIN to guard device sync actions"
                                    isPinUnlocked -> "PIN active & verified for this session"
                                    else -> "Locked • Verify your 4-digit PIN before syncing devices"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!syncPrefs.hasSyncPin) {
                            FilledTonalButton(
                                onClick = {
                                    haptics.tap()
                                    onOpenSetPinDialog()
                                },
                                modifier = Modifier.testTag("open_set_sync_pin_button")
                            ) {
                                Icon(Icons.Default.Pin, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Set Sync PIN")
                            }
                        } else {
                            if (!isPinUnlocked) {
                                FilledTonalButton(
                                    onClick = {
                                        haptics.tap()
                                        onOpenVerifyPinDialog()
                                    },
                                    modifier = Modifier.testTag("verify_sync_pin_button")
                                ) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Unlock with PIN")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        haptics.tap()
                                        onLockPinSession()
                                    },
                                    modifier = Modifier.testTag("lock_sync_pin_button")
                                ) {
                                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Lock PIN")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    haptics.tap()
                                    onOpenSetPinDialog()
                                },
                                modifier = Modifier.testTag("open_set_sync_pin_button")
                            ) {
                                Text("Change PIN")
                            }
                            TextButton(
                                onClick = {
                                    haptics.reject()
                                    onClearSyncPin()
                                },
                                modifier = Modifier.testTag("clear_sync_pin_button")
                            ) {
                                Text("Remove PIN", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            // Show raw firmware string badge only if Power Users Mode is enabled
            if (syncPrefs.powerUsersEnabled && currentFirmwareSummary.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("power_user_firmware_summary_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Firmware Telemetry: $currentFirmwareSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            // Connected Ecosystem Sync (Google, WhatsApp, Facebook, GitHub)
            Text(
                text = stringResource(R.string.ecosystem_sync_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )

            EcosystemChannelRow(
                icon = Icons.Default.AccountCircle,
                title = "Google Account",
                subtitle = if (googleEmail.isNotBlank()) {
                    "Synced with $googleEmail"
                } else {
                    "Firebase Google identity & cloud backup"
                },
                checked = syncPrefs.googleSyncEnabled,
                onCheckedChange = {
                    haptics.tap()
                    onToggleGoogleSync(it)
                },
                switchTag = "sync_channel_google_toggle"
            )

            EcosystemChannelRow(
                icon = Icons.Default.Chat,
                title = "WhatsApp",
                subtitle = formatSyncSubtitle(
                    base = "Share device status & music updates to WhatsApp",
                    syncedAtMs = syncPrefs.whatsappLastSyncedMs
                ),
                checked = syncPrefs.whatsappSyncEnabled,
                onCheckedChange = {
                    haptics.tap()
                    onToggleWhatsAppSync(it)
                },
                switchTag = "sync_channel_whatsapp_toggle",
                actionLabel = "Sync Now",
                actionTag = "sync_whatsapp_share_button",
                onAction = {
                    haptics.confirm()
                    onTriggerWhatsAppBridge()
                }
            )

            EcosystemChannelRow(
                icon = Icons.Default.Public,
                title = "Facebook",
                subtitle = formatSyncSubtitle(
                    base = "Share connected CyberLab updates via Facebook",
                    syncedAtMs = syncPrefs.facebookLastSyncedMs
                ),
                checked = syncPrefs.facebookSyncEnabled,
                onCheckedChange = {
                    haptics.tap()
                    onToggleFacebookSync(it)
                },
                switchTag = "sync_channel_facebook_toggle",
                actionLabel = "Share Sync",
                actionTag = "sync_facebook_share_button",
                onAction = {
                    haptics.confirm()
                    onTriggerFacebookBridge()
                }
            )

            // GitHub Live Profile & Repo Sync
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Code,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GitHub",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (syncPrefs.githubSyncEnabled && syncPrefs.githubUsername.isNotBlank()) {
                                    "Synced @${syncPrefs.githubUsername} • ${syncPrefs.githubPublicRepos} public repos"
                                } else {
                                    "Link your GitHub handle without exposing compile tools"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (syncPrefs.githubSyncEnabled && syncPrefs.githubUsername.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    haptics.reject()
                                    onDisconnectGitHub()
                                },
                                modifier = Modifier.testTag("disconnect_github_button")
                            ) {
                                Text("Unlink")
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = githubInput,
                            onValueChange = { githubInput = it },
                            label = { Text("GitHub username") },
                            placeholder = { Text("octocat") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sync_github_username_input")
                        )
                        FilledTonalButton(
                            onClick = {
                                haptics.confirm()
                                onSyncGitHubAccount(githubInput)
                            },
                            enabled = !isGitHubSyncInFlight && githubInput.isNotBlank(),
                            modifier = Modifier.testTag("sync_github_button")
                        ) {
                            if (isGitHubSyncInFlight) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Sync")
                            }
                        }
                    }
                }
            }

            // Power Users Mode Toggle (Hides compile & raw developer tools when OFF)
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.power_users_mode_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (syncPrefs.powerUsersEnabled) {
                                "Developer compile workspace, JWT API console & raw firmware builds shown"
                            } else {
                                "Hidden by default • Enable to show Code Studio & JWT developer tools"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = syncPrefs.powerUsersEnabled,
                        onCheckedChange = { enabled ->
                            haptics.tap()
                            onTogglePowerUsersMode(enabled)
                        },
                        modifier = Modifier.testTag("power_users_mode_toggle")
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            Text(
                text = stringResource(R.string.registered_devices_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )

            when (devicesState) {
                is UiState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Checking registered devices on account server...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                is UiState.Error -> {
                    Text(
                        text = devicesState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                is UiState.Success -> {
                    val devices = devicesState.data
                    if (devices.isEmpty()) {
                        Text(
                            text = "No registered devices found yet. Tap Sync Device Firmware Now to register this device with your account server.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        devices.forEach { device ->
                            RegisteredDeviceRow(
                                device = device,
                                isCurrentDevice = device.id == currentDeviceId,
                                showDeveloperDetails = syncPrefs.powerUsersEnabled,
                                onRemove = {
                                    haptics.reject()
                                    onRemoveDevice(device.id)
                                }
                            )
                        }
                    }
                }
            }

            FilledTonalButton(
                onClick = {
                    haptics.confirm()
                    onSyncFirmwareNow()
                },
                enabled = !isSyncInFlight,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_device_firmware_button")
            ) {
                if (isSyncInFlight) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Syncing Devices & Account Server...")
                } else {
                    Icon(
                        imageVector = Icons.Default.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sync_device_firmware_action))
                }
            }
        }
    }
}

@Composable
private fun EcosystemChannelRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String,
    actionLabel: String? = null,
    actionTag: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (actionLabel != null && onAction != null && actionTag != null) {
                TextButton(
                    onClick = onAction,
                    modifier = Modifier.testTag(actionTag)
                ) {
                    Text(actionLabel)
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(switchTag)
            )
        }
    }
}

private fun formatSyncSubtitle(base: String, syncedAtMs: Long?): String {
    if (syncedAtMs == null) return base
    val formatted = SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(syncedAtMs))
    return "Last synced $formatted"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisteredDeviceRow(
    device: RegisteredDevice,
    isCurrentDevice: Boolean,
    showDeveloperDetails: Boolean,
    onRemove: () -> Unit
) {
    val updatedLabel = remember(device.updatedAt) {
        val ms = device.updatedAt?.toDate()?.time
        if (ms != null) {
            SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(ms))
        } else {
            "Pending"
        }
    }
    val syncLabel = when (device.syncStatus) {
        "ONLINE_SYNCED" -> "Synced"
        "FIRMWARE_PENDING" -> "Sync Pending"
        else -> "Offline Paused"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isCurrentDevice) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                },
                MaterialTheme.shapes.small
            )
            .testTag("registered_device_card_${device.id}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isCurrentDevice) Icons.Default.PhoneAndroid else Icons.Default.Devices,
                contentDescription = null,
                tint = if (isCurrentDevice) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isCurrentDevice) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall,
                            modifier = Modifier.testTag("current_device_badge")
                        ) {
                            Text(
                                text = "Registered",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (showDeveloperDetails) {
                    Text(
                        text = "${device.osVersion} (SDK ${device.sdkInt}) • Build ${device.firmwareBuild}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val patchPart = device.securityPatch.takeIf { it.isNotBlank() }?.let { "Patch $it • " } ?: ""
                    Text(
                        text = "${patchPart}v${device.appVersion} • $updatedLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "${device.osVersion} • $updatedLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DeviceStatusChip(
                        text = syncLabel,
                        isPositive = device.syncStatus == "ONLINE_SYNCED"
                    )
                    if (device.biometricProtected) {
                        DeviceStatusChip(text = "Biometric Vault", isPositive = true)
                    }
                    if (device.passkeysReady) {
                        DeviceStatusChip(text = "Passkey Ready", isPositive = true)
                    }
                }
            }
            if (!isCurrentDevice) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("remove_registered_device_${device.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Remove registered device ${device.deviceName}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceStatusChip(
    text: String,
    isPositive: Boolean
) {
    Surface(
        color = if (isPositive) {
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
        },
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (isPositive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
