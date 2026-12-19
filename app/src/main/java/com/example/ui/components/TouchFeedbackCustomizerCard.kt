package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.TouchFeedbackDefaults
import com.example.service.GestureVisualType
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

private data class HapticPreset(val label: String, val intensity: Float)
private data class ClickFreqPreset(val label: String, val hz: Int)

private val HAPTIC_PRESETS = listOf(
    HapticPreset("Feather 30%", 0.30f),
    HapticPreset("Balanced 65%", 0.65f),
    HapticPreset("Firm 90%", 0.90f),
    HapticPreset("Max 100%", 1.00f)
)

private val CLICK_FREQ_PRESETS = listOf(
    ClickFreqPreset("Warm 750 Hz", 750),
    ClickFreqPreset("Glass 1420 Hz", 1420),
    ClickFreqPreset("Crystal 1950 Hz", 1950),
    ClickFreqPreset("Spark 2400 Hz", 2400)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TouchFeedbackCustomizerCard(
    gestureAudioEnabled: Boolean,
    gestureHapticsEnabled: Boolean,
    hapticIntensity: Float,
    clickFrequencyHz: Int,
    onToggleGestureAudio: (Boolean) -> Unit,
    onToggleGestureHaptics: (Boolean) -> Unit,
    onUpdateHapticIntensity: (Float, Boolean) -> Unit,
    onUpdateClickFrequencyHz: (Int, Boolean) -> Unit,
    onPreviewFeedback: (GestureVisualType) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var sliderIntensity by remember(hapticIntensity) {
        mutableFloatStateOf(TouchFeedbackDefaults.normalizeHapticIntensity(hapticIntensity))
    }
    var sliderFreqHz by remember(clickFrequencyHz) {
        mutableIntStateOf(TouchFeedbackDefaults.normalizeClickFrequencyHz(clickFrequencyHz))
    }
    val waveformPulse = remember { Animatable(0.35f) }

    LaunchedEffect(sliderFreqHz, sliderIntensity) {
        waveformPulse.snapTo(1f)
        waveformPulse.animateTo(
            targetValue = 0.35f,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
        )
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val intensityPct = (sliderIntensity * 100f).roundToInt().coerceIn(15, 100)
    val intensityDescriptor = when {
        intensityPct < 38 -> "Feather"
        intensityPct < 72 -> "Balanced"
        intensityPct < 94 -> "Firm"
        else -> "Max Pulse"
    }
    val timbreDescriptor = when {
        sliderFreqHz < 900 -> "Warm Wood"
        sliderFreqHz < 1300 -> "Soft Ceramic"
        sliderFreqHz < 1800 -> "Glass Tick"
        sliderFreqHz < 2250 -> "Crystal Ping"
        else -> "Spark Micro"
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("touch_feedback_customizer_card"),
        accentColor = primary,
        borderColor = primary.copy(alpha = 0.42f),
        borderWidth = 1.2.dp,
        maxTiltDeg = 5.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Reset action
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.5f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.touch_fb_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.touch_fb_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onResetDefaults,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("touch_feedback_reset_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.touch_fb_reset_desc),
                        tint = primary
                    )
                }
            }

            // Master Enable Switches (Haptics & Synthesized Clicks)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(
                        base = MaterialTheme.colorScheme.surfaceContainerLow,
                        accent = if (gestureHapticsEnabled) primary else androidx.compose.ui.graphics.Color.Unspecified
                    ),
                    border = glassBorderStroke(accent = primary, isHighlighted = gestureHapticsEnabled)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Vibration,
                                contentDescription = null,
                                tint = if (gestureHapticsEnabled) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.touch_fb_haptics_toggle),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = gestureHapticsEnabled,
                            onCheckedChange = onToggleGestureHaptics,
                            modifier = Modifier.testTag("touch_feedback_haptics_switch")
                        )
                    }
                }

                Surface(
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(
                        base = MaterialTheme.colorScheme.surfaceContainerLow,
                        accent = if (gestureAudioEnabled) tertiary else androidx.compose.ui.graphics.Color.Unspecified
                    ),
                    border = glassBorderStroke(accent = tertiary, isHighlighted = gestureAudioEnabled)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = if (gestureAudioEnabled) tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.touch_fb_audio_toggle),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = gestureAudioEnabled,
                            onCheckedChange = onToggleGestureAudio,
                            modifier = Modifier.testTag("touch_feedback_audio_switch")
                        )
                    }
                }
            }

            // 1. Haptic Intensity Customizer Section
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(accent = primary),
                border = glassBorderStroke(accent = primary)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.touch_fb_intensity_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = primary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, primary.copy(alpha = 0.42f))
                        ) {
                            Text(
                                text = "$intensityPct% • $intensityDescriptor",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Haptic Amplitude Bar Visualizer
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                    ) {
                        val barCount = 18
                        val gap = 4.dp.toPx()
                        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
                        val activeBars = (sliderIntensity * barCount).roundToInt().coerceIn(1, barCount)
                        for (i in 0 until barCount) {
                            val active = gestureHapticsEnabled && i < activeBars
                            val frac = (i + 1) / barCount.toFloat()
                            val h = size.height * (0.28f + 0.72f * frac)
                            val x = i * (barWidth + gap)
                            val y = size.height - h
                            drawRoundRect(
                                color = when {
                                    !active -> primary.copy(alpha = 0.14f)
                                    frac > 0.82f -> tertiary
                                    else -> primary
                                },
                                topLeft = Offset(x, y),
                                size = Size(barWidth, h),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                            )
                        }
                    }

                    Slider(
                        value = sliderIntensity,
                        onValueChange = { raw ->
                            sliderIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(raw)
                        },
                        onValueChangeFinished = {
                            onUpdateHapticIntensity(sliderIntensity, gestureHapticsEnabled)
                        },
                        enabled = gestureHapticsEnabled,
                        valueRange = TouchFeedbackDefaults.MIN_HAPTIC_INTENSITY..TouchFeedbackDefaults.MAX_HAPTIC_INTENSITY,
                        colors = SliderDefaults.colors(
                            thumbColor = primary,
                            activeTrackColor = primary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("haptic_intensity_slider")
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HAPTIC_PRESETS.forEach { preset ->
                            val selected = kotlin.math.abs(sliderIntensity - preset.intensity) < 0.04f
                            FilterChip(
                                selected = selected,
                                enabled = gestureHapticsEnabled,
                                onClick = {
                                    sliderIntensity = preset.intensity
                                    onUpdateHapticIntensity(preset.intensity, true)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("haptic_preset_${(preset.intensity * 100).roundToInt()}"),
                                label = {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // 2. Synthesized Click Frequency Customizer Section
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(accent = tertiary),
                border = glassBorderStroke(accent = tertiary)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.touch_fb_freq_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = tertiary.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, tertiary.copy(alpha = 0.42f))
                        ) {
                            Text(
                                text = "$sliderFreqHz Hz • $timbreDescriptor",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = tertiary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Synthesized Damped Harmonic Waveform Visualizer
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        val midY = size.height / 2f
                        drawLine(
                            color = tertiary.copy(alpha = 0.18f),
                            start = Offset(0f, midY),
                            end = Offset(size.width, midY),
                            strokeWidth = 1.dp.toPx()
                        )
                        val cycles = 3.0 + ((sliderFreqHz - TouchFeedbackDefaults.MIN_CLICK_FREQ_HZ).toDouble() /
                            (TouchFeedbackDefaults.MAX_CLICK_FREQ_HZ - TouchFeedbackDefaults.MIN_CLICK_FREQ_HZ)) * 11.0
                        val steps = 110
                        val ampScale = if (gestureAudioEnabled) {
                            (0.55f + 0.45f * waveformPulse.value) * (size.height * 0.44f)
                        } else {
                            size.height * 0.14f
                        }
                        val wavePath = Path()
                        for (i in 0..steps) {
                            val frac = i.toDouble() / steps
                            val x = (frac * size.width).toFloat()
                            val attack = (frac * 10.0).coerceAtMost(1.0)
                            val decay = exp(-frac * 4.2)
                            val sample = (0.72 * sin(2.0 * PI * cycles * frac) +
                                0.28 * sin(4.0 * PI * cycles * frac)) * attack * decay
                            val y = midY - (sample * ampScale).toFloat()
                            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        }
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    tertiary,
                                    secondary,
                                    tertiary.copy(alpha = 0.35f)
                                )
                            ),
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    Slider(
                        value = sliderFreqHz.toFloat(),
                        onValueChange = { raw ->
                            sliderFreqHz = ((raw.roundToInt() + 5) / 10 * 10)
                                .coerceIn(TouchFeedbackDefaults.MIN_CLICK_FREQ_HZ, TouchFeedbackDefaults.MAX_CLICK_FREQ_HZ)
                        },
                        onValueChangeFinished = {
                            onUpdateClickFrequencyHz(sliderFreqHz, gestureAudioEnabled)
                        },
                        enabled = gestureAudioEnabled,
                        valueRange = TouchFeedbackDefaults.MIN_CLICK_FREQ_HZ.toFloat()..TouchFeedbackDefaults.MAX_CLICK_FREQ_HZ.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = tertiary,
                            activeTrackColor = tertiary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("click_frequency_slider")
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CLICK_FREQ_PRESETS.forEach { preset ->
                            val selected = kotlin.math.abs(sliderFreqHz - preset.hz) <= 15
                            FilterChip(
                                selected = selected,
                                enabled = gestureAudioEnabled,
                                onClick = {
                                    sliderFreqHz = preset.hz
                                    onUpdateClickFrequencyHz(preset.hz, true)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("click_freq_preset_${preset.hz}"),
                                label = {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // 3. Interactive Live Test Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            waveformPulse.snapTo(1f)
                            waveformPulse.animateTo(0.35f)
                        }
                        onPreviewFeedback(GestureVisualType.TAP)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("touch_feedback_test_tap_btn"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.touch_fb_test_tap),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            waveformPulse.snapTo(1f)
                            waveformPulse.animateTo(0.35f)
                        }
                        onPreviewFeedback(GestureVisualType.DOUBLE_TAP)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("touch_feedback_test_double_btn"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.touch_fb_test_double),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            waveformPulse.snapTo(1f)
                            waveformPulse.animateTo(0.35f)
                        }
                        onPreviewFeedback(GestureVisualType.SWIPE)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("touch_feedback_test_swipe_btn"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.touch_fb_test_swipe),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
