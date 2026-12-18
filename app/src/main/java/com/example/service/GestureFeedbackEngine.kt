package com.example.service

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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Provides subtle synthesized micro-acoustic click effects and crisp tactile haptic feedback
 * whenever remote touch automation or preview gestures are simulated on the device screen.
 */
object GestureFeedbackEngine {

    private const val SAMPLE_RATE = 24_000
    private val audioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GestureAudioFeedback").apply { isDaemon = true }
    }

    private val tapPcm: ShortArray by lazy { synthesizeTapTick(freqHz = 1420.0, overtoneHz = 2840.0, durationMs = 20, gain = 0.24) }
    private val doubleTapPcm: ShortArray by lazy { synthesizeDoubleTapTick() }
    private val longPressPcm: ShortArray by lazy { synthesizeTapTick(freqHz = 660.0, overtoneHz = 990.0, durationMs = 36, gain = 0.26) }
    private val swipePcm: ShortArray by lazy { synthesizeSwipeGlide(startHz = 740.0, endHz = 1340.0, durationMs = 48, gain = 0.20) }
    private val pinchPcm: ShortArray by lazy { synthesizeHarmonicChime(freq1 = 980.0, freq2 = 1470.0, durationMs = 38, gain = 0.21) }
    private val warningAlertPcm: ShortArray by lazy { synthesizeWarningLatencyAlert() }
    private val criticalAlertPcm: ShortArray by lazy { synthesizeCriticalLatencyAlert() }
    private val connectorLinkedPcm: ShortArray by lazy { synthesizeConnectorLinkedChime() }
    private val lastLatencyAlertMs = AtomicLong(0L)
    private val lastConnectorLinkCueMs = AtomicLong(0L)

    fun playConnectorLinkedFeedback(
        context: Context,
        audioEnabled: Boolean,
        hapticsEnabled: Boolean,
        bypassCooldown: Boolean = false
    ) {
        if (!audioEnabled && !hapticsEnabled) return
        val now = System.currentTimeMillis()
        if (!bypassCooldown) {
            while (true) {
                val prev = lastConnectorLinkCueMs.get()
                if (now - prev < 3_500L) return
                if (lastConnectorLinkCueMs.compareAndSet(prev, now)) break
            }
        } else {
            lastConnectorLinkCueMs.set(now)
        }

        val appCtx = context.applicationContext
        if (hapticsEnabled) {
            triggerConnectorLinkVibration(appCtx)
        }
        if (audioEnabled) {
            playPcmAsync(appCtx, connectorLinkedPcm)
        }
    }

    fun playLatencyThresholdAlert(
        context: Context,
        isCritical: Boolean,
        audioEnabled: Boolean,
        vibrationEnabled: Boolean,
        bypassCooldown: Boolean = false
    ) {
        if (!audioEnabled && !vibrationEnabled) return
        val now = System.currentTimeMillis()
        if (!bypassCooldown) {
            val prev = lastLatencyAlertMs.get()
            if (now - prev < 1_400L) return
        }
        lastLatencyAlertMs.set(now)

        val appCtx = context.applicationContext
        if (vibrationEnabled) {
            triggerLatencyAlertVibration(appCtx, isCritical = isCritical)
        }
        if (audioEnabled) {
            playPcmAsync(appCtx, if (isCritical) criticalAlertPcm else warningAlertPcm)
        }
    }

    fun playGestureFeedback(
        context: Context,
        type: GestureVisualType,
        audioEnabled: Boolean,
        hapticsEnabled: Boolean
    ) {
        if (hapticsEnabled) {
            triggerHaptics(context.applicationContext, type)
        }
        if (audioEnabled) {
            val pcm = when (type) {
                GestureVisualType.TAP,
                GestureVisualType.NODE_CLICK -> tapPcm
                GestureVisualType.DOUBLE_TAP -> doubleTapPcm
                GestureVisualType.LONG_PRESS,
                GestureVisualType.DRAG_DROP -> longPressPcm
                GestureVisualType.SWIPE,
                GestureVisualType.SCROLL -> swipePcm
                GestureVisualType.PINCH_IN,
                GestureVisualType.PINCH_OUT,
                GestureVisualType.MULTI_TOUCH -> pinchPcm
                GestureVisualType.BACK,
                GestureVisualType.NAVIGATION,
                GestureVisualType.TEXT_INPUT -> tapPcm
            }
            playPcmAsync(context.applicationContext, pcm)
        }
    }

    private fun triggerHaptics(context: Context, type: GestureVisualType) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val effectId = when (type) {
                    GestureVisualType.TAP,
                    GestureVisualType.NODE_CLICK -> VibrationEffect.EFFECT_CLICK
                    GestureVisualType.DOUBLE_TAP -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    GestureVisualType.LONG_PRESS,
                    GestureVisualType.DRAG_DROP -> VibrationEffect.EFFECT_HEAVY_CLICK
                    GestureVisualType.SWIPE,
                    GestureVisualType.SCROLL -> VibrationEffect.EFFECT_TICK
                    GestureVisualType.PINCH_IN,
                    GestureVisualType.PINCH_OUT,
                    GestureVisualType.MULTI_TOUCH -> VibrationEffect.EFFECT_TICK
                    GestureVisualType.BACK,
                    GestureVisualType.NAVIGATION,
                    GestureVisualType.TEXT_INPUT -> VibrationEffect.EFFECT_CLICK
                }
                vibrator.vibrate(VibrationEffect.createPredefined(effectId))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (type) {
                    GestureVisualType.DOUBLE_TAP -> VibrationEffect.createWaveform(
                        longArrayOf(0L, 14L, 52L, 16L),
                        intArrayOf(0, 120, 0, 145),
                        -1
                    )
                    GestureVisualType.LONG_PRESS,
                    GestureVisualType.DRAG_DROP -> VibrationEffect.createOneShot(28L, 150)
                    GestureVisualType.SWIPE,
                    GestureVisualType.PINCH_IN,
                    GestureVisualType.PINCH_OUT,
                    GestureVisualType.MULTI_TOUCH -> VibrationEffect.createOneShot(14L, 95)
                    else -> VibrationEffect.createOneShot(16L, 125)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(18L)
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

                val t = track ?: return@runCatching
                if (t.state == AudioTrack.STATE_INITIALIZED) {
                    t.write(padded, 0, padded.size)
                    t.play()
                    played = true
                    val sleepMs = ((samples.size * 1000L) / SAMPLE_RATE) + 32L
                    Thread.sleep(sleepMs)
                    t.stop()
                }
            }
            runCatching { track?.release() }
            if (!played) {
                runCatching {
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.playSoundEffect(SoundEffectConstants.CLICK, 0.35f)
                }
            }
        }
    }

    private fun synthesizeTapTick(
        freqHz: Double,
        overtoneHz: Double,
        durationMs: Int,
        gain: Double
    ): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (i.toDouble() / 16.0).coerceAtMost(1.0)
            val decay = exp(-t * (1000.0 / durationMs) * 4.8)
            val wave = 0.72 * sin(2.0 * PI * freqHz * t) + 0.28 * sin(2.0 * PI * overtoneHz * t)
            out[i] = (wave * attack * decay * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun synthesizeDoubleTapTick(): ShortArray {
        val first = synthesizeTapTick(freqHz = 1360.0, overtoneHz = 2720.0, durationMs = 17, gain = 0.22)
        val gapSamples = (SAMPLE_RATE * 54) / 1000
        val second = synthesizeTapTick(freqHz = 1640.0, overtoneHz = 3280.0, durationMs = 18, gain = 0.24)
        val out = ShortArray(first.size + gapSamples + second.size)
        first.copyInto(out, 0)
        second.copyInto(out, first.size + gapSamples)
        return out
    }

    private fun synthesizeSwipeGlide(
        startHz: Double,
        endHz: Double,
        durationMs: Int,
        gain: Double
    ): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val frac = i.toDouble() / count.coerceAtLeast(1)
            val freq = startHz + (endHz - startHz) * frac
            phase += (2.0 * PI * freq) / SAMPLE_RATE
            val window = sin(PI * frac) // Smooth Hann-like swell
            out[i] = (sin(phase) * window * window * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun synthesizeHarmonicChime(
        freq1: Double,
        freq2: Double,
        durationMs: Int,
        gain: Double
    ): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val attack = (i.toDouble() / 20.0).coerceAtMost(1.0)
            val decay = exp(-t * (1000.0 / durationMs) * 4.2)
            val wave = 0.55 * sin(2.0 * PI * freq1 * t) + 0.45 * sin(2.0 * PI * freq2 * t)
            out[i] = (wave * attack * decay * gain * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun triggerLatencyAlertVibration(context: Context, isCritical: Boolean) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val timings = if (isCritical) {
                longArrayOf(0L, 120L, 65L, 120L, 65L, 185L)
            } else {
                longArrayOf(0L, 90L, 70L, 95L)
            }
            val amplitudes = if (isCritical) {
                intArrayOf(0, 220, 0, 235, 0, 255)
            } else {
                intArrayOf(0, 175, 0, 200)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        }
    }

    private fun synthesizeWarningLatencyAlert(): ShortArray {
        val tone1 = synthesizeHarmonicChime(freq1 = 880.0, freq2 = 1320.0, durationMs = 85, gain = 0.34)
        val gap = ShortArray((SAMPLE_RATE * 45) / 1000)
        val tone2 = synthesizeHarmonicChime(freq1 = 660.0, freq2 = 990.0, durationMs = 115, gain = 0.36)
        return concatPcm(tone1, gap, tone2)
    }

    private fun synthesizeCriticalLatencyAlert(): ShortArray {
        val tone1 = synthesizeHarmonicChime(freq1 = 1175.0, freq2 = 1760.0, durationMs = 75, gain = 0.38)
        val gap = ShortArray((SAMPLE_RATE * 35) / 1000)
        val tone2 = synthesizeHarmonicChime(freq1 = 988.0, freq2 = 1480.0, durationMs = 75, gain = 0.38)
        val tone3 = synthesizeHarmonicChime(freq1 = 1397.0, freq2 = 2093.0, durationMs = 120, gain = 0.42)
        return concatPcm(tone1, gap, tone2, gap, tone3)
    }

    private fun triggerConnectorLinkVibration(context: Context) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val timings = longArrayOf(0L, 12L, 48L, 22L)
            val amplitudes = intArrayOf(0, 85, 0, 145)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        }
    }

    private fun synthesizeConnectorLinkedChime(): ShortArray {
        val note1 = synthesizeHarmonicChime(freq1 = 659.25, freq2 = 988.88, durationMs = 62, gain = 0.19)
        val gap = ShortArray((SAMPLE_RATE * 26) / 1000)
        val note2 = synthesizeHarmonicChime(freq1 = 880.0, freq2 = 1318.51, durationMs = 96, gain = 0.22)
        return concatPcm(note1, gap, note2)
    }

    private fun concatPcm(vararg chunks: ShortArray): ShortArray {
        val total = chunks.sumOf { it.size }
        val out = ShortArray(total)
        var offset = 0
        chunks.forEach { chunk ->
            chunk.copyInto(out, offset)
            offset += chunk.size
        }
        return out
    }
}
