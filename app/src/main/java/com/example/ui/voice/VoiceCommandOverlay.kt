package com.example.ui.voice

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.ui.haptics.CyberLabHaptics
import com.example.ui.haptics.rememberCyberLabHaptics
import com.example.voice.VoiceRecognizerUiState

@Composable
fun rememberVoiceMicTrigger(
    isListening: Boolean,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onPermissionDenied: () -> Unit,
    haptics: CyberLabHaptics = rememberCyberLabHaptics()
): () -> Unit {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            haptics.confirm()
            onStartListening()
        } else {
            haptics.reject()
            onPermissionDenied()
        }
    }

    return {
        if (isListening) {
            haptics.tap()
            onStopListening()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                haptics.confirm()
                onStartListening()
            } else {
                haptics.tap()
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}

@Composable
fun VoiceCommandFab(
    voiceState: VoiceRecognizerUiState,
    onClickMic: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pulseScale by animateFloatAsState(
        targetValue = if (voiceState.isListening) {
            1f + (voiceState.rmsLevelDb / 30f).coerceIn(0.05f, 0.25f)
        } else {
            1f
        },
        label = "voice_fab_scale"
    )

    FloatingActionButton(
        onClick = onClickMic,
        shape = CircleShape,
        containerColor = if (voiceState.isListening) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.primary
        },
        contentColor = if (voiceState.isListening) {
            MaterialTheme.colorScheme.onSecondary
        } else {
            MaterialTheme.colorScheme.onPrimary
        },
        modifier = modifier
            .scale(pulseScale)
            .testTag("voice_command_fab")
    ) {
        Icon(
            imageVector = when {
                voiceState.isListening -> Icons.Default.Stop
                else -> Icons.Default.Mic
            },
            contentDescription = if (voiceState.isListening) {
                "Stop voice recognition"
            } else {
                "Speak voice command"
            }
        )
    }
}

@Composable
fun VoiceCommandHudBanner(
    voiceState: VoiceRecognizerUiState,
    statusBanner: String?,
    onQuickVoiceCommand: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showHud = voiceState.isListening ||
        !statusBanner.isNullOrBlank() ||
        !voiceState.errorMessage.isNullOrBlank()

    AnimatedVisibility(visible = showHud, modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    if (!voiceState.errorMessage.isNullOrBlank()) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    },
                    MaterialTheme.shapes.medium
                )
                .testTag("voice_command_hud_banner")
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
                        imageVector = if (voiceState.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                        contentDescription = null,
                        tint = if (voiceState.isListening) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                voiceState.isListening -> "Listening via Android SpeechRecognizer..."
                                !voiceState.errorMessage.isNullOrBlank() -> "Voice Assistant"
                                else -> "Hands-Free Command Executed"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (!voiceState.errorMessage.isNullOrBlank()) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                        val body = when {
                            voiceState.isListening && voiceState.partialTranscript.isNotBlank() ->
                                "\"${voiceState.partialTranscript}\""
                            voiceState.isListening ->
                                "Try: \"Move right\", \"Move left\", \"Kill server\", \"Start server\", \"Bug lab\", or \"Open sidebar\""
                            !voiceState.errorMessage.isNullOrBlank() -> voiceState.errorMessage!!
                            !statusBanner.isNullOrBlank() -> statusBanner
                            else -> ""
                        }
                        if (body.isNotBlank()) {
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    if (!voiceState.isListening) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("voice_hud_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss voice banner",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (voiceState.isListening || !voiceState.errorMessage.isNullOrBlank()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            "Move right",
                            "Move left",
                            "Kill server",
                            "Start server",
                            "Bug lab",
                            "Open sidebar",
                            "Generate music synthwave"
                        ).forEach { phrase ->
                            AssistChip(
                                onClick = { onQuickVoiceCommand(phrase) },
                                label = { Text(phrase, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        }
    }
}
