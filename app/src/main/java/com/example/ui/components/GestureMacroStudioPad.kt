package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.NormalizedGestureStroke
import com.example.data.NormalizedTouchPoint
import com.example.service.ScreenSnapshot
import com.example.ui.theme.glassInnerPanelColor
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class RecorderCaptureMode {
    LIVE_MULTI_TOUCH,
    POINT_COMPOSER
}

internal data class ComposerStrokeDraft(
    val points: List<NormalizedTouchPoint>,
    val durationMs: Long = 160L
)

private data class ActivePointerCapture(
    val pointerId: Long,
    val downOffsetMs: Long,
    var lastSeenOffsetMs: Long,
    val startPx: Offset,
    var lastPx: Offset,
    var maxDisplacement: Float = 0f,
    val sampledNorm: MutableList<NormalizedTouchPoint> = mutableListOf()
)

internal object MultiPointGesturePresets {

    fun pinchIn(nextIndex: Int, delayBeforeMs: Long): GestureMacroStep =
        GestureMacroStep(
            index = nextIndex,
            type = GestureMacroStepType.MULTI_TOUCH,
            delayBeforeMs = delayBeforeMs,
            durationMs = 380L,
            startXNorm = 0.26f,
            startYNorm = 0.46f,
            endXNorm = 0.46f,
            endYNorm = 0.46f,
            strokes = listOf(
                NormalizedGestureStroke(
                    points = listOf(
                        NormalizedTouchPoint(0.24f, 0.46f),
                        NormalizedTouchPoint(0.45f, 0.46f)
                    ),
                    startTimeOffsetMs = 0L,
                    durationMs = 380L,
                    pointerLabel = "F1"
                ),
                NormalizedGestureStroke(
                    points = listOf(
                        NormalizedTouchPoint(0.76f, 0.46f),
                        NormalizedTouchPoint(0.55f, 0.46f)
                    ),
                    startTimeOffsetMs = 0L,
                    durationMs = 380L,
                    pointerLabel = "F2"
                )
            ),
            label = "2F Pinch In"
        )

    fun pinchOut(nextIndex: Int, delayBeforeMs: Long): GestureMacroStep =
        GestureMacroStep(
            index = nextIndex,
            type = GestureMacroStepType.MULTI_TOUCH,
            delayBeforeMs = delayBeforeMs,
            durationMs = 380L,
            startXNorm = 0.45f,
            startYNorm = 0.46f,
            endXNorm = 0.22f,
            endYNorm = 0.46f,
            strokes = listOf(
                NormalizedGestureStroke(
                    points = listOf(
                        NormalizedTouchPoint(0.45f, 0.46f),
                        NormalizedTouchPoint(0.22f, 0.46f)
                    ),
                    startTimeOffsetMs = 0L,
                    durationMs = 380L,
                    pointerLabel = "F1"
                ),
                NormalizedGestureStroke(
                    points = listOf(
                        NormalizedTouchPoint(0.55f, 0.46f),
                        NormalizedTouchPoint(0.78f, 0.46f)
                    ),
                    startTimeOffsetMs = 0L,
                    durationMs = 380L,
                    pointerLabel = "F2"
                )
            ),
            label = "2F Pinch Out"
        )

    fun rotateClockwise(nextIndex: Int, delayBeforeMs: Long): GestureMacroStep {
        val f1Pts = (0..5).map { step ->
            val a = PI * (1.0 + step * 0.16)
            NormalizedTouchPoint(
                x = (0.5f + 0.24f * cos(a).toFloat()).coerceIn(0.08f, 0.92f),
                y = (0.48f + 0.18f * sin(a).toFloat()).coerceIn(0.08f, 0.92f)
            )
        }
        val f2Pts = (0..5).map { step ->
            val a = PI * (0.0 + step * 0.16)
            NormalizedTouchPoint(
                x = (0.5f + 0.24f * cos(a).toFloat()).coerceIn(0.08f, 0.92f),
                y = (0.48f + 0.18f * sin(a).toFloat()).coerceIn(0.08f, 0.92f)
            )
        }
        return GestureMacroStep(
            index = nextIndex,
            type = GestureMacroStepType.MULTI_TOUCH,
            delayBeforeMs = delayBeforeMs,
            durationMs = 440L,
            startXNorm = f1Pts.first().x,
            startYNorm = f1Pts.first().y,
            endXNorm = f1Pts.last().x,
            endYNorm = f1Pts.last().y,
            strokes = listOf(
                NormalizedGestureStroke(f1Pts, 0L, 440L, "F1"),
                NormalizedGestureStroke(f2Pts, 0L, 440L, "F2")
            ),
            label = "2F Rotate CW"
        )
    }

