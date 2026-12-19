package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.NormalizedGestureStroke
import com.example.service.ScreenSnapshot
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor
import kotlinx.coroutines.delay

private val REPEAT_PRESETS = listOf(1, 2, 3, 5)
private val SPEED_PRESETS = listOf(0.5f, 1.0f, 1.5f, 2.0f)
private val STAGGER_PRESETS_MS = listOf(0L, 120L, 250L)
private val COMPOSER_DURATION_PRESETS_MS = listOf(90L, 320L, 650L)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GestureMacroRecorderDialog(
    latestScreenSnapshot: ScreenSnapshot?,
    existingLibraryTags: List<String> = emptyList(),
    onSaveMacro: (
        name: String,
        description: String,
        targetPackage: String,
        tags: List<String>,
        voiceTriggerPhrase: String,
        steps: List<GestureMacroStep>,
        repeatCount: Int,
        speedMultiplier: Float
    ) -> Unit,
    onSaveAndReplayMacro: ((
        name: String,
        description: String,
        targetPackage: String,
        tags: List<String>,
        voiceTriggerPhrase: String,
        steps: List<GestureMacroStep>,
        repeatCount: Int,
        speedMultiplier: Float
    ) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val recordedSteps = remember { mutableStateListOf<GestureMacroStep>() }
    val pendingComposerStrokes = remember { mutableStateListOf<ComposerStrokeDraft>() }

    var captureMode by remember { mutableStateOf(RecorderCaptureMode.LIVE_MULTI_TOUCH) }
    var isRecording by remember { mutableStateOf(true) }
    var showA11yOverlay by remember { mutableStateOf(true) }
    var lastGestureEndTimeMs by remember { mutableLongStateOf(0L) }
    var composerStaggerMs by remember { mutableLongStateOf(0L) }
    var composerStrokeDurMs by remember { mutableLongStateOf(160L) }

    var macroName by rememberSaveable { mutableStateOf("") }
    var macroDescription by rememberSaveable { mutableStateOf("") }
    var targetPackage by rememberSaveable { mutableStateOf("") }
    var voiceTriggerPhrase by rememberSaveable { mutableStateOf("") }
    var selectedTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var repeatCount by rememberSaveable { mutableIntStateOf(1) }
    var speedMultiplier by rememberSaveable { mutableFloatStateOf(1.0f) }

    // Animated multi-cursor dry-run preview state
    var isPreviewing by remember { mutableStateOf(false) }
    var previewStepIdx by remember { mutableIntStateOf(-1) }
    var previewProgress by remember { mutableFloatStateOf(0f) }

    val recPulse = rememberInfiniteTransition(label = "rec_dot_pulse")
    val recAlpha by recPulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_alpha"
    )

    LaunchedEffect(isPreviewing) {
        if (!isPreviewing) {
            previewStepIdx = -1
            previewProgress = 0f
            return@LaunchedEffect
        }
        val snapshotSteps = recordedSteps.toList()
        for ((idx, step) in snapshotSteps.withIndex()) {
            if (!isPreviewing) break
            val scaledDelay = (step.delayBeforeMs / speedMultiplier).toLong().coerceIn(0L, 2500L)
            if (scaledDelay > 0L) delay(scaledDelay)
            previewStepIdx = idx
            val animDuration = (step.effectiveDurationMs() / speedMultiplier).toLong().coerceIn(200L, 2000L)
            val frames = 18
            for (f in 0..frames) {
                if (!isPreviewing) break
                previewProgress = f / frames.toFloat()
                delay((animDuration / frames).coerceAtLeast(12L))
            }
        }
        isPreviewing = false
        previewStepIdx = -1
        previewProgress = 0f
    }

    fun appendStepWithDefaultGap(builder: (nextIndex: Int, delayMs: Long) -> GestureMacroStep) {
        if (recordedSteps.size >= GestureMacroCodec.MAX_STEPS) return
        isPreviewing = false
        val delayMs = if (recordedSteps.isEmpty()) 0L else 220L
        recordedSteps.add(builder(recordedSteps.size + 1, delayMs))
        lastGestureEndTimeMs = System.currentTimeMillis()
    }

    fun commitComposerDraft() {
        if (pendingComposerStrokes.isEmpty() || recordedSteps.size >= GestureMacroCodec.MAX_STEPS) return
        val delayMs = if (recordedSteps.isEmpty()) 0L else 220L
        val builtStrokes = pendingComposerStrokes.mapIndexed { idx, draft ->
            NormalizedGestureStroke(
                points = draft.points,
                startTimeOffsetMs = (idx * composerStaggerMs).coerceIn(0L, 12_000L),
                durationMs = draft.durationMs.coerceIn(40L, 10_000L),
                pointerLabel = "P${idx + 1}"
            )
        }
        val firstStroke = builtStrokes.first()
        val spanMs = builtStrokes.maxOf { it.effectiveEndOffsetMs() }.coerceIn(60L, 10_000L)
        val newStep = if (builtStrokes.size == 1 && firstStroke.points.size == 1 && firstStroke.durationMs < 420L) {
            GestureMacroStep(
                index = recordedSteps.size + 1,
                type = GestureMacroStepType.TAP,
                delayBeforeMs = delayMs,
                durationMs = firstStroke.durationMs,
                startXNorm = firstStroke.points.first().x,
                startYNorm = firstStroke.points.first().y
            )
        } else if (builtStrokes.size == 1 && firstStroke.points.size >= 2) {
            GestureMacroStep(
                index = recordedSteps.size + 1,
                type = GestureMacroStepType.SWIPE,
                delayBeforeMs = delayMs,
                durationMs = firstStroke.durationMs,
                startXNorm = firstStroke.points.first().x,
                startYNorm = firstStroke.points.first().y,
                endXNorm = firstStroke.points.last().x,
                endYNorm = firstStroke.points.last().y,
                pointsNorm = firstStroke.points
            )
        } else {
            GestureMacroStep(
                index = recordedSteps.size + 1,
                type = GestureMacroStepType.MULTI_TOUCH,
                delayBeforeMs = delayMs,
                durationMs = spanMs,
                startXNorm = firstStroke.points.first().x,
                startYNorm = firstStroke.points.first().y,
                endXNorm = firstStroke.points.last().x,
                endYNorm = firstStroke.points.last().y,
                strokes = builtStrokes
            )
        }
        recordedSteps.add(newStep)
        pendingComposerStrokes.clear()
        lastGestureEndTimeMs = System.currentTimeMillis()
    }

    val totalDurationMs = recordedSteps.sumOf { it.delayBeforeMs + it.effectiveDurationMs() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val multiPointCount = recordedSteps.count { it.type == GestureMacroStepType.MULTI_TOUCH }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 640.dp)
                .heightIn(max = 860.dp)
                .testTag("gesture_macro_recorder_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = glassCardContainerColor(
                base = MaterialTheme.colorScheme.surface,
                accent = if (isRecording) errorColor else primaryColor
            ),
            border = glassBorderStroke(
                accent = if (isRecording) errorColor else primaryColor,
                isHighlighted = isRecording
            ),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Studio Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = (if (isRecording) errorColor else primaryColor).copy(alpha = 0.16f)
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TouchApp,
                                contentDescription = null,
                                tint = if (isRecording) errorColor else primaryColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.gesture_recorder_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.gesture_recorder_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gesture_recorder_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.gesture_recorder_close_desc)
                        )
                    }
                }

                // Live status pill + telemetry summary
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isRecording && captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH) {
                            errorColor.copy(alpha = 0.16f)
                        } else {
                            glassInnerPanelColor()
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isRecording && captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH) {
                                errorColor.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            captureMode == RecorderCaptureMode.POINT_COMPOSER -> secondaryColor
                                            isRecording -> errorColor.copy(alpha = recAlpha)
                                            else -> primaryColor
                                        }
                                    )
                            )
                            Text(
                                text = when {
                                    captureMode == RecorderCaptureMode.POINT_COMPOSER ->
                                        "COMPOSER • ${pendingComposerStrokes.size} PT DRAFT • ${recordedSteps.size} STEPS"
                                    isRecording -> "LIVE REC • ${recordedSteps.size}/${GestureMacroCodec.MAX_STEPS} STEPS"
                                    else -> "PAUSED • ${recordedSteps.size} STEPS"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (isRecording && captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH) {
                                    errorColor
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }

                    Text(
                        text = buildString {
                            if (multiPointCount > 0) append("${multiPointCount}M • ")
                            append("${totalDurationMs}ms")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = secondaryColor
                    )
                }

                // Capture Mode Switcher + A11y Wireframe Toggle
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH,
                        onClick = {
                            captureMode = RecorderCaptureMode.LIVE_MULTI_TOUCH
                            isPreviewing = false
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Gesture,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.gesture_studio_mode_live)) },
                        modifier = Modifier.testTag("studio_mode_live_chip")
                    )
                    FilterChip(
                        selected = captureMode == RecorderCaptureMode.POINT_COMPOSER,
                        onClick = {
                            captureMode = RecorderCaptureMode.POINT_COMPOSER
                            isPreviewing = false
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AddCircleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.gesture_studio_mode_composer)) },
                        modifier = Modifier.testTag("studio_mode_composer_chip")
                    )
                    FilterChip(
                        selected = showA11yOverlay,
                        onClick = { showA11yOverlay = !showA11yOverlay },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.gesture_studio_wireframe_chip)) },
                        modifier = Modifier.testTag("studio_wireframe_chip")
                    )
                }

                // Interactive 3D Multi-Point Touch Pad
                GestureStudioTouchPad(
                    captureMode = captureMode,
                    isRecording = isRecording,
                    showA11yOverlay = showA11yOverlay,
                    latestScreenSnapshot = latestScreenSnapshot,
                    recordedSteps = recordedSteps,
                    pendingComposerStrokes = pendingComposerStrokes,
                    composerStrokeDurationMs = composerStrokeDurMs,
                    isPreviewing = isPreviewing,
                    previewStepIdx = previewStepIdx,
                    previewProgress = previewProgress,
                    onLiveStepCaptured = { step, upTimeMs ->
                        recordedSteps.add(step)
                        lastGestureEndTimeMs = upTimeMs
                    },
                    onComposerStrokeAdded = { draft ->
                        pendingComposerStrokes.add(draft)
                    },
                    lastGestureEndTimeMs = lastGestureEndTimeMs
                )

                // Point Composer Staging Bar
                AnimatedVisibility(visible = captureMode == RecorderCaptureMode.POINT_COMPOSER) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = glassInnerPanelColor(accent = secondaryColor),
                        border = glassBorderStroke(accent = secondaryColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.gesture_studio_stagger_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                                STAGGER_PRESETS_MS.forEach { gap ->
                                    FilterChip(
                                        selected = composerStaggerMs == gap,
                                        onClick = { composerStaggerMs = gap },
                                        label = { Text(if (gap == 0L) "Sync 0ms" else "+${gap}ms") },
                                        modifier = Modifier.testTag("studio_stagger_${gap}ms")
                                    )
                                }
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.gesture_studio_hold_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                                COMPOSER_DURATION_PRESETS_MS.forEach { dur ->
                                    FilterChip(
                                        selected = composerStrokeDurMs == dur,
                                        onClick = { composerStrokeDurMs = dur },
                                        label = { Text("${dur}ms") },
                                        modifier = Modifier.testTag("studio_hold_${dur}ms")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = ::commitComposerDraft,
                                    enabled = pendingComposerStrokes.isNotEmpty() &&
                                        recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .press3D()
                                        .testTag("studio_commit_chord_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = secondaryColor,
                                        contentColor = MaterialTheme.colorScheme.onSecondary
                                    )
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.gesture_studio_commit_chord_btn,
                                            pendingComposerStrokes.size
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (pendingComposerStrokes.isNotEmpty()) {
                                            pendingComposerStrokes.removeAt(pendingComposerStrokes.lastIndex)
                                        }
                                    },
                                    enabled = pendingComposerStrokes.isNotEmpty(),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("studio_undo_point_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                                        contentDescription = stringResource(R.string.gesture_studio_undo_point_desc)
                                    )
                                }
                                IconButton(
                                    onClick = { pendingComposerStrokes.clear() },
                                    enabled = pendingComposerStrokes.isNotEmpty(),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("studio_clear_points_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = stringResource(R.string.gesture_studio_clear_points_desc)
                                    )
                                }
                            }
                        }
                    }
                }

                // Complex Multi-Point Preset Strip
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.gesture_studio_presets_header),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        AssistChip(
                            onClick = { appendStepWithDefaultGap(MultiPointGesturePresets::pinchIn) },
                            enabled = recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                            leadingIcon = { Icon(Icons.Rounded.GridOn, null, modifier = Modifier.size(15.dp)) },
                            label = { Text("2F Pinch In") },
                            modifier = Modifier.testTag("studio_preset_pinch_in")
                        )
                        AssistChip(
                            onClick = { appendStepWithDefaultGap(MultiPointGesturePresets::pinchOut) },
                            enabled = recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                            label = { Text("2F Pinch Out") },
                            modifier = Modifier.testTag("studio_preset_pinch_out")
                        )
                        AssistChip(
                            onClick = { appendStepWithDefaultGap(MultiPointGesturePresets::rotateClockwise) },
                            enabled = recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                            label = { Text("2F Rotate") },
                            modifier = Modifier.testTag("studio_preset_rotate")
                        )
                        AssistChip(
                            onClick = { appendStepWithDefaultGap(MultiPointGesturePresets::threeFingerSwipeUp) },
                            enabled = recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                            label = { Text("3F Swipe Up") },
                            modifier = Modifier.testTag("studio_preset_3f_swipe")
                        )
                        AssistChip(
                            onClick = { appendStepWithDefaultGap(MultiPointGesturePresets::fourPointChord) },
                            enabled = recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                            label = { Text("4-Pt Cascade") },
                            modifier = Modifier.testTag("studio_preset_4pt_chord")
                        )
                        AssistChip(
                            onClick = { appendStepWithDefaultGap(MultiPointGesturePresets::zPatternPath) },
                            enabled = recordedSteps.size < GestureMacroCodec.MAX_STEPS,
                            label = { Text("Z-Pattern") },
                            modifier = Modifier.testTag("studio_preset_z_path")
                        )
                    }
                }

                // Pad action bar (Record/Pause, Preview, Undo, Clear)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            isPreviewing = false
                            captureMode = RecorderCaptureMode.LIVE_MULTI_TOUCH
                            isRecording = !isRecording
                            if (isRecording) lastGestureEndTimeMs = 0L
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("gesture_recorder_toggle_button"),
                        colors = if (isRecording && captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    ) {
                        Icon(
                            imageVector = if (isRecording && captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH) {
                                Icons.Rounded.Stop
                            } else {
                                Icons.Rounded.FiberManualRecord
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (isRecording && captureMode == RecorderCaptureMode.LIVE_MULTI_TOUCH) {
                                    R.string.gesture_recorder_stop_btn
                                } else {
                                    R.string.gesture_recorder_start_btn
                                }
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            isRecording = false
                            isPreviewing = !isPreviewing
                        },
                        enabled = recordedSteps.isNotEmpty(),
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("gesture_recorder_preview_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(
                            imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.gesture_recorder_preview_btn))
                    }

                    IconButton(
                        onClick = {
                            isPreviewing = false
                            if (recordedSteps.isNotEmpty()) {
                                recordedSteps.removeAt(recordedSteps.lastIndex)
                            }
                        },
                        enabled = recordedSteps.isNotEmpty(),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gesture_recorder_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = stringResource(R.string.gesture_recorder_undo_desc)
                        )
                    }

                    IconButton(
                        onClick = {
                            isPreviewing = false
                            recordedSteps.clear()
                            pendingComposerStrokes.clear()
                            lastGestureEndTimeMs = 0L
                        },
                        enabled = recordedSteps.isNotEmpty() || pendingComposerStrokes.isNotEmpty(),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gesture_recorder_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.gesture_recorder_clear_desc)
                        )
                    }
                }

                // Recorded Steps Timeline Chips
                AnimatedVisibility(visible = recordedSteps.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        recordedSteps.forEachIndexed { idx, step ->
                            val chipLabel = buildString {
                                append("#${idx + 1} ")
                                if (step.type == GestureMacroStepType.MULTI_TOUCH) {
                                    append("${step.strokeCount()}-Pt")
                                } else {
                                    append(step.type.label)
                                }
                                if (step.delayBeforeMs > 0L) append(" +${step.delayBeforeMs}ms")
                            }
                            InputChip(
                                selected = isPreviewing && previewStepIdx == idx,
                                onClick = {
                                    val toggled = when (step.type) {
                                        GestureMacroStepType.TAP -> step.copy(type = GestureMacroStepType.DOUBLE_TAP)
                                        GestureMacroStepType.DOUBLE_TAP -> step.copy(type = GestureMacroStepType.TAP)
                                        else -> step
                                    }
                                    recordedSteps[idx] = toggled
                                },
                                label = {
                                    Text(
                                        text = chipLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.gesture_recorder_remove_step_desc, idx + 1),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(16.dp)
                                            .clickable {
                                                recordedSteps.removeAt(idx)
                                                for (k in recordedSteps.indices) {
                                                    recordedSteps[k] = recordedSteps[k].copy(index = k + 1)
                                                }
                                            }
                                    )
                                }
                            )
                        }
                    }
                }

                // Save Metadata Form
                OutlinedTextField(
                    value = macroName,
                    onValueChange = { if (it.length <= 80) macroName = it },
                    label = { Text(stringResource(R.string.gesture_recorder_name_label)) },
                    placeholder = { Text(stringResource(R.string.gesture_recorder_name_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gesture_recorder_name_input")
                )

                OutlinedTextField(
                    value = macroDescription,
                    onValueChange = { if (it.length <= 300) macroDescription = it },
                    label = { Text(stringResource(R.string.gesture_recorder_desc_label)) },
                    placeholder = { Text(stringResource(R.string.gesture_recorder_desc_placeholder)) },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gesture_recorder_desc_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = targetPackage,
                        onValueChange = { if (it.length <= 120) targetPackage = it },
                        label = { Text(stringResource(R.string.gesture_recorder_pkg_label)) },
                        placeholder = { Text("com.example.app") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gesture_recorder_pkg_input")
                    )
                    val currentPkg = latestScreenSnapshot?.packageName.orEmpty()
                    if (currentPkg.isNotBlank() && currentPkg != targetPackage) {
                        AssistChip(
                            onClick = { targetPackage = currentPkg },
                            label = {
                                Text(
                                    text = stringResource(R.string.gesture_recorder_use_current_app, currentPkg),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("gesture_recorder_use_current_app_chip")
                        )
                    }
                }

                OutlinedTextField(
                    value = voiceTriggerPhrase,
                    onValueChange = { if (it.length <= GestureMacroCodec.MAX_VOICE_PHRASE_LENGTH) voiceTriggerPhrase = it },
                    label = { Text(stringResource(R.string.voice_macro_phrase_field_label)) },
                    placeholder = { Text(stringResource(R.string.voice_macro_phrase_field_placeholder)) },
                    supportingText = { Text(stringResource(R.string.voice_macro_phrase_field_helper)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gesture_recorder_voice_phrase_input")
                )

                GestureTagCategoryEditor(
                    selectedTags = selectedTags,
                    existingLibraryTags = existingLibraryTags,
                    onTagsChanged = { selectedTags = it }
                )

                // Repeat & Speed chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.gesture_recorder_repeat_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        REPEAT_PRESETS.forEach { count ->
                            FilterChip(
                                selected = repeatCount == count,
                                onClick = { repeatCount = count },
                                label = { Text("${count}x") },
                                modifier = Modifier.testTag("gesture_repeat_${count}x")
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.gesture_recorder_speed_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SPEED_PRESETS.forEach { spd ->
                            val label = if (spd % 1f == 0f) "${spd.toInt()}x" else "${spd}x"
                            FilterChip(
                                selected = speedMultiplier == spd,
                                onClick = { speedMultiplier = spd },
                                label = { Text(label) },
                                modifier = Modifier.testTag("gesture_speed_$label")
                            )
                        }
                    }
                }

                // Footer Save & Test Replay Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onSaveAndReplayMacro != null) {
                        OutlinedButton(
                            onClick = {
                                if (pendingComposerStrokes.isNotEmpty()) {
                                    commitComposerDraft()
                                }
                                if (recordedSteps.isEmpty()) return@OutlinedButton
                                val finalName = macroName.trim().ifBlank { "Multi-Point Sequence (${recordedSteps.size} steps)" }
                                val reindexed = recordedSteps.mapIndexed { i, st -> st.copy(index = i + 1) }
                                onSaveAndReplayMacro(
                                    finalName,
                                    macroDescription.trim(),
                                    targetPackage.trim(),
                                    GestureMacroCodec.sanitizeTags(selectedTags),
                                    GestureMacroCodec.sanitizeVoicePhrase(voiceTriggerPhrase),
                                    reindexed,
                                    repeatCount,
                                    speedMultiplier
                                )
                                onDismiss()
                            },
                            enabled = recordedSteps.isNotEmpty() || pendingComposerStrokes.isNotEmpty(),
                            modifier = Modifier
                                .weight(0.95f)
                                .height(50.dp)
                                .press3D()
                                .testTag("gesture_recorder_save_replay_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.gesture_recorder_save_replay_btn),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (pendingComposerStrokes.isNotEmpty()) {
                                commitComposerDraft()
                            }
                            if (recordedSteps.isEmpty()) return@Button
                            val finalName = macroName.trim().ifBlank { "Multi-Point Sequence (${recordedSteps.size} steps)" }
                            val reindexed = recordedSteps.mapIndexed { i, st -> st.copy(index = i + 1) }
                            onSaveMacro(
                                finalName,
                                macroDescription.trim(),
                                targetPackage.trim(),
                                GestureMacroCodec.sanitizeTags(selectedTags),
                                GestureMacroCodec.sanitizeVoicePhrase(voiceTriggerPhrase),
                                reindexed,
                                repeatCount,
                                speedMultiplier
                            )
                            onDismiss()
                        },
                        enabled = recordedSteps.isNotEmpty() || pendingComposerStrokes.isNotEmpty(),
                        modifier = Modifier
                            .weight(1.2f)
                            .height(50.dp)
                            .press3D()
                            .testTag("gesture_recorder_save_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.gesture_recorder_save_btn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
