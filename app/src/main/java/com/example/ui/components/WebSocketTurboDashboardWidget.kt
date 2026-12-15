package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.mcp.TurboRelayCandidate
import com.example.mcp.TurboTunnelState
import com.example.mcp.WebSocketMonitorStatus
import com.example.mcp.WebSocketPingSample
import com.example.mcp.WebSocketPingState
import com.example.ui.theme.MonoFontFamily

@Composable
fun WebSocketTurboDashboardWidget(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    wsPingState: WebSocketPingState,
    turboState: TurboTunnelState,
    onToggleWsMonitor: (Boolean) -> Unit,
    onPingWsNow: () -> Unit,
    onToggleTurboTunnel: () -> Unit,
    onRescanTurboRelays: (String?) -> Unit,
    onSelectTurboRelay: (TurboRelayCandidate) -> Unit,
    onOpenWsLogs: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showAdvancedRelays by rememberSaveable { mutableStateOf(false) }
    var customRelayInput by rememberSaveable(config.customRelayHost) {
        mutableStateOf(config.customRelayHost)
    }

    val statusColor by animateColorAsState(
        targetValue = when (wsPingState.status) {
            WebSocketMonitorStatus.CONNECTED -> MaterialTheme.colorScheme.secondary
            WebSocketMonitorStatus.CONNECTING,
            WebSocketMonitorStatus.RECONNECTING -> MaterialTheme.colorScheme.tertiary
            WebSocketMonitorStatus.ERROR -> MaterialTheme.colorScheme.error
            WebSocketMonitorStatus.STANDBY -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "ws_status_color"
    )

    val turboAccent by animateColorAsState(
        targetValue = if (turboState.enabled) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.primary
        },
        label = "turbo_accent_color"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "ws_turbo_3d_pulse")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ws_orb_pulse"
    )
    val sweepPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "turbo_sweep"
    )

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ws_turbo_dashboard_widget"),
        accentColor = if (turboState.enabled) turboAccent else statusColor,
        borderColor = when {
            turboState.enabled -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
            wsPingState.status == WebSocketMonitorStatus.CONNECTED -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
            else -> MaterialTheme.colorScheme.outlineVariant
        }
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── SECTION 1: Real-Time WebSocket Connection Ping Monitor ──────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.4f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WebSocket3DPulsingBeacon(
                        color = statusColor,
                        isLive = wsPingState.status == WebSocketMonitorStatus.CONNECTED,
                        isBusy = wsPingState.status == WebSocketMonitorStatus.CONNECTING ||
                            wsPingState.status == WebSocketMonitorStatus.RECONNECTING,
                        pulsePhase = pulsePhase
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.ws_monitor_title),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.ws_monitor_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onOpenWsLogs,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ws_monitor_logs_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = stringResource(R.string.telemetry_logs_open_banner_desc),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = wsPingState.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Endpoint & Transport Bar + Live / Ping Controls
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (wsPingState.isPublicWss) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        }
                    ) {
                        Text(
                            text = wsPingState.transportLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (wsPingState.isPublicWss) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = wsPingState.wsEndpointUrl.ifBlank { wsPingState.statusDetail },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (config.autoReconnectOnWsDrop) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = stringResource(R.string.tunnel_auto_reconnect_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("ws_monitor_auto_reconnect_badge")
                            )
                        }
                    }
                }
            }

            // Live 4-KPI Monospace Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.0f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WsPingKpiTile(
                    label = stringResource(R.string.ws_monitor_kpi_rtt),
                    value = wsPingState.lastRttMs?.let { "${it}ms" } ?: "--",
                    accentColor = rttQualityColor(wsPingState.lastRttMs, wsPingState.isPublicWss),
                    modifier = Modifier.weight(1f)
                )
                WsPingKpiTile(
                    label = stringResource(R.string.ws_monitor_kpi_avg),
                    value = wsPingState.avgRttMs?.let { "${it}ms" } ?: "--",
                    accentColor = rttQualityColor(wsPingState.avgRttMs, wsPingState.isPublicWss),
                    modifier = Modifier.weight(1f)
                )
                WsPingKpiTile(
                    label = stringResource(R.string.ws_monitor_kpi_jitter),
                    value = wsPingState.jitterMs?.let { "±${it}ms" } ?: "--",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                WsPingKpiTile(
                    label = stringResource(R.string.ws_monitor_kpi_loss),
                    value = "${wsPingState.packetLossPercent}%",
                    accentColor = if (wsPingState.packetLossPercent > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            // 3D Oscilloscope Ping Sparkline Canvas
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
                            text = stringResource(R.string.ws_monitor_waveform_title),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val minMaxText = if (wsPingState.minRttMs != null && wsPingState.maxRttMs != null) {
                            "${wsPingState.minRttMs}..${wsPingState.maxRttMs}ms • ${wsPingState.receivedCount}/${wsPingState.sentCount}"
                        } else {
                            "${wsPingState.receivedCount}/${wsPingState.sentCount} pongs"
                        }
                        Text(
                            text = minMaxText,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    WebSocket3DOscilloscopeCanvas(
                        history = wsPingState.history,
                        lineColor = statusColor,
                        isPublicWss = wsPingState.isPublicWss,
                        sweepPhase = sweepPhase,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(66.dp)
                            .testTag("ws_ping_waveform_canvas")
                    )

                    if (wsPingState.history.isEmpty()) {
                        Text(
                            text = wsPingState.statusDetail.ifBlank { stringResource(R.string.ws_monitor_waveform_empty) },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // WebSocket Action Row (48.dp min touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onToggleWsMonitor(!wsPingState.monitoringEnabled) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ws_monitor_toggle_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (wsPingState.monitoringEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (wsPingState.monitoringEnabled) {
                            stringResource(R.string.ws_monitor_live_on)
                        } else {
                            stringResource(R.string.ws_monitor_live_paused)
                        },
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onPingWsNow,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ws_ping_now_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkPing,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.ws_monitor_ping_now),
                        maxLines = 1
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // ── SECTION 2: One-Tap 'Turbo Tunnel' Regional Relay Switcher ────────────────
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
                    Surface(
                        shape = CircleShape,
                        color = turboAccent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, turboAccent.copy(alpha = 0.55f)),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = stringResource(R.string.turbo_tunnel_title),
                                tint = turboAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.turbo_tunnel_title),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.turbo_tunnel_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (config.autoTurboOnHighWsPing || turboState.fastestLatencyMs != null) {
                    Spacer(Modifier.width(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (config.autoTurboOnHighWsPing) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    text = stringResource(R.string.tunnel_auto_turbo_active_badge, config.wsPingWarningThresholdMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        if (turboState.fastestLatencyMs != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = turboAccent.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, turboAccent.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "${turboState.fastestLatencyMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = turboAccent,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Active Relay Status Strip
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (turboState.enabled) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    1.dp,
                    if (turboState.enabled) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = turboAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stats.activeRelayLabel.ifBlank { turboState.selectedRegionLabel },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = turboState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // One-Tap Turbo Button + Scan Relays Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onToggleTurboTunnel,
                    enabled = !turboState.isScanning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (turboState.enabled) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (turboState.enabled) {
                            MaterialTheme.colorScheme.onSecondary
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        }
                    ),
                    modifier = Modifier
                        .weight(1.25f)
                        .heightIn(min = 48.dp)
                        .testTag("turbo_tunnel_toggle_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (turboState.isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.turbo_tunnel_scanning_btn), maxLines = 1)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (turboState.enabled) {
                                stringResource(R.string.turbo_tunnel_active_btn)
                            } else {
                                stringResource(R.string.turbo_tunnel_activate_btn)
                            },
                            maxLines = 1
                        )
                    }
                }

                OutlinedButton(
                    onClick = { onRescanTurboRelays(null) },
                    enabled = !turboState.isScanning,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("turbo_tunnel_rescan_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.turbo_tunnel_rescan_btn), maxLines = 1)
                }
            }

            // Regional Relay Benchmark Rows (rendered automatically after scan)
            if (turboState.candidates.isNotEmpty()) {
                val maxLatency = turboState.candidates
                    .mapNotNull { it.latencyMs }
                    .maxOrNull()
                    ?.coerceAtLeast(100L) ?: 400L

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    turboState.candidates.forEach { candidate ->
                        TurboRelayCandidateRow(
                            candidate = candidate,
                            maxScaleMs = maxLatency,
                            onSelect = { onSelectTurboRelay(candidate) }
                        )
                    }
                }
            }

            // Expandable Custom Regional Relay Host input
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable { showAdvancedRelays = !showAdvancedRelays }
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .testTag("turbo_custom_relay_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.turbo_tunnel_custom_relay_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Icon(
                    imageVector = if (showAdvancedRelays) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = showAdvancedRelays,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customRelayInput,
                        onValueChange = { customRelayInput = it },
                        placeholder = { Text(stringResource(R.string.turbo_tunnel_custom_relay_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("turbo_custom_relay_input")
                    )
                    OutlinedButton(
                        onClick = { onRescanTurboRelays(customRelayInput) },
                        enabled = !turboState.isScanning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("turbo_apply_custom_relay_button")
                    ) {
                        Text(stringResource(R.string.turbo_tunnel_apply_custom))
                    }
                }
            }
        }
    }
}

@Composable
private fun WebSocket3DPulsingBeacon(
    color: Color,
    isLive: Boolean,
    isBusy: Boolean,
    pulsePhase: Float
) {
    Box(
        modifier = Modifier.size(36.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(36.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            if (isLive || isBusy) {
                val outerRadius = (size.minDimension / 2f) * (0.45f + 0.50f * pulsePhase)
                drawCircle(
                    color = color.copy(alpha = (1f - pulsePhase) * 0.42f),
                    radius = outerRadius,
                    center = center,
                    style = Stroke(width = 2.5f)
                )
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.95f), color.copy(alpha = 0.45f)),
                    center = Offset(center.x - 2f, center.y - 2f),
                    radius = size.minDimension * 0.28f
                ),
                radius = size.minDimension * 0.25f,
                center = center
            )
        }
    }
}