    fun threeFingerSwipeUp(nextIndex: Int, delayBeforeMs: Long): GestureMacroStep =
        GestureMacroStep(
            index = nextIndex,
            type = GestureMacroStepType.MULTI_TOUCH,
            delayBeforeMs = delayBeforeMs,
            durationMs = 340L,
            startXNorm = 0.50f,
            startYNorm = 0.72f,
            endXNorm = 0.50f,
            endYNorm = 0.26f,
            strokes = listOf(
                NormalizedGestureStroke(
                    points = listOf(NormalizedTouchPoint(0.28f, 0.72f), NormalizedTouchPoint(0.28f, 0.26f)),
                    startTimeOffsetMs = 0L,
                    durationMs = 340L,
                    pointerLabel = "F1"
                ),
                NormalizedGestureStroke(
                    points = listOf(NormalizedTouchPoint(0.50f, 0.72f), NormalizedTouchPoint(0.50f, 0.26f)),
                    startTimeOffsetMs = 0L,
                    durationMs = 340L,
                    pointerLabel = "F2"
                ),
                NormalizedGestureStroke(
                    points = listOf(NormalizedTouchPoint(0.72f, 0.72f), NormalizedTouchPoint(0.72f, 0.26f)),
                    startTimeOffsetMs = 0L,
                    durationMs = 340L,
                    pointerLabel = "F3"
                )
            ),
            label = "3F Swipe Up"
        )

    fun fourPointChord(nextIndex: Int, delayBeforeMs: Long): GestureMacroStep =
        GestureMacroStep(
            index = nextIndex,
            type = GestureMacroStepType.MULTI_TOUCH,
            delayBeforeMs = delayBeforeMs,
            durationMs = 520L,
            startXNorm = 0.25f,
            startYNorm = 0.30f,
            endXNorm = 0.75f,
            endYNorm = 0.70f,
            strokes = listOf(
                NormalizedGestureStroke(listOf(NormalizedTouchPoint(0.25f, 0.30f)), 0L, 120L, "P1"),
                NormalizedGestureStroke(listOf(NormalizedTouchPoint(0.75f, 0.30f)), 110L, 120L, "P2"),
                NormalizedGestureStroke(listOf(NormalizedTouchPoint(0.75f, 0.70f)), 220L, 120L, "P3"),
                NormalizedGestureStroke(listOf(NormalizedTouchPoint(0.25f, 0.70f)), 330L, 120L, "P4")
            ),
            label = "4-Pt Cascade"
        )

    fun zPatternPath(nextIndex: Int, delayBeforeMs: Long): GestureMacroStep {
        val pts = listOf(
            NormalizedTouchPoint(0.25f, 0.28f),
            NormalizedTouchPoint(0.75f, 0.28f),
            NormalizedTouchPoint(0.25f, 0.68f),
            NormalizedTouchPoint(0.75f, 0.68f)
        )
        return GestureMacroStep(
            index = nextIndex,
            type = GestureMacroStepType.SWIPE,
            delayBeforeMs = delayBeforeMs,
            durationMs = 520L,
            startXNorm = pts.first().x,
            startYNorm = pts.first().y,
            endXNorm = pts.last().x,
            endYNorm = pts.last().y,
            pointsNorm = pts,
            label = "Z-Pattern Glide"
        )
    }
}

