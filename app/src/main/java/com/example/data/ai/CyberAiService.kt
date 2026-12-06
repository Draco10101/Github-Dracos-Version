package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.ContextualDocBundle
import com.example.data.model.MusicTrack
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class CyberAiService {

    private val docsSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Concise 2-3 sentence technical explanation tailored to the file or topic."),
            "keyConcepts" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 key APIs, patterns, or concepts."
            ),
            "snippetTitle" to Schema.string(description = "Short title for the code example."),
            "codeExample" to Schema.string(description = "Clean, idiomatic, runnable code snippet matching the file language."),
            "securityTip" to Schema.string(description = "1 concise security or reliability best practice for this topic.")
        )
    )

    private val docsModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = docsSchema
            }
        )
    }

    private val chatModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.5-flash-lite")
    }

    private val musicSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Creative title for the soundtrack, jingle, or background track."),
            "mood" to Schema.string(description = "2-3 word emotional/sonic mood tag."),
            "bpm" to Schema.integer(description = "Tempo in BPM between 60 and 180."),
            "keySignature" to Schema.string(description = "Musical key e.g. A Minor, C Major, F# Dorian."),
            "instrumentPreset" to Schema.enumeration(
                values = listOf("SYNTH_WAVE", "CHIPTUNE", "AMBIENT_PAD", "PIANO_LOFI", "BASS_PULSE"),
                description = "Synthesizer timbre preset."
            ),
            "melodyNotes" to Schema.array(
                items = Schema.integer(),
                description = "16 to 32 MIDI note numbers (48 to 84, or 0 for rest) forming a catchy musical melody."
            ),
            "bassNotes" to Schema.array(
                items = Schema.integer(),
                description = "16 to 32 MIDI note numbers (33 to 57, or 0 for rest) matching melodyNotes length."
            ),
            "linerNotes" to Schema.string(description = "1-2 sentence production description of the arrangement.")
        )
    )

    private val musicModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = musicSchema
            }
        )
    }

    suspend fun fetchContextualDocs(
        fileName: String,
        topic: String,
        language: String,
        codeSnippet: String
    ): Result<ContextualDocBundle> {
        return try {
            val prompt = buildString {
                appendLine("You are CyberLab's contextual documentation sidebar engine.")
                appendLine("Active File: $fileName")
                appendLine("Language: $language")
                appendLine("Current Topic: $topic")
                if (codeSnippet.isNotBlank()) {
                    appendLine("Current Code Context:")
                    appendLine(codeSnippet.take(1800))
                }
                appendLine("Return concise documentation, key concepts, a practical $language code example relevant to what the user is editing, and one security/reliability tip.")
            }

            val response = withTimeout(60_000L) {
                docsModel.generateContent(prompt)
            }
            val jsonText = response.text ?: throw IllegalStateException("Gemini returned an empty docs response.")
            val json = JSONObject(jsonText)
            val conceptsJson = json.getJSONArray("keyConcepts")
            val concepts = (0 until conceptsJson.length()).map { conceptsJson.getString(it) }

            Result.success(
                ContextualDocBundle(
                    topic = topic,
                    language = language,
                    summary = json.getString("summary"),
                    keyConcepts = concepts,
                    snippetTitle = json.getString("snippetTitle"),
                    codeExample = json.getString("codeExample"),
                    securityTip = json.getString("securityTip")
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Contextual docs timed out", e)
            Result.failure(Exception("Documentation lookup timed out. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Contextual docs failed", e)
            Result.failure(e)
        }
    }

    fun askSidebarFollowUp(
        fileName: String,
        topic: String,
        codeSnippet: String,
        question: String
    ): Flow<String> = flow {
        val prompt = buildString {
            appendLine("Context: File `$fileName` | Topic: $topic")
            if (codeSnippet.isNotBlank()) {
                appendLine("Code excerpt:\n${codeSnippet.take(1200)}")
            }
            appendLine("User question: $question")
            appendLine("Provide a concise, practical answer with short code if helpful.")
        }
        val accumulated = StringBuilder()
        withTimeout(60_000L) {
            chatModel.generateContentStream(prompt).collect { chunk ->
                val piece = chunk.text.orEmpty()
                if (piece.isNotEmpty()) {
                    accumulated.append(piece)
                    emit(accumulated.toString())
                }
            }
        }
        if (accumulated.isBlank()) {
            throw IllegalStateException("Gemini returned an empty answer.")
        }
    }

    suspend fun generateMusicTrack(
        userId: String,
        category: String,
        promptText: String,
        moodHint: String,
        imageBitmap: Bitmap?
    ): Result<MusicTrack> {
        return try {
            val instruction = buildString {
                appendLine("Compose an original musical piece for category: $category.")
                if (promptText.isNotBlank()) {
                    appendLine("Prompt: $promptText")
                }
                if (moodHint.isNotBlank()) {
                    appendLine("Style/Mood hint: $moodHint")
                }
                if (imageBitmap != null) {
                    appendLine("Analyze the visual atmosphere, colors, energy, and mood of the attached image and translate it into matching tempo, key, instrument preset, melody, and bassline.")
                }
                appendLine("Use 16 or 24 or 32 rhythmic steps. Ensure melodyNotes and bassNotes have the exact same length (at least 16 items). Use 0 for rests.")
            }

            val response = withTimeout(60_000L) {
                if (imageBitmap != null) {
                    val scaled = scaleBitmapForAi(imageBitmap, 1024)
                    musicModel.generateContent(
                        content {
                            image(scaled)
                            text(instruction)
                        }
                    )
                } else {
                    musicModel.generateContent(instruction)
                }
            }

            val jsonText = response.text ?: throw IllegalStateException("Gemini returned an empty music composition.")
            val json = JSONObject(jsonText)
            val melodyArray = json.getJSONArray("melodyNotes")
            val bassArray = json.getJSONArray("bassNotes")
            val melody = (0 until melodyArray.length()).map {
                val note = melodyArray.getInt(it)
                if (note == 0) 0L else note.coerceIn(48, 84).toLong()
            }.ifEmpty { listOf(69L, 72L, 76L, 79L, 76L, 72L, 69L, 64L) }

            val bass = (0 until bassArray.length()).map {
                val note = bassArray.getInt(it)
                if (note == 0) 0L else note.coerceIn(33, 57).toLong()
            }.ifEmpty { listOf(45L, 45L, 48L, 48L, 52L, 52L, 43L, 43L) }

            val track = MusicTrack(
                userId = userId,
                title = json.getString("title").take(100),
                category = category,
                mood = json.getString("mood").take(60),
                prompt = promptText.ifBlank { "Visual mood soundtrack from image" }.take(400),
                bpm = json.getInt("bpm").coerceIn(60, 180).toLong(),
                keySignature = json.getString("keySignature").take(24),
                instrumentPreset = json.getString("instrumentPreset"),
                melodyNotes = melody,
                bassNotes = bass,
                linerNotes = json.getString("linerNotes").take(500)
            )
            Result.success(track)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Music generation timed out", e)
            Result.failure(Exception("AI music composition timed out after 60s. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Music generation failed", e)
            Result.failure(e)
        }
    }

    private fun scaleBitmapForAi(source: Bitmap, maxDimension: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDimension && height <= maxDimension) return source
        val scale = maxDimension.toFloat() / maxOf(width, height).toFloat()
        val targetW = (width * scale).toInt().coerceAtLeast(1)
        val targetH = (height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    private companion object {
        const val TAG = "CyberAiService"
    }
}
