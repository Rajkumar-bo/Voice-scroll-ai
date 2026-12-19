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
import com.example.data.AppStateRegistry
import com.example.data.TouchFeedbackDefaults
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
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

    private data class PcmVoiceBank(
        val quantizedFreqHz: Int,
        val tapPcm: ShortArray,
        val touchDownPcm: ShortArray,
        val dragTickPcm: ShortArray,
        val doubleTapPcm: ShortArray,
        val longPressPcm: ShortArray,
        val swipePcm: ShortArray,
        val pinchPcm: ShortArray
    )

    private val bankLock = Any()
    private val voiceBankCache = object : LinkedHashMap<Int, PcmVoiceBank>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PcmVoiceBank>?): Boolean = size > 8
    }

    private val warningAlertPcm: ShortArray by lazy { synthesizeWarningLatencyAlert() }
    private val criticalAlertPcm: ShortArray by lazy { synthesizeCriticalLatencyAlert() }
    private val connectorLinkedPcm: ShortArray by lazy { synthesizeConnectorLinkedChime() }
    private val lastLatencyAlertMs = AtomicLong(0L)
    private val lastConnectorLinkCueMs = AtomicLong(0L)
    private val lastMirrorTouchDownMs = AtomicLong(0L)
    private val lastMirrorDragTickMs = AtomicLong(0L)
    private val recentEventIdsLock = Any()
    private val recentEventIds = LinkedHashSet<String>()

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

    /**
     * Plays subtle synthesized haptic and micro-acoustic click feedback for a synthesized
     * accessibility or preview touch gesture. Optionally records [eventId] so screen mirror
     * observers do not duplicate feedback for the same event.
     */
    fun playGestureFeedback(
        context: Context,
        type: GestureVisualType,
        audioEnabled: Boolean,
        hapticsEnabled: Boolean,
        eventId: String? = null,
        hapticIntensity: Float = AppStateRegistry.config.value.gestureHapticIntensity,
        clickFrequencyHz: Int = AppStateRegistry.config.value.gestureClickFrequencyHz
    ) {
        if (eventId != null) {
            markEventPlayed(eventId)
        }
        if (!audioEnabled && !hapticsEnabled) return
        val appCtx = context.applicationContext
        val normalizedIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(hapticIntensity)
        val normalizedFreqHz = TouchFeedbackDefaults.normalizeClickFrequencyHz(clickFrequencyHz)
        if (hapticsEnabled) {
            triggerHaptics(appCtx, type, normalizedIntensity)
        }
        if (audioEnabled) {
            playPcmAsync(appCtx, pcmForGestureType(type, normalizedFreqHz))
        }
    }

    /**
     * Plays feedback at most once per [event.id], allowing screen mirror composables to react
     * to synthesized remote/automated gestures without double-playing service-triggered cues.
     */
    fun playForVisualEventOnce(
        context: Context,
        event: GestureVisualEvent,
        audioEnabled: Boolean,
        hapticsEnabled: Boolean,
        hapticIntensity: Float = AppStateRegistry.config.value.gestureHapticIntensity,
        clickFrequencyHz: Int = AppStateRegistry.config.value.gestureClickFrequencyHz
    ): Boolean {
        if (!audioEnabled && !hapticsEnabled) return false
        if (!markEventPlayed(event.id)) return false
        val appCtx = context.applicationContext
        val normalizedIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(hapticIntensity)
        val normalizedFreqHz = TouchFeedbackDefaults.normalizeClickFrequencyHz(clickFrequencyHz)
        if (hapticsEnabled) {
            triggerHaptics(appCtx, event.type, normalizedIntensity)
        }
        if (audioEnabled) {
            playPcmAsync(appCtx, pcmForGestureType(event.type, normalizedFreqHz))
        }
        return true
    }

    /**
     * Subtle soft-glass pre-click feedback when touching down on an interactive screen mirror.
     */
    fun playScreenMirrorTouchDown(
        context: Context,
        audioEnabled: Boolean,
        hapticsEnabled: Boolean,
        hapticIntensity: Float = AppStateRegistry.config.value.gestureHapticIntensity,
        clickFrequencyHz: Int = AppStateRegistry.config.value.gestureClickFrequencyHz
    ) {
        if (!audioEnabled && !hapticsEnabled) return
        if (!tryAcquireThrottle(lastMirrorTouchDownMs, 55L)) return
        val appCtx = context.applicationContext
        val normalizedIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(hapticIntensity)
        val normalizedFreqHz = TouchFeedbackDefaults.normalizeClickFrequencyHz(clickFrequencyHz)
        if (hapticsEnabled) {
            triggerSubtleMicroHaptic(appCtx, baseDurationMs = 10L, baseAmplitude = 82, intensity = normalizedIntensity)
        }
        if (audioEnabled) {
            playPcmAsync(appCtx, voiceBankFor(normalizedFreqHz).touchDownPcm)
        }
    }

    /**
     * Gentle throttled tactile and micro-grain tick while dragging/swiping across the screen mirror.
     */
    fun playScreenMirrorDragTick(
        context: Context,
        audioEnabled: Boolean,
        hapticsEnabled: Boolean,
        hapticIntensity: Float = AppStateRegistry.config.value.gestureHapticIntensity,
        clickFrequencyHz: Int = AppStateRegistry.config.value.gestureClickFrequencyHz
    ) {
        if (!audioEnabled && !hapticsEnabled) return
        if (!tryAcquireThrottle(lastMirrorDragTickMs, 85L)) return
        val appCtx = context.applicationContext
        val normalizedIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(hapticIntensity)
        val normalizedFreqHz = TouchFeedbackDefaults.normalizeClickFrequencyHz(clickFrequencyHz)
        if (hapticsEnabled) {
            triggerSubtleMicroHaptic(appCtx, baseDurationMs = 8L, baseAmplitude = 64, intensity = normalizedIntensity)
        }
        if (audioEnabled) {
            playPcmAsync(appCtx, voiceBankFor(normalizedFreqHz).dragTickPcm)
        }
    }

    internal fun pcmForGestureType(
        type: GestureVisualType,
        clickFrequencyHz: Int = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
    ): ShortArray {
        val bank = voiceBankFor(clickFrequencyHz)
        return when (type) {
            GestureVisualType.TAP,
            GestureVisualType.NODE_CLICK -> bank.tapPcm
            GestureVisualType.DOUBLE_TAP -> bank.doubleTapPcm
            GestureVisualType.LONG_PRESS,
            GestureVisualType.DRAG_DROP -> bank.longPressPcm
            GestureVisualType.SWIPE,
            GestureVisualType.SCROLL -> bank.swipePcm
            GestureVisualType.PINCH_IN,
            GestureVisualType.PINCH_OUT,
            GestureVisualType.MULTI_TOUCH -> bank.pinchPcm
            GestureVisualType.BACK,
            GestureVisualType.NAVIGATION,
            GestureVisualType.TEXT_INPUT -> bank.tapPcm
        }
    }

    internal fun synthesizeMirrorTouchDownSample(
        clickFrequencyHz: Int = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
    ): ShortArray = voiceBankFor(clickFrequencyHz).touchDownPcm

    internal fun synthesizeMirrorDragTickSample(
        clickFrequencyHz: Int = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
    ): ShortArray = voiceBankFor(clickFrequencyHz).dragTickPcm

    fun computeScaledAmplitude(baseAmplitude: Int, intensity: Float): Int {
        val norm = TouchFeedbackDefaults.normalizeHapticIntensity(intensity)
        // Map 0.15..1.0 smoothly onto 1..255 with perceptual response
        val scaled = baseAmplitude * (0.28f + 1.05f * norm)
        return scaled.roundToInt().coerceIn(22, 255)
    }

    fun computeScaledDurationMs(baseDurationMs: Long, intensity: Float): Long {
        val norm = TouchFeedbackDefaults.normalizeHapticIntensity(intensity)
        val mult = 0.72f + 0.56f * norm
        return (baseDurationMs * mult).roundToInt().toLong().coerceIn(6L, 48L)
    }

    private fun voiceBankFor(rawFreqHz: Int): PcmVoiceBank {
        val safeFreq = TouchFeedbackDefaults.normalizeClickFrequencyHz(rawFreqHz)
        val quantized = ((safeFreq + 5) / 10) * 10
        synchronized(bankLock) {
            voiceBankCache[quantized]?.let { return it }
            val ratio = quantized.toDouble() / TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ.toDouble()
            val tapHz = quantized.toDouble()
            val touchDownHz = (1880.0 * ratio).coerceIn(550.0, 4200.0)
            val dragHz = (1120.0 * ratio).coerceIn(400.0, 3200.0)
            val longPressHz = (660.0 * ratio).coerceIn(260.0, 1800.0)
            val swipeStartHz = (740.0 * ratio).coerceIn(300.0, 2200.0)
            val swipeEndHz = (1340.0 * ratio).coerceIn(450.0, 3600.0)
            val pinchHz1 = (980.0 * ratio).coerceIn(360.0, 2600.0)
            val pinchHz2 = (1470.0 * ratio).coerceIn(540.0, 3900.0)

            val created = PcmVoiceBank(
                quantizedFreqHz = quantized,
                tapPcm = synthesizeTapTick(freqHz = tapHz, overtoneHz = tapHz * 2.0, durationMs = 20, gain = 0.24),
                touchDownPcm = synthesizeTapTick(freqHz = touchDownHz, overtoneHz = touchDownHz * 2.0, durationMs = 10, gain = 0.13),
                dragTickPcm = synthesizeTapTick(freqHz = dragHz, overtoneHz = dragHz * 2.0, durationMs = 8, gain = 0.08),
                doubleTapPcm = synthesizeDoubleTapTick(ratio),
                longPressPcm = synthesizeTapTick(freqHz = longPressHz, overtoneHz = longPressHz * 1.5, durationMs = 36, gain = 0.26),
                swipePcm = synthesizeSwipeGlide(startHz = swipeStartHz, endHz = swipeEndHz, durationMs = 48, gain = 0.20),
                pinchPcm = synthesizeHarmonicChime(freq1 = pinchHz1, freq2 = pinchHz2, durationMs = 38, gain = 0.21)
            )
            voiceBankCache[quantized] = created
            return created
        }
    }

    private fun markEventPlayed(eventId: String): Boolean {
        synchronized(recentEventIdsLock) {
            if (!recentEventIds.add(eventId)) return false
            while (recentEventIds.size > 64) {
                val oldest = recentEventIds.firstOrNull() ?: break
                recentEventIds.remove(oldest)
            }
            return true
        }
    }

    private fun tryAcquireThrottle(stamp: AtomicLong, minIntervalMs: Long): Boolean {
        val now = System.currentTimeMillis()
        while (true) {
            val prev = stamp.get()
            if (now - prev < minIntervalMs) return false
            if (stamp.compareAndSet(prev, now)) return true
        }
    }

    private fun triggerSubtleMicroHaptic(
        context: Context,
        baseDurationMs: Long,
        baseAmplitude: Int,
        intensity: Float
    ) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val durMs = computeScaledDurationMs(baseDurationMs, intensity)
            val amp = computeScaledAmplitude(baseAmplitude, intensity)
            val usePredefinedDefault = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                abs(intensity - TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY) < 0.05f &&
                !vibrator.hasAmplitudeControl()
            if (usePredefinedDefault) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durMs, amp))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durMs)
            }
        }
    }

    private fun triggerHaptics(
        context: Context,
        type: GestureVisualType,
        intensity: Float = TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY
    ) {
        runCatching {
            val vibrator = resolveVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return

            val supportsAmplitude = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator.hasAmplitudeControl()
            val isCustomized = abs(intensity - TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY) >= 0.05f

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !supportsAmplitude && !isCustomized) {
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
                    GestureVisualType.DOUBLE_TAP -> {
                        val d1 = computeScaledDurationMs(13L, intensity)
                        val d2 = computeScaledDurationMs(15L, intensity)
                        val a1 = computeScaledAmplitude(130, intensity)
                        val a2 = computeScaledAmplitude(160, intensity)
                        VibrationEffect.createWaveform(
                            longArrayOf(0L, d1, 52L, d2),
                            intArrayOf(0, a1, 0, a2),
                            -1
                        )
                    }
                    GestureVisualType.LONG_PRESS,
                    GestureVisualType.DRAG_DROP -> VibrationEffect.createOneShot(
                        computeScaledDurationMs(26L, intensity),
                        computeScaledAmplitude(175, intensity)
                    )
                    GestureVisualType.SWIPE,
                    GestureVisualType.SCROLL,
                    GestureVisualType.PINCH_IN,
                    GestureVisualType.PINCH_OUT,
                    GestureVisualType.MULTI_TOUCH -> VibrationEffect.createOneShot(
                        computeScaledDurationMs(13L, intensity),
                        computeScaledAmplitude(115, intensity)
                    )
                    else -> VibrationEffect.createOneShot(
                        computeScaledDurationMs(16L, intensity),
                        computeScaledAmplitude(145, intensity)
                    )
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(computeScaledDurationMs(18L, intensity))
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

    private fun synthesizeDoubleTapTick(pitchRatio: Double = 1.0): ShortArray {
        val f1 = (1360.0 * pitchRatio).coerceIn(450.0, 3200.0)
        val f2 = (1640.0 * pitchRatio).coerceIn(550.0, 3800.0)
        val first = synthesizeTapTick(freqHz = f1, overtoneHz = f1 * 2.0, durationMs = 17, gain = 0.22)
        val gapSamples = (SAMPLE_RATE * 54) / 1000
        val second = synthesizeTapTick(freqHz = f2, overtoneHz = f2 * 2.0, durationMs = 18, gain = 0.24)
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
