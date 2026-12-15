package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GestureMacro
import com.example.service.VoiceMacroUiState
import com.example.service.VoiceRecognitionStatus
import com.example.ui.theme.MonoFontFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 3D-animated hands-free voice command recognition panel embedded in the Gesture Macro Studio.
 * Displays a live hardware-RMS reactive microphone orb, spectrum bars, continuous hands-free loop
 * control, spoken feedback toggle, streaming partial transcript, and recent voice triggers.
 */
@Composable
fun VoiceMacroTriggerPanel(
    voiceState: VoiceMacroUiState,
    macros: List<GestureMacro>,
    readOnlyMode: Boolean,
    onToggleListening: () -> Unit,
    onToggleContinuousHandsFree: (Boolean) -> Unit,
    onToggleVoiceConfirmation: (Boolean) -> Unit,
    onClearRecentCommands: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    val isListening = voiceState.isActivelyListening
    val isExecuting = voiceState.status == VoiceRecognitionStatus.EXECUTING_MACRO
    val panelAccent = when (voiceState.status) {
        VoiceRecognitionStatus.LISTENING,
        VoiceRecognitionStatus.PROCESSING -> secondaryColor
        VoiceRecognitionStatus.EXECUTING_MACRO -> primaryColor
        VoiceRecognitionStatus.PERMISSION_REQUIRED,
        VoiceRecognitionStatus.ERROR -> tertiaryColor
        VoiceRecognitionStatus.UNAVAILABLE -> errorColor
        VoiceRecognitionStatus.IDLE -> primaryColor
    }

    val statusBadgeText = when (voiceState.status) {
        VoiceRecognitionStatus.LISTENING -> stringResource(R.string.voice_macro_status_listening)
        VoiceRecognitionStatus.PROCESSING -> stringResource(R.string.voice_macro_status_processing)
        VoiceRecognitionStatus.EXECUTING_MACRO -> stringResource(R.string.voice_macro_status_executing)
        VoiceRecognitionStatus.PERMISSION_REQUIRED -> stringResource(R.string.voice_macro_status_perm_needed)
        VoiceRecognitionStatus.UNAVAILABLE -> stringResource(R.string.voice_macro_status_unavailable)
        VoiceRecognitionStatus.ERROR,
        VoiceRecognitionStatus.IDLE -> stringResource(R.string.voice_macro_status_ready)
    }

    val smoothRms by animateFloatAsState(
        targetValue = if (isListening) voiceState.rmsLevel.coerceIn(0.05f, 1f) else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
        label = "voice_rms_smooth"
    )

    val waveTransition = rememberInfiniteTransition(label = "voice_wave_pulse")
    val wavePhase by waveTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice_wave_phase"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .depthLayer3D(elevationLevel = if (isListening) 1.5f else 0.8f)
            .testTag("voice_macro_trigger_panel"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (isListening) 1.5.dp else 1.dp,
            color = panelAccent.copy(alpha = if (isListening) 0.78f else 0.36f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row with 3D reactive microphone orb + status badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VoiceReactiveMicOrb(
                    isActive = isListening || isExecuting,
                    rmsLevel = smoothRms,
                    phase = wavePhase,
                    accentColor = panelAccent,
                    onClick = onToggleListening,
                    modifier = Modifier.testTag("voice_macro_mic_orb_button")
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.voice_macro_panel_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = panelAccent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, panelAccent.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = statusBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = panelAccent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.voice_macro_panel_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Live 3D Spectrum Bar Visualizer & Streaming Partial Transcript (visible while listening)
            AnimatedVisibility(
                visible = isListening || isExecuting,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = panelAccent.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, panelAccent.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VoiceSpectrumWaveform(
                            rmsLevel = smoothRms,
                            phase = wavePhase,
                            barColor = panelAccent,
                            secondaryColor = primaryColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = panelAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = when {
                                    isExecuting -> voiceState.lastMatchSummary
                                        ?: stringResource(R.string.voice_macro_status_executing)
                                    voiceState.partialTranscript.isNotBlank() ->
                                        "\"${voiceState.partialTranscript}\""
                                    else -> stringResource(R.string.voice_macro_listening_live_hint)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = if (voiceState.partialTranscript.isNotBlank()) MonoFontFamily else MaterialTheme.typography.bodySmall.fontFamily,
                                fontWeight = if (voiceState.partialTranscript.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Primary Hands-Free Voice Trigger CTA + Mode Toggle Chips
            Button(
                onClick = onToggleListening,
                enabled = voiceState.isAvailable && (!readOnlyMode || isListening),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .press3D()
                    .testTag("voice_macro_toggle_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isListening) errorColor else secondaryColor,
                    contentColor = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondary
                )
            ) {
                Icon(
                    imageVector = when {
                        isListening -> Icons.Rounded.Stop
                        !voiceState.hasMicPermission -> Icons.Rounded.MicNone
                        else -> Icons.Rounded.Mic
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        isListening -> stringResource(R.string.voice_macro_stop_btn)
                        !voiceState.hasMicPermission -> stringResource(R.string.voice_macro_grant_perm_btn)
                        else -> stringResource(R.string.voice_macro_start_btn)
                    },
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Hands-Free Continuous Loop & Spoken Feedback Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = voiceState.continuousHandsFree,
                    onClick = { onToggleContinuousHandsFree(!voiceState.continuousHandsFree) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Autorenew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.voice_macro_continuous_chip),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.testTag("voice_continuous_mode_chip")
                )

                FilterChip(
                    selected = voiceState.voiceConfirmationEnabled,
                    onClick = { onToggleVoiceConfirmation(!voiceState.voiceConfirmationEnabled) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.voice_macro_tts_chip),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.testTag("voice_tts_feedback_chip")
                )
            }

            // Spoken command hint referencing user's actual saved macro or custom phrase
            val samplePhrase = macros.firstOrNull()?.let { first ->
                first.voiceTriggerPhrase.ifBlank { first.name }
            }
            Text(
                text = if (samplePhrase != null) {
                    stringResource(R.string.voice_macro_say_prompt_examples, samplePhrase)
                } else {
                    stringResource(R.string.voice_macro_say_prompt_empty)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Error / Permission Notice
            AnimatedVisibility(
                visible = !voiceState.errorMessage.isNullOrBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = tertiaryColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, tertiaryColor.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (!voiceState.isAvailable) Icons.Rounded.MicOff else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = tertiaryColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = voiceState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Last Match Feedback Banner
            AnimatedVisibility(
                visible = !voiceState.lastMatchSummary.isNullOrBlank() && voiceState.errorMessage.isNullOrBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val matchedSuccess = voiceState.lastMatchedMacroId != null || voiceState.lastConfidencePercent >= 90
                val bannerColor = if (matchedSuccess) secondaryColor else MaterialTheme.colorScheme.outline
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = bannerColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, bannerColor.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (matchedSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = bannerColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = voiceState.lastMatchSummary.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Recent Voice Commands Strip
            if (voiceState.recentCommands.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.voice_macro_recent_header),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )
                        IconButton(
                            onClick = onClearRecentCommands,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("voice_clear_recent_commands_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.voice_macro_clear_log_desc),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    voiceState.recentCommands.take(3).forEach { event ->
                        val chipColor = if (event.succeeded) secondaryColor else tertiaryColor
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = chipColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = if (event.confidencePercent > 0) "${event.confidencePercent}%" else "--",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = chipColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = "\"${event.transcript}\" → ${event.matchedMacroName ?: event.actionSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceReactiveMicOrb(
    isActive: Boolean,
    rmsLevel: Float,
    phase: Float,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(52.dp)
            .press3D(pressScale = 0.92f),
        shape = RoundedCornerShape(16.dp),
        color = accentColor.copy(alpha = if (isActive) 0.22f else 0.12f),
        border = BorderStroke(1.2.dp, accentColor.copy(alpha = if (isActive) 0.85f else 0.42f))
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.28f
                if (isActive) {
                    val pulse1 = ((sin(phase) + 1f) * 0.5f)
                    val pulse2 = ((sin(phase + PI.toFloat()) + 1f) * 0.5f)
                    val outerRadius1 = baseRadius + size.minDimension * (0.14f + rmsLevel * 0.16f + pulse1 * 0.08f)
                    val outerRadius2 = baseRadius + size.minDimension * (0.08f + rmsLevel * 0.12f + pulse2 * 0.06f)

                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(accentColor.copy(alpha = 0.35f), Color.Transparent),
                            center = center,
                            radius = outerRadius1
                        ),
                        radius = outerRadius1,
                        center = center
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = (0.55f - pulse1 * 0.3f).coerceIn(0.1f, 0.7f)),
                        radius = outerRadius1,
                        center = center,
                        style = Stroke(width = 2.2f)
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = (0.65f - pulse2 * 0.3f).coerceIn(0.15f, 0.75f)),
                        radius = outerRadius2,
                        center = center,
                        style = Stroke(width = 1.6f)
                    )
                }
            }
            Icon(
                imageVector = if (isActive) Icons.Rounded.Mic else Icons.Rounded.MicNone,
                contentDescription = stringResource(R.string.voice_macro_mic_icon_desc),
                tint = accentColor,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun VoiceSpectrumWaveform(
    rmsLevel: Float,
    phase: Float,
    barColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val barCount = 15
        val gap = size.width * 0.025f
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(3f)
        val centerIdx = (barCount - 1) / 2f

        for (i in 0 until barCount) {
            val distFromCenter = abs(i - centerIdx) / centerIdx
            val envelope = 1f - distFromCenter * 0.55f
            val wave = (sin(phase * 1.4f + i * 0.65f) + 1f) * 0.5f
            val amp = (0.16f + (0.28f + rmsLevel * 0.65f) * envelope * (0.45f + 0.55f * wave))
                .coerceIn(0.12f, 1.0f)

            val barHeight = size.height * amp
            val x = i * (barWidth + gap)
            val y = (size.height - barHeight) / 2f
            val color = if (i % 2 == 0) barColor else secondaryColor.copy(alpha = 0.88f)

            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
