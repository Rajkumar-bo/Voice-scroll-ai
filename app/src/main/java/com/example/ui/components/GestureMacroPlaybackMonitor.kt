package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroPlaybackState
import com.example.data.GestureMacroRunRecord
import com.example.data.GestureMacroStepType
import com.example.data.GestureStepExecutionStatus
import com.example.data.GestureStepTelemetry
import com.example.ui.theme.MonoFontFamily

@Composable
fun GestureMacroPlaybackMonitor(
    playbackState: GestureMacroPlaybackState,
    runHistory: List<GestureMacroRunRecord>,
    onStopPlayback: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val overallStats = remember(runHistory) { GestureMacroCodec.computeStats(runHistory) }
    var showRecentRuns by rememberSaveable { mutableStateOf(false) }

    val pulseTransition = rememberInfiniteTransition(label = "monitor_pulse")
    val pulseProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "monitor_pulse_progress"
    )

    val animatedRateFraction by animateFloatAsState(
        targetValue = if (overallStats.totalRuns > 0) overallStats.successRatePercent / 100f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "success_rate_arc"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val gaugeColor = when {
        overallStats.totalRuns == 0 -> primaryColor.copy(alpha = 0.45f)
        overallStats.successRatePercent >= 85 -> secondaryColor
        overallStats.successRatePercent >= 50 -> tertiaryColor
        else -> errorColor
    }

    val statusAccent = when {
        playbackState.isPlaying -> primaryColor
        playbackState.lastSuccess == true -> secondaryColor
        playbackState.lastSuccess == false -> errorColor
        else -> primaryColor
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .depthLayer3D(elevationLevel = 1.05f)
            .testTag("gesture_playback_monitor"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = 1.dp,
            color = statusAccent.copy(alpha = if (playbackState.isPlaying) 0.72f else 0.34f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Monitor Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MonitorHeart,
                        contentDescription = null,
                        tint = statusAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.gesture_monitor_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusAccent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (playbackState.isPlaying) statusAccent.copy(alpha = 1f - pulseProgress * 0.65f)
                                        else statusAccent
                                    )
                            )
                            Text(
                                text = stringResource(
                                    when {
                                        playbackState.isPlaying -> R.string.gesture_monitor_badge_live
                                        playbackState.lastSuccess == true -> R.string.gesture_monitor_badge_passed
                                        playbackState.lastSuccess == false -> R.string.gesture_monitor_badge_failed
                                        else -> R.string.gesture_monitor_badge_ready
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = statusAccent
                            )
                        }
                    }

                    if (runHistory.isNotEmpty() && !playbackState.isPlaying) {
                        IconButton(
                            onClick = onClearHistory,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("gesture_monitor_clear_history_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = stringResource(R.string.gesture_monitor_clear_history_desc),
                                tint = mutedColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Top HUD: Circular Success Rate Gauge + Live Telemetry KPIs
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 3D Animated Success Rate Ring
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .testTag("gesture_monitor_success_gauge"),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeW = 8.dp.toPx()
                        val pad = strokeW / 2f + 2f
                        val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                        val topLeft = Offset(pad, pad)

                        // Ambient glow behind ring
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(gaugeColor.copy(alpha = 0.18f), Color.Transparent),
                                center = center,
                                radius = size.minDimension * 0.52f
                            )
                        )
                        // Track
                        drawArc(
                            color = mutedColor.copy(alpha = 0.22f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                        // Animated progress sweep
                        if (animatedRateFraction > 0.005f) {
                            drawArc(
                                color = gaugeColor,
                                startAngle = -90f,
                                sweepAngle = 360f * animatedRateFraction,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = if (overallStats.totalRuns > 0) "${overallStats.successRatePercent}%" else "--",
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = gaugeColor
                        )
                        Text(
                            text = if (overallStats.totalRuns > 0) {
                                "${overallStats.successfulRuns}/${overallStats.totalRuns}"
                            } else {
                                "0 RUNS"
                            },
                            fontSize = 9.5.sp,
                            fontFamily = MonoFontFamily,
                            color = mutedColor
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gesture_monitor_success_rate_label),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = mutedColor
                    )
                    if (overallStats.totalRuns > 0) {
                        Text(
                            text = stringResource(
                                R.string.gesture_monitor_runs_summary,
                                overallStats.successfulRuns,
                                overallStats.totalRuns,
                                overallStats.avgDurationMs
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.gesture_monitor_no_runs_yet),
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedColor
                        )
                    }

                    // Active playback status line & backend badge
                    if (!playbackState.statusMessage.isNullOrBlank()) {
                        Text(
                            text = playbackState.statusMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusAccent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (playbackState.backendUsed.isNotBlank() || playbackState.totalSteps > 0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (playbackState.backendUsed.isNotBlank()) {
                                val backendLabel = when (playbackState.backendUsed) {
                                    "accessibility" -> "A11Y LIVE"
                                    "shizuku_adb" -> "SHIZUKU ADB"
                                    else -> playbackState.backendUsed.uppercase()
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = primaryColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = backendLabel,
                                        fontSize = 10.sp,
                                        fontFamily = MonoFontFamily,
                                        color = primaryColor,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (playbackState.totalRepeats > 0) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = "PASS ${playbackState.currentRepeat}/${playbackState.totalRepeats}",
                                        fontSize = 10.sp,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (playbackState.retryAttempt > 0 && playbackState.maxRetries > 0) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = tertiaryColor.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, tertiaryColor.copy(alpha = 0.5f))
                                ) {
                                    Text(
                                        text = "RETRY ${playbackState.retryAttempt}/${playbackState.maxRetries}",
                                        fontSize = 10.sp,
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = tertiaryColor,
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("gesture_monitor_retry_badge")
                                    )
                                }
                            }
                            if (playbackState.elapsedMs > 0L) {
                                Text(
                                    text = "${playbackState.elapsedMs}ms",
                                    fontSize = 10.sp,
                                    fontFamily = MonoFontFamily,
                                    color = mutedColor
                                )
                            }
                        }
                    }
                }
            }

            // Active progress bar + Stop button
            AnimatedVisibility(
                visible = playbackState.isPlaying,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val doneCount = playbackState.stepStatuses.count {
                        it.status == GestureStepExecutionStatus.SUCCEEDED
                    }
                    val total = playbackState.stepStatuses.size.coerceAtLeast(1)
                    LinearProgressIndicator(
                        progress = { (doneCount.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    OutlinedButton(
                        onClick = onStopPlayback,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("gesture_macro_stop_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.gesture_macro_stop_playback))
                    }
                }
            }

            // Live Step-by-Step Trajectory Canvas + Step Status Timeline
            AnimatedVisibility(
                visible = playbackState.stepStatuses.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${stringResource(R.string.gesture_monitor_step_timeline_header)} • ${playbackState.activeMacroName}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = mutedColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        // Left: Live Step Trajectory Canvas
                        LivePlaybackTrajectoryCanvas(
                            steps = playbackState.stepStatuses,
                            pulseProgress = pulseProgress,
                            modifier = Modifier
                                .size(width = 88.dp, height = 152.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .testTag("gesture_monitor_trajectory_canvas")
                        )

                        // Right: Real-Time Step-by-Step Status Rows
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(max = 156.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            playbackState.stepStatuses.forEach { step ->
                                StepExecutionStatusRow(step = step)
                            }
                        }
                    }
                }
            }

            // Collapsible Recent Runs History
            if (runHistory.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showRecentRuns = !showRecentRuns }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("gesture_monitor_toggle_history"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.gesture_monitor_recent_runs_header, runHistory.size),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = if (showRecentRuns) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = stringResource(R.string.gesture_monitor_toggle_history_desc),
                                tint = mutedColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        AnimatedVisibility(visible = showRecentRuns) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                runHistory.take(6).forEach { run ->
                                    RecentRunRecordRow(record = run)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LivePlaybackTrajectoryCanvas(
    steps: List<GestureStepTelemetry>,
    pulseProgress: Float,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)

    Canvas(modifier = modifier.padding(6.dp)) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        // Mini grid
        for (c in 1..3) {
            val x = w * c / 4f
            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
        }
        for (r in 1..5) {
            val y = h * r / 6f
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }

        // Dashed connectors
        val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
        for (i in 1 until steps.size) {
            val prev = steps[i - 1]
            val curr = steps[i]
            drawLine(
                color = mutedColor,
                start = Offset(prev.endXNorm * w, prev.endYNorm * h),
                end = Offset(curr.startXNorm * w, curr.startYNorm * h),
                strokeWidth = 1.2f,
                pathEffect = dash
            )
        }

        val numPaint = Paint().apply {
            color = Color.White.toArgb()
            textAlign = Paint.Align.CENTER
            textSize = 16f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            isAntiAlias = true
        }

        steps.forEach { step ->
            val sx = step.startXNorm * w
            val sy = step.startYNorm * h
            val ex = step.endXNorm * w
            val ey = step.endYNorm * h
            val color = when (step.status) {
                GestureStepExecutionStatus.PENDING -> mutedColor
                GestureStepExecutionStatus.WAITING_DELAY -> tertiaryColor
                GestureStepExecutionStatus.EXECUTING -> primaryColor
                GestureStepExecutionStatus.SUCCEEDED -> secondaryColor
                GestureStepExecutionStatus.FAILED -> errorColor
                GestureStepExecutionStatus.CANCELLED -> mutedColor.copy(alpha = 0.25f)
            }

            if (step.type == GestureMacroStepType.MULTI_TOUCH) {
                step.resolvedStrokes().forEachIndexed { sIdx, stroke ->
                    val pts = stroke.points
                    if (pts.isEmpty()) return@forEachIndexed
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
                                width = if (step.status == GestureStepExecutionStatus.EXECUTING) 3.8f else 2.2f,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                    if (step.status == GestureStepExecutionStatus.EXECUTING ||
                        step.status == GestureStepExecutionStatus.WAITING_DELAY
                    ) {
                        drawCircle(
                            color = color.copy(alpha = (1f - pulseProgress) * 0.72f),
                            radius = 9f + pulseProgress * 14f,
                            center = Offset(fx, fy),
                            style = Stroke(width = 2.2f)
                        )
                    }
                    drawCircle(
                        color = color,
                        radius = if (step.status == GestureStepExecutionStatus.EXECUTING) 8.5f else 6.5f,
                        center = Offset(fx, fy)
                    )
                    if (sIdx == 0) {
                        drawContext.canvas.nativeCanvas.drawText(
                            step.stepIndex.toString(),
                            fx,
                            fy + 5f,
                            numPaint
                        )
                    }
                }
            } else {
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
                        color = color,
                        style = Stroke(
                            width = if (step.status == GestureStepExecutionStatus.EXECUTING) 4f else 2.4f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                if (step.status == GestureStepExecutionStatus.EXECUTING ||
                    step.status == GestureStepExecutionStatus.WAITING_DELAY
                ) {
                    val ringRadius = 10f + pulseProgress * 16f
                    drawCircle(
                        color = color.copy(alpha = (1f - pulseProgress) * 0.78f),
                        radius = ringRadius,
                        center = Offset(sx, sy),
                        style = Stroke(width = 2.5f)
                    )
                }

                drawCircle(
                    color = color,
                    radius = if (step.status == GestureStepExecutionStatus.EXECUTING) 10f else 8f,
                    center = Offset(sx, sy)
                )
                drawContext.canvas.nativeCanvas.drawText(
                    step.stepIndex.toString(),
                    sx,
                    sy + 5.5f,
                    numPaint
                )
            }
        }
    }
}

@Composable
private fun StepExecutionStatusRow(step: GestureStepTelemetry) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val accent = when (step.status) {
        GestureStepExecutionStatus.PENDING -> mutedColor
        GestureStepExecutionStatus.WAITING_DELAY -> tertiaryColor
        GestureStepExecutionStatus.EXECUTING -> primaryColor
        GestureStepExecutionStatus.SUCCEEDED -> secondaryColor
        GestureStepExecutionStatus.FAILED -> errorColor
        GestureStepExecutionStatus.CANCELLED -> mutedColor.copy(alpha = 0.65f)
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = when (step.status) {
            GestureStepExecutionStatus.EXECUTING -> primaryColor.copy(alpha = 0.14f)
            GestureStepExecutionStatus.WAITING_DELAY -> tertiaryColor.copy(alpha = 0.12f)
            GestureStepExecutionStatus.FAILED -> errorColor.copy(alpha = 0.14f)
            GestureStepExecutionStatus.SUCCEEDED -> secondaryColor.copy(alpha = 0.08f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (step.status == GestureStepExecutionStatus.EXECUTING ||
                step.status == GestureStepExecutionStatus.FAILED
            ) accent.copy(alpha = 0.65f) else accent.copy(alpha = 0.22f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            when (step.status) {
                GestureStepExecutionStatus.EXECUTING -> CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = primaryColor
                )
                GestureStepExecutionStatus.WAITING_DELAY -> Icon(
                    imageVector = Icons.Rounded.HourglassTop,
                    contentDescription = null,
                    tint = tertiaryColor,
                    modifier = Modifier.size(14.dp)
                )
                GestureStepExecutionStatus.SUCCEEDED -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = secondaryColor,
                    modifier = Modifier.size(14.dp)
                )
                GestureStepExecutionStatus.FAILED -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = errorColor,
                    modifier = Modifier.size(14.dp)
                )
                GestureStepExecutionStatus.CANCELLED -> Icon(
                    imageVector = Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = mutedColor,
                    modifier = Modifier.size(14.dp)
                )
                GestureStepExecutionStatus.PENDING -> Icon(
                    imageVector = Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = mutedColor.copy(alpha = 0.6f),
                    modifier = Modifier.size(14.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "#${step.stepIndex} ${step.type.label}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val timingText = when {
                    step.status == GestureStepExecutionStatus.WAITING_DELAY -> "delay ${step.delayBeforeMs}ms"
                    step.actualDurationMs > 0L -> "${step.actualDurationMs}ms actual"
                    else -> "+${step.delayBeforeMs}ms • ${step.targetDurationMs}ms"
                }
                Text(
                    text = step.errorMessage ?: timingText,
                    fontSize = 10.sp,
                    fontFamily = MonoFontFamily,
                    color = if (step.errorMessage != null) errorColor else mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = step.status.label.uppercase(),
                fontSize = 9.5.sp,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
    }
}

@Composable
private fun RecentRunRecordRow(record: GestureMacroRunRecord) {
    val badgeColor = if (record.succeeded) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (record.succeeded) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = badgeColor,
            modifier = Modifier.size(15.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = record.macroName,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${record.executedSteps}/${record.totalSteps} steps • ${record.durationMs}ms • ${record.backendUsed}",
                fontSize = 10.sp,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = badgeColor.copy(alpha = 0.16f)
        ) {
            Text(
                text = if (record.succeeded) "PASS" else "FAIL",
                fontSize = 9.5.sp,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
