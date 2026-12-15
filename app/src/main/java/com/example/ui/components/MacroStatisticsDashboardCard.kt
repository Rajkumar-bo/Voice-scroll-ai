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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroRunRecord
import com.example.data.MacroBreakdownStat
import com.example.data.MacroLatencyThresholdDefaults
import com.example.data.MacroRetryDefaults
import com.example.data.TelemetryLogCategory
import com.example.service.GestureFeedbackEngine
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class StatsWindowFilter(val limit: Int?) {
    ALL(null),
    LAST_10(10),
    LAST_25(25)
}

private enum class BreakdownSliceSelection {
    NONE,
    SUCCEEDED,
    FAILED
}

private enum class LatencyAlertSeverity {
    NONE,
    WARNING,
    CRITICAL
}

@Composable
fun MacroStatisticsDashboardCard(
    runHistory: List<GestureMacroRunRecord>,
    onClearHistory: () -> Unit,
    latencyWarningEnabled: Boolean = true,
    latencyWarningMs: Long = MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
    latencyCriticalMs: Long = MacroLatencyThresholdDefaults.DEFAULT_CRITICAL_MS,
    latencyAudioAlertEnabled: Boolean = true,
    latencyVibrationAlertEnabled: Boolean = true,
    autoRetryOnSpike: Boolean = true,
    maxRetries: Int = MacroRetryDefaults.DEFAULT_MAX_RETRIES,
    onUpdateLatencyThresholds: (
        enabled: Boolean,
        warningMs: Long,
        criticalMs: Long,
        audioEnabled: Boolean,
        vibrationEnabled: Boolean
    ) -> Unit = { _, _, _, _, _ -> },
    onUpdateRetrySettings: (enabled: Boolean, maxRetries: Int) -> Unit = { _, _ -> },
    onOpenRetryConfig: () -> Unit = {},
    onResetLatencyThresholds: () -> Unit = {},
    onOpenLogs: (TelemetryLogCategory?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedWindow by rememberSaveable { mutableStateOf(StatsWindowFilter.ALL) }
    var selectedPreset by rememberSaveable { mutableStateOf(StatsTimePreset.ALL_TIME) }
    var customStartMs by rememberSaveable {
        mutableLongStateOf(StatsDateTimeHelper.startOfDayLocal(System.currentTimeMillis()))
    }
    var customEndMs by rememberSaveable {
        mutableLongStateOf(StatsDateTimeHelper.endOfDayLocal(System.currentTimeMillis()))
    }
    var referenceNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedSlice by remember { mutableStateOf(BreakdownSliceSelection.NONE) }
    var inspectedRunIndex by remember { mutableIntStateOf(-1) }
    var showThresholdDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(runHistory.size, selectedPreset) {
        referenceNowMs = System.currentTimeMillis()
    }

    val (startBoundMs, endBoundMs) = remember(selectedPreset, customStartMs, customEndMs, referenceNowMs) {
        StatsDateTimeHelper.resolveBounds(
            preset = selectedPreset,
            customStartMs = customStartMs,
            customEndMs = customEndMs,
            referenceNowMs = referenceNowMs
        )
    }

    val intervalMatchedCount = remember(runHistory, startBoundMs, endBoundMs) {
        runHistory.count { record ->
            val afterStart = startBoundMs == null || record.timestampMs >= startBoundMs
            val beforeEnd = endBoundMs == null || record.timestampMs <= endBoundMs
            afterStart && beforeEnd
        }
    }

    val analytics = remember(runHistory, selectedWindow, startBoundMs, endBoundMs) {
        GestureMacroCodec.computeAnalytics(
            records = runHistory,
            lastN = selectedWindow.limit,
            startTimeMs = startBoundMs,
            endTimeMs = endBoundMs
        )
    }

    val (safeWarnMs, safeCritMs) = remember(latencyWarningMs, latencyCriticalMs) {
        MacroLatencyThresholdDefaults.normalize(latencyWarningMs, latencyCriticalMs)
    }

    val alertSeverity = remember(latencyWarningEnabled, analytics.totalExecutions, analytics.avgLatencyMs, safeWarnMs, safeCritMs) {
        when {
            !latencyWarningEnabled || analytics.totalExecutions == 0 -> LatencyAlertSeverity.NONE
            analytics.avgLatencyMs >= safeCritMs -> LatencyAlertSeverity.CRITICAL
            analytics.avgLatencyMs >= safeWarnMs -> LatencyAlertSeverity.WARNING
            else -> LatencyAlertSeverity.NONE
        }
    }

    val activeAlertThresholdMs = if (alertSeverity == LatencyAlertSeverity.CRITICAL) safeCritMs else safeWarnMs
    val runsAboveActiveThreshold = remember(analytics.chronologicalRuns, alertSeverity, activeAlertThresholdMs) {
        if (alertSeverity == LatencyAlertSeverity.NONE) 0
        else analytics.chronologicalRuns.count { it.durationMs >= activeAlertThresholdMs }
    }

    var previousAlertSeverity by remember { mutableStateOf(alertSeverity) }
    LaunchedEffect(alertSeverity, latencyAudioAlertEnabled, latencyVibrationAlertEnabled) {
        val escalated = when {
            alertSeverity == LatencyAlertSeverity.CRITICAL && previousAlertSeverity != LatencyAlertSeverity.CRITICAL -> true
            alertSeverity == LatencyAlertSeverity.WARNING && previousAlertSeverity == LatencyAlertSeverity.NONE -> true
            else -> false
        }
        previousAlertSeverity = alertSeverity
        if (escalated && (latencyAudioAlertEnabled || latencyVibrationAlertEnabled)) {
            GestureFeedbackEngine.playLatencyThresholdAlert(
                context = context,
                isCritical = alertSeverity == LatencyAlertSeverity.CRITICAL,
                audioEnabled = latencyAudioAlertEnabled,
                vibrationEnabled = latencyVibrationAlertEnabled
            )
        }
    }

    LaunchedEffect(analytics.chronologicalRuns.size, selectedWindow, selectedPreset, startBoundMs, endBoundMs) {
        inspectedRunIndex = if (analytics.chronologicalRuns.isNotEmpty()) {
            analytics.chronologicalRuns.lastIndex
        } else {
            -1
        }
        selectedSlice = BreakdownSliceSelection.NONE
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    val alertAccentColor = when (alertSeverity) {
        LatencyAlertSeverity.CRITICAL -> errorColor
        LatencyAlertSeverity.WARNING -> tertiaryColor
        LatencyAlertSeverity.NONE -> primaryColor
    }
    val alertPulse by rememberInfiniteTransition(label = "latency_alert_pulse").animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "latency_alert_alpha"
    )
    val cardBorderColor = if (alertSeverity == LatencyAlertSeverity.NONE) {
        primaryColor.copy(alpha = 0.42f)
    } else {
        alertAccentColor.copy(alpha = alertPulse)
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 5)
            .testTag("macro_statistics_dashboard_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        borderColor = cardBorderColor,
        accentColor = alertAccentColor,
        tiltMultiplier = 0.85f,
        maxTiltDeg = 6.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.4f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = alertAccentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, alertAccentColor.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BarChart,
                            contentDescription = null,
                            tint = alertAccentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.macro_stats_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.macro_stats_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = {
                        onOpenLogs(
                            if (alertSeverity != LatencyAlertSeverity.NONE) TelemetryLogCategory.WARNING_ALERT
                            else TelemetryLogCategory.MACRO_RETRY
                        )
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("macro_stats_view_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = stringResource(R.string.telemetry_logs_open_banner_desc),
                        tint = primaryColor
                    )
                }

                IconButton(
                    onClick = { showThresholdDialog = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("macro_stats_threshold_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.macro_stats_threshold_settings_desc),
                        tint = if (alertSeverity != LatencyAlertSeverity.NONE) alertAccentColor else primaryColor
                    )
                }

                if (runHistory.isNotEmpty()) {
                    IconButton(
                        onClick = onClearHistory,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("macro_stats_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.macro_stats_clear_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Active Latency Threshold Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pillColor = when {
                    !latencyWarningEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    alertSeverity != LatencyAlertSeverity.NONE -> alertAccentColor
                    else -> secondaryColor
                }
                Surface(
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { showThresholdDialog = true }
                        .testTag("macro_stats_threshold_pill"),
                    shape = RoundedCornerShape(50),
                    color = pillColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, pillColor.copy(alpha = 0.42f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (latencyWarningEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = pillColor,
                            modifier = Modifier.size(14.dp)
                        )
                        val feedbackParts = buildList {
                            if (latencyAudioAlertEnabled) add(stringResource(R.string.macro_stats_alert_feedback_audio))
                            if (latencyVibrationAlertEnabled) add(stringResource(R.string.macro_stats_alert_feedback_vibe))
                            if (autoRetryOnSpike) {
                                add(
                                    stringResource(
                                        R.string.macro_auto_retry_pill,
                                        MacroRetryDefaults.normalizeRetries(maxRetries)
                                    )
                                )
                            }
                        }
                        val thresholdLabel = if (latencyWarningEnabled) {
                            val base = stringResource(R.string.macro_stats_threshold_pill_active, safeWarnMs, safeCritMs)
                            if (feedbackParts.isNotEmpty()) "$base • ${feedbackParts.joinToString("+")}" else base
                        } else {
                            val offBase = stringResource(R.string.macro_stats_threshold_pill_off)
                            if (autoRetryOnSpike) {
                                "$offBase • ${
                                    stringResource(
                                        R.string.macro_auto_retry_pill,
                                        MacroRetryDefaults.normalizeRetries(maxRetries)
                                    )
                                }"
                            } else {
                                offBase
                            }
                        }
                        Text(
                            text = thresholdLabel,
                            fontSize = 10.sp,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = pillColor
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenLogs(TelemetryLogCategory.WARNING_ALERT) }
                        .testTag("macro_stats_logs_pill"),
                    shape = RoundedCornerShape(50),
                    color = primaryColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.38f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.telemetry_logs_quick_btn),
                            fontSize = 10.sp,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryColor
                        )
                    }
                }
            }

            // Animated Visual Latency Alert Banner
            AnimatedVisibility(
                visible = alertSeverity != LatencyAlertSeverity.NONE,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val isCritical = alertSeverity == LatencyAlertSeverity.CRITICAL
                val bannerAccent = if (isCritical) errorColor else tertiaryColor
                val deltaOver = (analytics.avgLatencyMs - activeAlertThresholdMs).coerceAtLeast(0L)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = bannerAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.4.dp, bannerAccent.copy(alpha = alertPulse)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("macro_stats_latency_alert_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = bannerAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (isCritical) R.string.macro_stats_alert_critical_title
                                    else R.string.macro_stats_alert_warning_title
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = bannerAccent
                            )
                            Text(
                                text = stringResource(
                                    R.string.macro_stats_alert_body,
                                    analytics.avgLatencyMs,
                                    activeAlertThresholdMs,
                                    deltaOver,
                                    runsAboveActiveThreshold
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedButton(
                            onClick = { showThresholdDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("macro_stats_alert_adjust_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.macro_stats_alert_adjust_btn),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            if (runHistory.isEmpty()) {
                // Global Empty State (no runs at all)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timeline,
                            contentDescription = null,
                            tint = primaryColor.copy(alpha = 0.72f),
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = stringResource(R.string.macro_stats_empty_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.macro_stats_empty_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Date & Time Range Filter Controls
                MacroStatsDateTimeRangeControls(
                    selectedPreset = selectedPreset,
                    customStartMs = customStartMs,
                    customEndMs = customEndMs,
                    matchedCount = intervalMatchedCount,
                    totalCount = runHistory.size,
                    onSelectPreset = { preset ->
                        selectedPreset = preset
                        referenceNowMs = System.currentTimeMillis()
                    },
                    onUpdateCustomStart = { customStartMs = it },
                    onUpdateCustomEnd = { customEndMs = it },
                    onSwapBounds = {
                        val oldStart = customStartMs
                        customStartMs = customEndMs
                        customEndMs = oldStart
                    },
                    onResetCustomRange = {
                        val now = System.currentTimeMillis()
                        customStartMs = StatsDateTimeHelper.startOfDayLocal(now)
                        customEndMs = StatsDateTimeHelper.endOfDayLocal(now)
                    }
                )

                if (analytics.totalExecutions == 0) {
                    // Empty Interval State (runs exist outside chosen date/time bounds)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("macro_stats_interval_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DateRange,
                                contentDescription = null,
                                tint = primaryColor.copy(alpha = 0.78f),
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = stringResource(R.string.macro_stats_range_empty_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.macro_stats_range_empty_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = { selectedPreset = StatsTimePreset.ALL_TIME },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("stats_range_show_all_button")
                            ) {
                                Text(stringResource(R.string.macro_stats_range_show_all_btn))
                            }
                        }
                    }
                } else {
                    // Window Filter Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedWindow == StatsWindowFilter.ALL,
                            onClick = { selectedWindow = StatsWindowFilter.ALL },
                            label = {
                                Text(
                                    text = stringResource(R.string.macro_stats_window_all, intervalMatchedCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily
                                )
                            },
                            modifier = Modifier.testTag("macro_stats_window_all")
                        )
                        if (intervalMatchedCount > 10) {
                            FilterChip(
                                selected = selectedWindow == StatsWindowFilter.LAST_10,
                                onClick = { selectedWindow = StatsWindowFilter.LAST_10 },
                                label = {
                                    Text(
                                        text = stringResource(R.string.macro_stats_window_10),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                modifier = Modifier.testTag("macro_stats_window_10")
                            )
                        }
                        if (intervalMatchedCount > 25) {
                            FilterChip(
                                selected = selectedWindow == StatsWindowFilter.LAST_25,
                                onClick = { selectedWindow = StatsWindowFilter.LAST_25 },
                                label = {
                                    Text(
                                        text = stringResource(R.string.macro_stats_window_25),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                modifier = Modifier.testTag("macro_stats_window_25")
                            )
                        }
                    }

                    // 3 KPI Summary Tiles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatKpiTile(
                            label = stringResource(R.string.macro_stats_kpi_executions),
                            value = analytics.totalExecutions.toString(),
                            subtext = "${analytics.totalStepsExecuted} steps",
                            accent = primaryColor,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("macro_stats_kpi_executions")
                        )
                        val latencyAccent = when (alertSeverity) {
                            LatencyAlertSeverity.CRITICAL -> errorColor
                            LatencyAlertSeverity.WARNING -> tertiaryColor
                            LatencyAlertSeverity.NONE -> if (latencyWarningEnabled) secondaryColor else tertiaryColor
                        }
                        val latencySubtext = when (alertSeverity) {
                            LatencyAlertSeverity.CRITICAL -> "p95 ${analytics.p95LatencyMs}ms • CRIT"
                            LatencyAlertSeverity.WARNING -> "p95 ${analytics.p95LatencyMs}ms • WARN"
                            LatencyAlertSeverity.NONE -> "p95 ${analytics.p95LatencyMs}ms"
                        }
                        StatKpiTile(
                            label = stringResource(R.string.macro_stats_kpi_avg_latency),
                            value = "${analytics.avgLatencyMs}ms",
                            subtext = latencySubtext,
                            accent = latencyAccent,
                            highlighted = alertSeverity != LatencyAlertSeverity.NONE,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("macro_stats_kpi_latency")
                        )
                        val rateAccent = when {
                            analytics.successRatePercent >= 85 -> secondaryColor
                            analytics.successRatePercent >= 50 -> tertiaryColor
                            else -> errorColor
                        }
                        StatKpiTile(
                            label = stringResource(R.string.macro_stats_kpi_success_rate),
                            value = "${analytics.successRatePercent}%",
                            subtext = "${analytics.successfulExecutions}✓ / ${analytics.failedExecutions}✕",
                            accent = rateAccent,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("macro_stats_kpi_success")
                        )
                    }

                    // Chart 1: Interactive Success / Failure Breakdown Donut Chart
                    SuccessFailureDonutSection(
                        totalExecutions = analytics.totalExecutions,
                        successCount = analytics.successfulExecutions,
                        failureCount = analytics.failedExecutions,
                        successPercent = analytics.successRatePercent,
                        failurePercent = analytics.failureRatePercent,
                        selectedSlice = selectedSlice,
                        onSelectSlice = { next ->
                            selectedSlice = if (selectedSlice == next) BreakdownSliceSelection.NONE else next
                        },
                        successColor = secondaryColor,
                        failureColor = errorColor,
                        primaryColor = primaryColor
                    )

                    // Chart 2: Execution Latency Trend (Bars + Area Curve + Avg & Threshold Reference Lines + Tap Tooltip)
                    LatencyTrendChartSection(
                        runs = analytics.chronologicalRuns,
                        avgLatencyMs = analytics.avgLatencyMs,
                        minLatencyMs = analytics.minLatencyMs,
                        maxLatencyMs = analytics.maxLatencyMs,
                        latencyWarningEnabled = latencyWarningEnabled,
                        warningThresholdMs = safeWarnMs,
                        criticalThresholdMs = safeCritMs,
                        inspectedIndex = inspectedRunIndex,
                        onInspectIndex = { inspectedRunIndex = it },
                        primaryColor = primaryColor,
                        successColor = secondaryColor,
                        failureColor = errorColor,
                        avgLineColor = primaryColor,
                        warningColor = tertiaryColor,
                        criticalColor = errorColor
                    )

                // Chart 3: Per-Macro Execution & Latency Breakdown
                if (analytics.macroBreakdowns.isNotEmpty()) {
                    MacroBreakdownChartSection(
                        items = analytics.macroBreakdowns.take(5),
                        successColor = secondaryColor,
                        failureColor = errorColor,
                        primaryColor = primaryColor,
                        tertiaryColor = tertiaryColor
                    )
                }

                // Backend Breakdown Pills
                if (analytics.backendBreakdowns.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.macro_stats_backend_breakdown_title),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            analytics.backendBreakdowns.forEach { b ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Speed,
                                            contentDescription = null,
                                            tint = primaryColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "${b.backendLabel}: ${b.executions}× (${b.avgLatencyMs}ms)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurface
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

    if (showThresholdDialog) {
        MacroLatencyThresholdDialog(
            initialEnabled = latencyWarningEnabled,
            initialWarningMs = safeWarnMs,
            initialCriticalMs = safeCritMs,
            initialAudioAlertEnabled = latencyAudioAlertEnabled,
            initialVibrationAlertEnabled = latencyVibrationAlertEnabled,
            initialAutoRetryOnSpike = autoRetryOnSpike,
            initialMaxRetries = maxRetries,
            currentAvgLatencyMs = analytics.avgLatencyMs,
            onSave = onUpdateLatencyThresholds,
            onUpdateRetrySettings = onUpdateRetrySettings,
            onOpenRetryConfig = onOpenRetryConfig,
            onReset = onResetLatencyThresholds,
            onDismiss = { showThresholdDialog = false }
        )
    }
}

@Composable
private fun StatKpiTile(
    label: String,
    value: String,
    subtext: String,
    accent: Color,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, accent.copy(alpha = if (highlighted) 0.78f else 0.42f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                fontSize = 9.5.sp,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = subtext,
                fontSize = 10.sp,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SuccessFailureDonutSection(
    totalExecutions: Int,
    successCount: Int,
    failureCount: Int,
    successPercent: Int,
    failurePercent: Int,
    selectedSlice: BreakdownSliceSelection,
    onSelectSlice: (BreakdownSliceSelection) -> Unit,
    successColor: Color,
    failureColor: Color,
    primaryColor: Color
) {
    val targetSuccessFrac = if (totalExecutions > 0) successCount.toFloat() / totalExecutions.toFloat() else 0f
    val animSuccessFrac by animateFloatAsState(
        targetValue = targetSuccessFrac,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "donut_success_sweep"
    )
    val successStrokeExtra by animateFloatAsState(
        targetValue = if (selectedSlice == BreakdownSliceSelection.SUCCEEDED) 4f else 0f,
        animationSpec = spring(stiffness = 450f),
        label = "donut_success_pop"
    )
    val failStrokeExtra by animateFloatAsState(
        targetValue = if (selectedSlice == BreakdownSliceSelection.FAILED) 4f else 0f,
        animationSpec = spring(stiffness = 450f),
        label = "donut_fail_pop"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("macro_stats_donut_section"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.macro_stats_donut_title),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = primaryColor
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Interactive 3D-shaded Donut Chart
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .pointerInput(successCount, failureCount) {
                            detectTapGestures {
                                val next = when (selectedSlice) {
                                    BreakdownSliceSelection.NONE -> BreakdownSliceSelection.SUCCEEDED
                                    BreakdownSliceSelection.SUCCEEDED -> BreakdownSliceSelection.FAILED
                                    BreakdownSliceSelection.FAILED -> BreakdownSliceSelection.NONE
                                }
                                onSelectSlice(next)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val baseStroke = 13.dp.toPx()
                        val pad = baseStroke / 2f + 6.dp.toPx()
                        val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                        val topLeft = Offset(pad, pad)

                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(primaryColor.copy(alpha = 0.14f), Color.Transparent),
                                center = center,
                                radius = size.minDimension * 0.5f
                            )
                        )

                        val successSweep = (360f * animSuccessFrac).coerceIn(0f, 360f)
                        val failSweep = (360f - successSweep).coerceAtLeast(0f)

                        if (failSweep > 0.5f) {
                            drawArc(
                                color = failureColor.copy(
                                    alpha = if (selectedSlice == BreakdownSliceSelection.SUCCEEDED) 0.35f else 0.92f
                                ),
                                startAngle = -90f + successSweep,
                                sweepAngle = failSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(
                                    width = baseStroke + failStrokeExtra.dp.toPx(),
                                    cap = if (successSweep < 1f) StrokeCap.Round else StrokeCap.Butt
                                )
                            )
                        }

                        if (successSweep > 0.5f) {
                            drawArc(
                                color = successColor.copy(
                                    alpha = if (selectedSlice == BreakdownSliceSelection.FAILED) 0.35f else 0.96f
                                ),
                                startAngle = -90f,
                                sweepAngle = successSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(
                                    width = baseStroke + successStrokeExtra.dp.toPx(),
                                    cap = if (failSweep < 1f) StrokeCap.Round else StrokeCap.Butt
                                )
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val (centerValue, centerSub, centerColor) = when (selectedSlice) {
                            BreakdownSliceSelection.SUCCEEDED -> Triple("$successCount", "PASS", successColor)
                            BreakdownSliceSelection.FAILED -> Triple("$failureCount", "FAIL", failureColor)
                            BreakdownSliceSelection.NONE -> Triple("$successPercent%", "PASS", successColor)
                        }
                        Text(
                            text = centerValue,
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = centerColor
                        )
                        Text(
                            text = centerSub,
                            fontSize = 9.5.sp,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Interactive Breakdown Legend Rows
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BreakdownLegendTile(
                        title = stringResource(R.string.macro_stats_donut_passed),
                        count = successCount,
                        percent = successPercent,
                        color = successColor,
                        selected = selectedSlice == BreakdownSliceSelection.SUCCEEDED,
                        onClick = { onSelectSlice(BreakdownSliceSelection.SUCCEEDED) },
                        modifier = Modifier.testTag("donut_legend_succeeded")
                    )
                    BreakdownLegendTile(
                        title = stringResource(R.string.macro_stats_donut_failed),
                        count = failureCount,
                        percent = failurePercent,
                        color = failureColor,
                        selected = selectedSlice == BreakdownSliceSelection.FAILED,
                        onClick = { onSelectSlice(BreakdownSliceSelection.FAILED) },
                        modifier = Modifier.testTag("donut_legend_failed")
                    )
                }
            }
        }
    }
}

@Composable
private fun BreakdownLegendTile(
    title: String,
    count: Int,
    percent: Int,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) color.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(
            width = if (selected) 1.4.dp else 1.dp,
            color = if (selected) color.copy(alpha = 0.8f) else color.copy(alpha = 0.25f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "$count ($percent%)",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@Composable
private fun LatencyTrendChartSection(
    runs: List<GestureMacroRunRecord>,
    avgLatencyMs: Long,
    minLatencyMs: Long,
    maxLatencyMs: Long,
    latencyWarningEnabled: Boolean,
    warningThresholdMs: Long,
    criticalThresholdMs: Long,
    inspectedIndex: Int,
    onInspectIndex: (Int) -> Unit,
    primaryColor: Color,
    successColor: Color,
    failureColor: Color,
    avgLineColor: Color,
    warningColor: Color,
    criticalColor: Color
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val yMaxMs = maxLatencyMs.coerceAtLeast(100L).toFloat() * 1.15f
    val animReveal by animateFloatAsState(
        targetValue = if (runs.isNotEmpty()) 1f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "latency_bars_reveal"
    )
    val inspectedRun = runs.getOrNull(inspectedIndex)
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("macro_stats_latency_chart"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                    text = stringResource(R.string.macro_stats_latency_chart_title),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = primaryColor
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = avgLineColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, avgLineColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = stringResource(R.string.macro_stats_latency_avg_line, avgLatencyMs),
                            fontSize = 10.sp,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = avgLineColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    if (latencyWarningEnabled) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = warningColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, warningColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = stringResource(R.string.macro_stats_warn_ref_chip, warningThresholdMs),
                                fontSize = 9.5.sp,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = warningColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = criticalColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, criticalColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = stringResource(R.string.macro_stats_crit_ref_chip, criticalThresholdMs),
                                fontSize = 9.5.sp,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = criticalColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            // Interactive Recharts-style Cartesian Canvas (Grid + Area Curve + Color-Coded Bars + Avg RefLine + Selection Crosshair)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Y-Axis Scale Labels
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "${yMaxMs.roundToInt()}ms",
                        fontSize = 9.5.sp,
                        fontFamily = MonoFontFamily,
                        color = mutedColor
                    )
                    Text(
                        text = "${(yMaxMs * 0.5f).roundToInt()}ms",
                        fontSize = 9.5.sp,
                        fontFamily = MonoFontFamily,
                        color = mutedColor
                    )
                    Text(
                        text = "0ms",
                        fontSize = 9.5.sp,
                        fontFamily = MonoFontFamily,
                        color = mutedColor
                    )
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(runs.size) {
                            detectTapGestures { offset ->
                                if (runs.isNotEmpty() && size.width > 0) {
                                    val slotW = size.width.toFloat() / runs.size.toFloat()
                                    val idx = (offset.x / slotW).toInt().coerceIn(0, runs.lastIndex)
                                    onInspectIndex(idx)
                                }
                            }
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    if (w <= 1f || h <= 1f || runs.isEmpty()) return@Canvas

                    // Horizontal Cartesian grid lines
                    val gridFractions = listOf(0f, 0.5f, 1f)
                    val dashGrid = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                    gridFractions.forEach { frac ->
                        val y = h * frac
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 1f,
                            pathEffect = if (frac < 1f) dashGrid else null
                        )
                    }

                    val n = runs.size
                    val slotW = w / n.toFloat()
                    val barW = (slotW * 0.56f).coerceIn(4f, 26f)

                    // Latency Area & Line overlay when >= 2 points
                    val centers = runs.mapIndexed { idx, run ->
                        val x = idx * slotW + slotW / 2f
                        val ratio = (run.durationMs.coerceAtLeast(1L).toFloat() / yMaxMs).coerceIn(0.03f, 1f)
                        val y = h - (ratio * h * animReveal)
                        Offset(x, y)
                    }

                    if (centers.size >= 2) {
                        val areaPath = Path().apply {
                            moveTo(centers.first().x, h)
                            centers.forEach { pt -> lineTo(pt.x, pt.y) }
                            lineTo(centers.last().x, h)
                            close()
                        }
                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(primaryColor.copy(alpha = 0.22f), Color.Transparent)
                            )
                        )
                    }

                    // Individual Execution Bars (Pass = Emerald, Amber if slow >= Warn, Coral if Fail or >= Crit)
                    runs.forEachIndexed { idx, run ->
                        val ratio = (run.durationMs.coerceAtLeast(1L).toFloat() / yMaxMs).coerceIn(0.04f, 1f)
                        val barH = (ratio * h * animReveal).coerceAtLeast(4f)
                        val left = idx * slotW + (slotW - barW) / 2f
                        val top = h - barH
                        val isSelected = idx == inspectedIndex
                        val barColor = when {
                            !run.succeeded -> failureColor
                            latencyWarningEnabled && run.durationMs >= criticalThresholdMs -> criticalColor
                            latencyWarningEnabled && run.durationMs >= warningThresholdMs -> warningColor
                            else -> successColor
                        }

                        if (isSelected) {
                            drawLine(
                                color = primaryColor.copy(alpha = 0.45f),
                                start = Offset(left + barW / 2f, 0f),
                                end = Offset(left + barW / 2f, h),
                                strokeWidth = 1.6f
                            )
                        }

                        drawRoundRect(
                            color = barColor.copy(alpha = if (isSelected) 1f else 0.72f),
                            topLeft = Offset(left, top),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(4f, 4f)
                        )

                        if (isSelected) {
                            drawRoundRect(
                                color = primaryColor,
                                topLeft = Offset(left, top),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(4f, 4f),
                                style = Stroke(width = 2f)
                            )
                        }
                    }

                    if (centers.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(centers.first().x, centers.first().y)
                            for (i in 1 until centers.size) {
                                lineTo(centers[i].x, centers[i].y)
                            }
                        }
                        drawPath(
                            path = linePath,
                            color = primaryColor.copy(alpha = 0.85f),
                            style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    // Warning & Critical Latency Threshold Reference Lines
                    if (latencyWarningEnabled) {
                        val thresholdDash = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                        if (warningThresholdMs.toFloat() <= yMaxMs) {
                            val warnY = h - (warningThresholdMs.toFloat() / yMaxMs).coerceIn(0f, 1f) * h
                            drawLine(
                                color = warningColor.copy(alpha = 0.9f),
                                start = Offset(0f, warnY),
                                end = Offset(w, warnY),
                                strokeWidth = 2f,
                                pathEffect = thresholdDash
                            )
                        }
                        if (criticalThresholdMs.toFloat() <= yMaxMs) {
                            val critY = h - (criticalThresholdMs.toFloat() / yMaxMs).coerceIn(0f, 1f) * h
                            drawLine(
                                color = criticalColor.copy(alpha = 0.95f),
                                start = Offset(0f, critY),
                                end = Offset(w, critY),
                                strokeWidth = 2.2f,
                                pathEffect = thresholdDash
                            )
                        }
                    }

                    // Average Latency Reference Line (Recharts ReferenceLine equivalent)
                    val avgRatio = (avgLatencyMs.toFloat() / yMaxMs).coerceIn(0f, 1f)
                    val avgY = h - avgRatio * h
                    drawLine(
                        color = avgLineColor,
                        start = Offset(0f, avgY),
                        end = Offset(w, avgY),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 6f), 0f)
                    )
                }
            }

            if (latencyWarningEnabled && warningThresholdMs.toFloat() > yMaxMs) {
                Text(
                    text = stringResource(
                        R.string.macro_stats_threshold_above_scale,
                        warningThresholdMs,
                        criticalThresholdMs
                    ),
                    fontSize = 9.5.sp,
                    fontFamily = MonoFontFamily,
                    color = mutedColor
                )
            }

            // Min / Max Range Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Min ${minLatencyMs}ms",
                    fontSize = 10.sp,
                    fontFamily = MonoFontFamily,
                    color = mutedColor
                )
                Text(
                    text = stringResource(R.string.macro_stats_latency_tap_hint),
                    fontSize = 10.sp,
                    color = mutedColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Max ${maxLatencyMs}ms",
                    fontSize = 10.sp,
                    fontFamily = MonoFontFamily,
                    color = mutedColor
                )
            }

            // Interactive Run Tooltip Popover (Recharts <Tooltip /> equivalent)
            AnimatedVisibility(
                visible = inspectedRun != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                inspectedRun?.let { run ->
                    val statusColor = when {
                        !run.succeeded -> failureColor
                        latencyWarningEnabled && run.durationMs >= criticalThresholdMs -> criticalColor
                        latencyWarningEnabled && run.durationMs >= warningThresholdMs -> warningColor
                        else -> successColor
                    }
                    val deltaMs = run.durationMs - avgLatencyMs
                    val deltaLabel = if (deltaMs >= 0) "+${deltaMs}ms vs avg" else "${deltaMs}ms vs avg"
                    val thresholdBadge = when {
                        !latencyWarningEnabled -> ""
                        run.durationMs >= criticalThresholdMs -> " • CRIT ≥${criticalThresholdMs}ms"
                        run.durationMs >= warningThresholdMs -> " • WARN ≥${warningThresholdMs}ms"
                        else -> ""
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = statusColor.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f)),
                        modifier = Modifier.testTag("macro_stats_run_tooltip")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    !run.succeeded -> Icons.Rounded.ErrorOutline
                                    latencyWarningEnabled && run.durationMs >= warningThresholdMs -> Icons.Rounded.WarningAmber
                                    else -> Icons.Rounded.CheckCircle
                                },
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Run #${inspectedIndex + 1} • ${run.macroName}$thresholdBadge",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${run.durationMs}ms ($deltaLabel) • ${run.executedSteps}/${run.totalSteps} steps • ${timeFormatter.format(Date(run.timestampMs))}",
                                    fontSize = 10.sp,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroBreakdownChartSection(
    items: List<MacroBreakdownStat>,
    successColor: Color,
    failureColor: Color,
    primaryColor: Color,
    tertiaryColor: Color
) {
    val maxExecutions = remember(items) { items.maxOfOrNull { it.executions }?.coerceAtLeast(1) ?: 1 }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("macro_stats_per_macro_breakdown"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.macro_stats_macro_breakdown_title),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = primaryColor
            )

            items.forEach { stat ->
                val barTotalFrac by animateFloatAsState(
                    targetValue = (stat.executions.toFloat() / maxExecutions.toFloat()).coerceIn(0.08f, 1f),
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                    label = "macro_bar_${stat.macroId}"
                )
                val passRatio = if (stat.executions > 0) {
                    stat.successCount.toFloat() / stat.executions.toFloat()
                } else 0f

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stat.macroName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${stat.executions}× • ${stat.avgLatencyMs}ms • ${stat.successRatePercent}%",
                            fontSize = 10.sp,
                            fontFamily = MonoFontFamily,
                            color = if (stat.successRatePercent >= 80) successColor else tertiaryColor
                        )
                    }

                    // Proportional stacked Pass/Fail horizontal bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth(barTotalFrac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(5.dp))
                        ) {
                            if (passRatio > 0f) {
                                Box(
                                    modifier = Modifier
                                        .weight(passRatio)
                                        .fillMaxHeight()
                                        .background(successColor)
                                )
                            }
                            if (passRatio < 1f) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f - passRatio)
                                        .fillMaxHeight()
                                        .background(failureColor)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
