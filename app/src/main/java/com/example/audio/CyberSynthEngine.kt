package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.model.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

data class SynthPlaybackState(
    val isPlaying: Boolean = false,
    val activeTrackTitle: String = "",
    val activeStep: Int = 0,
    val totalSteps: Int = 16,
    val waveformBars: List<Float> = List(24) { 0.12f }
)

/**
 * Polyphonic 16-bit 44.1kHz PCM synthesizer & WAV exporter turning Gemini's
 * structured melody, bassline, tempo, and preset into live playable audio.
 */
class CyberSynthEngine {

    private val sampleRate = 44100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playJob: Job? = null
    private var currentTrackHandle: AudioTrack? = null

    private val _playbackState = MutableStateFlow(SynthPlaybackState())
    val playbackState: StateFlow<SynthPlaybackState> = _playbackState.asStateFlow()

    fun play(track: MusicTrack, bpmOverride: Int? = null, loop: Boolean = true) {
        stop()
        val effectiveBpm = (bpmOverride ?: track.bpm.toInt()).coerceIn(40, 220)
        val steps = maxOf(track.melodyNotes.size, track.bassNotes.size).coerceAtLeast(1)

        playJob = scope.launch {
            var audioTrack: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                currentTrackHandle = audioTrack
                audioTrack.play()

                // Eighth-note step duration
                val stepSeconds = (60.0 / effectiveBpm) / 2.0
                val samplesPerStep = (sampleRate * stepSeconds).toInt().coerceAtLeast(1024)

                do {
                    for (stepIndex in 0 until steps) {
                        if (!isActive) break
                        val melodyMidi = track.melodyNotes.getOrElse(stepIndex % track.melodyNotes.size) { 0L }.toInt()
                        val bassMidi = track.bassNotes.getOrElse(stepIndex % track.bassNotes.size) { 0L }.toInt()

                        val stepBuffer = synthesizeStep(
                            melodyMidi = melodyMidi,
                            bassMidi = bassMidi,
                            stepIndex = stepIndex,
                            samplesPerStep = samplesPerStep,
                            preset = track.instrumentPreset
                        )
                        val bars = computeWaveformBars(stepBuffer)
                        _playbackState.value = SynthPlaybackState(
                            isPlaying = true,
                            activeTrackTitle = track.title,
                            activeStep = stepIndex,
                            totalSteps = steps,
                            waveformBars = bars
                        )
                        audioTrack.write(stepBuffer, 0, stepBuffer.size)
                    }
                } while (loop && isActive)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Audio device unavailable or stopped
            } finally {
                try {
                    audioTrack?.stop()
                    audioTrack?.release()
                } catch (_: Exception) {
                }
                if (currentTrackHandle == audioTrack) {
                    currentTrackHandle = null
                }
                _playbackState.value = SynthPlaybackState()
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        try {
            currentTrackHandle?.pause()
            currentTrackHandle?.flush()
            currentTrackHandle?.stop()
            currentTrackHandle?.release()
        } catch (_: Exception) {
        }
        currentTrackHandle = null
        _playbackState.value = SynthPlaybackState()
    }

    fun exportWav(context: Context, track: MusicTrack, bpmOverride: Int? = null): Uri {
        val effectiveBpm = (bpmOverride ?: track.bpm.toInt()).coerceIn(40, 220)
        val steps = maxOf(track.melodyNotes.size, track.bassNotes.size).coerceAtLeast(1)
        val stepSeconds = (60.0 / effectiveBpm) / 2.0
        val samplesPerStep = (sampleRate * stepSeconds).toInt().coerceAtLeast(1024)

        val pcmStream = ByteArrayOutputStream()
        val byteBuf = ByteArray(2)
        // Export 2 loops for a full sounding clip
        repeat(2) {
            for (stepIndex in 0 until steps) {
                val melodyMidi = track.melodyNotes.getOrElse(stepIndex % track.melodyNotes.size) { 0L }.toInt()
                val bassMidi = track.bassNotes.getOrElse(stepIndex % track.bassNotes.size) { 0L }.toInt()
                val stepBuffer = synthesizeStep(
                    melodyMidi = melodyMidi,
                    bassMidi = bassMidi,
                    stepIndex = stepIndex,
                    samplesPerStep = samplesPerStep,
                    preset = track.instrumentPreset
                )
                for (sample in stepBuffer) {
                    byteBuf[0] = (sample.toInt() and 0xFF).toByte()
                    byteBuf[1] = ((sample.toInt() shr 8) and 0xFF).toByte()
                    pcmStream.write(byteBuf)
                }
            }
        }

        val pcmBytes = pcmStream.toByteArray()
        val exportDir = File(context.cacheDir, "audio_exports").apply { mkdirs() }
        val safeTitle = track.title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(32).ifBlank { "cyberlab_track" }
        val outFile = File(exportDir, "${safeTitle}.wav")

        FileOutputStream(outFile).use { fos ->
            fos.write(createWavHeader(pcmBytes.size))
            fos.write(pcmBytes)
        }

        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
    }

    private fun synthesizeStep(
        melodyMidi: Int,
        bassMidi: Int,
        stepIndex: Int,
        samplesPerStep: Int,
        preset: String
    ): ShortArray {
        val output = ShortArray(samplesPerStep)
        val melodyFreq = if (melodyMidi > 0) midiToFreq(melodyMidi) else 0.0
        val bassFreq = if (bassMidi > 0) midiToFreq(bassMidi) else 0.0
        val hasKick = stepIndex % 4 == 0
        val hasHat = stepIndex % 2 == 1

        for (i in 0 until samplesPerStep) {
            val t = i.toDouble() / sampleRate
            val progress = i.toDouble() / samplesPerStep
            val env = when (preset) {
                "AMBIENT_PAD" -> sin(progress * PI).pow(0.7)
                "PIANO_LOFI" -> (1.0 - progress).pow(1.4) * (if (i < 350) i / 350.0 else 1.0)
                else -> (1.0 - progress * 0.45) * (if (i < 220) i / 220.0 else 1.0)
            }

            var mix = 0.0
            if (melodyFreq > 0.0) {
                val voice = when (preset) {
                    "CHIPTUNE" -> if (sin(2.0 * PI * melodyFreq * t) >= 0) 0.35 else -0.35
                    "SYNTH_WAVE" -> {
                        val phase = (melodyFreq * t) % 1.0
                        ((2.0 * phase - 1.0) * 0.6 + sin(2.0 * PI * melodyFreq * t) * 0.4) * 0.42
                    }
                    "AMBIENT_PAD" -> (
                        sin(2.0 * PI * melodyFreq * t) * 0.55 +
                            sin(2.0 * PI * (melodyFreq * 1.004) * t) * 0.3 +
                            sin(2.0 * PI * (melodyFreq * 2.0) * t) * 0.15
                        ) * 0.42
                    "PIANO_LOFI" -> (
                        triangleWave(melodyFreq, t) * 0.7 +
                            sin(2.0 * PI * melodyFreq * 2.0 * t) * 0.2
                        ) * 0.48
                    else -> sin(2.0 * PI * melodyFreq * t) * 0.42
                }
                mix += voice * env
            }

            if (bassFreq > 0.0) {
                val bassEnv = (1.0 - progress * 0.35) * (if (i < 160) i / 160.0 else 1.0)
                val bassWave = sin(2.0 * PI * bassFreq * t) * 0.7 + triangleWave(bassFreq * 2.0, t) * 0.25
                mix += bassWave * 0.36 * bassEnv
            }

            if (hasKick && t < 0.11) {
                val kickFreq = 120.0 * exp(-t * 28.0) + 42.0
                val kickEnv = exp(-t * 22.0)
                mix += sin(2.0 * PI * kickFreq * t) * kickEnv * 0.38
            }

            if (hasHat && t < 0.035) {
                val noise = (((i * 1103515245 + 12345) and 0x7FFFFFFF) / 2147483647.0) * 2.0 - 1.0
                val hatEnv = exp(-t * 75.0)
                mix += noise * hatEnv * 0.09
            }

            val clamped = mix.coerceIn(-0.95, 0.95)
            output[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        return output
    }

    private fun triangleWave(freq: Double, t: Double): Double {
        val phase = (freq * t) % 1.0
        return 1.0 - 4.0 * abs(phase - 0.5)
    }

    private fun midiToFreq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun computeWaveformBars(samples: ShortArray): List<Float> {
        val barCount = 24
        val chunk = (samples.size / barCount).coerceAtLeast(1)
        return List(barCount) { b ->
            val start = b * chunk
            val end = minOf(start + chunk, samples.size)
            var peak = 0
            for (idx in start until end) {
                val v = abs(samples[idx].toInt())
                if (v > peak) peak = v
            }
            (peak.toFloat() / Short.MAX_VALUE.toFloat()).coerceIn(0.08f, 1.0f)
        }
    }

    private fun createWavHeader(pcmDataSize: Int): ByteArray {
        val totalDataLen = pcmDataSize + 36
        val byteRate = sampleRate * 2
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(totalDataLen)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1.toShort()) // PCM
            putShort(1.toShort()) // Mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2.toShort())
            putShort(16.toShort())
            put("data".toByteArray())
            putInt(pcmDataSize)
        }.array()
    }
}
