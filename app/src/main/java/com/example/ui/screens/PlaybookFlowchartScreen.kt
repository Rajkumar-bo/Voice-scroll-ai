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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import com.example.playbook.Playbook3DFlowchartCanvas
import com.example.playbook.PlaybookExecutionEngine
import com.example.playbook.PlaybookNode
import com.example.playbook.PlaybookNodeStatus
import com.example.playbook.PlaybookTemplateGalleryStrip
import com.example.playbook.PlaybookTemplatesBottomSheet
import com.example.playbook.SamplePlaybooks
import com.example.service.FloatingHolographicHudService
import com.example.playbook.FlowchartAudioDefaults
import com.example.playbook.FlowchartAudioEngine
import com.example.playbook.FlowchartAudioSoundPack
import com.example.playbook.PlaybookNodeType
import com.example.ui.MainViewModel
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.FlowchartAudioCustomizerCard
import com.example.ui.components.SignalBeacon3D
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybookFlowchartScreen(
    onBack: () -> Unit,
    vm: MainViewModel? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activePlaybook by PlaybookExecutionEngine.activePlaybook.collectAsState()
    val executionSpeed by PlaybookExecutionEngine.executionSpeed.collectAsState()
    val isFloatingHudActive by AppStateRegistry.isFloatingHudActive.collectAsState()
    val isAutomationPaused by AppStateRegistry.isAutomationPaused.collectAsState()

    var selectedNode by remember { mutableStateOf<PlaybookNode?>(null) }
    var autoOrbitEnabled by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf("All") }
    var showTemplatesSheet by remember { mutableStateOf(false) }

    val currentPlaybook = activePlaybook ?: SamplePlaybooks.MORNING_COMMUTE_BRIEFING
    val filteredPlaybooks = remember(selectedCategory) {
        SamplePlaybooks.filterByCategory(selectedCategory)
    }
    val activeAccent = remember(currentPlaybook.accentColorHex) {
        Color(currentPlaybook.accentColorHex)
    }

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

        // Scrollable body containing template gallery, 3D canvas, controls, inspector & logs
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            // 3D Animated Multi-App Workflow Template Gallery
            item(key = "template_gallery_strip") {
                PlaybookTemplateGalleryStrip(
                    playbooks = filteredPlaybooks,
                    activePlaybookId = currentPlaybook.id,
                    selectedCategory = selectedCategory,
                    onCategorySelected = { selectedCategory = it },
                    onSelectPlaybook = { pb ->
                        PlaybookExecutionEngine.selectPlaybook(pb)
                        selectedNode = null
                    },
                    onQuickRunPlaybook = { pb ->
                        PlaybookExecutionEngine.selectPlaybook(pb)
                        selectedNode = null
                        PlaybookExecutionEngine.startExecution(context) { node ->
                            selectedNode = node
                        }
                    },
                    onOpenBrowseAll = { showTemplatesSheet = true }
                )
            }

            // Main 3D Flowchart Canvas
            item(key = "flowchart_3d_canvas_card") {
                Floating3DDepthCard(
                    accentColor = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else activeAccent,
                    borderColor = activeAccent.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Playbook3DFlowchartCanvas(
                            playbook = currentPlaybook,
                            selectedNodeId = selectedNode?.id,
                            onSelectNode = { selectedNode = it },
                            autoOrbitEnabled = autoOrbitEnabled,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Active workflow app-chain HUD strip overlay
                        if (currentPlaybook.appBadges.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xCC0F172A),
                                    border = BorderStroke(0.8.dp, activeAccent.copy(alpha = 0.65f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        currentPlaybook.appBadges.forEachIndexed { idx, app ->
                                            Text(
                                                text = app,
                                                fontFamily = MonoFontFamily,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 1
                                            )
                                            if (idx < currentPlaybook.appBadges.lastIndex) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                                    contentDescription = null,
                                                    tint = activeAccent,
                                                    modifier = Modifier.size(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Compact Orbit Toggle floating top-right on canvas
                        FilterChip(
                            selected = autoOrbitEnabled,
                            onClick = { autoOrbitEnabled = !autoOrbitEnabled },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("playbook_auto_orbit_chip"),
                            label = { Text("Orbit", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            // Action Buttons Row (Run / Stop, Reset, Speed)
            item(key = "controls_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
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
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("speed_${spd}x"),
                            label = { Text("${spd}x", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            // Flowchart Node Audio Sound Pack Customizer
            item(key = "flowchart_audio_customizer") {
                val config by AppStateRegistry.config.collectAsState()
                FlowchartAudioCustomizerCard(
                    currentSoundPack = config.flowchartSoundPack,
                    audioEnabled = config.flowchartAudioEnabled,
                    volume = config.flowchartAudioVolume,
                    pitchMultiplier = config.flowchartAudioPitchMultiplier,
                    nodeHapticsEnabled = config.flowchartNodeHapticsEnabled,
                    melodicProgressionEnabled = config.flowchartMelodicProgressionEnabled,
                    onSelectSoundPack = { pack ->
                        if (vm != null) {
                            vm.updateFlowchartSoundPack(pack)
                        } else {
                            AppStateRegistry.updateConfig(config.copy(flowchartSoundPack = pack))
                        }
                    },
                    onToggleAudio = { enabled ->
                        if (vm != null) {
                            vm.toggleFlowchartAudio(enabled)
                        } else {
                            AppStateRegistry.updateConfig(config.copy(flowchartAudioEnabled = enabled))
                        }
                    },
                    onUpdateVolume = { vol ->
                        if (vm != null) {
                            vm.updateFlowchartAudioVolume(vol)
                        } else {
                            AppStateRegistry.updateConfig(config.copy(flowchartAudioVolume = vol))
                        }
                    },
                    onUpdatePitchMultiplier = { mult ->
                        if (vm != null) {
                            vm.updateFlowchartAudioPitchMultiplier(mult)
                        } else {
                            AppStateRegistry.updateConfig(config.copy(flowchartAudioPitchMultiplier = mult))
                        }
                    },
                    onToggleNodeHaptics = { hap ->
                        if (vm != null) {
                            vm.toggleFlowchartNodeHaptics(hap)
                        } else {
                            AppStateRegistry.updateConfig(config.copy(flowchartNodeHapticsEnabled = hap))
                        }
                    },
                    onToggleMelodicProgression = { mel ->
                        if (vm != null) {
                            vm.toggleFlowchartMelodicProgression(mel)
                        } else {
                            AppStateRegistry.updateConfig(config.copy(flowchartMelodicProgressionEnabled = mel))
                        }
                    },
                    onResetDefaults = {
                        if (vm != null) {
                            vm.resetFlowchartAudioDefaults()
                        } else {
                            AppStateRegistry.updateConfig(
                                config.copy(
                                    flowchartSoundPack = FlowchartAudioSoundPack.CYBER_SYNTH,
                                    flowchartAudioEnabled = true,
                                    flowchartAudioVolume = FlowchartAudioDefaults.DEFAULT_VOLUME,
                                    flowchartAudioPitchMultiplier = FlowchartAudioDefaults.DEFAULT_PITCH_MULTIPLIER,
                                    flowchartNodeHapticsEnabled = true,
                                    flowchartMelodicProgressionEnabled = true
                                )
                            )
                        }
                    },
                    onAuditionPack = { pack ->
                        if (vm != null) {
                            vm.auditionFlowchartSoundPack(pack, selectedNode?.type ?: PlaybookNodeType.TAP_ELEMENT)
                        } else {
                            FlowchartAudioEngine.auditionSoundPack(
                                context = context,
                                pack = pack,
                                nodeType = selectedNode?.type ?: PlaybookNodeType.TAP_ELEMENT,
                                config = config.toFlowchartAudioConfig().copy(soundPack = pack)
                            )
                        }
                    }
                )
            }
            // Selected node details card
            selectedNode?.let { node ->
                item(key = "selected_node_card") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = glassCardContainerColor(
                            base = MaterialTheme.colorScheme.surfaceContainerHigh,
                            accent = MaterialTheme.colorScheme.primary
                        ),
                        border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary, isHighlighted = true),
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
                            if (node.targetAppLabel.isNotBlank()) {
                                Text(
                                    text = "App: ${node.targetAppLabel}",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = activeAccent
                                )
                            }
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
                        color = glassInnerPanelColor(),
                        border = glassBorderStroke(),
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
                        color = glassInnerPanelColor(),
                        border = glassBorderStroke(
                            accent = if (log.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            isHighlighted = log.isError,
                            width = 0.75.dp
                        ),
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

    if (showTemplatesSheet) {
        PlaybookTemplatesBottomSheet(
            selectedCategory = selectedCategory,
            activePlaybookId = currentPlaybook.id,
            onCategorySelected = { selectedCategory = it },
            onSelectAndClose = { pb ->
                PlaybookExecutionEngine.selectPlaybook(pb)
                selectedNode = null
                showTemplatesSheet = false
            },
            onRunAndClose = { pb ->
                PlaybookExecutionEngine.selectPlaybook(pb)
                selectedNode = null
                showTemplatesSheet = false
                PlaybookExecutionEngine.startExecution(context) { node ->
                    selectedNode = node
                }
            },
            onDismiss = { showTemplatesSheet = false }
        )
    }
}
