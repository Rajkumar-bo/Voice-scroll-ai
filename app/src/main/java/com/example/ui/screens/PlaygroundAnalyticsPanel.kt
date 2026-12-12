package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.PlaygroundLogEntry
import com.example.ui.PlaygroundLogLevel
import com.example.ui.theme.MonoFontFamily
import kotlin.math.roundToInt

data class ToolUsageStat(
    val toolName: String,
    val totalRuns: Int,
    val passCount: Int,
    val failCount: Int,
    val avgDurationMs: Long
)

data class PlaygroundSessionMetrics(
    val totalRuns: Int,
    val passCount: Int,
    val errorCount: Int,
    val blockedCount: Int,
    val successRatePct: Int,
    val avgDurationMs: Long,
    val p95DurationMs: Long,
    val maxDurationMs: Long,
    val totalPiiRedactions: Int,
    val totalTokensSaved: Int,
    val recentRunsChronological: List<PlaygroundLogEntry>,
    val toolStats: List<ToolUsageStat>,
    val errorHotspots: List<Pair<String, Int>>
)

internal fun computePlaygroundMetrics(logs: List<PlaygroundLogEntry>): PlaygroundSessionMetrics {
    val execRuns = logs.filter {
        !it.inFlight &&
            it.toolName != "playground" &&
            it.toolName != "diagnostic_suite" &&
            it.level != PlaygroundLogLevel.INFO
    }
    val total = execRuns.size
    val pass = execRuns.count { it.level == PlaygroundLogLevel.SUCCESS }
    val err = execRuns.count { it.level == PlaygroundLogLevel.ERROR }
    val blocked = execRuns.count { it.level == PlaygroundLogLevel.BLOCKED }
    val rate = if (total > 0) ((pass * 100.0) / total).roundToInt() else 100

    val durations = execRuns.map { it.durationMs }.sorted()
    val avg = if (durations.isNotEmpty()) durations.sum() / durations.size else 0L
    val max = durations.lastOrNull() ?: 0L
    val p95 = if (durations.isNotEmpty()) {
        val idx = ((durations.size - 1) * 0.95).roundToInt().coerceIn(0, durations.lastIndex)
        durations[idx]
    } else {
        0L
    }

    val toolStats = execRuns
        .groupBy { it.toolName }
        .map { (name, list) ->
            val okCount = list.count { it.level == PlaygroundLogLevel.SUCCESS }
            ToolUsageStat(
                toolName = name,
                totalRuns = list.size,
                passCount = okCount,
                failCount = list.size - okCount,
                avgDurationMs = list.sumOf { it.durationMs } / list.size.coerceAtLeast(1)
            )
        }
        .sortedWith(compareByDescending<ToolUsageStat> { it.totalRuns }.thenByDescending { it.avgDurationMs })

    val hotspots = execRuns
        .filter { it.level == PlaygroundLogLevel.ERROR || it.level == PlaygroundLogLevel.BLOCKED }
        .groupBy { it.errorCategory ?: "Execution Error" }
        .map { (cat, list) -> cat to list.size }
        .sortedByDescending { it.second }

    return PlaygroundSessionMetrics(
        totalRuns = total,
        passCount = pass,
        errorCount = err,
        blockedCount = blocked,
        successRatePct = rate,
        avgDurationMs = avg,
        p95DurationMs = p95,
        maxDurationMs = max,
        totalPiiRedactions = execRuns.sumOf { it.piiRedactions },
        totalTokensSaved = execRuns.sumOf { it.estimatedTokensSaved },
        recentRunsChronological = execRuns.take(24).reversed(),
        toolStats = toolStats,
        errorHotspots = hotspots
    )
}

