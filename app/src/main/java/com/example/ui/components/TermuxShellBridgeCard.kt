package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.TermuxBridgeConfig
import com.example.data.TermuxBridgeStatus
import com.example.data.TermuxCommandHistoryItem
import com.example.data.TermuxLinkState
import com.example.data.TermuxPacketChannel
import com.example.data.TermuxPacketLog
import com.example.data.TermuxProbeSample
import com.example.mcp.TermuxBridgeClient
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PacketFilter(val tag: String) {
    ALL("all"),
    EXEC("exec"),
    HEALTH("health"),
    SHELL("shell"),
    ERRORS("errors")
}

private enum class HistoryFilter(val tag: String) {
    ALL("all"),
    OK("ok"),
    ERR("err")
}

/**
 * 3D-animated Whole-Phone Termux & Mounted Shell Bridge card for the Control Dashboard.
 *
 * Includes:
 * - Real-time loopback `127.0.0.1` connection status monitor with 3D signal waveform & uptime metrics
 * - 1-tap Termux setup command generator, app launcher, key rotation & quick shell runner
 * - Live wire Packet Log Inspector for `/health`, `/exec`, and local `/downloads` + `/phone` commands
 */
@Composable
fun TermuxShellBridgeCard(
    bridgeConfig: TermuxBridgeConfig,
    bridgeStatus: TermuxBridgeStatus,
    packetLogs: List<TermuxPacketLog>,
    commandHistory: List<TermuxCommandHistoryItem>,
    readOnlyMode: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleAutoMonitor: (Boolean) -> Unit,
    onTestConnection: () -> Unit,
    onOpenTermux: () -> Unit,
    onRegenerateToken: () -> Unit,
    onRunShellCommand: (String) -> Unit,
    onClearOutput: () -> Unit,
    onClearPackets: () -> Unit,
    onRemoveHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var commandInput by rememberSaveable { mutableStateOf("ls -la ~/storage/downloads") }
    var isHistoryDrawerOpen by rememberSaveable { mutableStateOf(false) }
    var historyFilter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    var autoScrollEnabled by rememberSaveable { mutableStateOf(true) }
    var isPacketInspectorExpanded by rememberSaveable { mutableStateOf(true) }
    var selectedFilter by rememberSaveable { mutableStateOf(PacketFilter.ALL) }
    var selectedPacketId by rememberSaveable { mutableStateOf<String?>(null) }

    val consoleScrollState = rememberScrollState()
    val isAtBottom by remember {
        derivedStateOf {
            consoleScrollState.maxValue <= 8 ||
                consoleScrollState.value >= consoleScrollState.maxValue - 8
        }
    }

    val syntaxColors = TerminalSyntaxColors.fromColorScheme(MaterialTheme.colorScheme)
    val commandVisualTransformation = remember(syntaxColors) {
        TerminalCommandVisualTransformation(syntaxColors)
    }
    val rawOutput = bridgeStatus.lastCommandOutput.orEmpty()
    val highlightedOutput = remember(rawOutput, syntaxColors) {
        if (rawOutput.isBlank()) null else highlightTerminalOutput(rawOutput.takeLast(6000), syntaxColors)
    }

    LaunchedEffect(rawOutput, autoScrollEnabled) {
        if (autoScrollEnabled && rawOutput.isNotBlank()) {
            delay(40L)
            consoleScrollState.animateScrollTo(
                value = consoleScrollState.maxValue,
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
            )
        }
    }

    val accentColor = when (bridgeStatus.linkState) {
        TermuxLinkState.ONLINE -> MaterialTheme.colorScheme.secondary
        TermuxLinkState.DEGRADED, TermuxLinkState.PROBING -> MaterialTheme.colorScheme.tertiary
        TermuxLinkState.AUTH_ERROR, TermuxLinkState.OFFLINE -> MaterialTheme.colorScheme.error
        TermuxLinkState.STANDBY -> if (bridgeConfig.enabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    }

    val filteredHistory = remember(commandHistory, historyFilter) {
        when (historyFilter) {
            HistoryFilter.ALL -> commandHistory
            HistoryFilter.OK -> commandHistory.filter { it.success }
            HistoryFilter.ERR -> commandHistory.filter { !it.success }
        }
    }

    val filteredPackets = remember(packetLogs, selectedFilter) {
        when (selectedFilter) {
            PacketFilter.ALL -> packetLogs
            PacketFilter.EXEC -> packetLogs.filter { it.channel == TermuxPacketChannel.TERMUX_EXEC }
            PacketFilter.HEALTH -> packetLogs.filter { it.channel == TermuxPacketChannel.TERMUX_HEALTH }
            PacketFilter.SHELL -> packetLogs.filter { it.channel == TermuxPacketChannel.PHONE_SHELL }
            PacketFilter.ERRORS -> packetLogs.filter { !it.success }
        }.take(40)
    }

    val inspectedPacket = remember(packetLogs, selectedPacketId) {
        selectedPacketId?.let { id -> packetLogs.firstOrNull { it.id == id } }
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 6)
            .testTag("termux_shell_bridge_card"),
        accentColor = accentColor,
        borderColor = accentColor.copy(alpha = 0.5f),
        borderWidth = 1.15.dp,
        tiltMultiplier = 0.6f,
        maxTiltDeg = 5.0f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row with 3D signal beacon & Bridge ON/OFF switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.3f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SignalBeacon3D(
                    color = accentColor,
                    active = bridgeConfig.enabled || bridgeStatus.isConnected || bridgeStatus.autoMonitorEnabled,
                    modifier = Modifier.size(30.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.termux_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.termux_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = bridgeConfig.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("termux_bridge_toggle")
                )
            }

            // Real-time connection status monitor panel + 3D waveform
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("termux_live_status_panel")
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "127.0.0.1:${bridgeConfig.port}",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = accentColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("termux_link_state_badge")
                        ) {
                            Text(
                                text = bridgeStatus.linkState.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Live Monitor toggle & environment readiness pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = bridgeStatus.autoMonitorEnabled,
                            onClick = { onToggleAutoMonitor(!bridgeStatus.autoMonitorEnabled) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("termux_live_monitor_chip"),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.MonitorHeart,
                                    contentDescription = stringResource(R.string.termux_live_monitor_desc),
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(
                                        if (bridgeStatus.autoMonitorEnabled) R.string.termux_live_monitor_on
                                        else R.string.termux_live_monitor_off
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily
                                )
                            }
                        )

                        StatusTagPill(
                            label = stringResource(
                                if (bridgeStatus.isTermuxInstalled) R.string.termux_app_ready
                                else R.string.termux_app_missing
                            ),
                            color = if (bridgeStatus.isTermuxInstalled) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        StatusTagPill(
                            label = stringResource(
                                if (bridgeStatus.storageReady) R.string.termux_storage_ready
                                else R.string.termux_storage_pending
                            ),
                            color = if (bridgeStatus.storageReady) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            }
                        )
                    }

                    // 3D-styled animated signal & latency waveform
                    TermuxSignalWaveform3D(
                        samples = bridgeStatus.latencyHistory,
                        accentColor = accentColor,
                        isMonitoring = bridgeStatus.autoMonitorEnabled,
                        isConnected = bridgeStatus.isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("termux_signal_waveform_3d")
                    )

                    val nowLatencyText = bridgeStatus.latencyMs?.let { "${it}ms" } ?: "--"
                    val avgLatencyText = bridgeStatus.avgLatencyMs?.let { "${it}ms" } ?: "--"
                    Text(
                        text = stringResource(
                            R.string.termux_telemetry_summary,
                            nowLatencyText,
                            avgLatencyText,
                            bridgeStatus.uptimePercent,
                            bridgeStatus.packetTxCount,
                            bridgeStatus.packetRxCount
                        ),
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = bridgeStatus.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )

                    if (readOnlyMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.termux_readonly_notice),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }

            // 3-Step 1-Tap Setup Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val script = TermuxBridgeClient.buildTermuxSetupCommand(bridgeConfig)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Termux Bridge Setup", script))
                        Toast.makeText(
                            context,
                            context.getString(R.string.termux_setup_copied),
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("copy_termux_setup_btn"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.termux_copy_setup_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onOpenTermux,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("open_termux_app_btn"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.termux_open_app_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Ping Bridge + Rotate Token row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onTestConnection,
                    enabled = !bridgeStatus.isChecking,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("test_termux_bridge_btn"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    if (bridgeStatus.isChecking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.WifiTethering,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.termux_test_bridge_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onRegenerateToken,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("rotate_termux_token_btn"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.termux_rotate_token_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }

            // Quick presets for whole-phone Termux or built-in /downloads shell
            val quickCommands = listOf(
                "ls -la ~/storage/downloads",
                "ls -la /downloads",
                "ls /phone",
                "uname -a && df -h"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickCommands.forEach { preset ->
                    FilterChip(
                        selected = commandInput == preset,
                        onClick = { commandInput = preset },
                        label = {
                            Text(
                                text = preset,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    )
                }
            }

            // Interactive whole-phone / mounted shell runner with live syntax highlighting & History Drawer toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("termux_command_input"),
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = MonoFontFamily,
                        fontSize = 13.sp
                    ),
                    visualTransformation = commandVisualTransformation,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.termux_command_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                )
                Button(
                    onClick = { onRunShellCommand(commandInput) },
                    enabled = !bridgeStatus.isRunningCommand && commandInput.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("run_termux_command_btn"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    if (bridgeStatus.isRunningCommand) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.termux_run_cmd_desc),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Animated Command History Drawer trigger & Auto-Scroll toggle bar
            val historyChevronRotation by animateFloatAsState(
                targetValue = if (isHistoryDrawerOpen) 180f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "history_chevron_rot"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = isHistoryDrawerOpen,
                    onClick = { isHistoryDrawerOpen = !isHistoryDrawerOpen },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .press3D(pressScale = 0.96f)
                        .testTag("termux_history_drawer_btn"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = stringResource(R.string.termux_history_drawer_desc),
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(historyChevronRotation)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.termux_history_drawer_btn, commandHistory.size),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                )

                FilterChip(
                    selected = autoScrollEnabled,
                    onClick = {
                        val next = !autoScrollEnabled
                        autoScrollEnabled = next
                        if (next && highlightedOutput != null) {
                            scope.launch {
                                consoleScrollState.animateScrollTo(
                                    value = consoleScrollState.maxValue,
                                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .press3D(pressScale = 0.96f)
                        .testTag("termux_autoscroll_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.VerticalAlignBottom,
                            contentDescription = stringResource(R.string.termux_autoscroll_desc),
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(
                                if (autoScrollEnabled) R.string.termux_autoscroll_on
                                else R.string.termux_autoscroll_off
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            maxLines = 1
                        )
                    }
                )
            }

            // 3D Animated Command History Drawer
            AnimatedVisibility(
                visible = isHistoryDrawerOpen,
                enter = fadeIn(animationSpec = tween(220)) + expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
                exit = fadeOut(animationSpec = tween(180)) + shrinkVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                )
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("termux_history_drawer_panel")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.termux_history_drawer_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (commandHistory.isNotEmpty()) {
                                IconButton(
                                    onClick = onClearHistory,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("clear_termux_history_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = stringResource(R.string.termux_history_clear_desc),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HistoryFilter.entries.forEach { filter ->
                                val labelRes = when (filter) {
                                    HistoryFilter.ALL -> R.string.termux_history_filter_all
                                    HistoryFilter.OK -> R.string.termux_history_filter_ok
                                    HistoryFilter.ERR -> R.string.termux_history_filter_err
                                }
                                FilterChip(
                                    selected = historyFilter == filter,
                                    onClick = { historyFilter = filter },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("history_filter_${filter.tag}"),
                                    label = {
                                        Text(
                                            text = stringResource(labelRes),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    }
                                )
                            }
                        }

                        if (commandHistory.isEmpty()) {
                            Text(
                                text = stringResource(R.string.termux_history_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )
                        } else if (filteredHistory.isEmpty()) {
                            Text(
                                text = stringResource(R.string.termux_history_empty_filter),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 210.dp)
                                    .verticalScroll(rememberScrollState())
                                    .testTag("termux_history_list_box")
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    filteredHistory.forEachIndexed { idx, item ->
                                        CommandHistoryRow(
                                            item = item,
                                            syntaxColors = syntaxColors,
                                            onSelectLoad = { commandInput = item.command },
                                            onRerun = {
                                                commandInput = item.command
                                                onRunShellCommand(item.command)
                                            },
                                            onRemove = { onRemoveHistoryItem(item.id) },
                                            index = idx
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Live 3D syntax-highlighted & smooth auto-scrolling terminal output console
            AnimatedVisibility(
                visible = highlightedOutput != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("termux_command_output_box")
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.termux_output_header),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AnimatedVisibility(visible = !isAtBottom) {
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                consoleScrollState.animateScrollTo(
                                                    value = consoleScrollState.maxValue,
                                                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
                                                )
                                            }
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("termux_jump_bottom_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.VerticalAlignBottom,
                                            contentDescription = stringResource(R.string.termux_jump_bottom_desc),
                                            tint = accentColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Shell Output", rawOutput))
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.termux_output_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("termux_copy_output_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = stringResource(R.string.termux_copy_output_desc),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onClearOutput,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("clear_termux_output_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.vfs_close_desc),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .verticalScroll(consoleScrollState)
                        ) {
                            highlightedOutput?.let { annotated ->
                                Text(
                                    text = annotated,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // 3D Live Packet Log Inspector Section
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("termux_packet_inspector_section")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Router,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.termux_packet_inspector_title, packetLogs.size),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (packetLogs.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        selectedPacketId = null
                                        onClearPackets()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("clear_termux_packets_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteSweep,
                                        contentDescription = stringResource(R.string.termux_packet_clear_desc),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { isPacketInspectorExpanded = !isPacketInspectorExpanded },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("toggle_termux_packets_btn")
                            ) {
                                Icon(
                                    imageVector = if (isPacketInspectorExpanded) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = stringResource(R.string.termux_packet_toggle_desc),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = isPacketInspectorExpanded,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Channel filter bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PacketFilter.entries.forEach { filter ->
                                    val labelRes = when (filter) {
                                        PacketFilter.ALL -> R.string.termux_packet_filter_all
                                        PacketFilter.EXEC -> R.string.termux_packet_filter_exec
                                        PacketFilter.HEALTH -> R.string.termux_packet_filter_health
                                        PacketFilter.SHELL -> R.string.termux_packet_filter_shell
                                        PacketFilter.ERRORS -> R.string.termux_packet_filter_errors
                                    }
                                    FilterChip(
                                        selected = selectedFilter == filter,
                                        onClick = { selectedFilter = filter },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("packet_filter_${filter.tag}"),
                                        label = {
                                            Text(
                                                text = stringResource(labelRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1
                                            )
                                        }
                                    )
                                }
                            }

                            if (packetLogs.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.termux_packet_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 16.sp
                                )
                            } else if (filteredPackets.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.termux_packet_empty_filter),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState())
                                        .testTag("termux_packet_list_box")
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        filteredPackets.forEachIndexed { idx, packet ->
                                            PacketRowItem(
                                                packet = packet,
                                                selected = packet.id == selectedPacketId,
                                                onClick = {
                                                    selectedPacketId =
                                                        if (selectedPacketId == packet.id) null else packet.id
                                                },
                                                modifier = Modifier.testTag("termux_packet_row_$idx")
                                            )
                                        }
                                    }
                                }
                            }

                            // Selected Packet Wire Payload Inspector
                            AnimatedVisibility(
                                visible = inspectedPacket != null,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                inspectedPacket?.let { pkt ->
                                    PacketDetailInspectorPanel(
                                        packet = pkt,
                                        onCopyPacket = {
                                            val formatted = buildString {
                                                appendLine("${pkt.method} -> ${pkt.endpoint}")
                                                appendLine("Status: ${pkt.statusLabel} (${pkt.durationMs}ms)")
                                                appendLine("Size: TX ${pkt.requestBytes}B / RX ${pkt.responseBytes}B")
                                                if (pkt.requestHeadersPreview.isNotBlank()) {
                                                    appendLine("\n[Headers]\n${pkt.requestHeadersPreview}")
                                                }
                                                if (pkt.requestPayloadPreview.isNotBlank()) {
                                                    appendLine("\n[Request]\n${pkt.requestPayloadPreview}")
                                                }
                                                if (pkt.responsePayloadPreview.isNotBlank()) {
                                                    appendLine("\n[Response]\n${pkt.responsePayloadPreview}")
                                                }
                                            }
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("Termux Packet", formatted))
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.termux_packet_copied),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        onClose = { selectedPacketId = null }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Compact footer hint
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = stringResource(R.string.termux_fallback_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun StatusTagPill(
    label: String,
    color: Color
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.38f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun TermuxSignalWaveform3D(
    samples: List<TermuxProbeSample>,
    accentColor: Color,
    isMonitoring: Boolean,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val errorColor = MaterialTheme.colorScheme.error
    val degradedColor = MaterialTheme.colorScheme.tertiary
    val surfaceLine = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val bgContainer = MaterialTheme.colorScheme.surfaceContainerLowest

    val transition = rememberInfiniteTransition(label = "termux_waveform_3d")
    val sweepProgress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveform_sweep"
    )
    val pulseGlow by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "waveform_pulse"
    )

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgContainer,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f)),
        modifier = modifier
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val w = size.width
            val h = size.height

            // Subtle 3D horizon grid lines
            val rowCount = 3
            for (r in 1..rowCount) {
                val y = (h * r) / (rowCount + 1)
                drawLine(
                    color = surfaceLine,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f
                )
            }

            // Sweep radar beam when real-time monitor is ON
            if (isMonitoring) {
                val beamX = w * sweepProgress
                val beamWidth = (w * 0.16f).coerceAtLeast(1f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            accentColor.copy(alpha = 0.18f * pulseGlow),
                            Color.Transparent
                        ),
                        startX = (beamX - beamWidth).coerceAtLeast(0f),
                        endX = (beamX + beamWidth).coerceAtLeast(2f)
                    ),
                    topLeft = Offset((beamX - beamWidth).coerceAtLeast(0f), 0f),
                    size = Size(beamWidth * 2f, h)
                )
            }

            val slotCount = 18
            val paddingX = 8f
            val usableW = (w - paddingX * 2f).coerceAtLeast(1f)
            val step = usableW / slotCount
            val barW = (step * 0.62f).coerceAtLeast(2f)
            val maxLatency = (samples.mapNotNull { it.latencyMs }.maxOrNull() ?: 120L).coerceAtLeast(60L)

            val offsetSlots = slotCount - samples.size.coerceAtMost(slotCount)
            for (i in 0 until slotCount) {
                val sampleIdx = i - offsetSlots
                val x = paddingX + i * step
                if (sampleIdx < 0 || sampleIdx >= samples.size) {
                    // Baseline standby tick
                    val baseH = 4f
                    drawRoundRect(
                        color = surfaceLine,
                        topLeft = Offset(x, h - baseH - 4f),
                        size = Size(barW, baseH),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                } else {
                    val sample = samples[sampleIdx]
                    val normalized = if (sample.reachable) {
                        ((sample.latencyMs ?: 10L).toFloat() / maxLatency.toFloat()).coerceIn(0.18f, 1f)
                    } else {
                        0.28f
                    }
                    val barH = ((h - 10f) * normalized).coerceAtLeast(4f)
                    val topY = (h - barH - 4f).coerceAtLeast(2f)
                    val barColor = when {
                        !sample.reachable -> errorColor.copy(alpha = 0.78f)
                        (sample.latencyMs ?: 0L) >= 250L -> degradedColor
                        else -> accentColor
                    }
                    // 3D extruded shadow + lit top face
                    drawRoundRect(
                        color = barColor.copy(alpha = if (sampleIdx == samples.lastIndex && isConnected) 0.95f else 0.75f),
                        topLeft = Offset(x, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(3f, 3f)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.35f),
                        topLeft = Offset(x, topY),
                        size = Size(barW, 2.5f.coerceAtMost(barH)),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun PacketRowItem(
    packet: TermuxPacketLog,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rowColor = when {
        !packet.success -> MaterialTheme.colorScheme.error
        packet.channel == TermuxPacketChannel.TERMUX_EXEC -> MaterialTheme.colorScheme.secondary
        packet.channel == TermuxPacketChannel.PHONE_SHELL -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val timeText = remember(packet.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(packet.timestampMs))
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) {
            rowColor.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            width = if (selected) 1.3.dp else 1.dp,
            color = if (selected) rowColor.copy(alpha = 0.7f) else rowColor.copy(alpha = 0.25f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .press3D(pressScale = 0.985f)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = rowColor.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = packet.channel.label,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = rowColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (packet.success) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                        }
                    ) {
                        Text(
                            text = packet.statusLabel,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (packet.success) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "$timeText • ${packet.durationMs}ms • ↑${packet.requestBytes}B ↓${packet.responseBytes}B",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = "${packet.method}  ${packet.summary}",
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PacketDetailInspectorPanel(
    packet: TermuxPacketLog,
    onCopyPacket: () -> Unit,
    onClose: () -> Unit
) {
    val detailAccent = if (packet.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.2.dp, detailAccent.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("termux_packet_detail_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.termux_packet_detail_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = detailAccent
                    )
                    Text(
                        text = "${packet.method} • ${packet.endpoint}",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = onCopyPacket,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("copy_termux_packet_btn"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.termux_packet_copy_btn),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("close_termux_packet_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.termux_packet_close_desc),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (packet.requestHeadersPreview.isNotBlank()) {
                PacketPayloadSection(
                    title = stringResource(R.string.termux_packet_headers_label),
                    body = packet.requestHeadersPreview,
                    maxHeightDp = 72
                )
            }
            if (packet.requestPayloadPreview.isNotBlank()) {
                PacketPayloadSection(
                    title = stringResource(R.string.termux_packet_req_label),
                    body = packet.requestPayloadPreview,
                    maxHeightDp = 110
                )
            }
            if (packet.responsePayloadPreview.isNotBlank()) {
                PacketPayloadSection(
                    title = stringResource(R.string.termux_packet_resp_label),
                    body = packet.responsePayloadPreview,
                    maxHeightDp = 150
                )
            }
        }
    }
}

@Composable
private fun PacketPayloadSection(
    title: String,
    body: String,
    maxHeightDp: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeightDp.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = body.take(4000),
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun CommandHistoryRow(
    item: TermuxCommandHistoryItem,
    syntaxColors: TerminalSyntaxColors,
    onSelectLoad: () -> Unit,
    onRerun: () -> Unit,
    onRemove: () -> Unit,
    index: Int
) {
    val statusColor = if (item.success) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.error
    }
    val timeText = remember(item.timestampMs) {
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(item.timestampMs))
    }
    val highlightedCmd = remember(item.command, syntaxColors) {
        highlightCommandLine(item.command, syntaxColors)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .press3D(pressScale = 0.985f)
            .clickable(onClick = onSelectLoad)
            .testTag("termux_history_row_$index")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = item.target,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "EXIT ${item.exitCode}",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "$timeText • ${item.durationMs}ms",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Text(
                    text = highlightedCmd,
                    fontFamily = MonoFontFamily,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRerun,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("rerun_history_btn_$index")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.termux_history_rerun_desc, item.command),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("remove_history_btn_$index")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.termux_history_remove_desc, item.command),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
