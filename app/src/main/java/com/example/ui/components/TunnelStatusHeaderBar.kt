package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TunnelStatus
import com.example.mcp.ConnectionHealthState
import com.example.mcp.LatencySample
import com.example.mcp.TunnelLatencyTester
import com.example.mcp.TunnelProbeState
import com.example.ui.theme.LocalGlassThemeStyle
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TunnelStatusHeaderBar(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    probeState: TunnelProbeState,
    activeSessionCount: Int,
    tokenAlertCount: Int = 0,
    hasCriticalTokenAlert: Boolean = false,
    isSecurityScreenOpen: Boolean,
    onPingNow: () -> Unit,
    onRunBurstTest: () -> Unit,
    onToggleAutoMonitor: () -> Unit,
    onStartServer: () -> Unit,
    onOpenTunnelConfig: () -> Unit,
    onOpenSecurityVault: () -> Unit,
    onOpenGlobalSearch: () -> Unit = {},
    onOpenThemeSwitcher: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    val effectiveBaseUrl = config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl)
    val effectiveMcpUrl = config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl)
    val hasHttpsTunnel = config.hasPublicHttpsUrl(stats.liveTunnelUrl)

    val effectiveHealth = when {
        stats.tunnelStatus == TunnelStatus.CONNECTED -> {
            if (probeState.consecutiveFailures >= 3 && probeState.health == ConnectionHealthState.ERROR) {
                ConnectionHealthState.DEGRADED
            } else {
                ConnectionHealthState.ONLINE
            }
        }
        stats.tunnelStatus == TunnelStatus.CONNECTING -> ConnectionHealthState.CONNECTING
        stats.tunnelStatus == TunnelStatus.ERROR -> ConnectionHealthState.ERROR
        stats.isRunning -> {
            if (probeState.health == ConnectionHealthState.CONNECTING || probeState.health == ConnectionHealthState.OFFLINE) {
                ConnectionHealthState.ONLINE
            } else {
                probeState.health
            }
        }
        probeState.isProbing -> ConnectionHealthState.CHECKING
        else -> ConnectionHealthState.OFFLINE
    }

    val statusColor = when (effectiveHealth) {
        ConnectionHealthState.ONLINE -> MaterialTheme.colorScheme.secondary
        ConnectionHealthState.CHECKING -> MaterialTheme.colorScheme.primary
        ConnectionHealthState.CONNECTING, ConnectionHealthState.DEGRADED -> MaterialTheme.colorScheme.tertiary
        ConnectionHealthState.ERROR -> MaterialTheme.colorScheme.error
        ConnectionHealthState.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val pulseTransition = rememberInfiniteTransition(label = "header_status_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "header_dot_alpha"
    )
    val dotAlpha = if (effectiveHealth == ConnectionHealthState.ONLINE ||
        effectiveHealth == ConnectionHealthState.CHECKING ||
        effectiveHealth == ConnectionHealthState.CONNECTING
    ) pulseAlpha else 1f

    val compactHostLabel = remember(effectiveMcpUrl) {
        effectiveMcpUrl
            .ifBlank { "https://127.0.0.1:${config.port}/mcp" }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassBubble(shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)),
        color = Color.Transparent,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            // Compact Persistent Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("header_tunnel_status_bar"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 3D Rotating Signal Beacon
                SignalBeacon3D(
                    color = statusColor,
                    active = effectiveHealth == ConnectionHealthState.ONLINE ||
                        effectiveHealth == ConnectionHealthState.CHECKING ||
                        effectiveHealth == ConnectionHealthState.CONNECTING,
                    modifier = Modifier.size(22.dp)
                )

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Emoji3DAnimated(
                            emoji = when (effectiveHealth) {
                                ConnectionHealthState.ONLINE -> "⚡"
                                ConnectionHealthState.CHECKING, ConnectionHealthState.CONNECTING -> "🔄"
                                ConnectionHealthState.DEGRADED -> "⚠️"
                                ConnectionHealthState.ERROR -> "🔥"
                                ConnectionHealthState.OFFLINE -> "🛡️"
                            },
                            size = 20.dp,
                            fontSize = 10.sp,
                            accentColor = statusColor
                        )
                        Text3DAnimated(
                            text = if (hasHttpsTunnel) "TUNNEL ${effectiveHealth.label}" else "MCP ${effectiveHealth.label}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            depthColor = statusColor.copy(alpha = 0.35f),
                            highlightColor = Color.White.copy(alpha = 0.25f),
                            layers = 2,
                            depthStepDp = 0.7.dp,
                            maxLines = 1
                        )
                        if (probeState.lastLatencyMs != null) {
                            val chipColor = latencyChipColor(
                                latencyMs = probeState.lastLatencyMs,
                                isPublicTunnel = probeState.isPublicTunnel || hasHttpsTunnel
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = chipColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "${probeState.lastLatencyMs}ms",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = chipColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    val headerSubLine = when {
                        (effectiveHealth == ConnectionHealthState.CONNECTING || effectiveHealth == ConnectionHealthState.ERROR) &&
                            !stats.tunnelError.isNullOrBlank() -> stats.tunnelError.orEmpty()
                        else -> compactHostLabel
                    }
                    Text(
                        text = headerSubLine,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = if (effectiveHealth == ConnectionHealthState.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Quick 1-Tap Copy Error right on the persistent top bar when an error is active
                if (effectiveHealth == ConnectionHealthState.ERROR) {
                    val topBarErrorMsg = stats.tunnelError?.takeIf { it.isNotBlank() }
                        ?: stats.lastError?.takeIf { it.isNotBlank() }
                        ?: probeState.lastMessage
                    CopyErrorIconButton(
                        title = "Active Tunnel/Server Error",
                        message = topBarErrorMsg,
                        source = "TunnelStatusHeaderBar",
                        tint = MaterialTheme.colorScheme.error,
                        testTag = "header_collapsed_copy_error_btn"
                    )
                }

                // Quick Latency Ping Button (48dp touch target)
                OutlinedButton(
                    onClick = onPingNow,
                    enabled = !probeState.isProbing,
                    modifier = Modifier
                        .height(36.dp)
                        .press3D()
                        .testTag("header_ping_tunnel_button"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
                ) {
                    if (probeState.isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = "Test tunnel latency",
                            modifier = Modifier.size(15.dp),
                            tint = statusColor
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (probeState.isProbing) "..." else "Ping",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // 1-Tap Global Search Everything Button
                IconButton(
                    onClick = {
                        expanded = false
                        onOpenGlobalSearch()
                    },
                    modifier = Modifier
                        .press3D()
                        .testTag("header_global_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = androidx.compose.ui.res.stringResource(com.example.R.string.global_search_open_desc),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // 1-Tap Theme & Glassmorphism Style Switcher Button
                val activeGlass = LocalGlassThemeStyle.current
                IconButton(
                    onClick = {
                        expanded = false
                        onOpenThemeSwitcher()
                    },
                    modifier = Modifier
                        .press3D()
                        .testTag("header_theme_style_button")
                ) {
                    Icon(
                        imageVector = if (activeGlass.isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = "Switch dark or light glassmorphism theme style",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // 1-Tap Dedicated Security & Token Vault Button
                IconButton(
                    onClick = {
                        expanded = false
                        onOpenSecurityVault()
                    },
                    modifier = Modifier
                        .press3D()
                        .testTag("header_open_security_button")
                ) {
                    val alertTint = when {
                        hasCriticalTokenAlert -> MaterialTheme.colorScheme.error
                        tokenAlertCount > 0 -> MaterialTheme.colorScheme.tertiary
                        isSecurityScreenOpen -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    BadgedBox(
                        badge = {
                            if (tokenAlertCount > 0) {
                                Badge(
                                    containerColor = if (hasCriticalTokenAlert) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.tertiary
                                    },
                                    contentColor = if (hasCriticalTokenAlert) {
                                        MaterialTheme.colorScheme.onError
                                    } else {
                                        MaterialTheme.colorScheme.onTertiary
                                    }
                                ) {
                                    Text(tokenAlertCount.toString())
                                }
                            } else if (activeSessionCount > 0) {
                                Badge { Text(activeSessionCount.toString()) }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VpnKey,
                            contentDescription = "Open Security and Token Management",
                            tint = alertTint
                        )
                    }
                }

                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("header_expand_latency_tester")
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Hide latency tester" else "Show latency tester",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Expandable Real-Time Tunnel Latency Tester Drawer
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                        .card3DDepth(
                            tiltMultiplier = 0.55f,
                            cornerRadius = 14.dp,
                            accentColor = statusColor
                        ),
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(),
                    border = glassBorderStroke(accent = statusColor)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Full Tunnel Endpoint + Copy
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "CONFIGURED TUNNEL / ENDPOINT",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = effectiveMcpUrl,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { copyHeaderText(context, "MCP Tunnel URL", effectiveMcpUrl) },
                                modifier = Modifier.testTag("header_copy_tunnel_url")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy tunnel URL",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        // Latency KPI Strip
                        val isPublicScope = probeState.isPublicTunnel || hasHttpsTunnel
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LatencyStatPill(
                                label = "RTT",
                                value = probeState.lastLatencyMs?.let { "${it}ms" } ?: "--",
                                accent = probeState.lastLatencyMs?.let {
                                    latencyChipColor(it, isPublicScope)
                                } ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            LatencyStatPill(
                                label = "AVG",
                                value = probeState.avgLatencyMs?.let { "${it}ms" } ?: "--",
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            LatencyStatPill(
                                label = "MIN / MAX",
                                value = if (probeState.minLatencyMs != null && probeState.maxLatencyMs != null) {
                                    "${probeState.minLatencyMs}/${probeState.maxLatencyMs}ms"
                                } else "--",
                                accent = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1.25f)
                            )
                            LatencyStatPill(
                                label = "HTTP",
                                value = probeState.lastHttpCode?.toString() ?: "--",
                                accent = if (probeState.lastHttpCode in 200..299) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(0.85f)
                            )
                        }

                        // Real-time Probe History Sparkline
                        if (probeState.history.isNotEmpty()) {
                            TunnelLatencySparkline(
                                samples = probeState.history,
                                isPublicTunnel = isPublicScope
                            )
                        }

                        // Latest probe diagnostic message
                        val lastCheckedStr = remember(probeState.lastCheckedAtMs) {
                            probeState.lastCheckedAtMs?.let {
                                SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(it))
                            }
                        }
                        val headerErrorMessage = stats.tunnelError?.takeIf { it.isNotBlank() }
                            ?: probeState.lastMessage
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = buildString {
                                    if (lastCheckedStr != null) append("[$lastCheckedStr] ")
                                    append(probeState.lastMessage)
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 10.5.sp,
                                color = statusColor,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (effectiveHealth == ConnectionHealthState.ERROR || !stats.tunnelError.isNullOrBlank()) {
                                CopyErrorIconButton(
                                    title = "Header Tunnel Status Error",
                                    message = headerErrorMessage,
                                    source = "TunnelStatusHeaderBar",
                                    tint = statusColor,
                                    testTag = "header_copy_error_btn"
                                )
                            }
                        }

                        // Action Controls Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!stats.isRunning) {
                                Button(
                                    onClick = onStartServer,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .press3D()
                                        .testTag("header_start_server_button"),
                                    contentPadding = PaddingValues(horizontal = 10.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start Server", fontSize = 12.sp)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onRunBurstTest,
                                    enabled = !probeState.isProbing,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .press3D()
                                        .testTag("header_burst_latency_button"),
                                    contentPadding = PaddingValues(horizontal = 10.dp)
                                ) {
                                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("3x Burst Ping", fontSize = 12.sp)
                                }
                            }

                            FilterChip(
                                selected = probeState.autoMonitorEnabled,
                                onClick = onToggleAutoMonitor,
                                label = { Text("Auto 12s", fontSize = 11.sp) },
                                modifier = Modifier.testTag("header_auto_monitor_toggle")
                            )

                            IconButton(
                                onClick = {
                                    expanded = false
                                    onOpenTunnelConfig()
                                },
                                modifier = Modifier.testTag("header_open_tunnel_settings")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SettingsEthernet,
                                    contentDescription = "Open tunnel settings",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun LatencyStatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surface),
        border = glassBorderStroke(accent = accent)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                fontFamily = MonoFontFamily,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TunnelLatencySparkline(
    samples: List<LatencySample>,
    isPublicTunnel: Boolean
) {
    val okFast = MaterialTheme.colorScheme.secondary
    val okMid = MaterialTheme.colorScheme.primary
    val slow = MaterialTheme.colorScheme.tertiary
    val fail = MaterialTheme.colorScheme.error
    val baseline = MaterialTheme.colorScheme.outlineVariant

    val fastMs = TunnelLatencyTester.fastThresholdMs(isPublicTunnel)
    val warnMs = TunnelLatencyTester.warnThresholdMs(isPublicTunnel)

    val maxMs = remember(samples) {
        (samples.mapNotNull { it.latencyMs }.maxOrNull() ?: 100L).coerceAtLeast(50L)
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
    ) {
        val count = samples.size.coerceAtLeast(1)
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count)
            .coerceIn(6.dp.toPx(), 22.dp.toPx())
        val totalWidth = barWidth * count + gap * (count - 1)
        val startX = (size.width - totalWidth).coerceAtLeast(0f)

        drawLine(
            color = baseline,
            start = Offset(0f, size.height - 1f),
            end = Offset(size.width, size.height - 1f),
            strokeWidth = 1.dp.toPx()
        )

        samples.forEachIndexed { idx, sample ->
            val x = startX + idx * (barWidth + gap)
            val ratio = if (sample.reachable && sample.latencyMs != null) {
                (sample.latencyMs.toFloat() / maxMs.toFloat()).coerceIn(0.16f, 1f)
            } else {
                0.28f
            }
            val barH = (size.height - 4.dp.toPx()) * ratio
            val y = size.height - barH - 1.dp.toPx()
            val barColor = when {
                !sample.reachable || sample.latencyMs == null -> fail
                sample.latencyMs < fastMs -> okFast
                sample.latencyMs < warnMs -> okMid
                else -> slow
            }
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, y),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
        }
    }
}

@Composable
private fun latencyChipColor(
    latencyMs: Long,
    isPublicTunnel: Boolean
): Color {
    val fastMs = TunnelLatencyTester.fastThresholdMs(isPublicTunnel)
    val warnMs = TunnelLatencyTester.warnThresholdMs(isPublicTunnel)
    return when {
        latencyMs < fastMs -> MaterialTheme.colorScheme.secondary
        latencyMs < warnMs -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.tertiary
    }
}

private fun copyHeaderText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
