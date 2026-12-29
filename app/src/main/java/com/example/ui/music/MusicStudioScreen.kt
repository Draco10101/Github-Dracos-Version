package com.example.ui.music

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.UiState
import com.example.ui.CyberLabViewModel
import com.example.ui.haptics.rememberCyberLabHaptics
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MusicStudioScreen(
    viewModel: CyberLabViewModel,
    onVoiceMicClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberCyberLabHaptics()
    val composedState by viewModel.composedTrackState.collectAsStateWithLifecycle()
    val composedCachedAtMs by viewModel.composedTrackCachedAtMs.collectAsStateWithLifecycle()
    val playbackState by viewModel.synthPlaybackState.collectAsStateWithLifecycle()
    val savedTracksState by viewModel.tracksState.collectAsStateWithLifecycle()
    val hasMoreTracks by viewModel.hasMoreTracks.collectAsStateWithLifecycle()
    val isLoadingMoreTracks by viewModel.isLoadingMoreTracks.collectAsStateWithLifecycle()
    val cachedAiMusicItems by viewModel.cachedAiMusicItems.collectAsStateWithLifecycle()
    val cacheStatus by viewModel.cacheStatus.collectAsStateWithLifecycle()
    val actionMessage by viewModel.musicActionMessage.collectAsStateWithLifecycle()
    val profileState by viewModel.profileState.collectAsStateWithLifecycle()

    val defaultMood = (profileState as? UiState.Success)?.data?.defaultMusicStyle ?: "Synthwave"
    var selectedCategory by remember { mutableStateOf("SOUNDTRACK") }
    var promptText by remember { mutableStateOf("") }
    var moodHint by remember(defaultMood) { mutableStateOf(defaultMood) }
    var attachedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var bpmSlider by remember { mutableFloatStateOf(120f) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            attachedBitmap = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val src = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(src) { decoder, _, _ ->
                        decoder.isMutableRequired = false
                    }
                } else {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }
            }.getOrNull()
        }
    }

    val categories = listOf("SOUNDTRACK" to "Soundtrack", "JINGLE" to "Jingle", "BACKGROUND" to "Background")
    val moodPresets = listOf("Cyberpunk Synthwave", "Lo-Fi Coding Focus", "8-Bit Chiptune", "Ambient Space Lab", "Upbeat Product Jingle")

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
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Music Studio",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Compose soundtracks or speak \"Generate music ...\" hands-free",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onVoiceMicClick != null) {
                    IconButton(
                        onClick = {
                            haptics.tap()
                            onVoiceMicClick()
                        },
                        modifier = Modifier.testTag("music_voice_mic_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Generate music with voice command",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (!cacheStatus.isOnline) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f),
                            MaterialTheme.shapes.small
                        )
                        .testTag("music_offline_cache_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = "Offline mode active",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (cacheStatus.manualOfflineMode) {
                                    "Manual Offline Mode • Using Room AI Cache"
                                } else {
                                    "Device Offline • Serving Cached AI Content"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = "${cachedAiMusicItems.size} AI compositions & ${cacheStatus.cachedAiContentCount} total AI items available offline in Room.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Composer Card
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
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        categories.forEachIndexed { idx, (key, label) ->
                            SegmentedButton(
                                selected = selectedCategory == key,
                                onClick = {
                                    haptics.select()
                                    selectedCategory = key
                                },
                                shape = SegmentedButtonDefaults.itemShape(idx, categories.size),
                                modifier = Modifier.testTag("music_cat_$key")
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        label = { Text("Describe the music or vibe") },
                        placeholder = { Text("e.g. Neon midnight terminal synthwave with punchy bass") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("music_prompt_input")
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        moodPresets.forEach { preset ->
                            AssistChip(
                                onClick = {
                                    haptics.select()
                                    moodHint = preset
                                    if (promptText.isBlank()) {
                                        promptText = "$preset track for CyberLab"
                                    }
                                },
                                label = { Text(preset) }
                            )
                        }
                    }

                    // Reference Image Picker (Zero-permission Photo Picker)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                haptics.tap()
                                viewModel.suppressNextBackgroundLock()
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("pick_music_image_button")
                        ) {
                            Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (attachedBitmap == null) "Attach Image Mood" else "Change Image")
                        }

                        if (attachedBitmap != null) {
                            Box(modifier = Modifier.size(48.dp)) {
                                Image(
                                    bitmap = attachedBitmap!!.asImageBitmap(),
                                    contentDescription = "Selected music inspiration image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(MaterialTheme.shapes.small)
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.tap()
                                    attachedBitmap = null
                                },
                                modifier = Modifier.testTag("clear_music_image_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Remove attached image")
                            }
                        }
                    }

                    Button(
                        onClick = {
                            haptics.confirm()
                            viewModel.composeMusic(
                                category = selectedCategory,
                                promptText = promptText,
                                moodHint = moodHint,
                                imageBitmap = attachedBitmap
                            )
                        },
                        enabled = composedState !is UiState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("compose_music_button")
                    ) {
                        if (composedState is UiState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Composing with Gemini AI...")
                        } else {
                            Icon(
                                imageVector = if (cacheStatus.isOnline) Icons.Default.AutoAwesome else Icons.Default.Storage,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (cacheStatus.isOnline) "Generate Music" else "Load Cached AI Composition")
                        }
                    }
                }
            }

            if (!actionMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = actionMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearMusicMessage() }) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss notice", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Active Synth Player & Generated Track Card
            when (val state = composedState) {
                is UiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    val track = state.data
                    val activeBpm = bpmSlider.roundToInt().takeIf { it > 0 } ?: track.bpm.toInt()
                    ActiveSynthPlayerCard(
                        track = track,
                        isPlaying = playbackState.isPlaying && playbackState.activeTrackTitle == track.title,
                        waveformBars = playbackState.waveformBars,
                        bpmValue = bpmSlider,
                        cachedAtEpochMs = composedCachedAtMs,
                        onBpmChange = { bpmSlider = it },
                        onPlay = { viewModel.playTrack(track, bpmOverride = activeBpm) },
                        onStop = { viewModel.stopPlayback() },
                        onSave = { viewModel.saveTrackToProfile(track, customBpm = activeBpm) },
                        onExportWav = {
                            val uri = viewModel.exportTrackWav(context, track, bpmOverride = activeBpm)
                            if (uri != null) {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "audio/wav"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                viewModel.suppressNextBackgroundLock()
                                context.startActivity(Intent.createChooser(share, "Export WAV Track"))
                            }
                        },
                        haptics = haptics
                    )
                }
                else -> Unit
            }

            // Room Offline AI Cache Library
            if (cachedAiMusicItems.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("music_ai_cache_section")
                ) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "AI Generated Cache (${cachedAiMusicItems.size} Offline Ready)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                cachedAiMusicItems.take(8).forEach { cachedItem ->
                    val title = cachedItem.musicTrack?.title ?: cachedItem.title
                    val isPlayingCached = playbackState.isPlaying && playbackState.activeTrackTitle == title
                    CachedAiMusicCard(
                        item = cachedItem,
                        isPlaying = isPlayingCached,
                        onLoadAndPlay = {
                            if (isPlayingCached) {
                                viewModel.stopPlayback()
                            } else {
                                viewModel.loadCachedAiMusicItem(cachedItem)
                            }
                        },
                        onDelete = { viewModel.deleteCachedAiContentItem(cachedItem.contentKey) },
                        haptics = haptics
                    )
                }
            }

            // Saved Tracks Library
            Text(
                text = "Saved Profile Library",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            when (val saved = savedTracksState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
                is UiState.Error -> {
                    Text(
                        text = saved.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                is UiState.Success -> {
                    if (saved.data.isEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "No saved tracks yet. Compose a soundtrack, jingle, or background loop above and save it to your protected profile.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    } else {
                        saved.data.forEach { track ->
                            val isPlayingThis = playbackState.isPlaying && playbackState.activeTrackTitle == track.title
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            haptics.select()
                                            if (isPlayingThis) viewModel.stopPlayback()
                                            else viewModel.playTrack(track)
                                        },
                                        modifier = Modifier.testTag("play_saved_track_${track.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingThis) Icons.Default.Stop else Icons.Default.PlayArrow,
                                            contentDescription = if (isPlayingThis) "Stop track" else "Play track",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${track.category} • ${track.bpm} BPM • ${track.keySignature} • ${track.instrumentPreset}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            haptics.reject()
                                            viewModel.deleteTrack(track.id)
                                        },
                                        modifier = Modifier.testTag("delete_track_${track.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Delete saved track",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                        if (hasMoreTracks) {
                            OutlinedButton(
                                onClick = {
                                    haptics.tap()
                                    viewModel.loadMoreTracks()
                                },
                                enabled = !isLoadingMoreTracks,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("load_more_tracks_button")
                            ) {
                                if (isLoadingMoreTracks) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Loading more tracks...")
                                } else {
                                    Text("Load More Tracks")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
