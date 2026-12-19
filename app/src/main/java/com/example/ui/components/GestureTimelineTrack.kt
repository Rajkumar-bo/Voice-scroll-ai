package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.ui.theme.MonoFontFamily
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Synchronized phone-aspect trajectory preview for the Interactive Timeline Editor.
 * Highlights the selected step, dims steps outside the pending trim range, and animates
 * the active dry-run playhead pulse.
 */
@Composable
fun TimelineTrajectoryPreviewCanvas(
    steps: List<GestureMacroStep>,
    selectedIndex: Int,
    trimStart: Int,
    trimEnd: Int,
    previewStepIdx: Int,
    previewProgress: Float,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    val surfaceDeep = MaterialTheme.colorScheme.surfaceContainerLowest

    val labelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 23f
        }
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .testTag("timeline_trajectory_preview"),
        shape = RoundedCornerShape(14.dp),
        color = surfaceDeep,
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f))
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            // Subtle cyber grid
            val cols = 4
            val rows = 8
            for (c in 1 until cols) {
                val x = w * c / cols
                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            }
            for (r in 1 until rows) {
                val y = h * r / rows
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }

            // Faint sequential flow connectors between consecutive kept steps
            for (i in 0 until steps.lastIndex) {
                val from = steps[i]
                val to = steps[i + 1]
                val bothKept = i in trimStart..trimEnd && (i + 1) in trimStart..trimEnd
                drawLine(
                    color = primaryColor.copy(alpha = if (bothKept) 0.24f else 0.08f),
                    start = Offset(from.endXNorm * w, from.endYNorm * h),
                    end = Offset(to.startXNorm * w, to.startYNorm * h),
                    strokeWidth = 1.6f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )
            }

            steps.forEachIndexed { idx, step ->
                val isKept = idx in trimStart..trimEnd
                val isSelected = idx == selectedIndex
                val isPreviewActive = idx == previewStepIdx
                val baseColor = when (step.type) {
                    GestureMacroStepType.TAP, GestureMacroStepType.DOUBLE_TAP -> secondaryColor
                    GestureMacroStepType.LONG_PRESS -> tertiaryColor
                    GestureMacroStepType.SWIPE -> primaryColor
                    GestureMacroStepType.MULTI_TOUCH -> tertiaryColor
                }
                val alpha = when {
                    isPreviewActive -> 1f
                    isSelected -> 0.98f
                    isKept -> 0.78f
                    else -> 0.22f
                }
                val color = baseColor.copy(alpha = alpha)

                val sx = step.startXNorm * w
                val sy = step.startYNorm * h
                val ex = step.endXNorm * w
                val ey = step.endYNorm * h

                if (step.type == GestureMacroStepType.MULTI_TOUCH) {
                    step.resolvedStrokes().forEach { stroke ->
                        val pts = stroke.points
                        if (pts.isEmpty()) return@forEach
                        val fx = pts.first().x * w
                        val fy = pts.first().y * h
                        if (pts.size >= 2) {
                            val path = Path().apply {
                                moveTo(fx, fy)
                                for (p in 1 until pts.size) {
                                    lineTo(pts[p].x * w, pts[p].y * h)
                                }
                            }
                            drawPath(
                                path = path,
                                color = color,
                                style = Stroke(
                                    width = if (isSelected || isPreviewActive) 4f else 2.5f,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                        drawCircle(color = color, radius = 6f, center = Offset(fx, fy))
                        if (isPreviewActive) {
                            val lx = pts.last().x * w
                            val ly = pts.last().y * h
                            val curX = fx + (lx - fx) * previewProgress
                            val curY = fy + (ly - fy) * previewProgress
                            drawCircle(
                                color = baseColor.copy(alpha = (1f - previewProgress) * 0.55f),
                                radius = 10f + 16f * previewProgress,
                                center = Offset(curX, curY),
                                style = Stroke(width = 2.6f)
                            )
                        }
                    }
                } else if (step.type == GestureMacroStepType.SWIPE) {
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
                        color = color,
                        style = Stroke(
                            width = if (isSelected || isPreviewActive) 4.5f else 2.8f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    // Arrowhead at swipe end
                    val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble()).toFloat()
                    val headLen = 10f
                    drawLine(
                        color = color,
                        start = Offset(ex, ey),
                        end = Offset(
                            ex - headLen * cos(angle - 0.5f),
                            ey - headLen * sin(angle - 0.5f)
                        ),
                        strokeWidth = 2.6f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = color,
                        start = Offset(ex, ey),
                        end = Offset(
                            ex - headLen * cos(angle + 0.5f),
                            ey - headLen * sin(angle + 0.5f)
                        ),
                        strokeWidth = 2.6f,
                        cap = StrokeCap.Round
                    )
                }

                // Selected halo
                if (isSelected) {
                    drawCircle(
                        color = baseColor.copy(alpha = 0.26f),
                        radius = 18f,
                        center = Offset(sx, sy)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = 14f,
                        center = Offset(sx, sy),
                        style = Stroke(width = 2.2f)
                    )
                }

                // Active dry-run preview animated pulse / traveling bead
                if (isPreviewActive && step.type != GestureMacroStepType.MULTI_TOUCH) {
                    val curX = sx + (ex - sx) * previewProgress
                    val curY = sy + (ey - sy) * previewProgress
                    drawCircle(
                        color = baseColor.copy(alpha = (1f - previewProgress) * 0.55f),
                        radius = 12f + 20f * previewProgress,
                        center = Offset(curX, curY),
                        style = Stroke(width = 3f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 6f,
                        center = Offset(curX, curY)
                    )
                }

                // Anchor badge circle
                drawCircle(
                    color = if (isKept) color else mutedColor.copy(alpha = 0.25f),
                    radius = if (isSelected) 11.5f else 9.5f,
                    center = Offset(sx, sy)
                )
                labelPaint.color = if (isKept) Color.Black.toArgb() else Color.White.copy(alpha = 0.45f).toArgb()
                drawContext.canvas.nativeCanvas.drawText(
                    step.index.toString(),
                    sx,
                    sy + 7.5f,
                    labelPaint
                )
            }
        }
    }
}

/**
 * Interactive DAW-style proportional timeline track showing delay intervals + gesture action blocks,
 * live preview playhead, tap-to-select step blocks, and dual-handle step trim controls.
 */
@Composable
fun InteractiveProportionalTimelineTrack(
    steps: List<GestureMacroStep>,
    selectedIndex: Int,
    trimStart: Int,
    trimEnd: Int,
    previewPlayheadFraction: Float?,
    onSelectStep: (Int) -> Unit,
    onTrimRangeChange: (Int, Int) -> Unit,
    onApplyTrim: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceDeep = MaterialTheme.colorScheme.surfaceContainerLowest
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    val totalMs = remember(steps) {
        steps.sumOf { it.delayBeforeMs.coerceAtLeast(0L) + it.durationMs.coerceAtLeast(40L) }
            .coerceAtLeast(1L)
    }
    val hasPendingTrim = steps.size > 1 && (trimStart > 0 || trimEnd < steps.lastIndex)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_timeline_track_card"),
        shape = MaterialTheme.shapes.medium,
        color = surfaceDeep,
        border = BorderStroke(
            1.dp,
            if (hasPendingTrim) tertiaryColor.copy(alpha = 0.6f) else outlineColor
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Track Header + Total Duration
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.gesture_timeline_track_header),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = primaryColor
                )
                Text(
                    text = formatDurationCompact(totalMs),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = secondaryColor
                )
            }

            // Ruler scale markers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                    Text(
                        text = formatDurationCompact((totalMs * frac).roundToInt().toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Visual proportional blocks (Delay Gap + Gesture Action) + Playhead overlay
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            ) {
                val trackWidth = maxWidth
                val scrollState = rememberScrollState()
                val needsScroll = steps.size > 6

                Row(
                    modifier = Modifier
                        .let { base ->
                            if (needsScroll) base.horizontalScroll(scrollState)
                            else base.fillMaxWidth()
                        }
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    steps.forEachIndexed { idx, step ->
                        val isKept = idx in trimStart..trimEnd
                        val isSelected = idx == selectedIndex
                        val blockColor = when (step.type) {
                            GestureMacroStepType.TAP, GestureMacroStepType.DOUBLE_TAP -> secondaryColor
                            GestureMacroStepType.LONG_PRESS -> tertiaryColor
                            GestureMacroStepType.SWIPE -> primaryColor
                            GestureMacroStepType.MULTI_TOUCH -> tertiaryColor
                        }
                        val stepDur = step.effectiveDurationMs()
                        val stepTotalMs = (step.delayBeforeMs + stepDur).coerceAtLeast(60L)
                        val delayWeight = (step.delayBeforeMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                        val actionWeight = (stepDur.toFloat() / totalMs.toFloat()).coerceIn(0.05f, 1f)

                        // Delay gap pill (visible when delay > 0ms)
                        if (step.delayBeforeMs > 0L) {
                            val delayWidthDp = if (needsScroll) {
                                (24f + (step.delayBeforeMs / 35f)).coerceIn(28f, 92f).dp
                            } else {
                                max(20f, trackWidth.value * delayWeight * 0.72f).coerceAtMost(84f).dp
                            }
                            Box(
                                modifier = Modifier
                                    .width(delayWidthDp)
                                    .height(32.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (isKept) tertiaryColor.copy(alpha = if (isSelected) 0.28f else 0.14f)
                                        else outlineColor.copy(alpha = 0.12f)
                                    )
                                    .clickable { onSelectStep(idx) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+${step.delayBeforeMs}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    color = if (isKept) tertiaryColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                )
                            }
                        }

                        // Gesture Action Block
                        val actionModifier = if (needsScroll) {
                            Modifier.width((46f + step.durationMs / 25f).coerceIn(48f, 110f).dp)
                        } else {
                            Modifier.weight((actionWeight + (stepTotalMs.toFloat() / totalMs.toFloat()) * 0.35f).coerceAtLeast(0.12f))
                        }

                        Surface(
                            modifier = actionModifier
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectStep(idx) }
                                .testTag("timeline_block_$idx"),
                            shape = RoundedCornerShape(8.dp),
                            color = if (isKept) {
                                blockColor.copy(alpha = if (isSelected) 0.38f else 0.22f)
                            } else {
                                errorColor.copy(alpha = 0.12f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = when {
                                    isSelected -> Color.White
                                    isKept -> blockColor.copy(alpha = 0.75f)
                                    else -> errorColor.copy(alpha = 0.35f)
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "#${step.index}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = if (isKept) blockColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                    maxLines = 1
                                )
                                Text(
                                    text = shortStepTag(step.type),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.sp,
                                    color = if (isKept) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }
                    }
                }

                // Live animated playhead beam overlay when previewing
                if (previewPlayheadFraction != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val x = (previewPlayheadFraction.coerceIn(0f, 1f) * size.width)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, secondaryColor.copy(alpha = 0.28f)),
                                startX = (x - 24f).coerceAtLeast(0f),
                                endX = x
                            ),
                            topLeft = Offset((x - 24f).coerceAtLeast(0f), 0f),
                            size = Size(24f.coerceAtMost(x), size.height)
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 3f
                        )
                        drawRoundRect(
                            color = secondaryColor,
                            topLeft = Offset((x - 5f).coerceIn(0f, size.width - 10f), 0f),
                            size = Size(10f, 8f),
                            cornerRadius = CornerRadius(3f, 3f)
                        )
                    }
                }
            }

            // Dual-handle Trim Range Selector (visible when 2+ steps)
            if (steps.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.gesture_timeline_trim_header),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (hasPendingTrim) tertiaryColor else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(
                                    R.string.gesture_timeline_trim_range_label,
                                    trimStart + 1,
                                    trimEnd + 1,
                                    (trimEnd - trimStart + 1),
                                    steps.size
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        if (hasPendingTrim) {
                            FilledTonalButton(
                                onClick = onApplyTrim,
                                modifier = Modifier
                                    .height(48.dp)
                                    .press3D()
                                    .testTag("timeline_apply_trim_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = tertiaryColor.copy(alpha = 0.22f),
                                    contentColor = tertiaryColor
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCut,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.gesture_timeline_apply_trim_btn),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    RangeSlider(
                        value = trimStart.toFloat()..trimEnd.toFloat(),
                        onValueChange = { range ->
                            val nextStart = range.start.roundToInt().coerceIn(0, steps.lastIndex)
                            val nextEnd = range.endInclusive.roundToInt().coerceIn(nextStart, steps.lastIndex)
                            onTrimRangeChange(nextStart, nextEnd)
                        },
                        valueRange = 0f..steps.lastIndex.toFloat(),
                        steps = (steps.size - 2).coerceAtLeast(0),
                        colors = SliderDefaults.colors(
                            thumbColor = tertiaryColor,
                            activeTrackColor = tertiaryColor,
                            inactiveTrackColor = outlineColor.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("timeline_trim_range_slider")
                    )
                }
            }
        }
    }
}

private fun shortStepTag(type: GestureMacroStepType): String = when (type) {
    GestureMacroStepType.TAP -> "TAP"
    GestureMacroStepType.DOUBLE_TAP -> "2xTAP"
    GestureMacroStepType.LONG_PRESS -> "HOLD"
    GestureMacroStepType.SWIPE -> "SWIPE"
    GestureMacroStepType.MULTI_TOUCH -> "MULTI"
}

internal fun formatDurationCompact(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    return if (safe >= 1000L) {
        val secs = safe / 1000.0
        String.format("%.2fs", secs)
    } else {
        "${safe}ms"
    }
}
