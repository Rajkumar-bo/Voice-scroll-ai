package com.example.playbook

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.SoundEffectConstants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Event emitted when a flowchart node audio cue finishes synthesizing and plays.
 */
data class FlowchartAudioPlaybackEvent(
    val soundPack: FlowchartAudioSoundPack,
    val nodeType: PlaybookNodeType,
    val nodeTitle: String,
    val stepIndex: Int,
    val totalSteps: Int,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * High-performance synthesized micro-acoustic audio engine generating distinct sonic identities
 * for multi-app flowchart node execution with customizable pitch, volume, and harmonic progressions.
 */
object FlowchartAudioEngine {

    const val SAMPLE_RATE = 24_000

    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FlowchartAudioFeedback").apply { isDaemon = true }
    }

    private val _lastPlaybackEvent = MutableStateFlow<FlowchartAudioPlaybackEvent?>(null)
    val lastPlaybackEvent: StateFlow<FlowchartAudioPlaybackEvent?> = _lastPlaybackEvent.asStateFlow()

    // Pentatonic & Major scale harmonic ratios for progressive step completion
    private val SCALE_RATIOS = floatArrayOf(
        1.000f, // Root (C)
        1.122f, // Maj 2nd (D)
        1.260f, // Maj 3rd (E)
        1.335f, // 4th (F)
        1.498f, // 5th (G)
        1.682f, // Maj 6th (A)
        1.888f, // Maj 7th (B)
        2.000f  // Octave (C')
    )

    fun playNodeSuccessAudio(
        context: Context,
        node: PlaybookNode,
        stepIndex: Int,
        totalSteps: Int,
        config: FlowchartAudioConfig = FlowchartAudioConfig()
    ) {
        if (config.hapticsEnabled) {
            triggerNodeHaptic(context.applicationContext, node.type)
        }
        if (!config.isEffectivelyAudible) return

        val pcm = synthesizeNodeSound(
            pack = config.soundPack,
            nodeType = node.type,
            stepIndex = stepIndex,
            totalSteps = totalSteps,
            volume = config.volume,
            pitchMultiplier = config.pitchMultiplier,
            melodicProgression = config.melodicProgressionEnabled
        )

        _lastPlaybackEvent.value = FlowchartAudioPlaybackEvent(
            soundPack = config.soundPack,
            nodeType = node.type,
            nodeTitle = node.title,
            stepIndex = stepIndex,
            totalSteps = totalSteps
        )

        playPcmAsync(context.applicationContext, pcm)
    }

    fun auditionSoundPack(
        context: Context,
        pack: FlowchartAudioSoundPack,
        nodeType: PlaybookNodeType = PlaybookNodeType.TAP_ELEMENT,
        config: FlowchartAudioConfig = FlowchartAudioConfig()
    ) {
        if (config.hapticsEnabled) {
            triggerNodeHaptic(context.applicationContext, nodeType)
        }
        if (!pack.isAudible) return

        val pcm = synthesizeNodeSound(
            pack = pack,
            nodeType = nodeType,
            stepIndex = 0,
            totalSteps = 1,
            volume = config.volume,
            pitchMultiplier = config.pitchMultiplier,
            melodicProgression = false
        )

        _lastPlaybackEvent.value = FlowchartAudioPlaybackEvent(
            soundPack = pack,
            nodeType = nodeType,
            nodeTitle = "Audition: ${pack.displayName}",
            stepIndex = 0,
            totalSteps = 1
        )

        playPcmAsync(context.applicationContext, pcm)
    }

    fun synthesizeNodeSound(
        pack: FlowchartAudioSoundPack,
        nodeType: PlaybookNodeType,
        stepIndex: Int = 0,
        totalSteps: Int = 1,
        volume: Float = FlowchartAudioDefaults.DEFAULT_VOLUME,
        pitchMultiplier: Float = FlowchartAudioDefaults.DEFAULT_PITCH_MULTIPLIER,
        melodicProgression: Boolean = true
    ): ShortArray {
        if (!pack.isAudible) return ShortArray(0)

        val safeVolume = FlowchartAudioDefaults.normalizeVolume(volume)
        val safePitch = FlowchartAudioDefaults.normalizePitchMultiplier(pitchMultiplier)

        val scaleRatio = if (melodicProgression && totalSteps > 1) {
            val idx = (stepIndex.coerceAtLeast(0)) % SCALE_RATIOS.size
            SCALE_RATIOS[idx]
        } else {
            1.0f
        }

        val baseFreq = (pack.baseFrequencyHz * safePitch * scaleRatio).coerceIn(120f, 4800f)

        return when (pack.waveform) {
            FlowchartAudioWaveform.FM_SYNTH -> synthesizeFmSynth(baseFreq, nodeType, safeVolume)
            FlowchartAudioWaveform.CRYSTAL_BELL -> synthesizeCrystalBell(baseFreq, nodeType, safeVolume)
            FlowchartAudioWaveform.SQUARE_8BIT -> synthesizeSquare8Bit(baseFreq, nodeType, safeVolume)
            FlowchartAudioWaveform.MARIMBA_WOOD -> synthesizeMarimbaWood(baseFreq, nodeType, safeVolume)
            FlowchartAudioWaveform.QUANTUM_CHIRP -> synthesizeQuantumChirp(baseFreq, nodeType, safeVolume)
            FlowchartAudioWaveform.MINIMAL_CLICK -> synthesizeMinimalClick(baseFreq, nodeType, safeVolume)
            FlowchartAudioWaveform.SILENT -> ShortArray(0)
        }
    }

    private fun synthesizeFmSynth(baseFreq: Float, nodeType: PlaybookNodeType, volume: Float): ShortArray {
        val durationMs = when (nodeType) {
            PlaybookNodeType.ASSERT_CONDITION -> 160
            PlaybookNodeType.AI_REASONING -> 180
            PlaybookNodeType.TYPE_TEXT -> 90
            else -> 120
        }
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val samples = ShortArray(sampleCount)
        val modRatio = when (nodeType) {
            PlaybookNodeType.AI_REASONING -> 2.01f
            PlaybookNodeType.LAUNCH_APP -> 1.50f
            else -> 2.76f
        }
        val modFreq = baseFreq * modRatio
        val maxAmp = (28000f * volume).coerceIn(1000f, 32000f)

        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val progress = i.toFloat() / sampleCount
            val env = exp(-progress * 4.8f) * (1f - progress * 0.1f)
            val mod = sin(2.0 * PI * modFreq * t) * (1.8f * env)
            val carrier = sin(2.0 * PI * baseFreq * t + mod)
            val harmonic = 0.25f * sin(2.0 * PI * (baseFreq * 1.5f) * t) * env
            val sampleVal = ((carrier + harmonic) * maxAmp * env).roundToInt().coerceIn(-32767, 32767)
            samples[i] = sampleVal.toShort()
        }
        return samples
    }

    private fun synthesizeCrystalBell(baseFreq: Float, nodeType: PlaybookNodeType, volume: Float): ShortArray {
        val durationMs = when (nodeType) {
            PlaybookNodeType.ASSERT_CONDITION -> 220
            PlaybookNodeType.AI_REASONING -> 240
            else -> 150
        }
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val samples = ShortArray(sampleCount)
        val maxAmp = (26000f * volume).coerceIn(1000f, 32000f)

        // Glass harmonics: fundamental, minor third/fifth, octave, high shimmer
        val h1 = baseFreq
        val h2 = baseFreq * 2.756f
        val h3 = baseFreq * 5.404f

        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val progress = i.toFloat() / sampleCount
            val env1 = exp(-progress * 3.6f)
            val env2 = exp(-progress * 6.2f)
            val env3 = exp(-progress * 9.8f)

            val v1 = sin(2.0 * PI * h1 * t) * env1 * 0.70f
            val v2 = sin(2.0 * PI * h2 * t) * env2 * 0.22f
            val v3 = sin(2.0 * PI * h3 * t) * env3 * 0.12f
            val sampleVal = ((v1 + v2 + v3) * maxAmp).roundToInt().coerceIn(-32767, 32767)
            samples[i] = sampleVal.toShort()
        }
        return samples
    }

    private fun synthesizeSquare8Bit(baseFreq: Float, nodeType: PlaybookNodeType, volume: Float): ShortArray {
        val durationMs = when (nodeType) {
            PlaybookNodeType.TYPE_TEXT -> 70
            PlaybookNodeType.ASSERT_CONDITION -> 150
            else -> 100
        }
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val samples = ShortArray(sampleCount)
        val maxAmp = (22000f * volume).coerceIn(800f, 30000f)

        // Quick retro arpeggio pitch step for 8-bit celebratory chirp
        val midSample = sampleCount / 2
        val freq1 = baseFreq
        val freq2 = baseFreq * 1.50f // Perfect 5th jump

        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val activeFreq = if (i < midSample) freq1 else freq2
            val progress = i.toFloat() / sampleCount
            val env = (1f - progress * 0.85f).coerceAtLeast(0f)
            val phase = (activeFreq * t) % 1.0f
            val square = if (phase < 0.5f) 1.0f else -1.0f
            val sampleVal = (square * maxAmp * env).roundToInt().coerceIn(-32767, 32767)
            samples[i] = sampleVal.toShort()
        }
        return samples
    }

    private fun synthesizeMarimbaWood(baseFreq: Float, nodeType: PlaybookNodeType, volume: Float): ShortArray {
        val durationMs = when (nodeType) {
            PlaybookNodeType.ASSERT_CONDITION -> 140
            PlaybookNodeType.TYPE_TEXT -> 65
            else -> 105
        }
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val samples = ShortArray(sampleCount)
        val maxAmp = (29000f * volume).coerceIn(1000f, 32000f)

        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val progress = i.toFloat() / sampleCount
            // Woody marimba: steep attack, warm body decay, 3.9x overtone strike
            val attack = (progress * 18f).coerceAtMost(1f)
            val decay = exp(-progress * 6.5f)
            val env = attack * decay
            val fund = sin(2.0 * PI * baseFreq * t) * 0.85f
            val overtone = sin(2.0 * PI * (baseFreq * 3.92f) * t) * exp(-progress * 12f) * 0.20f
            val sampleVal = ((fund + overtone) * maxAmp * env).roundToInt().coerceIn(-32767, 32767)
            samples[i] = sampleVal.toShort()
        }
        return samples
    }

    private fun synthesizeQuantumChirp(baseFreq: Float, nodeType: PlaybookNodeType, volume: Float): ShortArray {
        val durationMs = when (nodeType) {
            PlaybookNodeType.AI_REASONING -> 190
            PlaybookNodeType.ASSERT_CONDITION -> 170
            else -> 125
        }
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val samples = ShortArray(sampleCount)
        val maxAmp = (27000f * volume).coerceIn(1000f, 32000f)

        for (i in 0 until sampleCount) {
            val progress = i.toFloat() / sampleCount
            val t = i.toFloat() / SAMPLE_RATE
            // Frequency sweep upwards with sub-harmonic body
            val sweptFreq = baseFreq * (0.8f + progress * 0.85f)
            val env = sin(progress * PI.toFloat()) * exp(-progress * 2.8f)
            val main = sin(2.0 * PI * sweptFreq * t)
            val sub = sin(2.0 * PI * (sweptFreq * 0.5f) * t) * 0.35f
            val sampleVal = ((main + sub) * maxAmp * env).roundToInt().coerceIn(-32767, 32767)
            samples[i] = sampleVal.toShort()
        }
        return samples
    }

    private fun synthesizeMinimalClick(baseFreq: Float, nodeType: PlaybookNodeType, volume: Float): ShortArray {
        val durationMs = 38
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val samples = ShortArray(sampleCount)
        val maxAmp = (25000f * volume).coerceIn(800f, 32000f)

        for (i in 0 until sampleCount) {
            val progress = i.toFloat() / sampleCount
            val t = i.toFloat() / SAMPLE_RATE
            val env = exp(-progress * 14f)
            val carrier = sin(2.0 * PI * baseFreq * t)
            val sampleVal = (carrier * maxAmp * env).roundToInt().coerceIn(-32767, 32767)
            samples[i] = sampleVal.toShort()
        }
        return samples
    }

    private fun triggerNodeHaptic(context: Context, nodeType: PlaybookNodeType) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (nodeType) {
                    PlaybookNodeType.ASSERT_CONDITION -> VibrationEffect.createOneShot(24L, 190)
                    PlaybookNodeType.LAUNCH_APP -> VibrationEffect.createOneShot(18L, 160)
                    PlaybookNodeType.TYPE_TEXT -> VibrationEffect.createOneShot(10L, 110)
                    else -> VibrationEffect.createOneShot(14L, 140)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(14L)
            }
        }
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun playPcmAsync(context: Context, samples: ShortArray) {
        if (samples.isEmpty()) return
        audioExecutor.execute {
            var track: AudioTrack? = null
            var played = false
            runCatching {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(samples.size * 2)
                val targetSamples = ((minBuf + 1) / 2).coerceAtLeast(samples.size)
                val padded = if (targetSamples > samples.size) {
                    ShortArray(targetSamples).also { samples.copyInto(it) }
                } else {
                    samples
                }
                val byteCount = padded.size * 2
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(byteCount)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                val t = track
                if (t != null && t.state == AudioTrack.STATE_INITIALIZED) {
                    t.write(padded, 0, padded.size)
                    t.play()
                    played = true
                    val sleepMs = ((samples.size * 1000L) / SAMPLE_RATE) + 24L
                    Thread.sleep(sleepMs)
                    t.stop()
                }
            }
            runCatching { track?.release() }
            if (!played) {
                runCatching {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.playSoundEffect(SoundEffectConstants.CLICK, 0.40f)
                }
            }
        }
    }
}
