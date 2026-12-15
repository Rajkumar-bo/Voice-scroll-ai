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
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import com.example.data.GestureMacro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class VoiceRecognitionStatus {
    IDLE,
    LISTENING,
    PROCESSING,
    EXECUTING_MACRO,
    PERMISSION_REQUIRED,
    UNAVAILABLE,
    ERROR
}

data class VoiceCommandEvent(
    val id: String = "vcmd_${UUID.randomUUID().toString().replace("-", "").take(8)}",
    val timestampMs: Long = System.currentTimeMillis(),
    val transcript: String,
    val matchedMacroName: String? = null,
    val matchedMacroId: String? = null,
    val confidencePercent: Int = 0,
    val actionSummary: String,
    val succeeded: Boolean
)

data class VoiceMacroUiState(
    val isAvailable: Boolean = true,
    val hasMicPermission: Boolean = false,
    val status: VoiceRecognitionStatus = VoiceRecognitionStatus.IDLE,
    val continuousHandsFree: Boolean = false,
    val voiceConfirmationEnabled: Boolean = true,
    val rmsLevel: Float = 0f,
    val partialTranscript: String = "",
    val lastTranscript: String = "",
    val lastMatchSummary: String? = null,
    val lastMatchedMacroId: String? = null,
    val lastConfidencePercent: Int = 0,
    val errorMessage: String? = null,
    val recentCommands: List<VoiceCommandEvent> = emptyList()
) {
    val isActivelyListening: Boolean
        get() = status == VoiceRecognitionStatus.LISTENING || status == VoiceRecognitionStatus.PROCESSING
}

sealed interface VoiceCommandResolution {
    data object StopPlayback : VoiceCommandResolution
    data object StopListening : VoiceCommandResolution
    data class RunMacro(
        val macro: GestureMacro,
        val matchedTranscript: String,
        val matchedVia: String,
        val confidencePercent: Int,
        val repeatOverride: Int?
    ) : VoiceCommandResolution

    data class NoMatch(
        val transcript: String,
        val closestMacroName: String?,
        val closestScorePercent: Int
    ) : VoiceCommandResolution
}

/**
 * Pure, deterministic voice-to-macro matcher supporting custom trigger phrases,
 * natural command prefixes ("run ...", "play ...", "execute ..."), optional spoken repeat
 * counts ("twice", "3 times"), stop commands, and token/edit-distance fuzzy matching.
 */
