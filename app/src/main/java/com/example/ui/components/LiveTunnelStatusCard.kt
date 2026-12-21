package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TunnelConnectionMetrics
import com.example.data.TunnelEventKind
import com.example.data.TunnelMode
import com.example.data.TunnelReconnectEvent
import com.example.data.TunnelStatus
import com.example.mcp.LatencySample
import com.example.mcp.TlsCertificateInfo
import com.example.mcp.TunnelLatencyTester
import com.example.mcp.TunnelProbeState
import com.example.ui.screens.copyText
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LiveTunnelStatusCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    tunnelMetrics: TunnelConnectionMetrics,
    probeState: TunnelProbeState,
    onPingTunnel: () -> Unit,
    onBurstPingTunnel: () -> Unit,
    onReconnectTunnel: () -> Unit,
    onOpenTelemetryLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showEvents by rememberSaveable { mutableStateOf(false) }

    val effectiveStatus = when {
        config.isManagedOnDeviceTunnel() -> stats.tunnelStatus
        stats.isRunning && config.hasPublicHttpsUrl(stats.liveTunnelUrl) -> TunnelStatus.CONNECTED
        stats.isRunning -> TunnelStatus.CONNECTED
        else -> TunnelStatus.IDLE
    }
    val durability = remember(config, stats.liveTunnelUrl) {
        config.endpointDurability(stats.liveTunnelUrl)
    }

    val statusColor by animateColorAsState(
        targetValue = when (effectiveStatus) {
            TunnelStatus.CONNECTED -> MaterialTheme.colorScheme.secondary
            TunnelStatus.CONNECTING -> MaterialTheme.colorScheme.tertiary
            TunnelStatus.ERROR -> MaterialTheme.colorScheme.error
            TunnelStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "live_tunnel_status_color"
    )

    val activeUrl = config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl)
    val isPublic = config.hasPublicHttpsUrl(stats.liveTunnelUrl) || probeState.isPublicTunnel

    // 1s ticker while tunnel is live or in retry countdown for smooth live uptime & backoff countdown
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(effectiveStatus, tunnelMetrics.connectedSinceMs, tunnelMetrics.nextRetryAtMs) {
        if (effectiveStatus == TunnelStatus.CONNECTED || tunnelMetrics.nextRetryAtMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        } else {
            nowMs = System.currentTimeMillis()
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "live_tunnel_3d_anim")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tunnel_beacon_pulse"
    )
    val breatheAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tunnel_live_breathe"
    )
    val sweepPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "tunnel_chart_sweep"
    )

    val uptimeText = remember(tunnelMetrics.connectedSinceMs, effectiveStatus, nowMs) {
        val since = tunnelMetrics.connectedSinceMs
        if (effectiveStatus == TunnelStatus.CONNECTED && since != null && since <= nowMs) {
            formatTunnelUptime(nowMs - since)
        } else {
            "--"
        }
    }

    val retryCountdownText = remember(
        tunnelMetrics.nextRetryAtMs,
        tunnelMetrics.currentBackoffMs,
        tunnelMetrics.backoffJitterPercent,
        nowMs
    ) {
        val nextAt = tunnelMetrics.nextRetryAtMs ?: return@remember null
        val remSec = ((nextAt - nowMs).coerceAtLeast(0L) / 1000.0)
        val schedSec = tunnelMetrics.currentBackoffMs?.let {
            " • exp %.1fs ±%d%%".format(Locale.US, it / 1000.0, tunnelMetrics.backoffJitterPercent)
        }.orEmpty()
        "Retry #${tunnelMetrics.currentRetryAttempt} in %.1fs%s".format(Locale.US, remSec, schedSec)
    }

    val displayRttMs = probeState.lastLatencyMs ?: tunnelMetrics.lastHandshakeLatencyMs

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 2)
            .testTag("live_tunnel_status_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        accentColor = statusColor,
        borderColor = when (effectiveStatus) {
            TunnelStatus.CONNECTED -> MaterialTheme.colorScheme.secondary.copy(
                alpha = 0.44f + (0.34f * breatheAlpha)
            )
            TunnelStatus.CONNECTING -> MaterialTheme.colorScheme.tertiary.copy(
                alpha = 0.42f + (0.30f * breatheAlpha)
            )
            TunnelStatus.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
            TunnelStatus.IDLE -> MaterialTheme.colorScheme.outlineVariant
        }
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header Row: Animated Beacon + Title + Status & Lock Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.5f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Tunnel3DStatusBeacon(
                        color = statusColor,
                        isLive = effectiveStatus == TunnelStatus.CONNECTED,
                        isBusy = effectiveStatus == TunnelStatus.CONNECTING,
                        isError = effectiveStatus == TunnelStatus.ERROR,
                        pulsePhase = pulsePhase,
                        breatheAlpha = breatheAlpha
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.live_tunnel_card_title),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val routeLine = if (config.isManagedOnDeviceTunnel()) {
                            buildString {
                                append(tunnelMetrics.relayLabel.ifBlank { "Standard Relay" })
                                tunnelMetrics.proxyEndpoint?.takeIf { it.isNotBlank() }?.let {
                                    append(" • $it")
                                } ?: tunnelMetrics.resolvedRelayIp?.let { append(" • $it") }
                                if (tunnelMetrics.transportProtocol.isNotBlank()) {
                                    append(" • ${tunnelMetrics.transportProtocol}")
                                }
                            }
                        } else {
                            "${config.tunnelMode.label} • ${durability.badge}"
                        }
                        Text(
                            text = routeLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.width(6.dp))

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val isLiveConnected = effectiveStatus == TunnelStatus.CONNECTED
                    val isAnimatingStatus = effectiveStatus != TunnelStatus.IDLE
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusColor.copy(
                            alpha = if (isLiveConnected) 0.14f + (0.08f * breatheAlpha) else 0.16f
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = statusColor.copy(
                                alpha = if (isAnimatingStatus) 0.42f + (0.40f * breatheAlpha) else 0.45f
                            )
                        ),
                        modifier = Modifier.testTag("live_tunnel_status_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PulsingLiveIndicator(
                                color = statusColor,
                                isPulsing = isAnimatingStatus,
                                pulsePhase = pulsePhase,
                                breatheAlpha = breatheAlpha,
                                statusLabel = effectiveStatus.label,
                                modifier = Modifier
                                    .size(14.dp)
                                    .testTag("live_tunnel_pulsing_indicator")
                            )
                            Text(
                                text = if (isLiveConnected) "LIVE • ${effectiveStatus.label}" else effectiveStatus.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = statusColor
                            )
                        }
                    }
                    val badgeBg = when {
                        durability.isTemporary -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    }
                    val badgeFg = when {
                        durability.isTemporary -> MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = badgeBg,
                        modifier = Modifier.testTag("live_tunnel_durability_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (durability.isTemporary) Icons.Rounded.WarningAmber else Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(10.dp),
                                tint = badgeFg
                            )
                            Text(
                                text = durability.badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = badgeFg
                            )
                        }
                    }
                }
            }

            // Active Endpoint + Worker Pool Strip
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.32f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { copyText(context, "Live Tunnel URL", activeUrl) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = activeUrl,
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPublic) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val poolSummary = buildString {
                            if (config.isManagedOnDeviceTunnel()) {
                                append("Workers: ${tunnelMetrics.activeWorkers}")
                                append(" • Active bridges: ${stats.tunnelActiveConnections}")
                            } else {
                                append("Mode: ${config.tunnelMode.label}")
                            }
                            retryCountdownText?.let { append(" • $it") }
                        }
                        Text(
                            text = poolSummary,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { copyText(context, "Live Tunnel URL", activeUrl) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("live_tunnel_copy_url_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.live_tunnel_card_copy_desc),
                            tint = statusColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Reconnect & Reliability Telemetry Strip (Uptime, Reconnects, Resets Healed, Handshake)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.0f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_uptime_label),
                    value = uptimeText,
                    accentColor = if (effectiveStatus == TunnelStatus.CONNECTED) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f)
                )
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_reconnects_label),
                    value = tunnelMetrics.reconnectCount.toString(),
                    accentColor = if (tunnelMetrics.reconnectCount > 0) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.weight(1f)
                )
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_resets_label),
                    value = tunnelMetrics.connectionResetCount.toString(),
                    accentColor = if (tunnelMetrics.connectionResetCount > 0) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f)
                )
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_handshake_label),
                    value = tunnelMetrics.lastHandshakeLatencyMs?.let { "${it}ms" } ?: "--",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Diagnostic / Reset Recovery Banner (shown on errors or healed resets)
            val diagnosticNote = stats.tunnelError ?: tunnelMetrics.lastResetReason
            if (!diagnosticNote.isNullOrBlank()) {
                val isHardError = effectiveStatus == TunnelStatus.ERROR
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isHardError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isHardError) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (isHardError) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = if (isHardError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = diagnosticNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isHardError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        CopyErrorIconButton(
                            title = if (isHardError) "Live Tunnel Error" else "Tunnel Diagnostic Note",
                            message = diagnosticNote,
                            source = "LiveTunnelStatusCard",
                            tint = if (isHardError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                            testTag = "live_tunnel_copy_error_btn"
                        )
                    }
                }
            }

            // Live Latency Tracking KPI Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_kpi_rtt),
                    value = displayRttMs?.let { "${it}ms" } ?: "--",
                    accentColor = tunnelRttColor(displayRttMs, isPublic),
                    modifier = Modifier.weight(1f)
                )
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_kpi_avg),
                    value = when {
                        probeState.avgLatencyMs != null && probeState.p95LatencyMs != null ->
                            "${probeState.avgLatencyMs}/${probeState.p95LatencyMs}ms"
                        probeState.avgLatencyMs != null -> "${probeState.avgLatencyMs}ms"
                        else -> "--"
                    },
                    accentColor = tunnelRttColor(probeState.avgLatencyMs, isPublic),
                    modifier = Modifier.weight(1.15f)
                )
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_kpi_jitter),
                    value = probeState.jitterMs?.let { "±${it}ms" } ?: "--",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(0.95f)
                )
                TunnelMetricPill(
                    label = stringResource(R.string.live_tunnel_card_kpi_success),
                    value = if (probeState.totalProbes > 0) "${probeState.successRatePercent}%" else "--",
                    accentColor = if (probeState.successRatePercent >= 90) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.weight(0.9f)
                )
            }

            // Latency History Trend Sparkline Canvas
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.live_tunnel_card_chart_title),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val minMaxSummary = if (probeState.minLatencyMs != null && probeState.maxLatencyMs != null) {
                            "${probeState.minLatencyMs}..${probeState.maxLatencyMs}ms • ${probeState.successfulProbes}/${probeState.totalProbes}"
                        } else {
                            "0/0 probes"
                        }
                        Text(
                            text = minMaxSummary,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    LiveTunnelLatencyCanvas(
                        samples = probeState.history,
                        accentColor = statusColor,
                        isPublicTunnel = isPublic,
                        sweepPhase = sweepPhase,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .testTag("live_tunnel_latency_canvas")
                    )

                    if (probeState.history.isEmpty()) {
                        Text(
                            text = stringResource(R.string.live_tunnel_card_chart_empty),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // TLS Certificate Verification Inspector
            TlsCertificateInspectorBox(
                activeUrl = activeUrl,
                tlsInfo = probeState.latestTlsInfo
            )

            // Action Controls Row (48.dp min touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPingTunnel,
                    enabled = !probeState.isProbing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("live_tunnel_ping_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    if (probeState.isProbing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.live_tunnel_card_ping_btn), maxLines = 1, fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = onBurstPingTunnel,
                    enabled = !probeState.isProbing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("live_tunnel_burst_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.live_tunnel_card_burst_btn), maxLines = 1, fontSize = 12.sp)
                }

                Button(
                    onClick = onReconnectTunnel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (effectiveStatus == TunnelStatus.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    ),
                    modifier = Modifier
                        .weight(1.15f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("live_tunnel_reconnect_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.Autorenew, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(stringResource(R.string.live_tunnel_card_reconnect_btn), maxLines = 1, fontSize = 12.sp)
                }

                IconButton(
                    onClick = onOpenTelemetryLogs,
                    modifier = Modifier
                        .size(48.dp)
                        .press3D()
                        .testTag("live_tunnel_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = stringResource(R.string.live_tunnel_card_logs_desc),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Collapsible Recent Tunnel Reconnect Events Feed
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable { showEvents = !showEvents }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .testTag("live_tunnel_events_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${stringResource(R.string.live_tunnel_card_events_title)} (${tunnelMetrics.recentEvents.size})",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = if (showEvents) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = showEvents) {
                if (tunnelMetrics.recentEvents.isEmpty()) {
                    Text(
                        text = stringResource(R.string.live_tunnel_card_events_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tunnelMetrics.recentEvents.take(5).forEach { evt ->
                            TunnelEventTimelineRow(event = evt)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PulsingLiveIndicator(
    color: Color,
    isPulsing: Boolean,
    pulsePhase: Float,
    breatheAlpha: Float,
    statusLabel: String,
    modifier: Modifier = Modifier
) {
    val highlightColor = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = modifier.semantics {
            contentDescription = "Live tunnel status indicator: $statusLabel"
        },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            if (size.minDimension <= 1f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            if (isPulsing) {
                val phase1 = pulsePhase
                val phase2 = (pulsePhase + 0.5f) % 1f

                // Ambient breathing radial halo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = (0.42f * breatheAlpha).coerceIn(0f, 1f)),
                            Color.Transparent
                        ),
                        center = center,
                        radius = maxR
                    ),
                    radius = maxR,
                    center = center
                )

                // Primary expanding live radar wave
                drawCircle(
                    color = color.copy(alpha = ((1f - phase1) * 0.72f).coerceIn(0f, 1f)),
                    radius = maxR * (0.36f + 0.64f * phase1),
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx())
                )

                // Secondary staggered live wave
                drawCircle(
                    color = color.copy(alpha = ((1f - phase2) * 0.48f).coerceIn(0f, 1f)),
                    radius = maxR * (0.36f + 0.64f * phase2),
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }

            // Heartbeat-scaled core orb
            val coreScale = if (isPulsing) 0.92f + 0.14f * breatheAlpha else 0.86f
            val coreRadius = (maxR * 0.36f * coreScale).coerceAtLeast(1.5f)
            drawCircle(
                color = color,
                radius = coreRadius,
                center = center
            )
            // Specular 3D core glint
            drawCircle(
                color = highlightColor.copy(alpha = 0.75f),
                radius = (coreRadius * 0.36f).coerceAtLeast(0.8f),
                center = Offset(center.x - coreRadius * 0.25f, center.y - coreRadius * 0.25f)
            )
        }
    }
}

@Composable
private fun Tunnel3DStatusBeacon(
    color: Color,
    isLive: Boolean,
    isBusy: Boolean,
    isError: Boolean,
    pulsePhase: Float,
    breatheAlpha: Float
) {
    val highlightColor = MaterialTheme.colorScheme.onPrimary
    val isPulsing = isLive || isBusy || isError
    Box(
        modifier = Modifier
            .size(40.dp)
            .semantics {
                contentDescription = when {
                    isLive -> "Tunnel live pulsing beacon"
                    isBusy -> "Tunnel connecting pulsing beacon"
                    isError -> "Tunnel error alert beacon"
                    else -> "Tunnel standby beacon"
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(40.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f

            if (isPulsing) {
                val phase1 = pulsePhase
                val phase2 = (pulsePhase + 0.5f) % 1f

                // Soft breathing aura glow behind the beacon
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            color.copy(alpha = (0.34f * breatheAlpha).coerceIn(0f, 1f)),
                            color.copy(alpha = (0.10f * breatheAlpha).coerceIn(0f, 1f)),
                            Color.Transparent
                        ),
                        center = center,
                        radius = maxR
                    ),
                    radius = maxR,
                    center = center
                )

                // Dual staggered concentric radar rings
                val ring1Radius = maxR * (0.38f + 0.58f * phase1)
                drawCircle(
                    color = color.copy(alpha = ((1f - phase1) * 0.62f).coerceIn(0f, 1f)),
                    radius = ring1Radius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                val ring2Radius = maxR * (0.38f + 0.58f * phase2)
                drawCircle(
                    color = color.copy(alpha = ((1f - phase2) * 0.40f).coerceIn(0f, 1f)),
                    radius = ring2Radius,
                    center = center,
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }

            val orbScale = if (isLive || isBusy) 0.94f + 0.10f * breatheAlpha else 1f
            val orbRadius = (size.minDimension * 0.24f * orbScale).coerceAtLeast(2f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.98f), color.copy(alpha = 0.55f)),
                    center = Offset(center.x - orbRadius * 0.25f, center.y - orbRadius * 0.25f),
                    radius = orbRadius * 1.25f
                ),
                radius = orbRadius,
                center = center
            )
            // 3D specular glint on core orb
            drawCircle(
                color = highlightColor.copy(alpha = 0.72f),
                radius = (orbRadius * 0.28f).coerceAtLeast(1f),
                center = Offset(center.x - orbRadius * 0.30f, center.y - orbRadius * 0.30f)
            )
        }
    }
}

@Composable
private fun TunnelMetricPill(
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LiveTunnelLatencyCanvas(
    samples: List<LatencySample>,
    accentColor: Color,
    isPublicTunnel: Boolean,
    sweepPhase: Float,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val warnColor = MaterialTheme.colorScheme.tertiary
    val okColor = MaterialTheme.colorScheme.secondary
    val errColor = MaterialTheme.colorScheme.error
    val fastMs = TunnelLatencyTester.fastThresholdMs(isPublicTunnel)
    val warnMs = TunnelLatencyTester.warnThresholdMs(isPublicTunnel)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(color = gridColor, start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f)
        }

        val sweepX = w * sweepPhase
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, accentColor.copy(alpha = 0.14f), Color.Transparent),
                startX = (sweepX - w * 0.14f).coerceAtLeast(0f),
                endX = (sweepX + w * 0.14f).coerceAtMost(w)
            ),
            topLeft = Offset.Zero,
            size = Size(w, h)
        )

        if (samples.isEmpty()) return@Canvas

        val maxMs = (samples.mapNotNull { it.latencyMs }.maxOrNull() ?: warnMs)
            .coerceAtLeast(if (isPublicTunnel) 400L else 100L)

        // Warning threshold dashed guide
        val warnNorm = (warnMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
        if (warnMs <= maxMs) {
            val warnY = h - (h * warnNorm * 0.85f)
            drawLine(
                color = warnColor.copy(alpha = 0.55f),
                start = Offset(0f, warnY),
                end = Offset(w, warnY),
                strokeWidth = 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        }

        val slots = 20
        val stepX = w / slots
        val barWidth = stepX * 0.56f
        val startOffset = slots - samples.size
        val path = Path()
        var started = false

        samples.forEachIndexed { idx, sample ->
            val slot = startOffset + idx
            val cx = slot * stepX + stepX / 2f
            val norm = if (sample.reachable && sample.latencyMs != null) {
                (sample.latencyMs.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)
            } else {
                1f
            }
            val barColor = when {
                !sample.reachable || sample.latencyMs == null -> errColor
                sample.latencyMs < fastMs -> okColor
                sample.latencyMs < warnMs -> accentColor
                else -> warnColor
            }
            val barH = h * norm * 0.85f
            val topY = h - barH

            drawRoundRect(
                color = barColor.copy(alpha = 0.30f),
                topLeft = Offset(cx - barWidth / 2f, topY),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(4f, 4f)
            )

            if (sample.reachable && sample.latencyMs != null) {
                if (!started) {
                    path.moveTo(cx, topY)
                    started = true
                } else {
                    path.lineTo(cx, topY)
                }
                drawCircle(color = barColor, radius = 3.5f, center = Offset(cx, topY))
            }
        }

        if (started) {
            drawPath(
                path = path,
                color = accentColor,
                style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
private fun TunnelEventTimelineRow(event: TunnelReconnectEvent) {
    val badgeColor = when (event.kind) {
        TunnelEventKind.CONNECTED -> MaterialTheme.colorScheme.secondary
        TunnelEventKind.RESET_HEALED, TunnelEventKind.FALLBACK_APPLIED -> MaterialTheme.colorScheme.primary
        TunnelEventKind.RECONNECTING -> MaterialTheme.colorScheme.tertiary
        TunnelEventKind.ERROR -> MaterialTheme.colorScheme.error
        TunnelEventKind.STOPPED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val timeStr = remember(event.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(event.timestampMs))
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = badgeColor.copy(alpha = 0.16f)
            ) {
                Text(
                    text = event.kind.label,
                    fontFamily = MonoFontFamily,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = event.detail,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = event.latencyMs?.let { "${it}ms\n$timeStr" } ?: timeStr,
                fontFamily = MonoFontFamily,
                fontSize = 9.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun tunnelRttColor(latencyMs: Long?, isPublicTunnel: Boolean): Color {
    if (latencyMs == null) return MaterialTheme.colorScheme.onSurfaceVariant
    val fast = TunnelLatencyTester.fastThresholdMs(isPublicTunnel)
    val warn = TunnelLatencyTester.warnThresholdMs(isPublicTunnel)
    return when {
        latencyMs < fast -> MaterialTheme.colorScheme.secondary
        latencyMs < warn -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.tertiary
    }
}

@Composable
private fun TlsCertificateInspectorBox(
    activeUrl: String,
    tlsInfo: TlsCertificateInfo?
) {
    val isHttpsUrl = activeUrl.startsWith("https://", ignoreCase = true)
    val badgeBg: Color
    val badgeFg: Color
    val badgeText: String

    when {
        tlsInfo != null && tlsInfo.isTls && tlsInfo.verified -> {
            badgeBg = MaterialTheme.colorScheme.secondaryContainer
            badgeFg = MaterialTheme.colorScheme.secondary
            badgeText = stringResource(R.string.tls_inspector_verified)
        }
        tlsInfo != null && tlsInfo.isTls && !tlsInfo.verified -> {
            badgeBg = MaterialTheme.colorScheme.errorContainer
            badgeFg = MaterialTheme.colorScheme.error
            badgeText = stringResource(R.string.tls_inspector_failed)
        }
        !isHttpsUrl -> {
            badgeBg = MaterialTheme.colorScheme.surfaceVariant
            badgeFg = MaterialTheme.colorScheme.onSurfaceVariant
            badgeText = stringResource(R.string.tls_inspector_local_http)
        }
        else -> {
            badgeBg = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
            badgeFg = MaterialTheme.colorScheme.tertiary
            badgeText = stringResource(R.string.tls_inspector_pending)
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tls_cert_inspector_box")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (tlsInfo?.verified == true) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = badgeFg,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.tls_inspector_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeBg
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            if (tlsInfo != null && tlsInfo.isTls) {
                val protoCipher = listOfNotNull(
                    tlsInfo.tlsVersion?.takeIf { it.isNotBlank() },
                    tlsInfo.cipherSuite?.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                if (protoCipher.isNotBlank()) {
                    Text(
                        text = protoCipher,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val issuerSubject = buildString {
                    tlsInfo.issuerName?.takeIf { it.isNotBlank() }?.let { append("Issuer: $it") }
                    tlsInfo.subjectName?.takeIf { it.isNotBlank() }?.let {
                        if (isNotEmpty()) append(" • ")
                        append("SAN/CN: $it")
                    }
                }
                if (issuerSubject.isNotBlank()) {
                    Text(
                        text = issuerSubject,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val expiryLine = tlsInfo.expiresAtMs?.let { exp ->
                    val dateStr = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date(exp))
                    val days = tlsInfo.daysRemaining
                    if (days != null) {
                        val rem = if (days >= 0) "${days}d remaining" else "Expired ${-days}d ago"
                        "Expires $dateStr ($rem)"
                    } else {
                        "Expires $dateStr"
                    }
                }
                val statusDetail = tlsInfo.errorMessage ?: expiryLine
                if (!statusDetail.isNullOrBlank()) {
                    Text(
                        text = statusDetail,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = if (tlsInfo.errorMessage != null) MaterialTheme.colorScheme.error else badgeFg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = if (isHttpsUrl) {
                        stringResource(R.string.tls_inspector_pending)
                    } else {
                        "Start built-in HTTPS tunnel to inspect live TLS certificate & cipher chain."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatTunnelUptime(durationMs: Long): String {
    val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}