@Composable
fun PlaygroundAnalyticsPanel(
    logs: List<PlaygroundLogEntry>,
    selectedToolFilter: String?,
    selectedErrorCategory: String?,
    onSelectToolFilter: (String?) -> Unit,
    onSelectErrorCategory: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = remember(logs) { computePlaygroundMetrics(logs) }
    var expanded by rememberSaveable { mutableStateOf(true) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("playground_analytics_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Analytics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "SESSION ANALYTICS",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (metrics.totalRuns > 0) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (metrics.errorCount > 0) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Text(
                                text = "${metrics.successRatePct}% PASS • ${metrics.totalRuns} RUNS",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = if (metrics.errorCount > 0) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse analytics" else "Expand analytics",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (metrics.totalRuns == 0) {
                        Text(
                            text = "Run any tool or tap the Safe Diagnostic Suite to populate live latency, pass-rate, PII, and error-trace analytics.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // 2x2 KPI Grid
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnalyticsMetricTile(
                                label = "SUCCESS RATE",
                                value = "${metrics.successRatePct}%",
                                detail = "${metrics.passCount} ok • ${metrics.errorCount} err • ${metrics.blockedCount} blk",
                                accent = if (metrics.errorCount > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                            AnalyticsMetricTile(
                                label = "LATENCY AVG / P95",
                                value = "${metrics.avgDurationMs}ms",
                                detail = "p95: ${metrics.p95DurationMs}ms • max: ${metrics.maxDurationMs}ms",
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnalyticsMetricTile(
                                label = "PII REDACTED",
                                value = "${metrics.totalPiiRedactions}",
                                detail = "Privacy Shield matches",
                                accent = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.weight(1f)
                            )
                            AnalyticsMetricTile(
                                label = "TOKENS SAVED",
                                value = "~${metrics.totalTokensSaved}",
                                detail = "Screen-tree compression",
                                accent = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Status Ratio Bar
                        StatusProportionBar(
                            pass = metrics.passCount,
                            blocked = metrics.blockedCount,
                            error = metrics.errorCount
                        )

                        // Latency Sparkline Chart
                        LatencySparklineChart(
                            runs = metrics.recentRunsChronological,
                            maxMs = metrics.maxDurationMs
                        )

                        // Interactive Per-Tool Breakdown
                        if (metrics.toolStats.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "EXECUTED TOOLS (TAP TO FILTER)",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    metrics.toolStats.forEach { stat ->
                                        val isSelected = selectedToolFilter == stat.toolName
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                onSelectToolFilter(if (isSelected) null else stat.toolName)
                                            },
                                            label = {
                                                Text(
                                                    text = "${stat.toolName} (${stat.totalRuns}x • ${stat.avgDurationMs}ms)",
                                                    fontFamily = MonoFontFamily,
                                                    fontSize = 11.sp
                                                )
                                            },
                                            modifier = Modifier.testTag("analytics_tool_${stat.toolName}")
                                        )
                                    }
                                }
                            }
                        }

                        // Interactive Error Hotspots
                        if (metrics.errorHotspots.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BugReport,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "ERROR & BLOCK HOTSPOTS (TAP TO INSPECT)",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    metrics.errorHotspots.forEach { (category, count) ->
                                        val isSelected = selectedErrorCategory == category
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                onSelectErrorCategory(if (isSelected) null else category)
                                            },
                                            label = {
                                                Text(
                                                    text = "$category ($count)",
                                                    fontFamily = MonoFontFamily,
                                                    fontSize = 11.sp
                                                )
                                            },
                                            modifier = Modifier.testTag("analytics_err_${category.lowercase().replace(' ', '_')}")
                                        )
                                    }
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
private fun AnalyticsMetricTile(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 9.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Text(
                text = detail,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusProportionBar(
    pass: Int,
    blocked: Int,
    error: Int
) {
    val total = (pass + blocked + error).coerceAtLeast(1)
    val passColor = MaterialTheme.colorScheme.secondary
    val blockedColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        if (pass > 0) {
            Box(
                modifier = Modifier
                    .weight(pass.toFloat() / total)
                    .height(7.dp)
                    .background(passColor)
            )
        }
        if (blocked > 0) {
            Box(
                modifier = Modifier
                    .weight(blocked.toFloat() / total)
                    .height(7.dp)
                    .background(blockedColor)
            )
        }
        if (error > 0) {
            Box(
                modifier = Modifier
                    .weight(error.toFloat() / total)
                    .height(7.dp)
                    .background(errorColor)
            )
        }
    }
}

@Composable
private fun LatencySparklineChart(
    runs: List<PlaygroundLogEntry>,
    maxMs: Long
) {
    if (runs.isEmpty()) return

    val passColor = MaterialTheme.colorScheme.secondary
    val errColor = MaterialTheme.colorScheme.error
    val blkColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LATENCY TIMELINE (LAST ${runs.size} RUNS)",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "peak ${maxMs}ms",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                val safeMax = maxMs.coerceAtLeast(10L).toFloat()
                val slotCount = runs.size.coerceAtLeast(1)
                val gap = 4.dp.toPx()
                val barWidth = ((size.width - gap * (slotCount - 1)) / slotCount)
                    .coerceIn(4.dp.toPx(), 18.dp.toPx())
                val totalChartWidth = barWidth * slotCount + gap * (slotCount - 1)
                val startX = (size.width - totalChartWidth).coerceAtLeast(0f)

                // Baseline
                drawLine(
                    color = trackColor,
                    start = Offset(0f, size.height - 1f),
                    end = Offset(size.width, size.height - 1f),
                    strokeWidth = 1.dp.toPx()
                )

                runs.forEachIndexed { idx, entry ->
                    val ratio = (entry.durationMs.coerceAtLeast(1L) / safeMax).coerceIn(0.12f, 1f)
                    val barHeight = (size.height - 4.dp.toPx()) * ratio
                    val x = startX + idx * (barWidth + gap)
                    val y = size.height - barHeight - 1.dp.toPx()
                    val color = when (entry.level) {
                        PlaygroundLogLevel.SUCCESS -> passColor
                        PlaygroundLogLevel.ERROR -> errColor
                        PlaygroundLogLevel.BLOCKED -> blkColor
                        PlaygroundLogLevel.INFO -> trackColor
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                }
            }
        }
    }
}
