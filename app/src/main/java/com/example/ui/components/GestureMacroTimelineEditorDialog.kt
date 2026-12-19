package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.GestureMacroTimelineOps
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

private val DELAY_PRESETS_MS = listOf(0L, 100L, 250L, 500L, 1000L, 2000L)
private val TIMELINE_REPEAT_PRESETS = listOf(1, 2, 3, 5)
private val TIMELINE_SPEED_PRESETS = listOf(0.5f, 1.0f, 1.5f, 2.0f)
private const val MAX_UNDO_DEPTH = 25

@Composable
fun GestureMacroTimelineEditorDialog(
    macro: GestureMacro,
    existingLibraryTags: List<String> = emptyList(),
    onSaveMacro: (GestureMacro) -> Unit,
    onDismiss: () -> Unit
) {
    var macroName by remember(macro.id) { mutableStateOf(macro.name) }
    var voiceTriggerPhrase by remember(macro.id) { mutableStateOf(macro.voiceTriggerPhrase) }
    var tags by remember(macro.id) { mutableStateOf(GestureMacroCodec.sanitizeTags(macro.tags)) }
    var repeatCount by remember(macro.id) { mutableIntStateOf(macro.repeatCount) }
    var speedMultiplier by remember(macro.id) { mutableFloatStateOf(macro.speedMultiplier) }
    var steps by remember(macro.id) { mutableStateOf(GestureMacroTimelineOps.reindex(macro.steps)) }
    val undoStack = remember(macro.id) { mutableStateListOf<List<GestureMacroStep>>() }

    var selectedIndex by remember(macro.id) { mutableIntStateOf(0) }
    var trimStart by remember(macro.id) { mutableIntStateOf(0) }
    var trimEnd by remember(macro.id) { mutableIntStateOf((macro.steps.size - 1).coerceAtLeast(0)) }

    // Animated dry-run preview state
    var isPreviewing by remember(macro.id) { mutableStateOf(false) }
    var previewStepIdx by remember(macro.id) { mutableIntStateOf(-1) }
    var previewProgress by remember(macro.id) { mutableFloatStateOf(0f) }
    var previewPlayheadFraction by remember(macro.id) { mutableStateOf<Float?>(null) }

    fun commitSteps(nextSteps: List<GestureMacroStep>, nextSelected: Int = selectedIndex) {
        if (nextSteps.isEmpty() || nextSteps == steps) return
        if (undoStack.size >= MAX_UNDO_DEPTH) undoStack.removeAt(0)
        undoStack.add(steps)
        steps = nextSteps
        selectedIndex = nextSelected.coerceIn(0, nextSteps.lastIndex)
        trimStart = trimStart.coerceIn(0, nextSteps.lastIndex)
        trimEnd = trimEnd.coerceIn(trimStart, nextSteps.lastIndex)
    }

    fun undoLastEdit() {
        if (undoStack.isEmpty()) return
        val previous = undoStack.removeAt(undoStack.lastIndex)
        steps = previous
        selectedIndex = selectedIndex.coerceIn(0, previous.lastIndex)
        trimStart = 0
        trimEnd = previous.lastIndex
    }

    fun resetAllEdits() {
        val original = GestureMacroTimelineOps.reindex(macro.steps)
        if (original != steps) {
            if (undoStack.size >= MAX_UNDO_DEPTH) undoStack.removeAt(0)
            undoStack.add(steps)
        }
        steps = original
        macroName = macro.name
        voiceTriggerPhrase = macro.voiceTriggerPhrase
        tags = GestureMacroCodec.sanitizeTags(macro.tags)
        repeatCount = macro.repeatCount
        speedMultiplier = macro.speedMultiplier
        selectedIndex = 0
        trimStart = 0
        trimEnd = original.lastIndex
    }

    // Dry-run animation across the kept [trimStart..trimEnd] range
    LaunchedEffect(isPreviewing) {
        if (!isPreviewing) {
            previewStepIdx = -1
            previewProgress = 0f
            previewPlayheadFraction = null
            return@LaunchedEffect
        }
        val snapshot = steps
        val fullTotalMs = snapshot.sumOf { it.delayBeforeMs + it.effectiveDurationMs() }.coerceAtLeast(1L)
        var elapsedBeforeStep = 0L
        for (i in 0 until trimStart.coerceIn(0, snapshot.size)) {
            elapsedBeforeStep += snapshot[i].delayBeforeMs + snapshot[i].effectiveDurationMs()
        }
        for (idx in trimStart.coerceIn(0, snapshot.lastIndex)..trimEnd.coerceIn(0, snapshot.lastIndex)) {
            if (!isPreviewing) break
            val step = snapshot[idx]
            val scaledDelay = (step.delayBeforeMs / speedMultiplier).toLong().coerceIn(0L, 2500L)
            if (scaledDelay > 0L) {
                val delayFrames = 8
                for (f in 0..delayFrames) {
                    if (!isPreviewing) break
                    val frac = (elapsedBeforeStep + step.delayBeforeMs * (f / delayFrames.toFloat())) / fullTotalMs.toFloat()
                    previewPlayheadFraction = frac.coerceIn(0f, 1f)
                    delay((scaledDelay / delayFrames).coerceAtLeast(12L))
                }
            }
            previewStepIdx = idx
            val stepEffDur = step.effectiveDurationMs()
            val animDur = (stepEffDur / speedMultiplier).toLong().coerceIn(160L, 1400L)
            val actionFrames = 14
            for (f in 0..actionFrames) {
                if (!isPreviewing) break
                val p = f / actionFrames.toFloat()
                previewProgress = p
                val frac = (elapsedBeforeStep + step.delayBeforeMs + stepEffDur * p) / fullTotalMs.toFloat()
                previewPlayheadFraction = frac.coerceIn(0f, 1f)
                delay((animDur / actionFrames).coerceAtLeast(12L))
            }
            elapsedBeforeStep += step.delayBeforeMs + stepEffDur
        }
        isPreviewing = false
        previewStepIdx = -1
        previewProgress = 0f
        previewPlayheadFraction = null
    }

    val totalDurationMs = steps.sumOf { it.delayBeforeMs + it.effectiveDurationMs() }
    val selectedStep = steps.getOrNull(selectedIndex)
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    Dialog(
        onDismissRequest = {
            isPreviewing = false
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .widthIn(max = 640.dp)
                .heightIn(max = 850.dp)
                .testTag("gesture_macro_timeline_editor_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.5f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = primaryColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f))
                    ) {
                        Box(
                            modifier = Modifier.size(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = primaryColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.gesture_timeline_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${steps.size} steps • ${formatDurationCompact(totalDurationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = secondaryColor
                        )
                    }

                    IconButton(
                        onClick = ::undoLastEdit,
                        enabled = undoStack.isNotEmpty() && !isPreviewing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = stringResource(R.string.gesture_timeline_undo_desc)
                        )
                    }

                    IconButton(
                        onClick = ::resetAllEdits,
                        enabled = !isPreviewing,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = stringResource(R.string.gesture_timeline_reset_desc)
                        )
                    }

                    IconButton(
                        onClick = {
                            isPreviewing = false
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.gesture_timeline_close_desc)
                        )
                    }
                }

                // Trajectory Preview + Macro Quick Controls side-by-side
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    TimelineTrajectoryPreviewCanvas(
                        steps = steps,
                        selectedIndex = selectedIndex,
                        trimStart = trimStart,
                        trimEnd = trimEnd,
                        previewStepIdx = previewStepIdx,
                        previewProgress = previewProgress,
                        modifier = Modifier
                            .width(106.dp)
                            .height(178.dp)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = macroName,
                            onValueChange = { macroName = it.take(80) },
                            label = { Text(stringResource(R.string.gesture_recorder_name_label)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("timeline_macro_name_input")
                        )

                        Button(
                            onClick = { isPreviewing = !isPreviewing },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .press3D()
                                .testTag("timeline_preview_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isPreviewing) errorColor else secondaryColor,
                                contentColor = if (isPreviewing) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(
                                imageVector = if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (isPreviewing) R.string.gesture_timeline_stop_preview_btn
                                    else R.string.gesture_timeline_preview_btn
                                ),
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Compact speed + repeat selector row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TIMELINE_SPEED_PRESETS.forEach { spd ->
                                FilterChip(
                                    selected = speedMultiplier == spd,
                                    onClick = { speedMultiplier = spd },
                                    label = {
                                        Text(
                                            text = "${if (spd % 1f == 0f) spd.toInt() else spd}x",
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                            TIMELINE_REPEAT_PRESETS.forEach { rep ->
                                FilterChip(
                                    selected = repeatCount == rep,
                                    onClick = { repeatCount = rep },
                                    label = {
                                        Text(
                                            text = "R$rep",
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Interactive Proportional Timeline Track + Trim Range Slider
                InteractiveProportionalTimelineTrack(
                    steps = steps,
                    selectedIndex = selectedIndex,
                    trimStart = trimStart,
                    trimEnd = trimEnd,
                    previewPlayheadFraction = previewPlayheadFraction,
                    onSelectStep = { idx -> selectedIndex = idx.coerceIn(0, steps.lastIndex) },
                    onTrimRangeChange = { start, end ->
                        trimStart = start
                        trimEnd = end
                        if (selectedIndex !in start..end) {
                            selectedIndex = start
                        }
                    },
                    onApplyTrim = {
                        isPreviewing = false
                        val trimmed = GestureMacroTimelineOps.trimToRange(
                            steps = steps,
                            startInclusive = trimStart,
                            endInclusive = trimEnd,
                            zeroLeadingDelay = true
                        )
                        commitSteps(trimmed, nextSelected = 0)
                        trimStart = 0
                        trimEnd = trimmed.lastIndex
                    }
                )

                // Global Timing Utilities Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = { commitSteps(GestureMacroTimelineOps.zeroLeadingDelay(steps)) },
                        enabled = !isPreviewing && (steps.firstOrNull()?.delayBeforeMs ?: 0L) > 0L,
                        label = { Text(stringResource(R.string.gesture_timeline_zero_lead_btn)) },
                        modifier = Modifier.testTag("timeline_zero_lead_chip")
                    )
                    AssistChip(
                        onClick = { commitSteps(GestureMacroTimelineOps.scaleAllDelays(steps, 0.75f)) },
                        enabled = !isPreviewing,
                        label = { Text(stringResource(R.string.gesture_timeline_tighten_btn)) },
                        modifier = Modifier.testTag("timeline_tighten_delays_chip")
                    )
                    AssistChip(
                        onClick = { commitSteps(GestureMacroTimelineOps.normalizeDelays(steps, 250L)) },
                        enabled = !isPreviewing && steps.size > 1,
                        label = { Text(stringResource(R.string.gesture_timeline_normalize_btn)) },
                        modifier = Modifier.testTag("timeline_normalize_delays_chip")
                    )
                    AssistChip(
                        onClick = { commitSteps(GestureMacroTimelineOps.reverseOrder(steps)) },
                        enabled = !isPreviewing && steps.size > 1,
                        label = { Text(stringResource(R.string.gesture_timeline_reverse_btn)) },
                        modifier = Modifier.testTag("timeline_reverse_order_chip")
                    )
                }

                // Selected Step Fine-Tune Inspector
                AnimatedVisibility(
                    visible = selectedStep != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    selectedStep?.let { step ->
                        StepTimingInspectorCard(
                            step = step,
                            enabled = !isPreviewing,
                            canDuplicate = steps.size < GestureMacroCodec.MAX_STEPS,
                            canDelete = steps.size > 1,
                            onDelayChange = { newDelay ->
                                commitSteps(
                                    GestureMacroTimelineOps.updateStepDelay(steps, selectedIndex, newDelay)
                                )
                            },
                            onDelaySlideLive = { newDelay ->
                                steps = GestureMacroTimelineOps.updateStepDelay(steps, selectedIndex, newDelay)
                            },
                            onDurationChange = { newDur ->
                                commitSteps(
                                    GestureMacroTimelineOps.updateStepDuration(steps, selectedIndex, newDur)
                                )
                            },
                            onDurationSlideLive = { newDur ->
                                steps = GestureMacroTimelineOps.updateStepDuration(steps, selectedIndex, newDur)
                            },
                            onLabelChange = { newLabel ->
                                steps = GestureMacroTimelineOps.updateStepLabel(steps, selectedIndex, newLabel)
                            },
                            onDuplicateStep = {
                                commitSteps(
                                    GestureMacroTimelineOps.duplicateStep(steps, selectedIndex),
                                    nextSelected = (selectedIndex + 1).coerceAtMost(GestureMacroCodec.MAX_STEPS - 1)
                                )
                            },
                            onDeleteStep = {
                                if (steps.size > 1) {
                                    val next = GestureMacroTimelineOps.deleteStep(steps, selectedIndex)
                                    commitSteps(next, nextSelected = selectedIndex.coerceAtMost(next.lastIndex))
                                }
                            }
                        )
                    }
                }

                // Interactive Step Reorder List
                Text(
                    text = stringResource(R.string.gesture_timeline_steps_header),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = primaryColor
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    steps.forEachIndexed { idx, step ->
                        val isKept = idx in trimStart..trimEnd
                        val isSelected = idx == selectedIndex
                        TimelineReorderStepRow(
                            step = step,
                            index = idx,
                            totalSteps = steps.size,
                            isSelected = isSelected,
                            isKeptInTrim = isKept,
                            enabled = !isPreviewing,
                            onSelect = { selectedIndex = idx },
                            onMoveUp = {
                                if (idx > 0) {
                                    commitSteps(
                                        GestureMacroTimelineOps.moveStep(steps, idx, idx - 1),
                                        nextSelected = idx - 1
                                    )
                                }
                            },
                            onMoveDown = {
                                if (idx < steps.lastIndex) {
                                    commitSteps(
                                        GestureMacroTimelineOps.moveStep(steps, idx, idx + 1),
                                        nextSelected = idx + 1
                                    )
                                }
                            }
                        )
                    }
                }

                // Hands-Free Voice Trigger Phrase
                OutlinedTextField(
                    value = voiceTriggerPhrase,
                    onValueChange = { if (it.length <= GestureMacroCodec.MAX_VOICE_PHRASE_LENGTH) voiceTriggerPhrase = it },
                    enabled = !isPreviewing,
                    label = { Text(stringResource(R.string.voice_macro_phrase_field_label)) },
                    placeholder = { Text(stringResource(R.string.voice_macro_phrase_field_placeholder)) },
                    supportingText = { Text(stringResource(R.string.voice_macro_phrase_field_helper)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("timeline_voice_phrase_input")
                )

                // Custom Tag Categories Editor
                GestureTagCategoryEditor(
                    selectedTags = tags,
                    existingLibraryTags = existingLibraryTags,
                    onTagsChanged = { tags = it }
                )

                // Footer Cancel / Save CTAs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            isPreviewing = false
                            onDismiss()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("timeline_cancel_button")
                    ) {
                        Text(stringResource(R.string.gesture_timeline_cancel_btn))
                    }

                    Button(
                        onClick = {
                            isPreviewing = false
                            val finalSteps = GestureMacroTimelineOps.reindex(steps)
                            val updatedMacro = macro.copy(
                                name = macroName.trim().ifBlank { macro.name }.take(80),
                                tags = GestureMacroCodec.sanitizeTags(tags),
                                voiceTriggerPhrase = GestureMacroCodec.sanitizeVoicePhrase(voiceTriggerPhrase),
                                steps = finalSteps,
                                repeatCount = repeatCount.coerceIn(1, 10),
                                speedMultiplier = speedMultiplier.coerceIn(0.25f, 3.0f),
                                updatedAtMs = System.currentTimeMillis()
                            )
                            onSaveMacro(updatedMacro)
                        },
                        enabled = macroName.isNotBlank() && steps.isNotEmpty(),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .press3D()
                            .testTag("timeline_save_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryColor,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.gesture_timeline_save_btn),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepTimingInspectorCard(
    step: GestureMacroStep,
    enabled: Boolean,
    canDuplicate: Boolean,
    canDelete: Boolean,
    onDelayChange: (Long) -> Unit,
    onDelaySlideLive: (Long) -> Unit,
    onDurationChange: (Long) -> Unit,
    onDurationSlideLive: (Long) -> Unit,
    onLabelChange: (String) -> Unit,
    onDuplicateStep: () -> Unit,
    onDeleteStep: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("timeline_step_inspector_card"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.gesture_timeline_inspector_header, step.index),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                    Text(
                        text = if (step.type == GestureMacroStepType.MULTI_TOUCH) {
                            "${step.type.label.uppercase()} • ${step.strokeCount()} STROKES"
                        } else {
                            step.type.label.uppercase()
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = tertiaryColor
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onDuplicateStep,
                        enabled = enabled && canDuplicate,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_duplicate_selected_step")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.gesture_timeline_duplicate_desc, step.index),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDeleteStep,
                        enabled = enabled && canDelete,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_delete_selected_step")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.gesture_timeline_delete_step_desc, step.index),
                            tint = if (canDelete) errorColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Delay Before Step Controls
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.gesture_timeline_delay_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "+${step.delayBeforeMs}ms",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = tertiaryColor
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { onDelayChange((step.delayBeforeMs - 50L).coerceAtLeast(0L)) },
                        enabled = enabled && step.delayBeforeMs > 0L,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_delay_minus_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.gesture_timeline_delay_minus_desc)
                        )
                    }

                    Slider(
                        value = step.delayBeforeMs.toFloat().coerceIn(0f, 5000f),
                        onValueChange = { raw ->
                            val snapped = ((raw / 25f).roundToLong() * 25L).coerceIn(0L, 5000L)
                            onDelaySlideLive(snapped)
                        },
                        valueRange = 0f..5000f,
                        enabled = enabled,
                        colors = SliderDefaults.colors(
                            thumbColor = tertiaryColor,
                            activeTrackColor = tertiaryColor
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("timeline_delay_slider")
                    )

                    FilledTonalIconButton(
                        onClick = { onDelayChange((step.delayBeforeMs + 50L).coerceAtMost(30_000L)) },
                        enabled = enabled,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_delay_plus_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.gesture_timeline_delay_plus_desc)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DELAY_PRESETS_MS.forEach { preset ->
                        FilterChip(
                            selected = step.delayBeforeMs == preset,
                            onClick = { if (enabled) onDelayChange(preset) },
                            label = {
                                Text(
                                    text = if (preset >= 1000L) "${preset / 1000}s" else "${preset}ms",
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
            }

            // Touch Duration Controls
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.gesture_timeline_duration_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${step.durationMs}ms",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { onDurationChange((step.durationMs - 25L).coerceAtLeast(40L)) },
                        enabled = enabled && step.durationMs > 40L,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_duration_minus_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.gesture_timeline_duration_minus_desc)
                        )
                    }

                    Slider(
                        value = step.durationMs.toFloat().coerceIn(40f, 2500f),
                        onValueChange = { raw ->
                            val snapped = ((raw / 10f).roundToLong() * 10L).coerceIn(40L, 2500L)
                            onDurationSlideLive(snapped)
                        },
                        valueRange = 40f..2500f,
                        enabled = enabled,
                        colors = SliderDefaults.colors(
                            thumbColor = primaryColor,
                            activeTrackColor = primaryColor
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("timeline_duration_slider")
                    )

                    FilledTonalIconButton(
                        onClick = { onDurationChange((step.durationMs + 25L).coerceAtMost(5000L)) },
                        enabled = enabled,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("timeline_duration_plus_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.gesture_timeline_duration_plus_desc)
                        )
                    }
                }
            }

            // Custom step label field
            OutlinedTextField(
                value = step.label,
                onValueChange = onLabelChange,
                enabled = enabled,
                label = { Text(stringResource(R.string.gesture_timeline_step_label_field)) },
                placeholder = { Text(step.displayLabel()) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("timeline_step_label_input")
            )
        }
    }
}

@Composable
private fun TimelineReorderStepRow(
    step: GestureMacroStep,
    index: Int,
    totalSteps: Int,
    isSelected: Boolean,
    isKeptInTrim: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    val accent = when (step.type) {
        GestureMacroStepType.TAP, GestureMacroStepType.DOUBLE_TAP -> secondaryColor
        GestureMacroStepType.LONG_PRESS -> tertiaryColor
        GestureMacroStepType.SWIPE -> primaryColor
        GestureMacroStepType.MULTI_TOUCH -> tertiaryColor
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onSelect)
            .testTag("timeline_step_row_$index"),
        shape = MaterialTheme.shapes.small,
        color = when {
            isSelected -> accent.copy(alpha = 0.14f)
            !isKeptInTrim -> errorColor.copy(alpha = 0.06f)
            else -> MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = when {
                isSelected -> accent.copy(alpha = 0.85f)
                !isKeptInTrim -> errorColor.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isKeptInTrim) accent.copy(alpha = 0.2f) else errorColor.copy(alpha = 0.14f)
            ) {
                Text(
                    text = "#${step.index}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = if (isKeptInTrim) accent else errorColor,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = step.displayLabel(),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isKeptInTrim) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "+${step.delayBeforeMs}ms delay • ${step.durationMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = if (isKeptInTrim) tertiaryColor else errorColor.copy(alpha = 0.65f),
                    maxLines = 1
                )
            }

            IconButton(
                onClick = onMoveUp,
                enabled = enabled && index > 0,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("timeline_move_up_$index")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = stringResource(R.string.gesture_timeline_move_up_desc, step.index),
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = onMoveDown,
                enabled = enabled && index < totalSteps - 1,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("timeline_move_down_$index")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = stringResource(R.string.gesture_timeline_move_down_desc, step.index),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
