package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class VoiceRecognizerUiState(
    val isSpeechRecognitionAvailable: Boolean = false,
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val lastTranscript: String = "",
    val lastCommandSummary: String = "",
    val rmsLevelDb: Float = 0f,
    val errorMessage: String? = null
)

class CyberLabSpeechRecognizerController(
    context: Context,
    private val onCommandRecognized: (CyberLabVoiceCommand, String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val available: Boolean = runCatching {
        SpeechRecognizer.isRecognitionAvailable(appContext)
    }.getOrDefault(false)

    private val _state = MutableStateFlow(
        VoiceRecognizerUiState(isSpeechRecognitionAvailable = available)
    )
    val state: StateFlow<VoiceRecognizerUiState> = _state.asStateFlow()

    fun startListening() {
        runOnMain {
            if (!available) {
                _state.value = _state.value.copy(
                    isSpeechRecognitionAvailable = false,
                    isListening = false,
                    errorMessage = "Speech recognition service is unavailable on this device."
                )
                return@runOnMain
            }

            if (recognizer == null) {
                recognizer = runCatching {
                    SpeechRecognizer.createSpeechRecognizer(appContext)
                }.getOrNull()
            }

            val activeRecognizer = recognizer
            if (activeRecognizer == null) {
                _state.value = _state.value.copy(
                    isListening = false,
                    errorMessage = "Unable to initialize Android SpeechRecognizer."
                )
                return@runOnMain
            }

            activeRecognizer.setRecognitionListener(createListener())

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            }

            _state.value = _state.value.copy(
                isListening = true,
                partialTranscript = "",
                errorMessage = null
            )

            runCatching {
                activeRecognizer.startListening(intent)
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    isListening = false,
                    errorMessage = err.localizedMessage ?: "Failed to start SpeechRecognizer."
                )
            }
        }
    }

    fun stopListening() {
        runOnMain {
            runCatching { recognizer?.stopListening() }
            _state.value = _state.value.copy(isListening = false, rmsLevelDb = 0f)
        }
    }

    fun simulateSpokenCommand(transcript: String) {
        val clean = transcript.trim()
        if (clean.isBlank()) return
        val command = VoiceCommandParser.parse(clean)
        val summary = VoiceCommandParser.describe(command)
        _state.value = _state.value.copy(
            isListening = false,
            partialTranscript = "",
            lastTranscript = clean,
            lastCommandSummary = summary,
            errorMessage = if (command is CyberLabVoiceCommand.Unknown) {
                "Say \"Move right\", \"Kill server\", \"Bug lab\", \"Open sidebar\", or \"Generate music\"."
            } else {
                null
            }
        )
        onCommandRecognized(command, clean)
    }

    fun clearBanner() {
        _state.value = _state.value.copy(
            lastTranscript = "",
            lastCommandSummary = "",
            errorMessage = null
        )
    }

    fun destroy() {
        runOnMain {
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
            _state.value = _state.value.copy(isListening = false, rmsLevelDb = 0f)
        }
    }

    private fun createListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = _state.value.copy(isListening = true, errorMessage = null)
        }

        override fun onBeginningOfSpeech() {
            _state.value = _state.value.copy(isListening = true)
        }

        override fun onRmsChanged(rmsdB: Float) {
            _state.value = _state.value.copy(rmsLevelDb = rmsdB.coerceIn(0f, 12f))
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.value = _state.value.copy(isListening = false, rmsLevelDb = 0f)
        }

        override fun onError(error: Int) {
            val message = mapSpeechError(error)
            if (error != SpeechRecognizer.ERROR_CLIENT &&
                error != SpeechRecognizer.ERROR_NO_MATCH &&
                error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            ) {
                com.example.data.diagnostics.AppErrorRecorder.record(
                    severity = com.example.data.diagnostics.ErrorSeverity.LOW,
                    source = com.example.data.diagnostics.ErrorSource.VOICE,
                    title = "SpeechRecognizer error ($error)",
                    detail = message,
                    category = "Voice/Audio"
                )
            }
            _state.value = _state.value.copy(
                isListening = false,
                rmsLevelDb = 0f,
                errorMessage = message
            )
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val best = matches?.firstOrNull()?.trim().orEmpty()
            if (best.isNotBlank()) {
                simulateSpokenCommand(best)
            } else {
                _state.value = _state.value.copy(
                    isListening = false,
                    errorMessage = "Did not catch that. Try again."
                )
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotBlank()) {
                _state.value = _state.value.copy(partialTranscript = partial)
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun mapSpeechError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
        SpeechRecognizer.ERROR_CLIENT -> "Voice session canceled."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice commands."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network error."
        SpeechRecognizer.ERROR_NO_MATCH -> "No voice command recognized. Try saying \"Move right\", \"Kill server\", or \"Open sidebar\"."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Try again in a moment."
        SpeechRecognizer.ERROR_SERVER -> "Speech recognition service error."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap the mic and speak clearly."
        else -> "Speech recognition error ($code)."
    }
}