@Composable
internal fun GestureStudioTouchPad(
    captureMode: RecorderCaptureMode,
    isRecording: Boolean,
    showA11yOverlay: Boolean,
    latestScreenSnapshot: ScreenSnapshot?,
    recordedSteps: List<GestureMacroStep>,
    pendingComposerStrokes: List<ComposerStrokeDraft>,
    composerStrokeDurationMs: Long,
    isPreviewing: Boolean,
    previewStepIdx: Int,
    previewProgress: Float,
    onLiveStepCaptured: (GestureMacroStep, endTimeMs: Long) -> Unit,
    onComposerStrokeAdded: (ComposerStrokeDraft) -> Unit,
    lastGestureEndTimeMs: Long
) {
    val activeLivePaths = remember { mutableStateMapOf<Long, List<NormalizedTouchPoint>>() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f)
    val surfaceDeep = glassInnerPanelColor(
        base = MaterialTheme.colorScheme.surfaceContainerLowest,
        accent = if (captureMode == RecorderCaptureMode.POINT_COMPOSER) secondaryColor else primaryColor
    )
    val strokePalette = listOf(primaryColor, secondaryColor, tertiaryColor, errorColor)

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.78f)
                .widthIn(max = 290.dp)
                .aspectRatio(0.56f)
                .card3DDepth(
                    tiltMultiplier = if (isRecording) 0.25f else 0.72f,
                    cornerRadius = 22.dp,
                    accentColor = when {
                        captureMode == RecorderCaptureMode.POINT_COMPOSER -> secondaryColor
                        isRecording -> errorColor
                        else -> primaryColor
                    }
                )
                .clip(RoundedCornerShape(22.dp))
                .background(surfaceDeep)
                .pointerInput(captureMode, isRecording, recordedSteps.size, lastGestureEndTimeMs, composerStrokeDurationMs) {
                    if (!isRecording && captureMode != RecorderCaptureMode.POINT_COMPOSER) return@pointerInput
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        val startTimeMs = System.currentTimeMillis()

                        if (captureMode == RecorderCaptureMode.POINT_COMPOSER) {
                            if (pendingComposerStrokes.size >= GestureMacroCodec.MAX_STROKES_PER_STEP) {
                                return@awaitEachGesture
                            }
                            val sampled = mutableListOf(
                                NormalizedTouchPoint(
                                    (firstDown.position.x / w).coerceIn(0f, 1f),
                                    (firstDown.position.y / h).coerceIn(0f, 1f)
                                )
                            )
                            var lastPos = firstDown.position
                            var maxDisp = 0f
                            activeLivePaths.clear()
                            activeLivePaths[firstDown.id.value] = sampled.toList()

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == firstDown.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                val pos = change.position
                                val disp = hypot(pos.x - firstDown.position.x, pos.y - firstDown.position.y)
                                if (disp > maxDisp) maxDisp = disp
                                if (hypot(pos.x - lastPos.x, pos.y - lastPos.y) >= 10f &&
                                    sampled.size < GestureMacroCodec.MAX_POINTS_PER_STEP
                                ) {
                                    sampled.add(
                                        NormalizedTouchPoint(
                                            (pos.x / w).coerceIn(0f, 1f),
                                            (pos.y / h).coerceIn(0f, 1f)
                                        )
                                    )
                                    activeLivePaths[firstDown.id.value] = sampled.toList()
                                    lastPos = pos
                                }
                                change.consume()
                                if (!change.pressed) break
                            }
                            activeLivePaths.clear()
                            val swipeThresholdPx = (w * 0.06f).coerceAtLeast(16f)
                            val finalPts = if (maxDisp >= swipeThresholdPx) sampled else listOf(sampled.first())
                            val rawDur = (System.currentTimeMillis() - startTimeMs).coerceIn(40L, 4_500L)
                            val draftDur = if (finalPts.size >= 2) {
                                maxOf(composerStrokeDurationMs, rawDur)
                            } else {
                                composerStrokeDurationMs
                            }
                            onComposerStrokeAdded(ComposerStrokeDraft(points = finalPts, durationMs = draftDur))
                            return@awaitEachGesture
                        }

                        // LIVE MULTI-TOUCH MODE: Track ALL simultaneous active PointerIds!
                        if (recordedSteps.size >= GestureMacroCodec.MAX_STEPS) return@awaitEachGesture
                        val delayBefore = if (recordedSteps.isEmpty() || lastGestureEndTimeMs == 0L) {
                            0L
                        } else {
                            (startTimeMs - lastGestureEndTimeMs).coerceIn(40L, 6_000L)
                        }

                        val trackedPointers = LinkedHashMap<Long, ActivePointerCapture>()
                        fun registerPointer(idVal: Long, pos: Offset, offsetMs: Long) {
                            if (trackedPointers.size >= GestureMacroCodec.MAX_STROKES_PER_STEP) return
                            val norm = NormalizedTouchPoint(
                                (pos.x / w).coerceIn(0f, 1f),
                                (pos.y / h).coerceIn(0f, 1f)
                            )
                            trackedPointers[idVal] = ActivePointerCapture(
                                pointerId = idVal,
                                downOffsetMs = offsetMs,
                                lastSeenOffsetMs = offsetMs,
                                startPx = pos,
                                lastPx = pos,
                                sampledNorm = mutableListOf(norm)
                            )
                            activeLivePaths[idVal] = listOf(norm)
                        }

                        registerPointer(firstDown.id.value, firstDown.position, 0L)
                        firstDown.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val nowOffsetMs = (System.currentTimeMillis() - startTimeMs).coerceIn(0L, 15_000L)
                            for (change in event.changes) {
                                val pid = change.id.value
                                val existing = trackedPointers[pid]
                                if (existing == null) {
                                    if (change.pressed) {
                                        registerPointer(pid, change.position, nowOffsetMs)
                                    }
                                } else {
                                    val pos = change.position
                                    existing.lastSeenOffsetMs = nowOffsetMs
                                    val disp = hypot(pos.x - existing.startPx.x, pos.y - existing.startPx.y)
                                    if (disp > existing.maxDisplacement) {
                                        existing.maxDisplacement = disp
                                    }
                                    if (hypot(pos.x - existing.lastPx.x, pos.y - existing.lastPx.y) >= 10f &&
                                        existing.sampledNorm.size < GestureMacroCodec.MAX_POINTS_PER_STEP
                                    ) {
                                        existing.sampledNorm.add(
                                            NormalizedTouchPoint(
                                                (pos.x / w).coerceIn(0f, 1f),
                                                (pos.y / h).coerceIn(0f, 1f)
                                            )
                                        )
                                        existing.lastPx = pos
                                        activeLivePaths[pid] = existing.sampledNorm.toList()
                                    }
                                }
                                change.consume()
                            }
                            if (event.changes.none { it.pressed }) {
                                val finalOffsetMs = (System.currentTimeMillis() - startTimeMs).coerceIn(40L, 15_000L)
                                event.changes.forEach { ch ->
                                    trackedPointers[ch.id.value]?.let { cap ->
                                        cap.lastSeenOffsetMs = finalOffsetMs
                                        val endNorm = NormalizedTouchPoint(
                                            (ch.position.x / w).coerceIn(0f, 1f),
                                            (ch.position.y / h).coerceIn(0f, 1f)
                                        )
                                        if (cap.sampledNorm.lastOrNull() != endNorm &&
                                            cap.sampledNorm.size < GestureMacroCodec.MAX_POINTS_PER_STEP
                                        ) {
                                            cap.sampledNorm.add(endNorm)
                                        }
                                    }
                                }
                                break
                            }
                        }

                        val upTimeMs = System.currentTimeMillis()
                        activeLivePaths.clear()
                        val capturedList = trackedPointers.values.toList()
                        if (capturedList.isEmpty()) return@awaitEachGesture

                        val swipeThresholdPx = (w * 0.065f).coerceAtLeast(18f)
                        if (capturedList.size >= 2) {
                            val strokes = capturedList.mapIndexed { sIdx, cap ->
                                val pts = if (cap.maxDisplacement >= swipeThresholdPx) {
                                    cap.sampledNorm.toList()
                                } else {
                                    listOf(cap.sampledNorm.first())
                                }
                                val strokeDur = (cap.lastSeenOffsetMs - cap.downOffsetMs).coerceIn(60L, 8_000L)
                                NormalizedGestureStroke(
                                    points = pts,
                                    startTimeOffsetMs = cap.downOffsetMs.coerceIn(0L, 12_000L),
                                    durationMs = strokeDur,
                                    pointerLabel = "F${sIdx + 1}"
                                )
                            }
                            val firstStroke = strokes.first()
                            val totalSpan = strokes.maxOf { it.effectiveEndOffsetMs() }.coerceIn(60L, 10_000L)
                            val multiStep = GestureMacroStep(
                                index = recordedSteps.size + 1,
                                type = GestureMacroStepType.MULTI_TOUCH,
                                delayBeforeMs = delayBefore,
                                durationMs = totalSpan,
                                startXNorm = firstStroke.points.first().x,
                                startYNorm = firstStroke.points.first().y,
                                endXNorm = firstStroke.points.last().x,
                                endYNorm = firstStroke.points.last().y,
                                strokes = strokes
                            )
                            onLiveStepCaptured(multiStep, upTimeMs)
                        } else {
                            val single = capturedList.first()
                            val rawDuration = (upTimeMs - startTimeMs).coerceIn(50L, 4_500L)
                            val stepType = when {
                                single.maxDisplacement >= swipeThresholdPx -> GestureMacroStepType.SWIPE
                                rawDuration >= 450L -> GestureMacroStepType.LONG_PRESS
                                else -> GestureMacroStepType.TAP
                            }
                            val startPt = single.sampledNorm.first()
                            val endPt = single.sampledNorm.last()
                            val step = GestureMacroStep(
                                index = recordedSteps.size + 1,
                                type = stepType,
                                delayBeforeMs = delayBefore,
                                durationMs = when (stepType) {
                                    GestureMacroStepType.TAP -> rawDuration.coerceIn(55L, 220L)
                                    GestureMacroStepType.LONG_PRESS -> rawDuration.coerceIn(450L, 3_500L)
                                    GestureMacroStepType.SWIPE -> rawDuration.coerceIn(120L, 3_500L)
                                    GestureMacroStepType.DOUBLE_TAP -> 85L
                                    GestureMacroStepType.MULTI_TOUCH -> rawDuration
                                },
                                startXNorm = startPt.x,
                                startYNorm = startPt.y,
                                endXNorm = if (stepType == GestureMacroStepType.SWIPE) endPt.x else startPt.x,
                                endYNorm = if (stepType == GestureMacroStepType.SWIPE) endPt.y else startPt.y,
                                pointsNorm = if (stepType == GestureMacroStepType.SWIPE) single.sampledNorm else emptyList()
                            )
                            onLiveStepCaptured(step, upTimeMs)
                        }
                    }
                }
                .testTag("gesture_recorder_touch_pad")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@Canvas

                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            (when {
                                captureMode == RecorderCaptureMode.POINT_COMPOSER -> secondaryColor
                                isRecording -> errorColor
                                else -> primaryColor
                            }).copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.5f, h * 0.38f),
                        radius = maxOf(w, h) * 0.72f
                    )
                )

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

                if (showA11yOverlay) {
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
                                    color = primaryColor.copy(alpha = if (node.clickable) 0.24f else 0.08f),
                                    topLeft = Offset(left, top),
                                    size = Size(right - left, bottom - top),
                                    style = Stroke(width = 1.2f)
                                )
                            }
                        }
                    }
                }

                // Dashed sequence connectors between consecutive steps
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                for (i in 1 until recordedSteps.size) {
                    val prev = recordedSteps[i - 1]
                    val curr = recordedSteps[i]
                    drawLine(
                        color = primaryColor.copy(alpha = 0.36f),
                        start = Offset(prev.endXNorm * w, prev.endYNorm * h),
                        end = Offset(curr.startXNorm * w, curr.startYNorm * h),
                        strokeWidth = 1.8f,
                        pathEffect = dashEffect
                    )
                }

                val badgePaint = Paint().apply {
                    color = Color.White.toArgb()
                    textAlign = Paint.Align.CENTER
                    textSize = 22f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    isAntiAlias = true
                }

                // Render committed steps
                recordedSteps.forEachIndexed { idx, step ->
                    val stepColor = when (step.type) {
                        GestureMacroStepType.TAP, GestureMacroStepType.DOUBLE_TAP -> secondaryColor
                        GestureMacroStepType.LONG_PRESS -> tertiaryColor
                        GestureMacroStepType.SWIPE -> primaryColor
                        GestureMacroStepType.MULTI_TOUCH -> tertiaryColor
                    }
                    val strokesToDraw = step.resolvedStrokes()
                    strokesToDraw.forEachIndexed { sIdx, stroke ->
                        val fColor = if (step.type == GestureMacroStepType.MULTI_TOUCH) {
                            strokePalette[(idx + sIdx) % strokePalette.size]
                        } else {
                            stepColor
                        }
                        val pts = stroke.points
                        if (pts.isEmpty()) return@forEachIndexed
                        val sx = pts.first().x * w
                        val sy = pts.first().y * h
                        val ex = pts.last().x * w
                        val ey = pts.last().y * h

                        if (pts.size >= 2) {
                            val path = Path().apply {
                                moveTo(sx, sy)
                                for (p in 1 until pts.size) {
                                    lineTo(pts[p].x * w, pts[p].y * h)
                                }
                            }
                            drawPath(
                                path = path,
                                color = fColor.copy(alpha = 0.32f),
                                style = Stroke(width = 11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            drawPath(
                                path = path,
                                color = fColor,
                                style = Stroke(width = 4.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            val refPrev = Offset(pts[pts.lastIndex - 1].x * w, pts[pts.lastIndex - 1].y * h)
                            val angle = atan2((ey - refPrev.y).toDouble(), (ex - refPrev.x).toDouble())
                            val arrowLen = 13f
                            drawLine(
                                fColor,
                                Offset(ex, ey),
                                Offset(ex - (arrowLen * cos(angle - 0.5)).toFloat(), ey - (arrowLen * sin(angle - 0.5)).toFloat()),
                                strokeWidth = 3.5f,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                fColor,
                                Offset(ex, ey),
                                Offset(ex - (arrowLen * cos(angle + 0.5)).toFloat(), ey - (arrowLen * sin(angle + 0.5)).toFloat()),
                                strokeWidth = 3.5f,
                                cap = StrokeCap.Round
                            )
                        } else if (step.type == GestureMacroStepType.LONG_PRESS) {
                            drawCircle(fColor.copy(alpha = 0.22f), radius = 26f, center = Offset(sx, sy))
                            drawCircle(fColor, radius = 22f, center = Offset(sx, sy), style = Stroke(width = 3f))
                        } else {
                            drawCircle(fColor.copy(alpha = 0.24f), radius = 21f, center = Offset(sx, sy))
                        }

                        drawCircle(color = fColor, radius = 13.5f, center = Offset(sx, sy))
                        val labelText = if (strokesToDraw.size >= 2) "${idx + 1}.${sIdx + 1}" else "${idx + 1}"
                        drawContext.canvas.nativeCanvas.drawText(labelText, sx, sy + 7.5f, badgePaint)
                    }
                }

                // Render pending Point Composer multi-point draft strokes
                pendingComposerStrokes.forEachIndexed { dIdx, draft ->
                    val pts = draft.points
                    if (pts.isEmpty()) return@forEachIndexed
                    val cColor = strokePalette[dIdx % strokePalette.size]
                    val sx = pts.first().x * w
                    val sy = pts.first().y * h
                    if (pts.size >= 2) {
                        val path = Path().apply {
                            moveTo(sx, sy)
                            for (i in 1 until pts.size) lineTo(pts[i].x * w, pts[i].y * h)
                        }
                        drawPath(path, cColor, style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = 18f,
                        center = Offset(sx, sy),
                        style = Stroke(width = 2.5f)
                    )
                    drawCircle(color = cColor, radius = 13.5f, center = Offset(sx, sy))
                    drawContext.canvas.nativeCanvas.drawText("P${dIdx + 1}", sx, sy + 7.5f, badgePaint)
                }

                // Render active live concurrent finger paths
                activeLivePaths.entries.forEachIndexed { idx, (_, pts) ->
                    val fColor = if (idx == 0) errorColor else strokePalette[idx % strokePalette.size]
                    if (pts.size >= 2) {
                        val livePath = Path().apply {
                            moveTo(pts.first().x * w, pts.first().y * h)
                            for (i in 1 until pts.size) lineTo(pts[i].x * w, pts[i].y * h)
                        }
                        drawPath(
                            path = livePath,
                            color = fColor.copy(alpha = 0.9f),
                            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    pts.lastOrNull()?.let { tail ->
                        drawCircle(
                            color = fColor.copy(alpha = 0.4f),
                            radius = 24f,
                            center = Offset(tail.x * w, tail.y * h)
                        )
                        drawCircle(
                            color = fColor,
                            radius = 11f,
                            center = Offset(tail.x * w, tail.y * h)
                        )
                    }
                }

                // Multi-finger synchronized animated dry-run preview cursors
                if (isPreviewing && previewStepIdx in recordedSteps.indices) {
                    val st = recordedSteps[previewStepIdx]
                    val totalStepMs = st.effectiveDurationMs().toFloat().coerceAtLeast(60f)
                    val elapsedMs = previewProgress * totalStepMs
                    st.resolvedStrokes().forEachIndexed { sIdx, stroke ->
                        val pts = stroke.points
                        if (pts.isEmpty()) return@forEachIndexed
                        val sStart = stroke.startTimeOffsetMs.toFloat().coerceAtLeast(0f)
                        val sDur = stroke.durationMs.toFloat().coerceAtLeast(40f)
                        if (elapsedMs < sStart) return@forEachIndexed
                        val localFrac = ((elapsedMs - sStart) / sDur).coerceIn(0f, 1f)
                        val (px, py) = if (pts.size >= 2) {
                            val segFloat = localFrac * (pts.size - 1)
                            val segIdx = segFloat.toInt().coerceIn(0, pts.size - 2)
                            val segT = (segFloat - segIdx).coerceIn(0f, 1f)
                            val a = pts[segIdx]
                            val b = pts[segIdx + 1]
                            (a.x + (b.x - a.x) * segT) * w to (a.y + (b.y - a.y) * segT) * h
                        } else {
                            pts.first().x * w to pts.first().y * h
                        }
                        val fColor = strokePalette[sIdx % strokePalette.size]
                        drawCircle(
                            color = Color.White.copy(alpha = (1f - localFrac) * 0.72f),
                            radius = 16f + localFrac * 24f,
                            center = Offset(px, py),
                            style = Stroke(width = 3.2f)
                        )
                        drawCircle(
                            color = fColor,
                            radius = 11.5f,
                            center = Offset(px, py)
                        )
                    }
                }
            }

            if (recordedSteps.isEmpty() && pendingComposerStrokes.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(14.dp)
                ) {
                    Text(
                        text = stringResource(
                            when {
                                captureMode == RecorderCaptureMode.POINT_COMPOSER ->
                                    R.string.gesture_recorder_pad_composer_hint
                                isRecording -> R.string.gesture_recorder_pad_live_hint
                                else -> R.string.gesture_recorder_pad_idle_hint
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}
