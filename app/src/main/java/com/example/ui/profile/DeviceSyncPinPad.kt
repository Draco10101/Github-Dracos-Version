package com.example.ui.profile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.SyncPinDialogMode
import com.example.ui.haptics.CyberLabHaptics
import com.example.ui.haptics.rememberCyberLabHaptics
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun DeviceSyncTopologyCanvas(
    isOnline: Boolean,
    hasSyncPin: Boolean,
    isPinUnlocked: Boolean,
    googleEnabled: Boolean,
    whatsappEnabled: Boolean,
    facebookEnabled: Boolean,
    githubEnabled: Boolean,
    powerUsersEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outline
    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface

    val infiniteTransition = rememberInfiniteTransition(label = "sync_topology_pulse")
    val pulseProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_progress"
    )

    val nodes = listOf(
        Triple("Device", true, secondaryColor),
        Triple("Google", googleEnabled, primaryColor),
        Triple("WhatsApp", whatsappEnabled, Color(0xFF25D366)),
        Triple("Facebook", facebookEnabled, Color(0xFF3B82F6)),
        Triple("GitHub", githubEnabled, Color(0xFFA855F7))
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(
                Brush.linearGradient(
                    listOf(
                        surfaceColor.copy(alpha = 0.5f),
                        primaryColor.copy(alpha = 0.08f)
                    )
                )
            )
            .border(
                1.dp,
                outlineColor.copy(alpha = 0.4f),
                MaterialTheme.shapes.medium
            )
            .padding(12.dp)
            .testTag("device_sync_topology_graph"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (!hasSyncPin || isPinUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (hasSyncPin && !isPinUnlocked) tertiaryColor else secondaryColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (hasSyncPin) {
                        if (isPinUnlocked) "PIN Shield Verified" else "PIN Shield Locked"
                    } else {
                        "Graphical Sync Map"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = onSurface
                )
            }
            Surface(
                color = if (powerUsersEnabled) primaryColor.copy(alpha = 0.16f) else secondaryColor.copy(alpha = 0.16f),
                shape = MaterialTheme.shapes.extraSmall
            ) {
                Text(
                    text = if (powerUsersEnabled) "Power Users ON" else "Clean Sync View",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (powerUsersEnabled) primaryColor else secondaryColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radiusX = (size.width * 0.36f).coerceAtLeast(60f)
                val radiusY = (size.height * 0.36f).coerceAtLeast(32f)
                val anglesDeg = listOf(-90.0, -18.0, 48.0, 132.0, 198.0)

                nodes.forEachIndexed { index, (_, enabled, nodeColor) ->
                    val rad = Math.toRadians(anglesDeg[index])
                    val target = Offset(
                        x = center.x + (cos(rad) * radiusX).toFloat(),
                        y = center.y + (sin(rad) * radiusY).toFloat()
                    )
                    val activeLineColor = if (enabled && isOnline) nodeColor else outlineColor.copy(alpha = 0.35f)
                    drawLine(
                        color = activeLineColor.copy(alpha = if (enabled) 0.7f else 0.3f),
                        start = center,
                        end = target,
                        strokeWidth = if (enabled) 3f else 2f,
                        pathEffect = if (enabled && isOnline) null else PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                    if (enabled && isOnline) {
                        val packetPos = Offset(
                            x = center.x + (target.x - center.x) * pulseProgress,
                            y = center.y + (target.y - center.y) * pulseProgress
                        )
                        drawCircle(
                            color = nodeColor,
                            radius = 4.5f,
                            center = packetPos
                        )
                    }
                    drawCircle(
                        color = if (enabled) nodeColor.copy(alpha = 0.22f) else surfaceColor,
                        radius = 16f,
                        center = target
                    )
                    drawCircle(
                        color = if (enabled) nodeColor else outlineColor.copy(alpha = 0.5f),
                        radius = 16f,
                        center = target,
                        style = Stroke(width = 2.5f)
                    )
                    drawCircle(
                        color = if (enabled) nodeColor else outlineColor.copy(alpha = 0.5f),
                        radius = 6f,
                        center = target
                    )
                }

                val coreColor = when {
                    hasSyncPin && !isPinUnlocked -> tertiaryColor
                    isOnline -> primaryColor
                    else -> outlineColor
                }
                drawCircle(
                    color = coreColor.copy(alpha = 0.16f + 0.12f * (1f - pulseProgress)),
                    radius = 24f + 6f * pulseProgress,
                    center = center
                )
                drawCircle(
                    color = coreColor,
                    radius = 18f,
                    center = center
                )
            }
            Icon(
                imageVector = Icons.Default.Pin,
                contentDescription = "User PIN Core",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()
        ) {
            nodes.forEach { (label, enabled, color) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (enabled) color else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DeviceSyncPinPadDialog(
    mode: SyncPinDialogMode,
    errorMessage: String?,
    onSubmitPin: (String) -> Unit,
    onDismiss: () -> Unit,
    haptics: CyberLabHaptics = rememberCyberLabHaptics()
) {
    var digits by remember(mode) { mutableStateOf("") }

    val (title, subtitle) = when (mode) {
        SyncPinDialogMode.SET_PIN ->
            "Set 4-Digit Sync PIN" to "Protect connected devices & account sync actions with a graphical PIN"
        SyncPinDialogMode.VERIFY_TO_UNLOCK ->
            "Unlock Device Sync Hub" to "Enter your 4-digit Sync PIN to manage synced devices & accounts"
        SyncPinDialogMode.VERIFY_FOR_FIRMWARE_SYNC ->
            "Authorize Device Sync" to "Enter your 4-digit PIN to sync device status with the server"
        SyncPinDialogMode.VERIFY_TO_CLEAR ->
            "Remove Sync PIN" to "Confirm your current 4-digit PIN before disabling PIN protection"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Pin,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("device_sync_pin_dialog")
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                // Graphical 4-dot PIN indicator
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(4) { index ->
                        val filled = index < digits.length
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                !errorMessage.isNullOrBlank() -> MaterialTheme.colorScheme.error
                                filled -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            },
                            label = "pin_dot_color_$index"
                        )
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) dotColor else Color.Transparent
                                )
                                .border(2.dp, dotColor, CircleShape)
                                .testTag("pin_dot_$index")
                        )
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                }

                val onDigitPress: (String) -> Unit = { d ->
                    if (digits.length < 4) {
                        haptics.tap()
                        val updated = digits + d
                        digits = updated
                        if (updated.length == 4) {
                            haptics.confirm()
                            onSubmitPin(updated)
                            digits = ""
                        }
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9")
                    )
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { digit ->
                                PinKeypadButton(
                                    label = digit,
                                    onClick = { onDigitPress(digit) },
                                    modifier = Modifier.testTag("pin_key_$digit")
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        PinActionButton(
                            label = "CLR",
                            onClick = {
                                haptics.tap()
                                digits = ""
                            },
                            modifier = Modifier.testTag("pin_key_clear")
                        )
                        PinKeypadButton(
                            label = "0",
                            onClick = { onDigitPress("0") },
                            modifier = Modifier.testTag("pin_key_0")
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                .clickable(role = Role.Button) {
                                    haptics.tap()
                                    if (digits.isNotEmpty()) {
                                        digits = digits.dropLast(1)
                                    }
                                }
                                .testTag("pin_key_backspace")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Backspace PIN digit",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("pin_dialog_cancel_button")
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun PinKeypadButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PinActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
