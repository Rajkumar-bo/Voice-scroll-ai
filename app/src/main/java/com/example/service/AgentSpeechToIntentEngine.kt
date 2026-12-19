package com.example.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.ai.AgentSpeechIntentParser
import com.example.ai.ParsedSpeechIntent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

private const val TAG = "AgentSpeechToIntent"

data class AgentVoiceConsoleState(
    val isAvailable: Boolean = true,
    val hasMicPermission: Boolean = false,
    val isListening: Boolean = false,
    val isRefiningWithGemini: Boolean = false,
    val rmsLevel: Float = 0f,
    val partialTranscript: String = "",
    val liveIntent: ParsedSpeechIntent? = null,
    val autoExecuteOnFinal: Boolean = false,
    val errorMessage: String? = null,
    val recentIntents: List<ParsedSpeechIntent> = emptyList()
)

/**
 * Hardware SpeechRecognizer bridge for the Built-In Gemini AI Agent Control Console.
 * Streams partial speech transcripts + RMS microphone levels in real time and produces instant
 * deterministic [ParsedSpeechIntent] previews on every partial token, then hands off final
 * utterances for structured Gemini intent refinement.
 */
class AgentSpeechToIntentEngine(
    private val context: Context,
    private val getSavedMacroNames: () -> List<String>,
    private val onBeforeStart: () -> Unit,
    private val onFinalTranscript: (transcript: String, previewIntent: ParsedSpeechIntent?) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val _state = MutableStateFlow(
        AgentVoiceConsoleState(
            isAvailable = SpeechRecognizer.isRecognitionAvailable(context),
            hasMicPermission = checkMicPermission()
        )
    )
    val state: StateFlow<AgentVoiceConsoleState> = _state.asStateFlow()

    fun checkMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshCapabilities() {
        val available = SpeechRecognizer.isRecognitionAvailable(context)
        val hasPerm = checkMicPermission()
        _state.update {
            it.copy(
                isAvailable = available,
                hasMicPermission = hasPerm
            )
        }
    }

    fun onPermissionResult(granted: Boolean) {
        _state.update {
            it.copy(
                hasMicPermission = granted,
                errorMessage = if (granted) null else "Microphone permission is required for real-time voice-to-intent control."
            )
        }
        if (granted) {
            startListening()
        }
    }

    fun setAutoExecuteOnFinal(enabled: Boolean) {
        _state.update { it.copy(autoExecuteOnFinal = enabled) }
    }

    fun setRefiningWithGemini(refining: Boolean) {
        _state.update { it.copy(isRefiningWithGemini = refining) }
    }

    fun applyRefinedIntent(intent: ParsedSpeechIntent, geminiError: String? = null) {
        _state.update { current ->
            val updatedHistory = (listOf(intent) + current.recentIntents.filterNot { it.id == intent.id }).take(6)
            current.copy(
                isRefiningWithGemini = false,
                partialTranscript = intent.rawTranscript,
                liveIntent = intent,
                recentIntents = updatedHistory,
                errorMessage = geminiError
            )
        }
    }

    fun clearLiveIntent() {
        _state.update {
            it.copy(
                partialTranscript = "",
                liveIntent = null,
                isRefiningWithGemini = false,
                errorMessage = null
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun startListening() {
        mainHandler.post {
            val available = SpeechRecognizer.isRecognitionAvailable(context)
            val hasPerm = checkMicPermission()
            if (!available) {
                _state.update {
                    it.copy(
                        isAvailable = false,
                        hasMicPermission = hasPerm,
                        isListening = false,
                        errorMessage = "Android Speech Recognition service is unavailable on this device."
                    )
                }
                return@post
            }
            if (!hasPerm) {
                _state.update {
                    it.copy(
                        isAvailable = true,
                        hasMicPermission = false,
                        isListening = false,
                        errorMessage = "Grant Microphone permission to stream speech to Gemini AI."
                    )
                }
                return@post
            }

            onBeforeStart()
            destroyRecognizerLocked()

            try {
                val instance = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                instance.setRecognitionListener(listener)
                recognizer = instance

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                }

                _state.update {
                    it.copy(
                        isAvailable = true,
                        hasMicPermission = true,
                        isListening = true,
                        isRefiningWithGemini = false,
                        rmsLevel = 0.08f,
                        partialTranscript = "",
                        errorMessage = null
                    )
                }
                instance.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                destroyRecognizerLocked()
                _state.update {
                    it.copy(
                        isListening = false,
                        rmsLevel = 0f,
                        errorMessage = "Could not start voice listener: ${e.localizedMessage ?: "unknown error"}"
                    )
                }
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            destroyRecognizerLocked()
            _state.update {
                it.copy(
                    isListening = false,
                    rmsLevel = 0f
                )
            }
        }
    }

    fun release() {
        mainHandler.post {
            destroyRecognizerLocked()
        }
    }

    private fun destroyRecognizerLocked() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.update {
                it.copy(
                    isListening = true,
                    errorMessage = null,
                    rmsLevel = 0.12f
                )
            }
        }

        override fun onBeginningOfSpeech() {
            _state.update { it.copy(rmsLevel = 0.25f) }
        }

        override fun onRmsChanged(rmsdB: Float) {
            // Typical Android rmsdB range is -2f..10f
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
            _state.update { current ->
                if (current.isListening) current.copy(rmsLevel = normalized) else current
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.update {
                it.copy(
                    isListening = false,
                    rmsLevel = 0f
                )
            }
        }

        override fun onError(error: Int) {
            val friendly = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch a voice command. Tap Mic to speak again."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap Mic when ready."
                SpeechRecognizer.ERROR_AUDIO -> "Microphone audio capture error."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is missing."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech recognition network error."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy; please retry."
                SpeechRecognizer.ERROR_CLIENT -> null
                else -> "Speech recognition error ($error)."
            }
            destroyRecognizerLocked()
            _state.update {
                it.copy(
                    isListening = false,
                    rmsLevel = 0f,
                    errorMessage = friendly ?: it.errorMessage
                )
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val text = list.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            if (text.isEmpty()) return

            val preview = AgentSpeechIntentParser.parseStreamingIntent(
                rawTranscript = text,
                isFinal = false,
                savedMacroNames = getSavedMacroNames()
            )
            _state.update {
                it.copy(
                    partialTranscript = text,
                    liveIntent = preview,
                    errorMessage = null
                )
            }
        }

        override fun onResults(results: Bundle?) {
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val transcript = list.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            destroyRecognizerLocked()

            if (transcript.isEmpty()) {
                _state.update {
                    it.copy(
                        isListening = false,
                        rmsLevel = 0f,
                        errorMessage = "Empty speech result. Please try again."
                    )
                }
                return
            }

            val preview = AgentSpeechIntentParser.parseStreamingIntent(
                rawTranscript = transcript,
                isFinal = true,
                savedMacroNames = getSavedMacroNames()
            )
            _state.update {
                it.copy(
                    isListening = false,
                    rmsLevel = 0f,
                    partialTranscript = transcript,
                    liveIntent = preview,
                    errorMessage = null
                )
            }
            onFinalTranscript(transcript, preview)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
