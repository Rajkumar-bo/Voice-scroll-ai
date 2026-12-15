package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FiberManualRecord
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.NormalizedTouchPoint
import com.example.service.ScreenSnapshot
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val REPEAT_PRESETS = listOf(1, 2, 3, 5)
private val SPEED_PRESETS = listOf(0.5f, 1.0f, 1.5f, 2.0f)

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
    onDismiss: () -> Unit
) {
    val recordedSteps = remember { mutableStateListOf<GestureMacroStep>() }
    val activeDragPoints = remember { mutableStateListOf<NormalizedTouchPoint>() }
    var isRecording by remember { mutableStateOf(true) }
    var lastGestureEndTimeMs by remember { mutableLongStateOf(0L) }
    var padSize by remember { mutableStateOf(IntSize.Zero) }

    var macroName by rememberSaveable { mutableStateOf("") }
    var macroDescription by rememberSaveable { mutableStateOf("") }
    var targetPackage by rememberSaveable { mutableStateOf("") }
    var voiceTriggerPhrase by rememberSaveable { mutableStateOf("") }
    var selectedTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var repeatCount by rememberSaveable { mutableIntStateOf(1) }
    var speedMultiplier by rememberSaveable { mutableFloatStateOf(1.0f) }

    // Animated dry-run preview state
    var isPreviewing by remember { mutableStateOf(false) }
    var previewStepIdx by remember { mutableIntStateOf(-1) }
    var previewProgress by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()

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
            val animDuration = (step.durationMs / speedMultiplier).toLong().coerceIn(180L, 1400L)
            val frames = 16
            for (f in 0..frames) {
                if (!isPreviewing) break
                previewProgress = f / frames.toFloat()
                delay(animDuration / frames)
            }
        }
        isPreviewing = false
        previewStepIdx = -1
        previewProgress = 0f
    }

    val totalDurationMs = recordedSteps.sumOf { it.delayBeforeMs + it.durationMs }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
    val surfaceDeep = MaterialTheme.colorScheme.surfaceContainerLowest

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 620.dp)
                .heightIn(max = 820.dp)
                .testTag("gesture_macro_recorder_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (isRecording) errorColor.copy(alpha = 0.55f) else primaryColor.copy(alpha = 0.45f)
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
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isRecording) errorColor.copy(alpha = 0.18f) else primaryColor.copy(alpha = 0.16f)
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

                // Live status pill + step counter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isRecording) errorColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (isRecording) errorColor.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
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
                                        if (isRecording) errorColor.copy(alpha = recAlpha)
                                        else secondaryColor
                                    )
                            )
                            Text(
                                text = if (isRecording) "REC • ${recordedSteps.size}/${GestureMacroCodec.MAX_STEPS} STEPS"
                                else "PAUSED • ${recordedSteps.size} STEPS",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (isRecording) errorColor else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Text(
                        text = "${totalDurationMs}ms total",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = secondaryColor
                    )
                }

                // Interactive 3D Phone Touch Recording Pad
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .widthIn(max = 280.dp)
                            .aspectRatio(0.56f)
                            .card3DDepth(
                                tiltMultiplier = if (isRecording) 0.25f else 0.75f,
                                cornerRadius = 22.dp,
                                accentColor = if (isRecording) errorColor else secondaryColor
                            )
                            .clip(RoundedCornerShape(22.dp))
                            .background(surfaceDeep)
                            .onSizeChanged { padSize = it }
                            .pointerInput(isRecording) {
                                if (!isRecording) return@pointerInput
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (recordedSteps.size >= GestureMacroCodec.MAX_STEPS) return@awaitEachGesture

                                    val w = size.width.coerceAtLeast(1).toFloat()
                                    val h = size.height.coerceAtLeast(1).toFloat()
                                    val downTimeMs = System.currentTimeMillis()
                                    val delayBefore = if (recordedSteps.isEmpty() || lastGestureEndTimeMs == 0L) {
                                        0L
                                    } else {
                                        (downTimeMs - lastGestureEndTimeMs).coerceIn(40L, 6_000L)
                                    }

                                    val startPos = down.position
                                    var lastPos = startPos
                                    var maxDisplacement = 0f
                                    val sampled = mutableListOf(
                                        NormalizedTouchPoint(
                                            (startPos.x / w).coerceIn(0f, 1f),
                                            (startPos.y / h).coerceIn(0f, 1f)
                                        )
                                    )
                                    activeDragPoints.clear()
                                    activeDragPoints.add(sampled.first())

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull() ?: break
                                        val pos = change.position
                                        val disp = hypot(pos.x - startPos.x, pos.y - startPos.y)
                                        if (disp > maxDisplacement) maxDisplacement = disp
                                        if (hypot(pos.x - lastPos.x, pos.y - lastPos.y) >= 10f &&
                                            sampled.size < GestureMacroCodec.MAX_POINTS_PER_STEP
                                        ) {
                                            val pt = NormalizedTouchPoint(
                                                (pos.x / w).coerceIn(0f, 1f),
                                                (pos.y / h).coerceIn(0f, 1f)
                                            )
                                            sampled.add(pt)
                                            activeDragPoints.add(pt)
                                            lastPos = pos
                                        }
                                        change.consume()
                                        if (!change.pressed) {
                                            lastPos = pos
                                            break
                                        }
                                    }

                                    val upTimeMs = System.currentTimeMillis()
                                    val rawDuration = (upTimeMs - downTimeMs).coerceIn(50L, 4_500L)
                                    val endPt = NormalizedTouchPoint(
                                        (lastPos.x / w).coerceIn(0f, 1f),
                                        (lastPos.y / h).coerceIn(0f, 1f)
                                    )
                                    if (sampled.last() != endPt && sampled.size < GestureMacroCodec.MAX_POINTS_PER_STEP) {
                                        sampled.add(endPt)
                                    }
                                    activeDragPoints.clear()

                                    val swipeThresholdPx = (w * 0.065f).coerceAtLeast(18f)
                                    val stepType = when {
                                        maxDisplacement >= swipeThresholdPx -> GestureMacroStepType.SWIPE
                                        rawDuration >= 450L -> GestureMacroStepType.LONG_PRESS
                                        else -> GestureMacroStepType.TAP
                                    }

                                    val nextStep = GestureMacroStep(
                                        index = recordedSteps.size + 1,
                                        type = stepType,
                                        delayBeforeMs = delayBefore,
                                        durationMs = when (stepType) {
                                            GestureMacroStepType.TAP -> rawDuration.coerceIn(55L, 220L)
                                            GestureMacroStepType.LONG_PRESS -> rawDuration.coerceIn(450L, 3_500L)
                                            GestureMacroStepType.SWIPE -> rawDuration.coerceIn(120L, 3_500L)
                                            GestureMacroStepType.DOUBLE_TAP -> 85L
                                        },
                                        startXNorm = sampled.first().x,
                                        startYNorm = sampled.first().y,
                                        endXNorm = if (stepType == GestureMacroStepType.SWIPE) endPt.x else sampled.first().x,
                                        endYNorm = if (stepType == GestureMacroStepType.SWIPE) endPt.y else sampled.first().y,
                                        pointsNorm = if (stepType == GestureMacroStepType.SWIPE) sampled else emptyList()
                                    )
                                    recordedSteps.add(nextStep)
                                    lastGestureEndTimeMs = upTimeMs
                                }
                            }
                            .testTag("gesture_recorder_touch_pad")
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            if (w <= 1f || h <= 1f) return@Canvas

                            // Background ambient radial glow
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        (if (isRecording) errorColor else primaryColor).copy(alpha = 0.14f),
                                        Color.Transparent
                                    ),
                                    center = Offset(w * 0.5f, h * 0.35f),
                                    radius = maxOf(w, h) * 0.72f
                                )
                            )

                            // Subtle cyber grid
                            val cols = 6
                            val rows = 10
                            for (c in 1 until cols) {
                                val x = w * c / cols
                                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                            }
                            for (r in 1 until rows) {
                                val y = h * r / rows
                                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                            }

                            // Optional live Accessibility UI node wireframe overlay so user sees exact button positions
                            val snap = latestScreenSnapshot
                            if (snap != null && snap.screenWidth > 0 && snap.screenHeight > 0) {
                                val sw = snap.screenWidth.toFloat()
                                val sh = snap.screenHeight.toFloat()
                                snap.nodes.take(36).forEach { node ->
                                    val left = (node.bounds.left / sw).coerceIn(0f, 1f) * w
                                    val top = (node.bounds.top / sh).coerceIn(0f, 1f) * h
                                    val right = (node.bounds.right / sw).coerceIn(0f, 1f) * w
                                    val bottom = (node.bounds.bottom / sh).coerceIn(0f, 1f) * h
                                    if (right - left > 4f && bottom - top > 4f) {
                                        drawRect(
                                            color = primaryColor.copy(alpha = if (node.clickable) 0.22f else 0.08f),
                                            topLeft = Offset(left, top),
                                            size = Size(right - left, bottom - top),
                                            style = Stroke(width = 1.2f)
                                        )
                                    }
                                }
                            }

                            // Dashed sequence connectors between consecutive steps
                            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                            for (i in 1 until recordedSteps.size) {
                                val prev = recordedSteps[i - 1]
                                val curr = recordedSteps[i]
                                drawLine(
                                    color = primaryColor.copy(alpha = 0.40f),
                                    start = Offset(prev.endXNorm * w, prev.endYNorm * h),
                                    end = Offset(curr.startXNorm * w, curr.startYNorm * h),
                                    strokeWidth = 2f,
                                    pathEffect = dashEffect
                                )
                            }

                            // Draw each recorded step
                            val badgePaint = Paint().apply {
                                color = Color.White.toArgb()
                                textAlign = Paint.Align.CENTER
                                textSize = 24f
                                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                                isAntiAlias = true
                            }
                            recordedSteps.forEachIndexed { idx, step ->
                                val sx = step.startXNorm * w
                                val sy = step.startYNorm * h
                                val ex = step.endXNorm * w
                                val ey = step.endYNorm * h
                                val stepColor = when (step.type) {
                                    GestureMacroStepType.TAP, GestureMacroStepType.DOUBLE_TAP -> secondaryColor
                                    GestureMacroStepType.LONG_PRESS -> tertiaryColor
                                    GestureMacroStepType.SWIPE -> primaryColor
                                }

                                if (step.type == GestureMacroStepType.SWIPE) {
                                    val path = Path()
                                    if (step.pointsNorm.size >= 2) {
                                        path.moveTo(step.pointsNorm.first().x * w, step.pointsNorm.first().y * h)
                                        for (p in 1 until step.pointsNorm.size) {
                                            path.lineTo(step.pointsNorm[p].x * w, step.pointsNorm[p].y * h)
                                        }
                                    } else {
                                        path.moveTo(sx, sy)
                                        path.lineTo(ex, ey)
                                    }
                                    drawPath(
                                        path = path,
                                        color = stepColor.copy(alpha = 0.35f),
                                        style = Stroke(width = 12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    drawPath(
                                        path = path,
                                        color = stepColor,
                                        style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    // Arrowhead at end
                                    val refPrev = if (step.pointsNorm.size >= 2) {
                                        val prevPt = step.pointsNorm[step.pointsNorm.lastIndex - 1]
                                        Offset(prevPt.x * w, prevPt.y * h)
                                    } else {
                                        Offset(sx, sy)
                                    }
                                    val angle = atan2((ey - refPrev.y).toDouble(), (ex - refPrev.x).toDouble())
                                    val arrowLen = 14f
                                    val wing1 = Offset(
                                        ex - (arrowLen * cos(angle - 0.5)).toFloat(),
                                        ey - (arrowLen * sin(angle - 0.5)).toFloat()
                                    )
                                    val wing2 = Offset(
                                        ex - (arrowLen * cos(angle + 0.5)).toFloat(),
                                        ey - (arrowLen * sin(angle + 0.5)).toFloat()
                                    )
                                    drawLine(stepColor, Offset(ex, ey), wing1, strokeWidth = 4f, cap = StrokeCap.Round)
                                    drawLine(stepColor, Offset(ex, ey), wing2, strokeWidth = 4f, cap = StrokeCap.Round)
                                } else if (step.type == GestureMacroStepType.LONG_PRESS) {
                                    drawCircle(
                                        color = stepColor.copy(alpha = 0.22f),
                                        radius = 28f,
                                        center = Offset(sx, sy)
                                    )
                                    drawCircle(
                                        color = stepColor,
                                        radius = 24f,
                                        center = Offset(sx, sy),
                                        style = Stroke(width = 3f)
                                    )
                                } else {
                                    drawCircle(
                                        color = stepColor.copy(alpha = 0.25f),
                                        radius = 22f,
                                        center = Offset(sx, sy)
                                    )
                                }

                                // Numbered node badge
                                drawCircle(
                                    color = stepColor,
                                    radius = 14f,
                                    center = Offset(sx, sy)
                                )
                                drawContext.canvas.nativeCanvas.drawText(
                                    (idx + 1).toString(),
                                    sx,
                                    sy + 8f,
                                    badgePaint
                                )
                            }

                            // Active live finger drag trail
                            if (activeDragPoints.size >= 2) {
                                val livePath = Path().apply {
                                    moveTo(activeDragPoints.first().x * w, activeDragPoints.first().y * h)
                                    for (i in 1 until activeDragPoints.size) {
                                        lineTo(activeDragPoints[i].x * w, activeDragPoints[i].y * h)
                                    }
                                }
                                drawPath(
                                    path = livePath,
                                    color = errorColor.copy(alpha = 0.85f),
                                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }

                            // Dry-run animated preview orb
                            if (isPreviewing && previewStepIdx in recordedSteps.indices) {
                                val st = recordedSteps[previewStepIdx]
                                val px = if (st.type == GestureMacroStepType.SWIPE && st.pointsNorm.size >= 2) {
                                    val ptIdx = ((st.pointsNorm.lastIndex) * previewProgress).toInt()
                                        .coerceIn(0, st.pointsNorm.lastIndex)
                                    st.pointsNorm[ptIdx].x * w
                                } else {
                                    (st.startXNorm + (st.endXNorm - st.startXNorm) * previewProgress) * w
                                }
                                val py = if (st.type == GestureMacroStepType.SWIPE && st.pointsNorm.size >= 2) {
                                    val ptIdx = ((st.pointsNorm.lastIndex) * previewProgress).toInt()
                                        .coerceIn(0, st.pointsNorm.lastIndex)
                                    st.pointsNorm[ptIdx].y * h
                                } else {
                                    (st.startYNorm + (st.endYNorm - st.startYNorm) * previewProgress) * h
                                }
                                val rippleRadius = 18f + previewProgress * 26f
                                drawCircle(
                                    color = Color.White.copy(alpha = (1f - previewProgress) * 0.7f),
                                    radius = rippleRadius,
                                    center = Offset(px, py),
                                    style = Stroke(width = 3.5f)
                                )
                                drawCircle(
                                    color = secondaryColor,
                                    radius = 12f,
                                    center = Offset(px, py)
                                )
                            }
                        }

                        // Overlay pad hint when empty
                        if (recordedSteps.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isRecording) R.string.gesture_recorder_pad_live_hint
                                        else R.string.gesture_recorder_pad_idle_hint
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }

                // Pad action bar (Record/Stop, Preview, Undo, Clear)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            isPreviewing = false
                            isRecording = !isRecording
                            if (isRecording) lastGestureEndTimeMs = 0L
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("gesture_recorder_toggle_button"),
                        colors = if (isRecording) {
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
                            imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (isRecording) R.string.gesture_recorder_stop_btn
                                else R.string.gesture_recorder_start_btn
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
                            lastGestureEndTimeMs = 0L
                        },
                        enabled = recordedSteps.isNotEmpty(),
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
                            InputChip(
                                selected = isPreviewing && previewStepIdx == idx,
                                onClick = {
                                    // Cycle Tap <-> Double Tap on chip click for quick multi-tap refinement
                                    val toggled = when (step.type) {
                                        GestureMacroStepType.TAP -> step.copy(type = GestureMacroStepType.DOUBLE_TAP)
                                        GestureMacroStepType.DOUBLE_TAP -> step.copy(type = GestureMacroStepType.TAP)
                                        else -> step
                                    }
                                    recordedSteps[idx] = toggled
                                },
                                label = {
                                    Text(
                                        text = "#${idx + 1} ${step.type.label}${if (step.delayBeforeMs > 0) " +${step.delayBeforeMs}ms" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.gesture_recorder_remove_step_desc, idx + 1),
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable {
                                                recordedSteps.removeAt(idx)
                                                // Re-index remaining steps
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

                // Optional Hands-Free Voice Trigger Phrase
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

                // Custom Tag Categories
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

                // Save Button
                Button(
                    onClick = {
                        val finalName = macroName.trim().ifBlank { "Gesture Sequence (${recordedSteps.size} steps)" }
                        val reindexed = recordedSteps.mapIndexed { i, st -> st.copy(index = i + 1) }
                        scope.launch {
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
                        }
                    },
                    enabled = recordedSteps.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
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
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.gesture_recorder_save_btn))
                }
            }
        }
    }
}
