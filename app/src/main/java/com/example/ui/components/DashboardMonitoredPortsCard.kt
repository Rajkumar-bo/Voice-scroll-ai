package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AppStateRegistry
import com.example.data.MonitoredPortsLiveSummary
import com.example.service.LocalPortMonitor
import com.example.service.MonitoredPortEntry
import com.example.service.PortFailureState
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor

/**
 * Live monitored ports card on the Control dashboard featuring direct priority rows with
 * drag-and-drop handles and one-tap up/down ordering buttons.
 */
@Composable
fun DashboardMonitoredPortsCard(
    monitoredPortsSummary: MonitoredPortsLiveSummary,
    onOpenSurvivalChecklist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val portsRevision by AppStateRegistry.monitoredPortsRevision.collectAsStateWithLifecycle()

    var ports by remember { mutableStateOf(LocalPortMonitor.loadPorts(context)) }
    var failureStates by remember { mutableStateOf(LocalPortMonitor.loadFailureStates(context)) }

    LaunchedEffect(portsRevision, monitoredPortsSummary) {
        ports = LocalPortMonitor.loadPorts(context)
        failureStates = LocalPortMonitor.loadFailureStates(context)
    }

    val effectiveSummary = remember(monitoredPortsSummary, ports, failureStates, context) {
        if (monitoredPortsSummary.lastCheckedAtMs != null) {
            monitoredPortsSummary.copy(
                totalPorts = ports.size,
                pausedPorts = ports.count { failureStates[it.port]?.isPaused == true }
            )
        } else {
            MonitoredPortsLiveSummary(
                totalPorts = ports.size,
                pausedPorts = ports.count { failureStates[it.port]?.isPaused == true },
                intervalMs = LocalPortMonitor.loadMonitorIntervalMs(context)
            )
        }
    }

    val accent = when {
        effectiveSummary.pausedPorts > 0 || effectiveSummary.offlinePorts > 0 ->
            MaterialTheme.colorScheme.error
        effectiveSummary.lastCheckedAtMs != null && effectiveSummary.onlinePorts > 0 ->
            MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    val statusLabel = if (effectiveSummary.lastCheckedAtMs != null) {
        stringResource(
            R.string.dashboard_ports_pill_counts,
            effectiveSummary.onlinePorts,
            effectiveSummary.totalPorts
        )
    } else {
        stringResource(R.string.dashboard_ports_pill_unchecked, effectiveSummary.totalPorts)
    }

    var draggingPort by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val rowHeightsPx = remember { mutableStateMapOf<Int, Float>() }
    val latestPorts by rememberUpdatedState(ports)

    fun movePortRow(fromIndex: Int, toIndex: Int) {
        val reordered = LocalPortMonitor.movePort(ports, fromIndex, toIndex)
        if (reordered != ports) {
            ports = reordered
            LocalPortMonitor.savePorts(context, reordered)
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = glassCardContainerColor(),
        border = glassBorderStroke(accent = accent),
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_ports_priority_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Summary Header Row — tapping opens full Survival & Port Monitor dialog
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenSurvivalChecklist)
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("dashboard_live_ports_pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Emoji3DAnimated(
                    emoji = "🔌",
                    size = 30.dp,
                    fontSize = 15.sp,
                    accentColor = accent
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_ports_pill_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = statusLabel,
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                maxLines = 1
                            )
                        }
                        if (effectiveSummary.pausedPorts > 0) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.dashboard_ports_pill_paused,
                                        effectiveSummary.pausedPorts
                                    ),
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text(
                        text = "${stringResource(R.string.dashboard_ports_pill_meta, LocalPortMonitor.formatIntervalLabel(effectiveSummary.intervalMs))} • ${stringResource(R.string.dashboard_ports_order_hint)}",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = stringResource(R.string.dashboard_ports_pill_open),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    maxLines = 1
                )
            }

            if (ports.isEmpty()) {
                Surface(
                    onClick = onOpenSurvivalChecklist,
                    shape = RoundedCornerShape(12.dp),
                    color = glassInnerPanelColor(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.dashboard_port_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ports.forEachIndexed { index, entry ->
                        key(entry.port) {
                            val isDragging = draggingPort == entry.port
                            val rowScale by animateFloatAsState(
                                targetValue = if (isDragging) 1.02f else 1f,
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                label = "port_row_drag_scale_${entry.port}"
                            )
                            val rowAccent by animateColorAsState(
                                targetValue = when {
                                    isDragging -> MaterialTheme.colorScheme.secondary
                                    failureStates[entry.port]?.isPaused == true -> MaterialTheme.colorScheme.error
                                    entry.autoRestart && entry.restartCommand.isNotBlank() -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                },
                                label = "port_row_accent_${entry.port}"
                            )
                            val dragDesc = stringResource(R.string.dashboard_port_drag_desc, entry.port)

                            DashboardPortOrderRow(
                                index = index,
                                totalCount = ports.size,
                                entry = entry,
                                failureState = failureStates[entry.port],
                                isDragging = isDragging,
                                borderAccent = rowAccent,
                                dragHandleModifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .semantics { contentDescription = dragDesc }
                                    .pointerInput(entry.port) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                draggingPort = entry.port
                                                dragOffsetY = 0f
                                            },
                                            onDragEnd = {
                                                draggingPort = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggingPort = null
                                                dragOffsetY = 0f
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount
                                                val currentList = latestPorts
                                                val currentIndex = currentList.indexOfFirst { it.port == entry.port }
                                                if (currentIndex >= 0) {
                                                    val currentH = (rowHeightsPx[entry.port] ?: 132f).coerceAtLeast(60f)
                                                    if (dragOffsetY > currentH * 0.55f && currentIndex < currentList.lastIndex) {
                                                        val targetPort = currentList[currentIndex + 1].port
                                                        val step = (rowHeightsPx[targetPort] ?: currentH).coerceAtLeast(60f)
                                                        val reordered = LocalPortMonitor.movePort(
                                                            currentList,
                                                            currentIndex,
                                                            currentIndex + 1
                                                        )
                                                        ports = reordered
                                                        LocalPortMonitor.savePorts(context, reordered)
                                                        dragOffsetY -= step
                                                    } else if (dragOffsetY < -currentH * 0.55f && currentIndex > 0) {
                                                        val targetPort = currentList[currentIndex - 1].port
                                                        val step = (rowHeightsPx[targetPort] ?: currentH).coerceAtLeast(60f)
                                                        val reordered = LocalPortMonitor.movePort(
                                                            currentList,
                                                            currentIndex,
                                                            currentIndex - 1
                                                        )
                                                        ports = reordered
                                                        LocalPortMonitor.savePorts(context, reordered)
                                                        dragOffsetY += step
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    .testTag("dashboard_port_drag_handle_${entry.port}"),
                                onMoveUp = { movePortRow(index, index - 1) },
                                onMoveDown = { movePortRow(index, index + 1) },
                                onRowClick = onOpenSurvivalChecklist,
                                modifier = Modifier
                                    .zIndex(if (isDragging) 10f else 0f)
                                    .onSizeChanged { rowHeightsPx[entry.port] = it.height.toFloat() }
                                    .graphicsLayer {
                                        translationY = if (isDragging) dragOffsetY else 0f
                                        scaleX = rowScale
                                        scaleY = rowScale
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardPortOrderRow(
    index: Int,
    totalCount: Int,
    entry: MonitoredPortEntry,
    failureState: PortFailureState?,
    isDragging: Boolean,
    borderAccent: androidx.compose.ui.graphics.Color,
    dragHandleModifier: Modifier,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRowClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val normalizedPath = LocalPortMonitor.normalizeHealthPath(entry.healthPath)
    val isPaused = failureState?.isPaused == true
    val isAutoHeal = entry.autoRestart && entry.restartCommand.isNotBlank()

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isDragging) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            glassInnerPanelColor()
        },
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        border = BorderStroke(if (isDragging) 1.6.dp else 1.dp, borderAccent.copy(alpha = if (isDragging) 0.9f else 0.42f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_port_row_${entry.port}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Drag-and-drop grip handle (full >=48.dp touch target)
            Box(
                modifier = dragHandleModifier.padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragIndicator,
                    contentDescription = null,
                    tint = if (isDragging) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Priority rank pill + Port Info (tapping opens full Survival Checklist)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onRowClick)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Priority rank pill (#1, #2, ...)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (index == 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("dashboard_port_rank_${entry.port}")
                ) {
                    Text(
                        text = "#${index + 1}",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (index == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.width(8.dp))

                // Port + Label + Badges
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (entry.label.isNotBlank()) ":${entry.port} ${entry.label}" else "127.0.0.1:${entry.port}",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isPaused) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = "PAUSED",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        } else if (isAutoHeal) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "AUTO",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    if (normalizedPath.isNotEmpty() || entry.notes.isNotBlank()) {
                        val sub = buildString {
                            if (normalizedPath.isNotEmpty()) append(normalizedPath)
                            if (normalizedPath.isNotEmpty() && entry.notes.isNotBlank()) append(" • ")
                            if (entry.notes.isNotBlank()) append(entry.notes)
                        }
                        Text(
                            text = sub,
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Instant Up / Down ordering handle buttons (full 48.dp touch targets)
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.testTag("dashboard_port_move_up_${entry.port}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.port_monitor_move_up_desc, entry.port),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = index < totalCount - 1,
                modifier = Modifier.testTag("dashboard_port_move_down_${entry.port}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.port_monitor_move_down_desc, entry.port),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
