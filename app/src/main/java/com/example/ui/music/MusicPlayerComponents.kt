package com.example.ui.music

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CachedAiContentItem
import com.example.data.model.MusicTrack
import com.example.ui.haptics.CyberLabHaptics
import com.example.ui.haptics.rememberCyberLabHaptics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ActiveSynthPlayerCard(
    track: MusicTrack,
    isPlaying: Boolean,
    waveformBars: List<Float>,
    bpmValue: Float,
    cachedAtEpochMs: Long?,
    onBpmChange: (Float) -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onSave: () -> Unit,
    onExportWav: () -> Unit,
    haptics: CyberLabHaptics = rememberCyberLabHaptics()
) {
    val cachedTimeLabel = remember(cachedAtEpochMs) {
        cachedAtEpochMs?.let {
            SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(it))
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (cachedTimeLabel != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.testTag("active_synth_room_cache_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Served from Room Offline AI Cache • $cachedTimeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${track.category} • ${track.mood} • ${track.keySignature} • ${track.instrumentPreset}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(
                    onClick = {
                        haptics.tap()
                        if (isPlaying) onStop() else onPlay()
                    },
                    modifier = Modifier.testTag("synth_play_stop_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Stop playback" else "Play track"
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPlaying) "Stop" else "Play")
                }
            }

            if (track.linerNotes.isNotBlank()) {
                Text(
                    text = track.linerNotes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Live Waveform Visualizer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.shapes.small
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                waveformBars.forEach { amplitude ->
                    val animHeight by animateFloatAsState(targetValue = amplitude, label = "waveBar")
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height((38f * animHeight).dp.coerceAtLeast(4.dp))
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (isPlaying) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            )
                    )
                }
            }

            Column {
                Text(
                    text = "Tempo: ${bpmValue.roundToInt()} BPM",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = bpmValue,
                    onValueChange = onBpmChange,
                    valueRange = 60f..180f,
                    modifier = Modifier.testTag("bpm_slider")
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        haptics.confirm()
                        onSave()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_track_button")
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save to Profile")
                }
                OutlinedButton(
                    onClick = {
                        haptics.confirm()
                        onExportWav()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_wav_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export WAV")
                }
            }
        }
    }
}

@Composable
internal fun CachedAiMusicCard(
    item: CachedAiContentItem,
    isPlaying: Boolean,
    onLoadAndPlay: () -> Unit,
    onDelete: () -> Unit,
    haptics: CyberLabHaptics = rememberCyberLabHaptics()
) {
    val track = item.musicTrack ?: return
    val timeLabel = remember(item.cachedAtEpochMs) {
        SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(item.cachedAtEpochMs))
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                MaterialTheme.shapes.medium
            )
            .clickable {
                haptics.select()
                onLoadAndPlay()
            }
            .testTag("cached_ai_music_card")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(
                onClick = {
                    haptics.select()
                    onLoadAndPlay()
                },
                modifier = Modifier.testTag("play_cached_ai_music_button")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Stop cached AI composition" else "Play cached AI composition",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${track.category} • ${track.bpm} BPM • ${track.instrumentPreset}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Prompt: \"${item.promptOrQuery}\" • Cached $timeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    haptics.reject()
                    onDelete()
                },
                modifier = Modifier.testTag("delete_cached_ai_music_button")
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Remove from AI cache",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
