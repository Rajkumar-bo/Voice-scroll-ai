package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.playbook.FlowchartAudioDefaults
import com.example.playbook.FlowchartAudioEngine
import com.example.playbook.FlowchartAudioPlaybackEvent
import com.example.playbook.FlowchartAudioSoundPack
import com.example.playbook.PlaybookNodeType
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor
import kotlin.math.PI
import kotlin.math.sin

/**
 * Interactive Control Panel for Flowchart Node Execution Audio Sound Packs.
 * Allows users to choose distinct acoustic synthesis algorithms (Cyber Synth, Crystal Chime,
 * Arcade 8-Bit, Organic Marimba, Quantum Warp, Minimal Click, Muted), adjust master volume,
 * calibrate pitch tuning multipliers, toggle harmonic melodic scale progression, and
 * test synthesized sounds in real-time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowchartAudioCustomizerCard(
    currentSoundPack: FlowchartAudioSoundPack,
    audioEnabled: Boolean,
    volume: Float,
    pitchMultiplier: Float,
    nodeHapticsEnabled: Boolean,
    melodicProgressionEnabled: Boolean,
    onSelectSoundPack: (FlowchartAudioSoundPack) -> Unit,
    onToggleAudio: (Boolean) -> Unit,
    onUpdateVolume: (Float) -> Unit,
    onUpdatePitchMultiplier: (Float) -> Unit,
    onToggleNodeHaptics: (Boolean) -> Unit,
    onToggleMelodicProgression: (Boolean) -> Unit,
    onResetDefaults: () -> Unit,
    onAuditionPack: (FlowchartAudioSoundPack) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedDetails by remember { mutableStateOf(false) }
    var localVolume by remember(volume) { mutableFloatStateOf(volume) }
    var localPitch by remember(pitchMultiplier) { mutableFloatStateOf(pitchMultiplier) }

    val lastPlaybackEvent by FlowchartAudioEngine.lastPlaybackEvent.collectAsState()

    val pulseAnim = remember { Animatable(0f) }
    LaunchedEffect(lastPlaybackEvent) {
        if (lastPlaybackEvent != null) {
            pulseAnim.snapTo(1f)
            pulseAnim.animateTo(0f, animationSpec = tween(500, easing = FastOutSlowInEasing))
        }
    }

    val activePackColor = Color(currentSoundPack.accentColorHex)

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("flowchart_audio_customizer_card"),
        shape = RoundedCornerShape(20.dp),
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        borderColor = if (audioEnabled && currentSoundPack.isAudible) {
            activePackColor.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        accentColor = activePackColor,
        tiltMultiplier = 0.85f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = activePackColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, activePackColor.copy(alpha = 0.4f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (audioEnabled && currentSoundPack.isAudible) {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                },
                                contentDescription = null,
                                tint = if (audioEnabled && currentSoundPack.isAudible) activePackColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.flowchart_audio_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = activePackColor.copy(alpha = 0.2f)
                            ) {
                                Text(
                                    text = "${currentSoundPack.emoji} ${currentSoundPack.shortBadge}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = activePackColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.flowchart_audio_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onResetDefaults,
                        modifier = Modifier.testTag("reset_flowchart_audio_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset audio settings to defaults",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Switch(
                        checked = audioEnabled,
                        onCheckedChange = onToggleAudio,
                        modifier = Modifier.testTag("flowchart_audio_master_switch")
                    )
                }
            }

            // Quick Audition & Active Waveform Row
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = glassInnerPanelColor(),
                border = glassBorderStroke(
                    accent = activePackColor,
                    isHighlighted = pulseAnim.value > 0.05f
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Interactive Canvas Visualizer
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        LiveAudioWaveformCanvas(
                            accentColor = activePackColor,
                            pulseProgress = pulseAnim.value,
                            audioEnabled = audioEnabled && currentSoundPack.isAudible
                        )
                    }

                    // Audition Button
                    Button(
                        onClick = { onAuditionPack(currentSoundPack) },
                        enabled = audioEnabled && currentSoundPack.isAudible,
                        colors = ButtonDefaults.buttonColors(containerColor = activePackColor),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(42.dp)
                            .press3D()
                            .testTag("audition_active_sound_pack_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.flowchart_audio_test_btn),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Status string of last played sound event
            lastPlaybackEvent?.let { evt ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = activePackColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Triggered: ${evt.nodeTitle} • ${evt.soundPack.displayName} (${evt.nodeType.displayName})",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Sound Pack Selector Grid
            Text(
                text = "SOUND PACKS (${FlowchartAudioSoundPack.entries.size})",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowchartAudioSoundPack.entries.forEach { pack ->
                    val isSelected = pack == currentSoundPack
                    val packColor = Color(pack.accentColorHex)

                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            onSelectSoundPack(pack)
                            if (pack.isAudible) {
                                onAuditionPack(pack)
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .press3D()
                            .testTag("sound_pack_${pack.id}"),
                        leadingIcon = {
                            Text(text = pack.emoji, fontSize = 14.sp)
                        },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = pack.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = if (isSelected) packColor.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surfaceContainerHighest
                                ) {
                                    Text(
                                        text = pack.shortBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        fontSize = 8.5.sp,
                                        color = if (isSelected) packColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = packColor.copy(alpha = 0.22f),
                            selectedLabelColor = packColor,
                            selectedLeadingIconColor = packColor
                        )
                    )
                }
            }

            // Tuning & Dynamics Accordion Toggle
            OutlinedButton(
                onClick = { expandedDetails = !expandedDetails },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("toggle_audio_tuning_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (expandedDetails) "Hide Audio Tuning" else "Fine-Tune Volume, Pitch & Harmonics",
                    fontWeight = FontWeight.SemiBold
                )
            }

            AnimatedVisibility(
                visible = expandedDetails,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Volume Control
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.flowchart_audio_volume_label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${(localVolume * 100).toInt()}%",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = activePackColor
                            )
                        }

                        Slider(
                            value = localVolume,
                            onValueChange = {
                                localVolume = it
                                onUpdateVolume(it)
                            },
                            valueRange = FlowchartAudioDefaults.MIN_VOLUME..FlowchartAudioDefaults.MAX_VOLUME,
                            colors = SliderDefaults.colors(
                                thumbColor = activePackColor,
                                activeTrackColor = activePackColor
                            ),
                            modifier = Modifier.testTag("flowchart_audio_volume_slider")
                        )

                        // Volume Quick Presets
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0.30f to "30%", 0.60f to "60%", 0.85f to "85%", 1.00f to "100%").forEach { (vol, label) ->
                                FilterChip(
                                    selected = kotlin.math.abs(localVolume - vol) < 0.05f,
                                    onClick = {
                                        localVolume = vol
                                        onUpdateVolume(vol)
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("volume_preset_$label")
                                )
                            }
                        }
                    }

                    // Pitch Tuning Control
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.flowchart_audio_pitch_label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format("%.2fx", localPitch),
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = activePackColor
                            )
                        }

                        Slider(
                            value = localPitch,
                            onValueChange = {
                                localPitch = it
                                onUpdatePitchMultiplier(it)
                            },
                            valueRange = FlowchartAudioDefaults.MIN_PITCH_MULTIPLIER..FlowchartAudioDefaults.MAX_PITCH_MULTIPLIER,
                            colors = SliderDefaults.colors(
                                thumbColor = activePackColor,
                                activeTrackColor = activePackColor
                            ),
                            modifier = Modifier.testTag("flowchart_audio_pitch_slider")
                        )

                        // Pitch Presets (Warm, Standard, Bright, High)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FlowchartAudioDefaults.PITCH_PRESETS.forEach { (pitch, label) ->
                                FilterChip(
                                    selected = kotlin.math.abs(localPitch - pitch) < 0.05f,
                                    onClick = {
                                        localPitch = pitch
                                        onUpdatePitchMultiplier(pitch)
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag("pitch_preset_$label")
                                )
                            }
                        }
                    }

                    // Melodic Progression Switch
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = if (melodicProgressionEnabled) activePackColor else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.flowchart_audio_progression_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = stringResource(R.string.flowchart_audio_progression_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Switch(
                                checked = melodicProgressionEnabled,
                                onCheckedChange = onToggleMelodicProgression,
                                modifier = Modifier.testTag("flowchart_melodic_progression_switch")
                            )
                        }
                    }

                    // Tactile Haptic Pulse Switch
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Vibration,
                                    contentDescription = null,
                                    tint = if (nodeHapticsEnabled) activePackColor else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.flowchart_audio_haptics_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = stringResource(R.string.flowchart_audio_haptics_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Switch(
                                checked = nodeHapticsEnabled,
                                onCheckedChange = onToggleNodeHaptics,
                                modifier = Modifier.testTag("flowchart_node_haptics_switch")
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Animated real-time waveform visualizer responding to synthesis pulses.
 */
