package com.example.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppStateRegistry
import com.example.playbook.Playbook
import com.example.playbook.Playbook3DFlowchartCanvas
import com.example.playbook.PlaybookExecutionEngine
import com.example.playbook.PlaybookNode
import com.example.playbook.PlaybookNodeStatus
import com.example.playbook.SamplePlaybooks
import com.example.service.FloatingHolographicHudService
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.SignalBeacon3D
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybookFlowchartScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activePlaybook by PlaybookExecutionEngine.activePlaybook.collectAsState()
    val executionSpeed by PlaybookExecutionEngine.executionSpeed.collectAsState()
    val isFloatingHudActive by AppStateRegistry.isFloatingHudActive.collectAsState()
    val isAutomationPaused by AppStateRegistry.isAutomationPaused.collectAsState()

    var selectedNode by remember { mutableStateOf<PlaybookNode?>(null) }
    var autoOrbitEnabled by remember { mutableStateOf(true) }

    val currentPlaybook = activePlaybook ?: SamplePlaybooks.FOOD_DELIVERY

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("playbook_flowchart_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("playbook_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Return to previous screen"
                )
            }

            SignalBeacon3D(
                color = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                active = currentPlaybook.isRunning,
                modifier = Modifier.size(26.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text3DAnimated(
                        text = "3D Playbook Runner",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        layers = 2,
                        depthStepDp = 0.8.dp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Emoji3DAnimated(
                        emoji = "⚡",
                        size = 22.dp,
                        fontSize = 11.sp,
                        accentColor = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "${currentPlaybook.name} • ${currentPlaybook.nodes.size} Nodes",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FilterChip(
                selected = isFloatingHudActive,
                onClick = {
                    if (isFloatingHudActive) {
                        FloatingHolographicHudService.stop(context)
                    } else {
                        FloatingHolographicHudService.start(context)
                    }
                },
                modifier = Modifier.press3D().testTag("toggle_floating_hud_chip"),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.PictureInPicture,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                },
                label = { Text(if (isFloatingHudActive) "HUD ON" else "FLOAT HUD", style = MaterialTheme.typography.labelSmall) }
            )
        }

        // Playbook Template Selector Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SamplePlaybooks.ALL.forEach { pb ->
                FilterChip(
                    selected = currentPlaybook.id == pb.id,
                    onClick = {
                        PlaybookExecutionEngine.selectPlaybook(pb)
                        selectedNode = null
                    },
                    modifier = Modifier.testTag("playbook_select_${pb.id}"),
                    label = { Text(pb.category, style = MaterialTheme.typography.labelSmall) }
                )
            }
            Spacer(Modifier.weight(1f))
            FilterChip(
                selected = autoOrbitEnabled,
                onClick = { autoOrbitEnabled = !autoOrbitEnabled },
                modifier = Modifier.testTag("playbook_auto_orbit_chip"),
                label = { Text("Orbit", style = MaterialTheme.typography.labelSmall) }
            )
        }

        // Main 3D Flowchart Canvas
        Floating3DDepthCard(
            accentColor = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
        ) {
            Playbook3DFlowchartCanvas(
                playbook = currentPlaybook,
                selectedNodeId = selectedNode?.id,
                onSelectNode = { selectedNode = it },
                autoOrbitEnabled = autoOrbitEnabled,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Action Buttons Row (Run / Stop, Reset, Speed)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    if (currentPlaybook.isRunning) {
                        PlaybookExecutionEngine.stopExecution()
                    } else {
                        PlaybookExecutionEngine.startExecution(context) { node ->
                            selectedNode = node
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .press3D()
                    .testTag("playbook_run_stop_btn"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    imageVector = if (currentPlaybook.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (currentPlaybook.isRunning) "Stop Flow" else "Run Playbook",
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = {
                    PlaybookExecutionEngine.resetPlaybook()
                    selectedNode = null
                },
                modifier = Modifier
                    .height(48.dp)
                    .press3D()
                    .testTag("playbook_reset_btn"),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Reset")
            }

            // Speed Selector Chips
            listOf(0.5f, 1.0f, 2.0f).forEach { spd ->
                FilterChip(
                    selected = executionSpeed == spd,
                    onClick = { PlaybookExecutionEngine.setSpeed(spd) },
                    modifier = Modifier.testTag("speed_${spd}x"),
                    label = { Text("${spd}x", style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        // Selected Node Inspection & Execution Logs
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            // Selected node details card
            selectedNode?.let { node ->
                item(key = "selected_node_card") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = node.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = node.type.displayName,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = node.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (node.targetPackage.isNotBlank()) {
                                Text(
                                    text = "Package: ${node.targetPackage}",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (node.targetSelector.isNotBlank()) {
                                Text(
                                    text = "Selector: ${node.targetSelector}",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            if (node.inputValue.isNotBlank()) {
                                Text(
                                    text = "Input: \"${node.inputValue}\"",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            node.executionLog?.let { log ->
                                Text(
                                    text = log,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Execution Logs Header
            item(key = "logs_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Real-Time Execution Logs (${currentPlaybook.logs.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (currentPlaybook.logs.isEmpty()) {
                item(key = "empty_logs") {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Tap 'Run Playbook' above to execute this 3D workflow autonomously.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                items(currentPlaybook.logs.reversed()) { log ->
                    val timeStr = remember(log.timestampMs) {
                        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(log.timestampMs))
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(0.5.dp, if (log.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (log.isError) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (log.isError) MaterialTheme.colorScheme.error else Color(0xFF10B981),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = timeStr,
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = log.message,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