@Composable
private fun WsPingKpiTile(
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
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
private fun WebSocket3DOscilloscopeCanvas(
    history: List<WebSocketPingSample>,
    lineColor: Color,
    isPublicWss: Boolean,
    sweepPhase: Float,
    modifier: Modifier = Modifier
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val errorColor = MaterialTheme.colorScheme.error
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Subtle 3D horizon scanline grid
        for (i in 1..3) {
            val y = h * (i / 4f)
            drawLine(
                color = gridColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
        }

        // Animated radar sweep beam
        val sweepX = w * sweepPhase
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Transparent, lineColor.copy(alpha = 0.14f), Color.Transparent),
                startX = (sweepX - w * 0.14f).coerceAtLeast(0f),
                endX = (sweepX + w * 0.14f).coerceAtMost(w)
            ),
            topLeft = Offset.Zero,
            size = Size(w, h)
        )

        if (history.isEmpty()) return@Canvas

        val maxRtt = history.filter { it.success }.maxOfOrNull { it.rttMs }
            ?.coerceAtLeast(if (isPublicWss) 300L else 40L)
            ?: 200L

        val slotCount = 24
        val barWidth = (w / slotCount) * 0.56f
        val stepX = w / slotCount
        val startOffset = slotCount - history.size

        val linePath = Path()
        var startedPath = false

        history.forEachIndexed { idx, sample ->
            val slot = startOffset + idx
            val cx = slot * stepX + stepX / 2f
            val norm = if (sample.success) {
                (sample.rttMs.toFloat() / maxRtt.toFloat()).coerceIn(0.08f, 1f)
            } else {
                1f
            }
            val barColor = when {
                !sample.success -> errorColor
                isPublicWss && sample.rttMs <= 350L -> secondaryColor
                !isPublicWss && sample.rttMs <= 80L -> secondaryColor
                isPublicWss && sample.rttMs <= 1200L -> tertiaryColor
                !isPublicWss && sample.rttMs <= 250L -> tertiaryColor
                else -> errorColor
            }
            val barHeight = h * norm * 0.85f
            val topY = h - barHeight

            drawRoundRect(
                color = barColor.copy(alpha = 0.28f),
                topLeft = Offset(cx - barWidth / 2f, topY),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(4f, 4f)
            )

            if (sample.success) {
                if (!startedPath) {
                    linePath.moveTo(cx, topY)
                    startedPath = true
                } else {
                    linePath.lineTo(cx, topY)
                }
                drawCircle(
                    color = barColor,
                    radius = 3.5f,
                    center = Offset(cx, topY)
                )
            }
        }

        if (startedPath) {
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
private fun TurboRelayCandidateRow(
    candidate: TurboRelayCandidate,
    maxScaleMs: Long,
    onSelect: () -> Unit
) {
    val barFraction by animateFloatAsState(
        targetValue = if (candidate.reachable && candidate.latencyMs != null) {
            (candidate.latencyMs.toFloat() / maxScaleMs.toFloat()).coerceIn(0.08f, 1f)
        } else {
            0f
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "relay_bar_fraction"
    )
    val rowColor = when {
        candidate.isSelected -> MaterialTheme.colorScheme.secondary
        candidate.isFastest -> MaterialTheme.colorScheme.primary
        candidate.reachable -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = candidate.reachable) { onSelect() }
            .testTag("turbo_relay_row_${candidate.id}"),
        shape = MaterialTheme.shapes.small,
        color = if (candidate.isSelected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            width = if (candidate.isSelected) 1.5.dp else 1.dp,
            color = if (candidate.isSelected) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.70f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = rowColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = candidate.routeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = rowColor,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = candidate.regionLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (candidate.isSelected) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = stringResource(R.string.turbo_tunnel_active_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (candidate.isFastest) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = stringResource(R.string.turbo_tunnel_fastest_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = if (candidate.reachable && candidate.latencyMs != null) {
                            "${candidate.latencyMs}ms"
                        } else {
                            stringResource(R.string.turbo_tunnel_offline_badge)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = rowColor
                    )
                }
            }

            if (candidate.reachable) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(barFraction)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(rowColor)
                    )
                }
            }

            Text(
                text = candidate.detail,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun rttQualityColor(rttMs: Long?, isPublicWss: Boolean): Color {
    if (rttMs == null) return MaterialTheme.colorScheme.onSurfaceVariant
    val fastLimit = if (isPublicWss) 350L else 80L
    val okLimit = if (isPublicWss) 1200L else 250L
    return when {
        rttMs <= fastLimit -> MaterialTheme.colorScheme.secondary
        rttMs <= okLimit -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }
}
