package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ShowChart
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.TunnelConnectionMetrics
import com.example.data.TunnelStatus
import com.example.mcp.ConnectionHealthState
import com.example.mcp.TunnelBandwidthTracker
import com.example.mcp.TunnelLatencyTester
import com.example.mcp.TunnelProbeState
import com.example.mcp.TunnelTelemetryPoint
import com.example.mcp.TunnelTelemetrySummary
import com.example.mcp.WebSocketPingState
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

enum class TelemetrySeriesFilter(val labelRes: Int) {
    ALL(R.string.tunnel_monitor_series_all),
    LATENCY(R.string.tunnel_monitor_series_latency),
    BANDWIDTH(R.string.tunnel_monitor_series_bandwidth)
}

/**
 * Interactive Recharts-inspired dual-axis Jetpack Compose Canvas graph displaying
 * live HTTP/WebSocket tunnel latency (ms) and real UID network bandwidth (RX / TX KB/s).
 */
@Composable
fun TunnelLiveMonitorChart(
    activeUrl: String,
    tunnelStatus: TunnelStatus,
    probeState: TunnelProbeState = TunnelProbeState(),
    tunnelMetrics: TunnelConnectionMetrics = TunnelConnectionMetrics(),
    wsPingState: WebSocketPingState = WebSocketPingState(),
    onPingNow: (() -> Unit)? = null,
    tracker: TunnelBandwidthTracker = remember { TunnelBandwidthTracker() },
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    var isPaused by rememberSaveable { mutableStateOf(false) }
    var seriesFilter by rememberSaveable { mutableStateOf(TelemetrySeriesFilter.ALL) }
    var sampleTick by remember { mutableIntStateOf(0) }
    var scrubbedIndex by remember { mutableStateOf<Int?>(null) }
    var isLocalProbing by remember { mutableStateOf(false) }
    var localProbeLatencyMs by remember { mutableStateOf<Long?>(null) }
    var localProbeReachable by remember { mutableStateOf<Boolean?>(null) }

    val latestProbeState by rememberUpdatedState(probeState)
    val latestTunnelMetrics by rememberUpdatedState(tunnelMetrics)
    val latestWsPingState by rememberUpdatedState(wsPingState)
    val latestTunnelStatus by rememberUpdatedState(tunnelStatus)
    val latestLocalLatency by rememberUpdatedState(localProbeLatencyMs)
    val latestLocalReachable by rememberUpdatedState(localProbeReachable)

    // Pre-seed tracker on first composition if probe history already exists
    LaunchedEffect(Unit) {
        if (tracker.history.isEmpty()) {
            val seedHistory = latestProbeState.history.takeLast(8)
            if (seedHistory.isNotEmpty()) {
                seedHistory.forEach { sample ->
                    tracker.sample(
                        nowMs = sample.timestampMs,
                        latencyMs = if (sample.reachable) sample.latencyMs else null,
                        wsRttMs = latestWsPingState.lastRttMs,
                        reachable = sample.reachable
                    )
                }
            } else {
                tracker.sample(
                    nowMs = System.currentTimeMillis(),
                    latencyMs = latestProbeState.lastLatencyMs ?: latestTunnelMetrics.lastHandshakeLatencyMs,
                    wsRttMs = latestWsPingState.lastRttMs,
                    reachable = latestTunnelStatus == TunnelStatus.CONNECTED ||
                        latestProbeState.health == ConnectionHealthState.ONLINE
                )
            }
            sampleTick++
        }
    }

    // 1 Hz live sampling while unpaused (stops automatically when paused or off-screen)
    LaunchedEffect(isPaused, activeUrl) {
        if (isPaused) return@LaunchedEffect
        while (isActive) {
            delay(1_000L)
            val resolvedLatency = latestProbeState.lastLatencyMs
                ?: latestLocalLatency
                ?: latestTunnelMetrics.lastHandshakeLatencyMs
            val resolvedWsRtt = latestWsPingState.lastRttMs
            val reachable = latestProbeState.health == ConnectionHealthState.ONLINE ||
                latestProbeState.health == ConnectionHealthState.DEGRADED ||
                latestTunnelStatus == TunnelStatus.CONNECTED ||
                latestLocalReachable == true
            tracker.sample(
                nowMs = System.currentTimeMillis(),
                latencyMs = resolvedLatency,
                wsRttMs = resolvedWsRtt,
                reachable = reachable
            )
            sampleTick++
        }
    }

    val points: List<TunnelTelemetryPoint> = remember(sampleTick) { tracker.history }
    val summary: TunnelTelemetrySummary = remember(sampleTick) { tracker.summary() }

    val activeScrubIndex = scrubbedIndex?.takeIf { it in points.indices }
    val inspectedPoint = activeScrubIndex?.let { points[it] }

    val latencyColor = MaterialTheme.colorScheme.primary
    val rxColor = Color(0xFF10B981) // Emerald RX
    val txColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    val surfaceElevationColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val borderColor = if (tunnelStatus == TunnelStatus.CONNECTED) {
        latencyColor.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    // Smooth radar sweep only when actively streaming
    val sweepFraction = if (!isPaused && points.size >= 2) {
        val transition = rememberInfiniteTransition(label = "telemetry_sweep")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sweep_x"
        )
        value
    } else {
        -1f
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = surfaceElevationColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("tunnel_live_monitor_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(latencyColor.copy(alpha = 0.14f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ShowChart,
                            contentDescription = null,
                            tint = latencyColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.tunnel_monitor_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isPaused) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    rxColor.copy(alpha = 0.18f)
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isPaused) MaterialTheme.colorScheme.onSurfaceVariant else rxColor
                                            )
                                    )
                                    Text(
                                        text = if (isPaused) {
                                            stringResource(R.string.tunnel_monitor_badge_paused)
                                        } else {
                                            stringResource(R.string.tunnel_monitor_badge_live)
                                        },
                                        fontFamily = MonoFontFamily,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isPaused) MaterialTheme.colorScheme.onSurfaceVariant else rxColor
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(R.string.tunnel_monitor_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Pause / Resume + Reset buttons with >= 48dp touch targets
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { isPaused = !isPaused },
                        modifier = Modifier.testTag("tunnel_monitor_pause_btn")
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = stringResource(
                                if (isPaused) R.string.tunnel_monitor_resume_desc else R.string.tunnel_monitor_pause_desc
                            ),
                            tint = if (isPaused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            tracker.reset()
                            scrubbedIndex = null
                            sampleTick++
                        },
                        modifier = Modifier.testTag("tunnel_monitor_reset_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = stringResource(R.string.tunnel_monitor_reset_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Series selector pills + Live Ping probe trigger
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TelemetrySeriesFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = seriesFilter == filter,
                        onClick = { seriesFilter = filter },
                        label = { Text(stringResource(filter.labelRes)) },
                        modifier = Modifier.testTag("tunnel_monitor_filter_${filter.name.lowercase()}")
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (onPingNow != null) {
                            onPingNow()
                        } else if (!isLocalProbing && activeUrl.isNotBlank()) {
                            isLocalProbing = true
                            coroutineScope.launch {
                                val probe = TunnelLatencyTester.probeEndpoint(activeUrl)
                                localProbeLatencyMs = probe.latencyMs
                                localProbeReachable = probe.reachable
                                tracker.sample(
                                    nowMs = probe.timestampMs,
                                    latencyMs = if (probe.reachable) probe.latencyMs else null,
                                    wsRttMs = latestWsPingState.lastRttMs,
                                    reachable = probe.reachable
                                )
                                sampleTick++
                                isLocalProbing = false
                            }
                        }
                    },
                    enabled = !probeState.isProbing && !isLocalProbing && activeUrl.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("tunnel_monitor_ping_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkPing,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (probeState.isProbing || isLocalProbing) {
                            stringResource(R.string.tunnel_monitor_pinging)
                        } else {
                            stringResource(R.string.tunnel_monitor_ping_btn)
                        }
                    )
                }
            }

            // 4 KPI Readout Tiles
            val displayLatency = inspectedPoint?.effectiveLatencyMs ?: summary.latestLatencyMs
            val displayRx = inspectedPoint?.rxKbps ?: summary.latestRxKbps
            val displayTx = inspectedPoint?.txKbps ?: summary.latestTxKbps
            val rttTint = when {
                displayLatency == null -> MaterialTheme.colorScheme.onSurfaceVariant
                displayLatency <= 180L -> rxColor
                displayLatency <= 450L -> txColor
                else -> MaterialTheme.colorScheme.error
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryKpiTile(
                    label = stringResource(R.string.tunnel_monitor_kpi_rtt),
                    value = displayLatency?.let { "${it} ms" } ?: "--",
                    subValue = summary.avgLatencyMs?.let { "avg ${it}ms" } ?: "idle",
                    accentColor = rttTint,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiTile(
                    label = stringResource(R.string.tunnel_monitor_kpi_rx),
                    value = TunnelBandwidthTracker.formatRateKbps(displayRx),
                    subValue = "pk ${TunnelBandwidthTracker.formatRateKbps(summary.peakRxKbps)}",
                    accentColor = rxColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiTile(
                    label = stringResource(R.string.tunnel_monitor_kpi_tx),
                    value = TunnelBandwidthTracker.formatRateKbps(displayTx),
                    subValue = "pk ${TunnelBandwidthTracker.formatRateKbps(summary.peakTxKbps)}",
                    accentColor = txColor,
                    modifier = Modifier.weight(1f)
                )
                TelemetryKpiTile(
                    label = stringResource(R.string.tunnel_monitor_kpi_total),
                    value = TunnelBandwidthTracker.formatBytesCompact(summary.totalSessionBytes),
                    subValue = if (summary.trafficSupported) "UID I/O" else "No UID IO",
                    accentColor = latencyColor,
                    modifier = Modifier.weight(1f)
                )
            }

            // Recharts-inspired Dual-Axis Spline + Gradient Area Canvas with Scrubbing Tooltip
            TelemetryDualAxisCanvas(
                points = points,
                seriesFilter = seriesFilter,
                scrubbedIndex = activeScrubIndex,
                onScrubIndexChange = { scrubbedIndex = it },
                sweepFraction = sweepFraction,
                latencyColor = latencyColor,
                rxColor = rxColor,
                txColor = txColor,
                gridColor = gridColor,
                labelArgb = labelArgb
            )

            // Series Legend + Scrub Hint Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (seriesFilter != TelemetrySeriesFilter.BANDWIDTH) {
                        LegendSwatch(color = latencyColor, label = stringResource(R.string.tunnel_monitor_legend_latency))
                    }
                    if (seriesFilter != TelemetrySeriesFilter.LATENCY) {
                        LegendSwatch(color = rxColor, label = stringResource(R.string.tunnel_monitor_legend_rx))
                        LegendSwatch(color = txColor, label = stringResource(R.string.tunnel_monitor_legend_tx))
                    }
                }
                Text(
                    text = if (activeScrubIndex != null) {
                        stringResource(R.string.tunnel_monitor_scrub_active_hint)
                    } else {
                        stringResource(R.string.tunnel_monitor_scrub_hint, points.size)
                    },
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedVisibility(visible = !summary.trafficSupported) {
                Text(
                    text = stringResource(R.string.tunnel_monitor_uid_unsupported_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TelemetryKpiTile(
    label: String,
    value: String,
    subValue: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontFamily = MonoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subValue,
                fontFamily = MonoFontFamily,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LegendSwatch(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 10.dp, height = 3.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Text(
            text = label,
            fontFamily = MonoFontFamily,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TelemetryDualAxisCanvas(
    points: List<TunnelTelemetryPoint>,
    seriesFilter: TelemetrySeriesFilter,
    scrubbedIndex: Int?,
    onScrubIndexChange: (Int?) -> Unit,
    sweepFraction: Float,
    latencyColor: Color,
    rxColor: Color,
    txColor: Color,
    gridColor: Color,
    labelArgb: Int
) {
    val density = LocalDensity.current
    val axisLabelPx = with(density) { 9.5.sp.toPx() }
    val leftPaddingDp = 42.dp
    val rightPaddingDp = 46.dp
    val topPaddingDp = 12.dp
    val bottomPaddingDp = 22.dp

    val leftAxisPaint = remember(labelArgb, axisLabelPx) {
        Paint().apply {
            isAntiAlias = true
            color = labelArgb
            textSize = axisLabelPx
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.MONOSPACE
        }
    }
    val rightAxisPaint = remember(labelArgb, axisLabelPx) {
        Paint().apply {
            isAntiAlias = true
            color = labelArgb
            textSize = axisLabelPx
            textAlign = Paint.Align.LEFT
            typeface = Typeface.MONOSPACE
        }
    }
    val xAxisPaint = remember(labelArgb, axisLabelPx) {
        Paint().apply {
            isAntiAlias = true
            color = labelArgb
            textSize = axisLabelPx
            textAlign = Paint.Align.CENTER
            typeface = Typeface.MONOSPACE
        }
    }

    // Reused Path instances to keep Canvas draw pass allocation-free
    val latencyStrokePath = remember { Path() }
    val latencyFillPath = remember { Path() }
    val rxStrokePath = remember { Path() }
    val rxFillPath = remember { Path() }
    val txStrokePath = remember { Path() }

    val gridDash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
    val txDash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 5f), 0f) }

    val maxLatencyScale = remember(points) {
        val rawMax = points.mapNotNull { it.effectiveLatencyMs }.maxOrNull() ?: 120L
        niceAxisCeiling(rawMax.toFloat().coerceAtLeast(60f)).coerceAtLeast(100f)
    }
    val maxBandwidthScale = remember(points) {
        val rawMax = points.maxOfOrNull { max(it.rxKbps, it.txKbps) } ?: 16f
        niceAxisCeiling(rawMax.coerceAtLeast(8f)).coerceAtLeast(10f)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(MaterialTheme.shapes.small)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f),
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                )
            )
            .testTag("tunnel_live_monitor_canvas")
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val leftPadPx = with(density) { leftPaddingDp.toPx() }
        val rightPadPx = with(density) { rightPaddingDp.toPx() }
        val topPadPx = with(density) { topPaddingDp.toPx() }
        val bottomPadPx = with(density) { bottomPaddingDp.toPx() }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(points.size, widthPx) {
                    val chartLeft = leftPadPx
                    val chartRight = (size.width - rightPadPx).coerceAtLeast(chartLeft + 1f)
                    val touchSlop = viewConfiguration.touchSlop

                    fun indexForX(x: Float): Int? {
                        if (points.isEmpty()) return null
                        if (points.size == 1) return 0
                        val norm = ((x - chartLeft) / (chartRight - chartLeft)).coerceIn(0f, 1f)
                        return (norm * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var lockedHorizontal = false
                        var moved = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (!moved && !lockedHorizontal) {
                                    val tapped = indexForX(change.position.x)
                                    onScrubIndexChange(if (tapped == scrubbedIndex) null else tapped)
                                }
                                break
                            }
                            val dx = change.position.x - startPos.x
                            val dy = change.position.y - startPos.y
                            if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                                moved = true
                                lockedHorizontal = abs(dx) > abs(dy)
                            }
                            if (lockedHorizontal) {
                                change.consume()
                                onScrubIndexChange(indexForX(change.position.x))
                            } else if (moved) {
                                // Vertical scroll gesture: yield to parent LazyColumn
                                break
                            }
                        }
                    }
                }
        ) {
            val chartLeft = leftPadPx
            val chartRight = (size.width - rightPadPx).coerceAtLeast(chartLeft + 24f)
            val chartTop = topPadPx
            val chartBottom = (size.height - bottomPadPx).coerceAtLeast(chartTop + 24f)
            val chartWidth = chartRight - chartLeft
            val chartHeight = chartBottom - chartTop

            // Horizontal dashed Recharts gridlines + Dual Y-axis ticks (0%, 50%, 100%)
            val tickFractions = floatArrayOf(0f, 0.5f, 1f)
            for (frac in tickFractions) {
                val y = chartBottom - (frac * chartHeight)
                drawLine(
                    color = gridColor.copy(alpha = if (frac == 0f) 0.7f else 0.35f),
                    start = Offset(chartLeft, y),
                    end = Offset(chartRight, y),
                    strokeWidth = if (frac == 0f) 1.2.dp.toPx() else 0.8.dp.toPx(),
                    pathEffect = if (frac == 0f) null else gridDash
                )

                if (seriesFilter != TelemetrySeriesFilter.BANDWIDTH) {
                    val latLabel = "${(maxLatencyScale * frac).roundToInt()}ms"
                    drawContext.canvas.nativeCanvas.drawText(
                        latLabel,
                        chartLeft - 6.dp.toPx(),
                        y + (axisLabelPx * 0.34f),
                        leftAxisPaint
                    )
                }
                if (seriesFilter != TelemetrySeriesFilter.LATENCY) {
                    val bwValue = maxBandwidthScale * frac
                    val bwLabel = if (bwValue >= 1024f) {
                        String.format(java.util.Locale.US, "%.1fM", bwValue / 1024f)
                    } else if (bwValue >= 10f) {
                        "${bwValue.roundToInt()}K"
                    } else {
                        String.format(java.util.Locale.US, "%.1fK", bwValue)
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        bwLabel,
                        chartRight + 6.dp.toPx(),
                        y + (axisLabelPx * 0.34f),
                        rightAxisPaint
                    )
                }
            }

            // Subtle radar sweep band when live streaming
            if (sweepFraction in 0f..1f) {
                val sweepX = chartLeft + sweepFraction * chartWidth
                val bandWidth = (chartWidth * 0.14f).coerceAtLeast(18f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            latencyColor.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        startX = sweepX - bandWidth,
                        endX = sweepX + bandWidth
                    ),
                    topLeft = Offset(chartLeft, chartTop),
                    size = androidx.compose.ui.geometry.Size(chartWidth, chartHeight)
                )
            }

            if (points.isEmpty()) return@Canvas

            val count = points.size
            fun xAt(index: Int): Float {
                return if (count <= 1) {
                    chartLeft + chartWidth * 0.5f
                } else {
                    chartLeft + (index.toFloat() / (count - 1)) * chartWidth
                }
            }

            fun yBandwidth(kbps: Float): Float {
                val norm = (kbps / maxBandwidthScale).coerceIn(0f, 1f)
                return chartBottom - norm * chartHeight
            }

            fun yLatency(ms: Long): Float {
                val norm = (ms.toFloat() / maxLatencyScale).coerceIn(0f, 1f)
                return chartBottom - norm * chartHeight
            }

            // X-axis timestamp ticks (start, mid, end)
            val xIndices = when {
                count <= 1 -> intArrayOf(0)
                count == 2 -> intArrayOf(0, 1)
                else -> intArrayOf(0, count / 2, count - 1)
            }
            for (idx in xIndices) {
                val x = xAt(idx)
                drawContext.canvas.nativeCanvas.drawText(
                    TunnelBandwidthTracker.formatClockTime(points[idx].timestampMs),
                    x,
                    chartBottom + 15.dp.toPx(),
                    xAxisPaint
                )
            }

            // Bandwidth Curves (RX + TX)
            if (seriesFilter != TelemetrySeriesFilter.LATENCY) {
                val rxOffsets = ArrayList<Offset>(count)
                val txOffsets = ArrayList<Offset>(count)
                for (i in 0 until count) {
                    val x = xAt(i)
                    rxOffsets.add(Offset(x, yBandwidth(points[i].rxKbps)))
                    txOffsets.add(Offset(x, yBandwidth(points[i].txKbps)))
                }

                if (rxOffsets.size >= 2) {
                    buildSmoothSplinePaths(
                        points = rxOffsets,
                        baselineY = chartBottom,
                        strokePath = rxStrokePath,
                        fillPath = rxFillPath
                    )
                    drawPath(
                        path = rxFillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(rxColor.copy(alpha = 0.28f), Color.Transparent),
                            startY = chartTop,
                            endY = chartBottom
                        )
                    )
                    drawPath(
                        path = rxStrokePath,
                        color = rxColor.copy(alpha = 0.26f),
                        style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = rxStrokePath,
                        color = rxColor,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    buildSmoothSplinePaths(
                        points = txOffsets,
                        baselineY = chartBottom,
                        strokePath = txStrokePath,
                        fillPath = null
                    )
                    drawPath(
                        path = txStrokePath,
                        color = txColor,
                        style = Stroke(
                            width = 2.0.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = txDash
                        )
                    )
                } else {
                    drawCircle(color = rxColor, radius = 4.dp.toPx(), center = rxOffsets.first())
                    drawCircle(color = txColor, radius = 4.dp.toPx(), center = txOffsets.first())
                }
            }

            // Latency Curve (RTT ms)
            if (seriesFilter != TelemetrySeriesFilter.BANDWIDTH) {
                val latOffsets = ArrayList<Offset>(count)
                for (i in 0 until count) {
                    val ms = points[i].effectiveLatencyMs
                    if (ms != null) {
                        latOffsets.add(Offset(xAt(i), yLatency(ms)))
                    }
                }
                if (latOffsets.size >= 2) {
                    buildSmoothSplinePaths(
                        points = latOffsets,
                        baselineY = chartBottom,
                        strokePath = latencyStrokePath,
                        fillPath = latencyFillPath
                    )
                    drawPath(
                        path = latencyFillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(latencyColor.copy(alpha = 0.30f), Color.Transparent),
                            startY = chartTop,
                            endY = chartBottom
                        )
                    )
                    drawPath(
                        path = latencyStrokePath,
                        color = latencyColor.copy(alpha = 0.28f),
                        style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = latencyStrokePath,
                        color = latencyColor,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                } else if (latOffsets.size == 1) {
                    drawCircle(color = latencyColor, radius = 4.5.dp.toPx(), center = latOffsets.first())
                }
            }

            // Highlight scrubbed point OR latest point with 3D glowing node rings
            val highlightIdx = scrubbedIndex ?: points.lastIndex
            if (highlightIdx in points.indices) {
                val hx = xAt(highlightIdx)
                val point = points[highlightIdx]

                if (scrubbedIndex != null) {
                    drawLine(
                        color = gridColor.copy(alpha = 0.9f),
                        start = Offset(hx, chartTop),
                        end = Offset(hx, chartBottom),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = gridDash
                    )
                }

                if (seriesFilter != TelemetrySeriesFilter.LATENCY) {
                    val rxCenter = Offset(hx, yBandwidth(point.rxKbps))
                    val txCenter = Offset(hx, yBandwidth(point.txKbps))
                    drawCircle(color = rxColor.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = rxCenter)
                    drawCircle(color = rxColor, radius = 3.5.dp.toPx(), center = rxCenter)
                    drawCircle(color = txColor.copy(alpha = 0.25f), radius = 6.5.dp.toPx(), center = txCenter)
                    drawCircle(color = txColor, radius = 3.2.dp.toPx(), center = txCenter)
                }

                if (seriesFilter != TelemetrySeriesFilter.BANDWIDTH) {
                    val latMs = point.effectiveLatencyMs
                    if (latMs != null) {
                        val latCenter = Offset(hx, yLatency(latMs))
                        drawCircle(color = latencyColor.copy(alpha = 0.30f), radius = 7.5.dp.toPx(), center = latCenter)
                        drawCircle(color = latencyColor, radius = 3.8.dp.toPx(), center = latCenter)
                    }
                }
            }
        }

        // Floating Recharts-style dark glass tooltip card when user scrubs/taps
        if (scrubbedIndex != null && scrubbedIndex in points.indices) {
            val pt = points[scrubbedIndex]
            val count = points.size
            val chartWidthPx = (widthPx - leftPadPx - rightPadPx).coerceAtLeast(24f)
            val normX = if (count <= 1) 0.5f else scrubbedIndex.toFloat() / (count - 1)
            val anchorX = leftPadPx + normX * chartWidthPx
            val tooltipWidthPx = with(density) { 146.dp.toPx() }
            val placeLeft = anchorX > widthPx * 0.55f
            val offsetX = if (placeLeft) {
                (anchorX - tooltipWidthPx - with(density) { 10.dp.toPx() }).coerceAtLeast(with(density) { 8.dp.toPx() })
            } else {
                (anchorX + with(density) { 10.dp.toPx() }).coerceAtMost(widthPx - tooltipWidthPx - with(density) { 8.dp.toPx() })
            }.roundToInt()

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, latencyColor.copy(alpha = 0.45f)),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .offset { IntOffset(x = offsetX, y = with(density) { 10.dp.roundToPx() }) }
                    .widthIn(min = 132.dp, max = 152.dp)
                    .testTag("tunnel_monitor_scrub_tooltip")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = TunnelBandwidthTracker.formatClockTime(pt.timestampMs),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (seriesFilter != TelemetrySeriesFilter.BANDWIDTH) {
                        Text(
                            text = "RTT: ${pt.effectiveLatencyMs?.let { "${it} ms" } ?: "--"}",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = latencyColor
                        )
                    }
                    if (seriesFilter != TelemetrySeriesFilter.LATENCY) {
                        Text(
                            text = "RX:  ${TunnelBandwidthTracker.formatRateKbps(pt.rxKbps)}",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = rxColor
                        )
                        Text(
                            text = "TX:  ${TunnelBandwidthTracker.formatRateKbps(pt.txKbps)}",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = txColor
                        )
                    }
                }
            }
        }
    }
}

private fun buildSmoothSplinePaths(
    points: List<Offset>,
    baselineY: Float,
    strokePath: Path,
    fillPath: Path?
) {
    strokePath.reset()
    fillPath?.reset()
    if (points.isEmpty()) return

    val first = points.first()
    strokePath.moveTo(first.x, first.y)
    fillPath?.moveTo(first.x, baselineY)
    fillPath?.lineTo(first.x, first.y)

    for (i in 0 until points.size - 1) {
        val p0 = points[i]
        val p1 = points[i + 1]
        val midX = (p0.x + p1.x) * 0.5f
        strokePath.cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
        fillPath?.cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
    }

    if (fillPath != null) {
        val last = points.last()
        fillPath.lineTo(last.x, baselineY)
        fillPath.close()
    }
}

private fun niceAxisCeiling(rawMax: Float): Float {
    val safe = rawMax.coerceAtLeast(1f)
    val candidates = floatArrayOf(10f, 20f, 50f, 100f, 150f, 250f, 500f, 1000f, 2000f, 5000f, 10_000f)
    for (c in candidates) {
        if (safe <= c * 0.88f) return c
    }
    val step = 1024f
    return ceil(safe / step) * step
}
