package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.service.AccessibilityTelemetry
import com.example.service.GestureFeedbackEngine
import com.example.service.GestureVisualEvent
import com.example.service.GestureVisualType
import com.example.service.IndexedUiNode
import com.example.service.ScreenSnapshot
import com.example.ui.components.AccessibilityNodeFilter
import com.example.ui.components.AccessibilityNodeInspectorCard
import com.example.ui.components.AccessibilityNodeLegendRow
import com.example.ui.components.AccessibilitySpatialWireframeCanvas
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.SignalBeacon3D
import com.example.ui.components.matchesVisualizerFilter
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Color
import com.example.ui.components.Spatial3DPhoneMirrorCanvas
import kotlinx.coroutines.delay
import org.json.JSONObject

private enum class VisualizerPaneMode(val label: String) {
    SPLIT("Split"),
    WIREFRAME("Wireframe"),
    TREE("Hierarchy"),
    SPATIAL_3D_PHONE("3D Phone")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessibilityVisualizerScreen(
    telemetry: AccessibilityTelemetry,
    snapshot: ScreenSnapshot?,
    gestureEvents: List<GestureVisualEvent>,
    readOnlyMode: Boolean,
    remoteVisualizerUrl: String,
    actionFeedback: String?,
    onScanNow: (includeAllWindows: Boolean) -> Unit,
    onPerformNodeAction: (refId: String, action: String) -> Unit,
    onTypeTextIntoNode: (refId: String, text: String, submit: Boolean) -> Unit,
    onPerformSystemNav: (action: String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onBack: () -> Unit,
    gestureAudioEnabled: Boolean = true,
    gestureHapticsEnabled: Boolean = true,
    gestureHapticIntensity: Float = com.example.data.TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY,
    gestureClickFrequencyHz: Int = com.example.data.TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ,
    onToggleGestureAudio: (Boolean) -> Unit = {},
    onToggleGestureHaptics: (Boolean) -> Unit = {},
    onUpdateGestureHapticIntensity: (Float, Boolean) -> Unit = { _, _ -> },
    onUpdateGestureClickFrequencyHz: (Int, Boolean) -> Unit = { _, _ -> },
    onPreviewTouchFeedback: (GestureVisualType) -> Unit = {},
    onResetTouchFeedbackDefaults: () -> Unit = {},
    onPreviewTap: (Float, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var liveStreamEnabled by rememberSaveable { mutableStateOf(true) }
    var includeAllWindows by rememberSaveable { mutableStateOf(true) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(AccessibilityNodeFilter.ALL) }
    var paneMode by rememberSaveable { mutableStateOf(VisualizerPaneMode.SPLIT) }
    var selectedRefId by rememberSaveable { mutableStateOf<String?>(null) }
    var collapsedParents by remember { mutableStateOf<Set<String>>(emptySet()) }
    var localBanner by remember { mutableStateOf<String?>(null) }
    var showFeedbackCustomizer by rememberSaveable { mutableStateOf(false) }

    val nodes = snapshot?.nodes.orEmpty()
    val maxNodeDepth = remember(nodes) { (nodes.maxOfOrNull { it.depth } ?: 8).coerceAtLeast(1) }
    var maxDepthSlider by remember(maxNodeDepth) { mutableIntStateOf(maxNodeDepth) }

    // Live auto-refresh loop while visualizer screen is active and stream toggle is ON
    LaunchedEffect(liveStreamEnabled, includeAllWindows, telemetry.connected) {
        if (telemetry.connected) {
            onScanNow(includeAllWindows)
        }
        while (liveStreamEnabled && telemetry.connected) {
            delay(1_600L)
            onScanNow(includeAllWindows)
        }
    }

    val childParentSet = remember(nodes) {
        nodes.mapNotNull { it.parentRefId }.toSet()
    }

    val displayedNodes = remember(nodes, searchQuery, activeFilter, maxDepthSlider, collapsedParents) {
        val q = searchQuery.trim().lowercase()
        val byRef = nodes.associateBy { it.refId }
        fun isHiddenByCollapse(node: IndexedUiNode): Boolean {
            if (q.isNotEmpty()) return false
            var p = node.parentRefId
            var guard = 0
            while (p != null && guard < 32) {
                if (p in collapsedParents) return true
                p = byRef[p]?.parentRefId
                guard++
            }
            return false
        }
        nodes.filter { node ->
            if (node.depth > maxDepthSlider) return@filter false
            if (!node.matchesVisualizerFilter(activeFilter)) return@filter false
            if (isHiddenByCollapse(node)) return@filter false
            if (q.isEmpty()) return@filter true
            node.refId.lowercase().contains(q) ||
                node.text.lowercase().contains(q) ||
                node.contentDesc.lowercase().contains(q) ||
                node.viewId.lowercase().contains(q) ||
                node.className.lowercase().contains(q) ||
                node.fullClassName.lowercase().contains(q)
        }
    }

    val selectedNode = remember(nodes, selectedRefId) {
        nodes.firstOrNull { it.refId == selectedRefId }
    }

    fun copyToClipboard(label: String, text: String, feedback: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        localBanner = feedback
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("a11y_visualizer_screen")
    ) {
        val isWide = maxWidth >= 720.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("a11y_vis_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.a11y_vis_back_desc)
                    )
                }
                SignalBeacon3D(
                    color = if (telemetry.connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                    active = telemetry.connected && liveStreamEnabled,
                    modifier = Modifier.size(26.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.a11y_vis_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (telemetry.connected) {
                            "${snapshot?.packageName?.ifBlank { telemetry.foregroundPackage } ?: "Android"} • ${nodes.size} nodes • ${snapshot?.windowCount ?: telemetry.interactiveWindowCount} win"
                        } else {
                            stringResource(R.string.a11y_inspector_disconnected_subtitle)
                        },
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilterChip(
                    selected = liveStreamEnabled,
                    onClick = { liveStreamEnabled = !liveStreamEnabled },
                    modifier = Modifier
                        .press3D()
                        .testTag("a11y_vis_live_toggle"),
                    leadingIcon = {
                        Icon(
                            imageVector = if (liveStreamEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = { Text(if (liveStreamEnabled) "LIVE" else "PAUSED", fontFamily = MonoFontFamily) }
                )
                IconButton(
                    onClick = { onScanNow(includeAllWindows) },
                    enabled = telemetry.connected,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("a11y_vis_scan_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.a11y_scan_nodes)
                    )
                }
            }

            // Remote MCP Visualizer URL strip so remote clients can inspect in any browser
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(
                    base = MaterialTheme.colorScheme.surfaceContainerLow,
                    accent = MaterialTheme.colorScheme.primary
                ),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.a11y_vis_remote_url_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = remoteVisualizerUrl,
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(
                                "Remote MCP Visualizer URL",
                                remoteVisualizerUrl,
                                "Copied remote visualizer URL to clipboard."
                            )
                        },
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("a11y_vis_copy_url_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Copy URL", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (!telemetry.connected) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(
                        base = MaterialTheme.colorScheme.tertiaryContainer,
                        accent = MaterialTheme.colorScheme.tertiary
                    ),
                    border = glassBorderStroke(accent = MaterialTheme.colorScheme.tertiary, isHighlighted = true),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.a11y_setup_guide_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = stringResource(R.string.a11y_vis_enable_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Button(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("a11y_vis_open_settings_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Enable")
                        }
                    }
                }
            }

            // Pane mode switcher + All Windows + Audio/Haptics toggles
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VisualizerPaneMode.entries.forEach { mode ->
                    FilterChip(
                        selected = paneMode == mode,
                        onClick = { paneMode = mode },
                        modifier = Modifier.testTag("a11y_vis_pane_${mode.name.lowercase()}"),
                        label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                FilterChip(
                    selected = includeAllWindows,
                    onClick = {
                        includeAllWindows = !includeAllWindows
                        onScanNow(includeAllWindows)
                    },
                    modifier = Modifier.testTag("a11y_vis_all_windows_chip"),
                    label = { Text("All Win", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = gestureAudioEnabled,
                    onClick = { onToggleGestureAudio(!gestureAudioEnabled) },
                    modifier = Modifier.testTag("a11y_vis_audio_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = if (gestureAudioEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            contentDescription = "Toggle gesture audio click effects",
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = { Text("Audio", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = gestureHapticsEnabled,
                    onClick = { onToggleGestureHaptics(!gestureHapticsEnabled) },
                    modifier = Modifier.testTag("a11y_vis_haptics_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = "Toggle gesture haptic feedback",
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = { Text("Haptics", style = MaterialTheme.typography.labelSmall) }
                )
                FilterChip(
                    selected = showFeedbackCustomizer,
                    onClick = { showFeedbackCustomizer = !showFeedbackCustomizer },
                    modifier = Modifier.testTag("a11y_vis_tune_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Customize haptic intensity and click pitch",
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.touch_fb_customize_chip),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }

            AnimatedVisibility(visible = showFeedbackCustomizer) {
                com.example.ui.components.TouchFeedbackCustomizerCard(
                    gestureAudioEnabled = gestureAudioEnabled,
                    gestureHapticsEnabled = gestureHapticsEnabled,
                    hapticIntensity = gestureHapticIntensity,
                    clickFrequencyHz = gestureClickFrequencyHz,
                    onToggleGestureAudio = onToggleGestureAudio,
                    onToggleGestureHaptics = onToggleGestureHaptics,
                    onUpdateHapticIntensity = onUpdateGestureHapticIntensity,
                    onUpdateClickFrequencyHz = onUpdateGestureClickFrequencyHz,
                    onPreviewFeedback = onPreviewTouchFeedback,
                    onResetDefaults = onResetTouchFeedbackDefaults
                )
            }

            // Main adaptive workspace
            val effectiveFeedback = localBanner ?: actionFeedback
            val copyNodeCall: (IndexedUiNode) -> Unit = { node ->
                val callJson = JSONObject().apply {
                    put("name", "accessibility_node_click")
                    put("arguments", JSONObject().apply {
                        put("target", node.refId)
                        put("click_type", "click")
                        put("strategy", "auto")
                    })
                }.toString(2)
                copyToClipboard("MCP Node Tool Call", callJson, "Copied MCP tool call for ${node.refId}.")
            }

            if (isWide) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Left column: Spatial wireframe OR 3D Phone + depth slider + system nav
                    LazyColumn(
                        modifier = Modifier
                            .widthIn(min = 280.dp, max = if (paneMode == VisualizerPaneMode.SPATIAL_3D_PHONE) 430.dp else 330.dp)
                            .fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        item {
                            if (paneMode == VisualizerPaneMode.SPATIAL_3D_PHONE) {
                                Spatial3DPhoneSection(
                                    telemetry = telemetry,
                                    snapshot = snapshot,
                                    nodes = displayedNodes,
                                    selectedRefId = selectedRefId,
                                    selectedNode = selectedNode,
                                    gestureEvents = gestureEvents,
                                    activeThoughtText = selectedNode?.let { "Targeting ${it.refId}: ${it.text.ifBlank { it.className }}" } ?: effectiveFeedback,
                                    readOnlyMode = readOnlyMode,
                                    gestureAudioEnabled = gestureAudioEnabled,
                                    gestureHapticsEnabled = gestureHapticsEnabled,
                                    onSelectNode = { selectedRefId = it.refId },
                                    onPerformNodeAction = { ref, act ->
                                        localBanner = null
                                        onPerformNodeAction(ref, act)
                                    },
                                    onPreviewTap = onPreviewTap,
                                    onPerformSystemNav = onPerformSystemNav
                                )
                            } else {
                                WireframeControlSection(
                                    telemetry = telemetry,
                                    snapshot = snapshot,
                                    nodes = nodes,
                                    selectedRefId = selectedRefId,
                                    maxNodeDepth = maxNodeDepth,
                                    maxDepthSlider = maxDepthSlider,
                                    showOnlyInteractive = activeFilter != AccessibilityNodeFilter.ALL,
                                    liveStreamEnabled = liveStreamEnabled,
                                    readOnlyMode = readOnlyMode,
                                    gestureEvents = gestureEvents,
                                    gestureAudioEnabled = gestureAudioEnabled,
                                    gestureHapticsEnabled = gestureHapticsEnabled,
                                    onDepthChange = { maxDepthSlider = it },
                                    onSelectNode = { selectedRefId = it.refId },
                                    onPerformSystemNav = onPerformSystemNav
                                )
                            }
                        }
                    }

                    // Right column: Tree + Inspector
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        item {
                            AccessibilityNodeInspectorCard(
                                selectedNode = selectedNode,
                                allNodes = nodes,
                                readOnlyMode = readOnlyMode,
                                isConnected = telemetry.connected,
                                actionFeedback = effectiveFeedback,
                                onSelectRef = { selectedRefId = it },
                                onPerformAction = { ref, act ->
                                    localBanner = null
                                    onPerformNodeAction(ref, act)
                                },
                                onTypeText = { ref, txt, submit ->
                                    localBanner = null
                                    onTypeTextIntoNode(ref, txt, submit)
                                },
                                onCopyMcpCall = copyNodeCall
                            )
                        }
                        item {
                            TreeFilterHeader(
                                searchQuery = searchQuery,
                                activeFilter = activeFilter,
                                visibleCount = displayedNodes.size,
                                totalCount = nodes.size,
                                onSearchChange = { searchQuery = it },
                                onFilterSelect = { activeFilter = it }
                            )
                        }
                        items(displayedNodes, key = { it.refId }) { node ->
                            HierarchyTreeRow(
                                node = node,
                                isSelected = node.refId == selectedRefId,
                                hasChildren = node.refId in childParentSet,
                                isCollapsed = node.refId in collapsedParents,
                                onToggleCollapse = {
                                    collapsedParents = if (node.refId in collapsedParents) {
                                        collapsedParents - node.refId
                                    } else {
                                        collapsedParents + node.refId
                                    }
                                },
                                onClick = { selectedRefId = node.refId }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    if (paneMode == VisualizerPaneMode.SPATIAL_3D_PHONE) {
                        item(key = "spatial_3d_phone_section") {
                            Spatial3DPhoneSection(
                                telemetry = telemetry,
                                snapshot = snapshot,
                                nodes = displayedNodes,
                                selectedRefId = selectedRefId,
                                selectedNode = selectedNode,
                                gestureEvents = gestureEvents,
                                activeThoughtText = selectedNode?.let { "Targeting ${it.refId}: ${it.text.ifBlank { it.className }}" } ?: effectiveFeedback,
                                readOnlyMode = readOnlyMode,
                                gestureAudioEnabled = gestureAudioEnabled,
                                gestureHapticsEnabled = gestureHapticsEnabled,
                                onSelectNode = { selectedRefId = it.refId },
                                onPerformNodeAction = { ref, act ->
                                    localBanner = null
                                    onPerformNodeAction(ref, act)
                                },
                                onPreviewTap = onPreviewTap,
                                onPerformSystemNav = onPerformSystemNav
                            )
                        }
                    }

                    if (paneMode == VisualizerPaneMode.SPLIT || paneMode == VisualizerPaneMode.WIREFRAME) {
                        item(key = "wireframe_section") {
                            WireframeControlSection(
                                telemetry = telemetry,
                                snapshot = snapshot,
                                nodes = nodes,
                                selectedRefId = selectedRefId,
                                maxNodeDepth = maxNodeDepth,
                                maxDepthSlider = maxDepthSlider,
                                showOnlyInteractive = activeFilter != AccessibilityNodeFilter.ALL,
                                liveStreamEnabled = liveStreamEnabled,
                                readOnlyMode = readOnlyMode,
                                gestureEvents = gestureEvents,
                                gestureAudioEnabled = gestureAudioEnabled,
                                gestureHapticsEnabled = gestureHapticsEnabled,
                                onDepthChange = { maxDepthSlider = it },
                                onSelectNode = { selectedRefId = it.refId },
                                onPerformSystemNav = onPerformSystemNav
                            )
                        }
                    }

                    item(key = "inspector_section") {
                        AccessibilityNodeInspectorCard(
                            selectedNode = selectedNode,
                            allNodes = nodes,
                            readOnlyMode = readOnlyMode,
                            isConnected = telemetry.connected,
                            actionFeedback = effectiveFeedback,
                            onSelectRef = { selectedRefId = it },
                            onPerformAction = { ref, act ->
                                localBanner = null
                                onPerformNodeAction(ref, act)
                            },
                            onTypeText = { ref, txt, submit ->
                                localBanner = null
                                onTypeTextIntoNode(ref, txt, submit)
                            },
                            onCopyMcpCall = copyNodeCall
                        )
                    }

                    if (paneMode == VisualizerPaneMode.SPLIT || paneMode == VisualizerPaneMode.TREE) {
                        item(key = "tree_filter_header") {
                            TreeFilterHeader(
                                searchQuery = searchQuery,
                                activeFilter = activeFilter,
                                visibleCount = displayedNodes.size,
                                totalCount = nodes.size,
                                onSearchChange = { searchQuery = it },
                                onFilterSelect = { activeFilter = it }
                            )
                        }
                        if (displayedNodes.isEmpty()) {
                            item(key = "tree_empty") {
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (telemetry.connected) {
                                            stringResource(R.string.a11y_vis_no_matching_nodes)
                                        } else {
                                            stringResource(R.string.a11y_vis_enable_hint)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            items(displayedNodes, key = { it.refId }) { node ->
                                HierarchyTreeRow(
                                    node = node,
                                    isSelected = node.refId == selectedRefId,
                                    hasChildren = node.refId in childParentSet,
                                    isCollapsed = node.refId in collapsedParents,
                                    onToggleCollapse = {
                                        collapsedParents = if (node.refId in collapsedParents) {
                                            collapsedParents - node.refId
                                        } else {
                                            collapsedParents + node.refId
                                        }
                                    },
                                    onClick = { selectedRefId = node.refId }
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
private fun Spatial3DPhoneSection(
    telemetry: AccessibilityTelemetry,
    snapshot: ScreenSnapshot?,
    nodes: List<IndexedUiNode>,
    selectedRefId: String?,
    selectedNode: IndexedUiNode?,
    gestureEvents: List<GestureVisualEvent>,
    activeThoughtText: String?,
    readOnlyMode: Boolean,
    gestureAudioEnabled: Boolean,
    gestureHapticsEnabled: Boolean,
    onSelectNode: (IndexedUiNode) -> Unit,
    onPerformNodeAction: (String, String) -> Unit,
    onPreviewTap: (Float, Float) -> Unit,
    onPerformSystemNav: (String) -> Unit
) {
    val context = LocalContext.current
    var autoOrbit by rememberSaveable { mutableStateOf(true) }
    var depthMultiplier by rememberSaveable { mutableFloatStateOf(1.0f) }
    val primaryColor = MaterialTheme.colorScheme.primary

    Floating3DDepthCard(
        accentColor = primaryColor,
        borderColor = primaryColor.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.a11y_vis_3d_replica_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                }
                Text(
                    text = "${snapshot?.screenWidth ?: telemetry.screenWidth}×${snapshot?.screenHeight ?: telemetry.screenHeight}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = stringResource(R.string.a11y_vis_3d_replica_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )

            // 3D Interactive Phone Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0F172A))
            ) {
                Spatial3DPhoneMirrorCanvas(
                    telemetry = telemetry,
                    snapshot = snapshot,
                    gestureEvents = gestureEvents,
                    targetNodeRefId = selectedRefId,
                    activeThoughtText = activeThoughtText,
                    autoOrbitEnabled = autoOrbit,
                    depthExtrusionMultiplier = depthMultiplier,
                    gestureAudioEnabled = gestureAudioEnabled,
                    gestureHapticsEnabled = gestureHapticsEnabled,
                    onTapScreenNormalized = { nx, ny ->
                        val sw = (snapshot?.screenWidth ?: telemetry.screenWidth).coerceAtLeast(1)
                        val sh = (snapshot?.screenHeight ?: telemetry.screenHeight).coerceAtLeast(1)
                        val target = nodes.firstOrNull { node ->
                            val b = node.bounds
                            val normL = b.left.toFloat() / sw
                            val normT = b.top.toFloat() / sh
                            val normR = b.right.toFloat() / sw
                            val normB = b.bottom.toFloat() / sh
                            nx in normL..normR && ny in normT..normB && (node.clickable || node.editable)
                        }
                        if (target != null) {
                            onSelectNode(target)
                            if (!readOnlyMode) {
                                onPerformNodeAction(target.refId, "click")
                            } else {
                                GestureFeedbackEngine.playGestureFeedback(
                                    context = context,
                                    type = GestureVisualType.NODE_CLICK,
                                    audioEnabled = gestureAudioEnabled,
                                    hapticsEnabled = gestureHapticsEnabled
                                )
                            }
                        } else if (!readOnlyMode) {
                            onPreviewTap(nx, ny)
                        } else {
                            GestureFeedbackEngine.playGestureFeedback(
                                context = context,
                                type = GestureVisualType.TAP,
                                audioEnabled = gestureAudioEnabled,
                                hapticsEnabled = gestureHapticsEnabled
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Controls: Auto-orbit toggle & Depth extrusion
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = autoOrbit,
                    onClick = { autoOrbit = !autoOrbit },
                    modifier = Modifier.testTag("a11y_3d_auto_orbit_chip"),
                    label = { Text(stringResource(R.string.a11y_vis_3d_auto_orbit), style = MaterialTheme.typography.labelSmall) }
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.a11y_vis_3d_depth_extrusion),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = depthMultiplier,
                        onValueChange = { depthMultiplier = it },
                        valueRange = 0.5f..2.5f,
                        modifier = Modifier
                            .width(110.dp)
                            .testTag("a11y_3d_depth_slider")
                    )
                }
            }

            // System navigation shortcuts
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onPerformSystemNav("back") },
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("a11y_3d_nav_back"),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Back", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onPerformSystemNav("home") },
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("a11y_3d_nav_home"),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Home", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onPerformSystemNav("recents") },
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("a11y_3d_nav_recents"),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Recents", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun WireframeControlSection(
    telemetry: AccessibilityTelemetry,
    snapshot: ScreenSnapshot?,
    nodes: List<IndexedUiNode>,
    selectedRefId: String?,
    maxNodeDepth: Int,
    maxDepthSlider: Int,
    showOnlyInteractive: Boolean,
    liveStreamEnabled: Boolean,
    readOnlyMode: Boolean,
    gestureEvents: List<GestureVisualEvent>,
    gestureAudioEnabled: Boolean,
    gestureHapticsEnabled: Boolean,
    onDepthChange: (Int) -> Unit,
    onSelectNode: (IndexedUiNode) -> Unit,
    onPerformSystemNav: (String) -> Unit
) {
    Floating3DDepthCard(
        accentColor = MaterialTheme.colorScheme.primary,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        imageVector = Icons.Rounded.Smartphone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.a11y_vis_spatial_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = "${snapshot?.screenWidth ?: telemetry.screenWidth}×${snapshot?.screenHeight ?: telemetry.screenHeight}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AccessibilitySpatialWireframeCanvas(
                nodes = nodes,
                screenWidth = snapshot?.screenWidth ?: telemetry.screenWidth,
                screenHeight = snapshot?.screenHeight ?: telemetry.screenHeight,
                selectedRefId = selectedRefId,
                maxDepthLimit = maxDepthSlider,
                showOnlyInteractive = showOnlyInteractive,
                isLiveStreaming = liveStreamEnabled,
                isConnected = telemetry.connected,
                gestureEvents = gestureEvents,
                onSelectNode = onSelectNode,
                gestureAudioEnabled = gestureAudioEnabled,
                gestureHapticsEnabled = gestureHapticsEnabled,
                modifier = Modifier.widthIn(max = 230.dp)
            )

            AccessibilityNodeLegendRow()

            // Depth layer scrubber
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Max Tree Depth Layer",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$maxDepthSlider / $maxNodeDepth",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = maxDepthSlider.toFloat(),
                    onValueChange = { onDepthChange(it.toInt().coerceIn(0, maxNodeDepth)) },
                    valueRange = 0f..maxNodeDepth.toFloat().coerceAtLeast(1f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("a11y_vis_depth_slider")
                )
            }

            // Quick device navigation controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val navEnabled = telemetry.connected && !readOnlyMode
                OutlinedButton(
                    onClick = { onPerformSystemNav("back") },
                    enabled = navEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("a11y_vis_nav_back"),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Back", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onPerformSystemNav("home") },
                    enabled = navEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("a11y_vis_nav_home"),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Home", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = { onPerformSystemNav("recents") },
                    enabled = navEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("a11y_vis_nav_recents"),
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) {
                    Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Recents", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TreeFilterHeader(
    searchQuery: String,
    activeFilter: AccessibilityNodeFilter,
    visibleCount: Int,
    totalCount: Int,
    onSearchChange: (String) -> Unit,
    onFilterSelect: (AccessibilityNodeFilter) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.a11y_vis_tree_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$visibleCount / $totalCount nodes",
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            placeholder = { Text(stringResource(R.string.a11y_vis_search_placeholder), maxLines = 1) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("a11y_vis_search_input")
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            AccessibilityNodeFilter.entries.forEach { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { onFilterSelect(filter) },
                    modifier = Modifier.testTag("a11y_vis_filter_${filter.name.lowercase()}"),
                    label = { Text(filter.label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }
    }
}

@Composable
private fun HierarchyTreeRow(
    node: IndexedUiNode,
    isSelected: Boolean,
    hasChildren: Boolean,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onClick: () -> Unit
) {
    val indentDp = (node.depth.coerceAtMost(8) * 12).dp
    val accent = when {
        isSelected -> MaterialTheme.colorScheme.error
        node.editable -> MaterialTheme.colorScheme.secondary
        node.clickable || node.longClickable -> MaterialTheme.colorScheme.primary
        node.scrollable -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (isSelected) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isSelected) 1.25.dp else 0.75.dp,
            color = if (isSelected) MaterialTheme.colorScheme.error.copy(alpha = 0.75f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentDp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .testTag("a11y_vis_node_${node.refId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(accent)
            )
            if (hasChildren) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleCollapse)
                ) {
                    Icon(
                        imageVector = if (isCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.ExpandMore,
                        contentDescription = if (isCollapsed) "Expand branch" else "Collapse branch",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = node.refId,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                color = accent
            )
            Text(
                text = node.className,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.secondary
            )
            val label = node.text.ifBlank { node.contentDesc }.ifBlank {
                if (node.viewId.isNotBlank()) "#${node.viewId}" else ""
            }
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            val badge = when {
                node.editable -> "EDIT"
                node.clickable -> "CLICK"
                node.scrollable -> "SCROLL"
                else -> null
            }
            if (badge != null) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = badge,
                        fontFamily = MonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}