@Composable
private fun LiveAudioWaveformCanvas(
    accentColor: Color,
    pulseProgress: Float,
    audioEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform_phase")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(modifier = modifier.fillMaxWidth()) {
        val w = size.width
        val h = size.height
        val midY = h / 2f
        val barsCount = 28
        val barWidth = (w / (barsCount * 1.5f)).coerceIn(2.5f, 8f)
        val step = w / barsCount

        val baselineAlpha = if (audioEnabled) 0.35f else 0.12f
        val pulseBoost = pulseProgress * 0.65f

        for (i in 0 until barsCount) {
            val normX = i.toFloat() / barsCount
            val wave = sin(normX * 4 * PI.toFloat() + phase)
            val envelope = sin(normX * PI.toFloat())

            val nominalHeight = if (audioEnabled) {
                ((wave * 0.45f + 0.55f) * envelope * (h * 0.55f) + 4f)
            } else {
                3f
            }

            val dynamicHeight = nominalHeight + (pulseProgress * envelope * h * 0.4f)
            val barX = i * step + (step - barWidth) / 2f
            val topY = (midY - dynamicHeight / 2f).coerceAtLeast(2f)

            val barAlpha = (baselineAlpha + pulseBoost * envelope).coerceIn(0.1f, 1f)

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = barAlpha),
                        accentColor.copy(alpha = barAlpha * 0.6f)
                    ),
                    startY = topY,
                    endY = topY + dynamicHeight
                ),
                topLeft = Offset(barX, topY),
                size = Size(barWidth, dynamicHeight.coerceAtLeast(3f)),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