object VoiceMacroMatcher {

    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]+")
    private val MULTISPACE_REGEX = Regex("\\s+")

    private val LEADING_COMMAND_WORDS = listOf(
        "hey", "ok", "okay", "please", "now", "can", "you",
        "run", "play", "execute", "trigger", "start", "launch", "activate", "fire", "do",
        "the", "my", "touch", "gesture", "macro", "command"
    )

    private val STOP_PLAYBACK_PHRASES = setOf(
        "stop", "cancel", "abort", "halt",
        "stop macro", "stop playback", "stop gesture", "stop gestures",
        "cancel macro", "abort macro"
    )

    private val STOP_LISTENING_PHRASES = setOf(
        "stop listening", "turn off voice", "disable voice",
        "mic off", "mute mic", "mute microphone", "voice off"
    )

    private val WORD_NUMBERS = mapOf(
        "once" to 1,
        "one" to 1,
        "twice" to 2,
        "two" to 2,
        "three" to 3,
        "four" to 4,
        "five" to 5,
        "six" to 6,
        "seven" to 7,
        "eight" to 8,
        "nine" to 9,
        "ten" to 10
    )

    private val TRAILING_TIMES_REGEX =
        Regex("\\b(\\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten)\\s*(?:times|x)\\b")
    private val TRAILING_ONCE_TWICE_REGEX = Regex("\\b(once|twice)\\b")

    fun normalize(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTISPACE_REGEX, " ")
            .trim()
    }

    fun extractRepeatOverride(normalized: String): Pair<String, Int?> {
        if (normalized.isBlank()) return "" to null
        TRAILING_TIMES_REGEX.find(normalized)?.let { match ->
            val token = match.groupValues[1]
            val count = token.toIntOrNull() ?: WORD_NUMBERS[token]
            if (count != null && count in 1..10) {
                val cleaned = normalized.removeRange(match.range)
                    .replace(MULTISPACE_REGEX, " ")
                    .trim()
                return cleaned to count
            }
        }
        TRAILING_ONCE_TWICE_REGEX.find(normalized)?.let { match ->
            val count = WORD_NUMBERS[match.groupValues[1]]
            if (count != null) {
                val cleaned = normalized.removeRange(match.range)
                    .replace(MULTISPACE_REGEX, " ")
                    .trim()
                return cleaned to count
            }
        }
        return normalized to null
    }

    fun stripCommandPrefix(normalized: String): String {
        val tokens = normalized.split(" ").filter { it.isNotBlank() }.toMutableList()
        while (tokens.size > 1 && tokens.first() in LEADING_COMMAND_WORDS) {
            tokens.removeAt(0)
        }
        return tokens.joinToString(" ")
    }

    fun resolve(
        candidates: List<String>,
        macros: List<GestureMacro>
    ): VoiceCommandResolution {
        val cleanCandidates = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanCandidates.isEmpty()) {
            return VoiceCommandResolution.NoMatch("", null, 0)
        }

        // 1. Built-in voice control commands
        for (raw in cleanCandidates) {
            val norm = normalize(raw)
            if (norm in STOP_LISTENING_PHRASES) return VoiceCommandResolution.StopListening
            if (norm in STOP_PLAYBACK_PHRASES) return VoiceCommandResolution.StopPlayback
        }

        if (macros.isEmpty()) {
            return VoiceCommandResolution.NoMatch(cleanCandidates.first(), null, 0)
        }

        var bestMacro: GestureMacro? = null
        var bestScore = 0f
        var bestTranscript = cleanCandidates.first()
        var bestVia = "name"
        var bestRepeat: Int? = null

        for ((candIdx, rawCandidate) in cleanCandidates.withIndex()) {
            val rankBias = (1.0f - candIdx * 0.025f).coerceAtLeast(0.88f)
            val normalizedFull = normalize(rawCandidate)
            if (normalizedFull.isEmpty()) continue
            val (withoutRepeat, parsedRepeat) = extractRepeatOverride(normalizedFull)
            val stripped = stripCommandPrefix(withoutRepeat)
            val queryVariants = linkedSetOf(withoutRepeat, stripped, normalizedFull).filter { it.isNotEmpty() }

            for (macro in macros) {
                val customPhrase = normalize(macro.voiceTriggerPhrase)
                val macroName = normalize(macro.name)

                for (query in queryVariants) {
                    if (customPhrase.isNotEmpty()) {
                        val phraseScore = scoreMatch(query, customPhrase, bonus = 0.04f) * rankBias
                        if (phraseScore > bestScore) {
                            bestScore = phraseScore
                            bestMacro = macro
                            bestTranscript = rawCandidate
                            bestVia = "trigger phrase"
                            bestRepeat = parsedRepeat
                        }
                    }
                    if (macroName.isNotEmpty()) {
                        val nameScore = scoreMatch(query, macroName, bonus = 0f) * rankBias
                        if (nameScore > bestScore) {
                            bestScore = nameScore
                            bestMacro = macro
                            bestTranscript = rawCandidate
                            bestVia = "macro name"
                            bestRepeat = parsedRepeat
                        }
                    }
                }
            }
        }

        val confidence = (bestScore * 100f).roundToInt().coerceIn(0, 100)
        return if (bestMacro != null && confidence >= 58) {
            VoiceCommandResolution.RunMacro(
                macro = bestMacro,
                matchedTranscript = bestTranscript,
                matchedVia = bestVia,
                confidencePercent = confidence,
                repeatOverride = bestRepeat
            )
        } else {
            VoiceCommandResolution.NoMatch(
                transcript = cleanCandidates.first(),
                closestMacroName = bestMacro?.name,
                closestScorePercent = confidence
            )
        }
    }

    private fun scoreMatch(query: String, target: String, bonus: Float): Float {
        if (query.isEmpty() || target.isEmpty()) return 0f
        if (query == target) return (1.0f + bonus).coerceAtMost(1.0f)

        var score = 0f
        if (query.contains(target) && target.length >= 3) {
            val coverage = target.length.toFloat() / query.length.toFloat()
            score = max(score, 0.80f + 0.16f * coverage)
        } else if (target.contains(query) && query.length >= 3) {
            val coverage = query.length.toFloat() / target.length.toFloat()
            score = max(score, 0.68f + 0.24f * coverage)
        }

        val qTokens = query.split(" ").filter { it.length >= 2 }.toSet()
        val tTokens = target.split(" ").filter { it.length >= 2 }.toSet()
        if (qTokens.isNotEmpty() && tTokens.isNotEmpty()) {
            val intersection = qTokens.intersect(tTokens).size
            if (intersection > 0) {
                val union = qTokens.union(tTokens).size
                val jaccard = intersection.toFloat() / union.toFloat()
                val recall = intersection.toFloat() / tTokens.size.toFloat()
                score = max(score, 0.55f * jaccard + 0.40f * recall)
            }
        }

        val editSim = normalizedLevenshtein(query, target)
        score = max(score, editSim * 0.94f)
        return (score + bonus).coerceIn(0f, 1f)
    }

    private fun normalizedLevenshtein(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            System.arraycopy(curr, 0, prev, 0, b.length + 1)
        }
        return (1f - prev[b.length].toFloat() / maxLen.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * Hardware microphone voice recognizer backed by Android's [SpeechRecognizer] and optional
 * [TextToSpeech] confirmation for hands-free execution of saved [GestureMacro] sequences.
 */
class VoiceMacroRecognizer(
    private val context: Context,
    private val getMacros: () -> List<GestureMacro>,
    private val isReadOnlyMode: () -> Boolean,
    private val isPlaybackActive: () -> Boolean,
    private val onTriggerMacro: (macro: GestureMacro, repeatOverride: Int?, transcript: String, confidencePercent: Int) -> Unit,
    private val onStopPlayback: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var shouldBeListening = false
    private var isRestartScheduled = false

    private val _state = MutableStateFlow(
        VoiceMacroUiState(
            isAvailable = SpeechRecognizer.isRecognitionAvailable(context),
            hasMicPermission = checkMicPermission()
        )
    )
    val state: StateFlow<VoiceMacroUiState> = _state.asStateFlow()

    private val restartRunnable = Runnable {
        isRestartScheduled = false
        if (shouldBeListening && !isPlaybackActive()) {
            startListeningInternal()
        }
    }

    init {
        initTtsSafely()
    }

    private fun initTtsSafely() {
        runCatching {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    runCatching { textToSpeech?.language = Locale.getDefault() }
                    ttsReady = true
                }
            }
        }
    }

    fun checkMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshCapabilities() {
        val hasPerm = checkMicPermission()
        val available = SpeechRecognizer.isRecognitionAvailable(context)
        _state.update { current ->
            val nextStatus = when {
                !available -> VoiceRecognitionStatus.UNAVAILABLE
                !hasPerm && current.status == VoiceRecognitionStatus.PERMISSION_REQUIRED ->
                    VoiceRecognitionStatus.PERMISSION_REQUIRED
                hasPerm && current.status == VoiceRecognitionStatus.PERMISSION_REQUIRED ->
                    VoiceRecognitionStatus.IDLE
                else -> current.status
            }
            current.copy(
                isAvailable = available,
                hasMicPermission = hasPerm,
                status = nextStatus,
                errorMessage = if (hasPerm && current.status == VoiceRecognitionStatus.PERMISSION_REQUIRED) null else current.errorMessage
            )
        }
    }

    fun setContinuousHandsFree(enabled: Boolean) {
        _state.update { it.copy(continuousHandsFree = enabled) }
        if (!enabled && !shouldBeListening) {
            mainHandler.removeCallbacks(restartRunnable)
            isRestartScheduled = false
        }
    }

    fun setVoiceConfirmationEnabled(enabled: Boolean) {
        _state.update { it.copy(voiceConfirmationEnabled = enabled) }
    }

    fun onPermissionResult(granted: Boolean) {
        _state.update {
            it.copy(
                hasMicPermission = granted,
                status = if (granted) VoiceRecognitionStatus.IDLE else VoiceRecognitionStatus.PERMISSION_REQUIRED,
                errorMessage = if (granted) null else "Microphone permission is required for hands-free voice macro control."
            )
        }
        if (granted) {
            startListening()
        }
    }

    fun startListening() {
        val available = SpeechRecognizer.isRecognitionAvailable(context)
        val hasPerm = checkMicPermission()
        if (!available) {
            _state.update {
                it.copy(
                    isAvailable = false,
                    status = VoiceRecognitionStatus.UNAVAILABLE,
                    errorMessage = "Speech recognition service is unavailable on this device."
                )
            }
            return
        }
        if (!hasPerm) {
            _state.update {
                it.copy(
                    hasMicPermission = false,
                    status = VoiceRecognitionStatus.PERMISSION_REQUIRED,
                    errorMessage = "Grant microphone access to trigger touch macros by voice."
                )
            }
            return
        }
        mainHandler.post {
            shouldBeListening = true
            mainHandler.removeCallbacks(restartRunnable)
            isRestartScheduled = false
            startListeningInternal()
        }
    }

    fun stopListening() {
        mainHandler.post {
            shouldBeListening = false
            mainHandler.removeCallbacks(restartRunnable)
            isRestartScheduled = false
            destroyRecognizerOnMain()
            _state.update {
                it.copy(
                    status = VoiceRecognitionStatus.IDLE,
                    rmsLevel = 0f,
                    partialTranscript = "",
                    errorMessage = null
                )
            }
        }
    }

    fun onMacroPlaybackFinished() {
        mainHandler.post {
            if (shouldBeListening && _state.value.continuousHandsFree) {
                scheduleRestart(delayMs = 850L)
            } else if (_state.value.status == VoiceRecognitionStatus.EXECUTING_MACRO) {
                _state.update { it.copy(status = VoiceRecognitionStatus.IDLE, rmsLevel = 0f) }
            }
        }
    }

    fun clearRecentCommands() {
        _state.update {
            it.copy(
                recentCommands = emptyList(),
                lastMatchSummary = null,
                lastTranscript = "",
                errorMessage = null
            )
        }
    }

    fun release() {
        mainHandler.post {
            shouldBeListening = false
            mainHandler.removeCallbacks(restartRunnable)
            destroyRecognizerOnMain()
            runCatching {
                textToSpeech?.stop()
                textToSpeech?.shutdown()
            }
            textToSpeech = null
            ttsReady = false
        }
    }

    private fun startListeningInternal() {
        destroyRecognizerOnMain()
        val recognizer = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        }.getOrNull()

        if (recognizer == null) {
            shouldBeListening = false
            _state.update {
                it.copy(
                    isAvailable = false,
                    status = VoiceRecognitionStatus.UNAVAILABLE,
                    errorMessage = "Unable to initialize Android SpeechRecognizer."
                )
            }
            return
        }

        speechRecognizer = recognizer
        recognizer.setRecognitionListener(createRecognitionListener())

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
        }

        _state.update {
            it.copy(
                isAvailable = true,
                hasMicPermission = true,
                status = VoiceRecognitionStatus.LISTENING,
                partialTranscript = "",
                rmsLevel = 0.08f,
                errorMessage = null
            )
        }

        runCatching {
            recognizer.startListening(intent)
        }.onFailure { err ->
            shouldBeListening = false
            _state.update {
                it.copy(
                    status = VoiceRecognitionStatus.ERROR,
                    rmsLevel = 0f,
                    errorMessage = err.localizedMessage ?: "Failed to start microphone speech recognition."
                )
            }
        }
    }

    private fun destroyRecognizerOnMain() {
        runCatching { speechRecognizer?.cancel() }
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!shouldBeListening || isRestartScheduled) return
        isRestartScheduled = true
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun speakConfirmation(message: String) {
        if (!_state.value.voiceConfirmationEnabled || !ttsReady) return
        runCatching {
            textToSpeech?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "voice_macro_ack")
        }
    }

    private fun appendCommandEvent(event: VoiceCommandEvent) {
        _state.update { current ->
            current.copy(
                recentCommands = (listOf(event) + current.recentCommands).take(6)
            )
        }
    }

    private fun handleRecognizedCandidates(candidates: List<String>) {
        val macros = getMacros()
        val resolution = VoiceMacroMatcher.resolve(candidates, macros)
        val continuous = _state.value.continuousHandsFree

        when (resolution) {
            VoiceCommandResolution.StopListening -> {
                shouldBeListening = false
                destroyRecognizerOnMain()
                speakConfirmation("Voice listening off")
                appendCommandEvent(
                    VoiceCommandEvent(
                        transcript = candidates.firstOrNull().orEmpty(),
                        confidencePercent = 100,
                        actionSummary = "Hands-free mic turned off",
                        succeeded = true
                    )
                )
                _state.update {
                    it.copy(
                        status = VoiceRecognitionStatus.IDLE,
                        continuousHandsFree = false,
                        rmsLevel = 0f,
                        partialTranscript = "",
                        lastTranscript = candidates.firstOrNull().orEmpty(),
                        lastMatchSummary = "Voice control disabled by command.",
                        lastMatchedMacroId = null,
                        lastConfidencePercent = 100,
                        errorMessage = null
                    )
                }
            }

            VoiceCommandResolution.StopPlayback -> {
                onStopPlayback()
                speakConfirmation("Stopping macro")
                appendCommandEvent(
                    VoiceCommandEvent(
                        transcript = candidates.firstOrNull().orEmpty(),
                        confidencePercent = 100,
                        actionSummary = "Stopped active macro playback",
                        succeeded = true
                    )
                )
                _state.update {
                    it.copy(
                        status = if (continuous) VoiceRecognitionStatus.LISTENING else VoiceRecognitionStatus.IDLE,
                        rmsLevel = 0f,
                        partialTranscript = "",
                        lastTranscript = candidates.firstOrNull().orEmpty(),
                        lastMatchSummary = "Stopped active gesture macro playback.",
                        lastMatchedMacroId = null,
                        lastConfidencePercent = 100,
                        errorMessage = null
                    )
                }
                if (continuous) {
                    scheduleRestart(delayMs = 700L)
                } else {
                    shouldBeListening = false
                }
            }

            is VoiceCommandResolution.RunMacro -> {
                val repeatNote = resolution.repeatOverride?.let { " (${it}x)" }.orEmpty()
                if (isReadOnlyMode()) {
                    val blockedMsg = "Matched \"${resolution.macro.name}\" but Read-Only Mode is enabled."
                    speakConfirmation("Read only mode is enabled")
                    appendCommandEvent(
                        VoiceCommandEvent(
                            transcript = resolution.matchedTranscript,
                            matchedMacroName = resolution.macro.name,
                            matchedMacroId = resolution.macro.id,
                            confidencePercent = resolution.confidencePercent,
                            actionSummary = "Blocked by Read-Only Mode",
                            succeeded = false
                        )
                    )
                    _state.update {
                        it.copy(
                            status = VoiceRecognitionStatus.IDLE,
                            rmsLevel = 0f,
                            partialTranscript = "",
                            lastTranscript = resolution.matchedTranscript,
                            lastMatchSummary = blockedMsg,
                            lastMatchedMacroId = resolution.macro.id,
                            lastConfidencePercent = resolution.confidencePercent,
                            errorMessage = blockedMsg
                        )
                    }
                    if (!continuous) shouldBeListening = false else scheduleRestart(delayMs = 1200L)
                    return
                }

                // Pause microphone cleanly while the macro executes so taps/TTS do not self-trigger
                destroyRecognizerOnMain()
                speakConfirmation("Running ${resolution.macro.name}")
                appendCommandEvent(
                    VoiceCommandEvent(
                        transcript = resolution.matchedTranscript,
                        matchedMacroName = resolution.macro.name,
                        matchedMacroId = resolution.macro.id,
                        confidencePercent = resolution.confidencePercent,
                        actionSummary = "Triggered via ${resolution.matchedVia}$repeatNote",
                        succeeded = true
                    )
                )
                _state.update {
                    it.copy(
                        status = VoiceRecognitionStatus.EXECUTING_MACRO,
                        rmsLevel = 0f,
                        partialTranscript = "",
                        lastTranscript = resolution.matchedTranscript,
                        lastMatchSummary = "Executing \"${resolution.macro.name}\"$repeatNote • ${resolution.confidencePercent}% match",
                        lastMatchedMacroId = resolution.macro.id,
                        lastConfidencePercent = resolution.confidencePercent,
                        errorMessage = null
                    )
                }
                if (!continuous) {
                    shouldBeListening = false
                }
                onTriggerMacro(
                    resolution.macro,
                    resolution.repeatOverride,
                    resolution.matchedTranscript,
                    resolution.confidencePercent
                )
            }

            is VoiceCommandResolution.NoMatch -> {
                val hint = if (resolution.closestMacroName != null && resolution.closestScorePercent >= 35) {
                    "No exact match for \"${resolution.transcript}\" (closest: ${resolution.closestMacroName}, ${resolution.closestScorePercent}%)."
                } else {
                    "No saved macro matched \"${resolution.transcript}\". Say a macro name or custom voice phrase."
                }
                appendCommandEvent(
                    VoiceCommandEvent(
                        transcript = resolution.transcript,
                        matchedMacroName = resolution.closestMacroName,
                        confidencePercent = resolution.closestScorePercent,
                        actionSummary = "No macro matched",
                        succeeded = false
                    )
                )
                _state.update {
                    it.copy(
                        status = if (continuous) VoiceRecognitionStatus.LISTENING else VoiceRecognitionStatus.IDLE,
                        rmsLevel = 0f,
                        partialTranscript = "",
                        lastTranscript = resolution.transcript,
                        lastMatchSummary = hint,
                        lastMatchedMacroId = null,
                        lastConfidencePercent = resolution.closestScorePercent,
                        errorMessage = null
                    )
                }
                if (continuous) {
                    scheduleRestart(delayMs = 650L)
                } else {
                    shouldBeListening = false
                }
            }
        }
    }

    private fun createRecognitionListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.update {
                it.copy(
                    status = VoiceRecognitionStatus.LISTENING,
                    errorMessage = null
                )
            }
        }

        override fun onBeginningOfSpeech() {
            _state.update { it.copy(status = VoiceRecognitionStatus.LISTENING) }
        }

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            _state.update { current ->
                if (current.status == VoiceRecognitionStatus.LISTENING) {
                    current.copy(rmsLevel = normalized)
                } else {
                    current
                }
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _state.update {
                if (it.status == VoiceRecognitionStatus.LISTENING) {
                    it.copy(status = VoiceRecognitionStatus.PROCESSING, rmsLevel = 0.05f)
                } else {
                    it
                }
            }
        }

        override fun onError(error: Int) {
            val continuous = _state.value.continuousHandsFree
            val isTimeoutOrNoMatch =
                error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT

            if (isTimeoutOrNoMatch && continuous && shouldBeListening) {
                _state.update {
                    it.copy(
                        status = VoiceRecognitionStatus.LISTENING,
                        rmsLevel = 0.04f,
                        partialTranscript = "",
                        errorMessage = null
                    )
                }
                scheduleRestart(delayMs = 550L)
                return
            }

            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && continuous && shouldBeListening) {
                scheduleRestart(delayMs = 800L)
                return
            }

            val friendlyError = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Microphone audio capture error."
                SpeechRecognizer.ERROR_CLIENT -> "Voice recognizer reset. Tap Listen to try again."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during speech recognition."
                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch a macro name. Speak clearly and try again."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Please wait a moment."
                SpeechRecognizer.ERROR_SERVER -> "Speech recognition service error."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap Listen when ready."
                else -> "Voice recognition stopped (code $error)."
            }

            shouldBeListening = false
            val nextStatus = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                VoiceRecognitionStatus.PERMISSION_REQUIRED
            } else if (isTimeoutOrNoMatch) {
                VoiceRecognitionStatus.IDLE
            } else {
                VoiceRecognitionStatus.ERROR
            }

            _state.update {
                it.copy(
                    status = nextStatus,
                    hasMicPermission = if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) false else it.hasMicPermission,
                    rmsLevel = 0f,
                    partialTranscript = "",
                    errorMessage = friendlyError
                )
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (matches.isEmpty()) {
                onError(SpeechRecognizer.ERROR_NO_MATCH)
                return
            }
            handleRecognizedCandidates(matches)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotEmpty()) {
                _state.update { it.copy(partialTranscript = partial) }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}
