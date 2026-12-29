package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.diagnostics.AppErrorRecorder
import com.example.data.diagnostics.BugTriageAnalysis
import com.example.data.diagnostics.ErrorSeverity
import com.example.data.diagnostics.ErrorSource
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

    private val bugTriageSchema = Schema.obj(
        properties = mapOf(
            "severity" to Schema.enumeration(
                values = listOf("Critical", "High", "Medium", "Low", "Info"),
                description = "Recommended severity rating for the bug or error."
            ),
            "likelyRootCause" to Schema.string(description = "Concise technical root-cause hypothesis."),
            "impactSummary" to Schema.string(description = "Brief defensive summary of user/system impact."),
            "reproductionChecklist" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 clear verification or reproduction steps."
            ),
            "remediationSteps" to Schema.array(
                items = Schema.string(),
                description = "3 to 5 actionable engineering fixes or hardening steps."
            ),
            "reportMarkdown" to Schema.string(description = "Clean markdown summary suitable for an authorized bug report or issue tracker.")
        )
    )

    private val bugTriageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = bugTriageSchema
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
            AppErrorRecorder.record(
                severity = ErrorSeverity.MEDIUM,
                source = ErrorSource.AI_ENGINE,
                title = "Contextual Docs AI error",
                detail = e.localizedMessage ?: e.toString(),
                targetPath = "$fileName ($topic)",
                category = "AI/Docs"
            )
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
            AppErrorRecorder.record(
                severity = ErrorSeverity.LOW,
                source = ErrorSource.AI_ENGINE,
                title = "AI Music generation error",
                detail = e.localizedMessage ?: e.toString(),
                targetPath = category,
                category = "AI/Music"
            )
            Result.failure(e)
        }
    }

    suspend fun analyzeBugOrErrorReport(
        title: String,
        category: String,
        detail: String,
        targetPath: String,
        reproSteps: String,
        currentSeverity: String
    ): Result<BugTriageAnalysis> {
        return try {
            val safeTitle = AppErrorRecorder.sanitizeSensitiveText(title)
            val safeDetail = AppErrorRecorder.sanitizeSensitiveText(detail)
            val safeTarget = AppErrorRecorder.sanitizeSensitiveText(targetPath)
            val safeRepro = AppErrorRecorder.sanitizeSensitiveText(reproSteps)
            val prompt = buildString {
                appendLine("You are a defensive software reliability and authorized security triage assistant.")
                appendLine("Analyze this bug report or runtime error, identify likely root causes, suggest safe remediation/hardening steps, and draft a clean issue report. Do NOT include exploit payloads.")
                appendLine("Title: $safeTitle")
                appendLine("Category: $category")
                appendLine("Reported Severity: $currentSeverity")
                if (safeTarget.isNotBlank()) appendLine("Target/Component: $safeTarget")
                if (safeDetail.isNotBlank()) appendLine("Details:\n${safeDetail.take(2000)}")
                if (safeRepro.isNotBlank()) appendLine("Reproduction Steps:\n${safeRepro.take(1200)}")
            }
            val response = withTimeout(60_000L) {
                bugTriageModel.generateContent(prompt)
            }
            val jsonText = response.text ?: throw IllegalStateException("Gemini returned an empty triage response.")
            val json = JSONObject(jsonText)
            val reproArr = json.optJSONArray("reproductionChecklist")
            val fixArr = json.optJSONArray("remediationSteps")
            val reproList = if (reproArr != null) {
                (0 until reproArr.length()).map { reproArr.getString(it) }
            } else {
                emptyList()
            }
            val fixList = if (fixArr != null) {
                (0 until fixArr.length()).map { fixArr.getString(it) }
            } else {
                emptyList()
            }
            Result.success(
                BugTriageAnalysis(
                    severity = json.optString("severity", currentSeverity),
                    likelyRootCause = json.optString("likelyRootCause", "Unable to determine root cause."),
                    impactSummary = json.optString("impactSummary", "Requires manual verification."),
                    reproductionChecklist = reproList,
                    remediationSteps = fixList,
                    reportMarkdown = json.optString("reportMarkdown", "")
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Bug triage timed out", e)
            Result.failure(Exception("AI triage timed out. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Bug triage failed", e)
            AppErrorRecorder.record(
                severity = ErrorSeverity.LOW,
                source = ErrorSource.AI_ENGINE,
                title = "AI Bug Triage failed",
                detail = e.localizedMessage ?: e.toString(),
                targetPath = targetPath,
                category = "AI/Triage"
            )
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
