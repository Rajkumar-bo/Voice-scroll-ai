package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PanToolAlt
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.SwipeRightAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import com.example.data.TouchFeedbackDefaults
import com.example.service.IndexedUiNode
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.service.AccessibilityTelemetry
import com.example.service.GestureFeedbackEngine
import com.example.service.GesturePoint
import com.example.service.GestureVisualEvent
import com.example.service.GestureVisualStatus
import com.example.service.GestureVisualType
import com.example.service.ScreenSnapshot
import com.example.ui.theme.MonoFontFamily
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val GESTURE_FADE_TAIL_MS = 2200L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreenPreviewCard(
    telemetry: AccessibilityTelemetry,
    snapshot: ScreenSnapshot?,
    gestureEvents: List<GestureVisualEvent>,
    gestureAudioEnabled: Boolean,
    gestureHapticsEnabled: Boolean,
    gestureHapticIntensity: Float = TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY,
    gestureClickFrequencyHz: Int = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ,
    screenGestureOverlayEnabled: Boolean = true,
    onToggleGestureAudio: (Boolean) -> Unit,
    onToggleGestureHaptics: (Boolean) -> Unit,
    onUpdateGestureHapticIntensity: (Float, Boolean) -> Unit = { _, _ -> },
    onUpdateGestureClickFrequencyHz: (Int, Boolean) -> Unit = { _, _ -> },
    onPreviewTouchFeedback: (GestureVisualType) -> Unit = {},
    onResetTouchFeedbackDefaults: () -> Unit = {},
    onToggleScreenOverlay: (Boolean) -> Unit = {},
    onScanScreen: () -> Unit,
    onPreviewTap: (normX: Float, normY: Float) -> Unit,
    onPreviewSwipe: (startNormX: Float, startNormY: Float, endNormX: Float, endNormY: Float) -> Unit,
    onPreviewPinch: (zoomIn: Boolean) -> Unit,
    onScrollLive: (String) -> Unit = {},
    onTriggerBack: () -> Unit = {},
    onTapLiveNode: (IndexedUiNode) -> Unit = {},
    onClearGestures: () -> Unit,
    onOpenInspector: () -> Unit,
    onOpenVisualizer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showOverlay by remember { mutableStateOf(true) }
    var showNodeBounds by remember { mutableStateOf(true) }
    var show3DPhoneReplica by remember { mutableStateOf(false) }
    var showFeedbackCustomizer by remember { mutableStateOf(false) }
    val latestEvent = gestureEvents.firstOrNull()
    val hasActiveGesture = gestureEvents.any {
        it.status == GestureVisualStatus.ACTIVE ||
            (System.currentTimeMillis() - it.startedAtMs) < (it.durationMs + GESTURE_FADE_TAIL_MS)
    }

    val accentColor = when {
        telemetry.connected -> MaterialTheme.colorScheme.primary
        hasActiveGesture -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.tertiary
    }

    Floating3DDepthCard(
        modifier = modifier
            .entrance3D(index = 2)
            .testTag("device_screen_preview_card"),
        accentColor = accentColor,
        borderColor = accentColor.copy(alpha = 0.48f),
        borderWidth = 1.25.dp,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.8f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SignalBeacon3D(
                    color = accentColor,
                    active = telemetry.connected || hasActiveGesture,
                    modifier = Modifier.size(30.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live Screen & Gesture Overlay",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (telemetry.connected) {
                            "On-screen visual gesture feedback active • Discrete screenshots only (no live video capture)"
                        } else {
                            "Visual gesture simulator active • Enable Accessibility for on-screen touch and overlay"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = if (telemetry.connected) "LIVE" else "PREVIEW",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }

            // Toggle chips row (Overlay, UI Bounds, Audio Clicks, Haptics)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = showOverlay,
                    onClick = { showOverlay = !showOverlay },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_gesture_overlay_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = if (showOverlay) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle gesture highlight overlay",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Overlay", style = MaterialTheme.typography.labelMedium) }
                )
                FilterChip(
                    selected = showNodeBounds,
                    onClick = { showNodeBounds = !showNodeBounds },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_node_bounds_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Layers,
                            contentDescription = "Toggle UI node bounds wireframe",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = if (snapshot != null) "Nodes (${snapshot.nodeCount})" else "UI Bounds",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
                FilterChip(
                    selected = gestureAudioEnabled,
                    onClick = { onToggleGestureAudio(!gestureAudioEnabled) },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_gesture_audio_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = if (gestureAudioEnabled) {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            contentDescription = "Toggle subtle gesture audio click effects",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Audio Click", style = MaterialTheme.typography.labelMedium) }
                )
                FilterChip(
                    selected = gestureHapticsEnabled,
                    onClick = { onToggleGestureHaptics(!gestureHapticsEnabled) },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_gesture_haptics_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = "Toggle gesture haptic feedback",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Haptics", style = MaterialTheme.typography.labelMedium) }
                )
                FilterChip(
                    selected = screenGestureOverlayEnabled,
                    onClick = { onToggleScreenOverlay(!screenGestureOverlayEnabled) },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_screen_overlay_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = if (screenGestureOverlayEnabled) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle live visual gestures on real phone screen",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Live On-Screen Overlay", style = MaterialTheme.typography.labelMedium) }
                )
                FilterChip(
                    selected = show3DPhoneReplica,
                    onClick = { show3DPhoneReplica = !show3DPhoneReplica },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_3d_phone_replica_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.PhoneAndroid,
                            contentDescription = "Toggle interactive 3D spatial phone replica",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("3D Phone Replica", style = MaterialTheme.typography.labelMedium) }
                )
                FilterChip(
                    selected = showFeedbackCustomizer,
                    onClick = { showFeedbackCustomizer = !showFeedbackCustomizer },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_feedback_customizer_chip"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Customize haptic intensity and click pitch",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = "${(gestureHapticIntensity * 100).toInt()}% • ${gestureClickFrequencyHz}Hz",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                )
            }

            AnimatedVisibility(visible = showFeedbackCustomizer) {
                TouchFeedbackCustomizerCard(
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

            // Centered 3D Device Screen Preview Canvas + Live Gesture Overlay
            if (show3DPhoneReplica) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .depthLayer3D(
                            elevationLevel = 2.4f,
                            castShadowColor = accentColor,
                            cornerRadius = 22.dp
                        )
                        .testTag("dashboard_3d_phone_canvas_container")
                ) {
                    Spatial3DPhoneMirrorCanvas(
                        telemetry = telemetry,
                        snapshot = snapshot,
                        gestureEvents = gestureEvents,
                        targetNodeRefId = snapshot?.nodes?.firstOrNull { it.clickable }?.refId,
                        activeThoughtText = latestEvent?.label,
                        autoOrbitEnabled = true,
                        depthExtrusionMultiplier = 1.6f,
                        gestureAudioEnabled = gestureAudioEnabled,
                        gestureHapticsEnabled = gestureHapticsEnabled,
                        onTapScreenNormalized = onPreviewTap,
                        onSwipeScreenNormalized = onPreviewSwipe,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                DeviceScreenPreviewCanvas(
                    telemetry = telemetry,
                    snapshot = snapshot,
                    gestureEvents = gestureEvents,
                    showGestureOverlay = showOverlay,
                    showNodeBounds = showNodeBounds,
                    gestureAudioEnabled = gestureAudioEnabled,
                    gestureHapticsEnabled = gestureHapticsEnabled,
                    onTapNormalized = onPreviewTap,
                    onSwipeNormalized = onPreviewSwipe,
                    modifier = Modifier
                        .widthIn(min = 148.dp, max = 186.dp)
                        .depthLayer3D(
                            elevationLevel = 2.1f,
                            castShadowColor = accentColor,
                            cornerRadius = 22.dp
                        )
                        .testTag("dashboard_device_screen_canvas")
                )

                // Right-hand real-time telemetry & quick test gestures
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .depthLayer3D(1.3f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GestureTelemetryTicker(
                        latestEvent = latestEvent,
                        totalDispatched = telemetry.gesturesDispatched,
                        snapshot = snapshot
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onPreviewTap(0.50f, 0.48f) },
                            modifier = Modifier
                                .press3D()
                                .testTag("preview_sim_tap_btn"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.TouchApp, contentDescription = "Simulate tap gesture", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Tap", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = { onPreviewSwipe(0.24f, 0.72f, 0.78f, 0.28f) },
                            modifier = Modifier
                                .press3D()
                                .testTag("preview_sim_swipe_btn"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.SwipeRightAlt, contentDescription = "Simulate swipe gesture", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Swipe", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = { onPreviewPinch(true) },
                            modifier = Modifier
                                .press3D()
                                .testTag("preview_sim_pinch_btn"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.OpenInFull, contentDescription = "Simulate pinch zoom gesture", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pinch", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onScanScreen,
                            modifier = Modifier
                                .weight(1f)
                                .press3D()
                                .testTag("preview_scan_screen_btn"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = "Scan live screen nodes", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenInspector,
                            modifier = Modifier
                                .weight(1f)
                                .press3D()
                                .testTag("preview_open_inspector_btn"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = "Open full screen inspector", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Inspect", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }

                    if (gestureEvents.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onClearGestures,
                            modifier = Modifier
                                .fillMaxWidth()
                                .press3D()
                                .testTag("preview_clear_gestures_btn"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear gesture trails", modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear Trails (${gestureEvents.size})", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

            // Live Screen Interaction Studio (Direct Zero-Vision UI Automation)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.4f)
                    .testTag("live_screen_interaction_studio")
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
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10B981))
                            )
                            Text(
                                text = "Live Screen Interaction Studio",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "⚡ 0 Credits • Direct UI Tree",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = Color(0xFF10B981),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Live Interactive Actions (Direct Tree Execution)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalButton(
                            onClick = { onScrollLive("down") },
                            modifier = Modifier.press3D().testTag("live_scroll_down_btn"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Scroll Down", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = { onScrollLive("up") },
                            modifier = Modifier.press3D().testTag("live_scroll_up_btn"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("↑ Scroll Up", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = onTriggerBack,
                            modifier = Modifier.press3D().testTag("live_back_btn"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Back", style = MaterialTheme.typography.labelSmall)
                        }
                        FilledTonalButton(
                            onClick = { onPreviewTap(0.5f, 0.45f) },
                            modifier = Modifier.press3D().testTag("live_tap_center_btn"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("Tap Center", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // Detected live elements to click
                    val actionableNodes = remember(snapshot) {
                        snapshot?.nodes
                            ?.filter { it.clickable || it.editable || it.text.isNotBlank() }
                            ?.take(8)
                            ?: emptyList()
                    }

                    if (actionableNodes.isNotEmpty()) {
                        Text(
                            text = "Live Interactive Elements (${actionableNodes.size} detected):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            actionableNodes.forEach { node ->
                                val label = node.text.ifBlank { node.contentDesc }.ifBlank { node.viewId.substringAfterLast('/') }.take(22)
                                FilterChip(
                                    selected = false,
                                    onClick = { onTapLiveNode(node) },
                                    label = {
                                        Text(
                                            text = "${node.refId}: $label",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily
                                        )
                                    },
                                    modifier = Modifier.press3D()
                                )
                            }
                        }
                    }

                    Text(
                        text = "⚡ Direct live UI tree interaction bypasses slow screenshot capturing (~2.8s) and high vision token costs. AI models directly inspect and act on live UI nodes in <40ms.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )

                    FilledTonalButton(
                        onClick = onOpenVisualizer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .press3D()
                            .testTag("dashboard_open_a11y_visualizer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountTree,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Open Live Node Hierarchy Visualizer")
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureTelemetryTicker(
    latestEvent: GestureVisualEvent?,
    totalDispatched: Int,
    snapshot: ScreenSnapshot?
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val error = MaterialTheme.colorScheme.error
    val statusColor = when (latestEvent?.status) {
        GestureVisualStatus.ACTIVE -> primary
        GestureVisualStatus.FAILED -> error
        GestureVisualStatus.COMPLETED -> secondary
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = latestEvent?.type?.name?.replace('_', ' ') ?: "IDLE MONITOR",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = latestEvent?.label ?: "Waiting for tap, swipe, drag, or pinch...",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append("Gestures: $totalDispatched")
                    if (snapshot != null) {
                        append(" • ${snapshot.screenWidth}x${snapshot.screenHeight}")
                    }
                    if (latestEvent != null && !latestEvent.isLiveInjection) {
                        append(" • SIM")
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Interactive 3D-styled device screen viewport with real-time animated gesture overlay.
 * Renders captured Accessibility UI node bounds + live shockwaves, swipe trajectories,
 * drag-and-drop anchors, pinch zoom vectors, and multi-touch paths directly over the screen.
 */
@Composable
fun DeviceScreenPreviewCanvas(
    telemetry: AccessibilityTelemetry,
    snapshot: ScreenSnapshot?,
    gestureEvents: List<GestureVisualEvent>,
    showGestureOverlay: Boolean = true,
    showNodeBounds: Boolean = true,
    selectedNodeRefId: String? = null,
    gestureAudioEnabled: Boolean = true,
    gestureHapticsEnabled: Boolean = true,
    onTapNormalized: ((Float, Float) -> Unit)? = null,
    onSwipeNormalized: ((Float, Float, Float, Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val screenW = remember(snapshot, telemetry, gestureEvents) {
        (snapshot?.screenWidth?.takeIf { it > 0 }
            ?: telemetry.screenWidth.takeIf { it > 0 }
            ?: gestureEvents.firstOrNull()?.screenWidth?.takeIf { it > 0 }
            ?: 1080).toFloat()
    }
    val screenH = remember(snapshot, telemetry, gestureEvents) {
        (snapshot?.screenHeight?.takeIf { it > 0 }
            ?: telemetry.screenHeight.takeIf { it > 0 }
            ?: gestureEvents.firstOrNull()?.screenHeight?.takeIf { it > 0 }
            ?: 2400).toFloat()
    }
    val deviceAspect = (screenW / screenH).coerceIn(0.42f, 0.72f)

    // Synthesize subtle tactile + acoustic feedback if a remote/external gesture arrives on mirror
    LaunchedEffect(gestureEvents.firstOrNull()?.id, gestureAudioEnabled, gestureHapticsEnabled) {
        val newest = gestureEvents.firstOrNull() ?: return@LaunchedEffect
        if (newest.status == GestureVisualStatus.ACTIVE) {
            GestureFeedbackEngine.playForVisualEventOnce(
                context = context,
                event = newest,
                audioEnabled = gestureAudioEnabled,
                hapticsEnabled = gestureHapticsEnabled
            )
        }
    }

    // Live interactive touch/drag particle trail & ripple field
    val particleField = remember { GestureParticleField(maxParticles = 96, maxRipples = 14) }
    val particleWake = particleField.wakeSignal

    // 60fps animation clock that runs ONLY while gestures or touch particles are alive (zero idle CPU)
    var frameNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(gestureEvents, showGestureOverlay, particleWake) {
        while (true) {
            val now = System.currentTimeMillis()
            frameNowMs = now
            particleField.pruneExpired(now)
            val anyGestureAlive = showGestureOverlay && gestureEvents.any { evt ->
                evt.status == GestureVisualStatus.ACTIVE ||
                    (now - evt.startedAtMs) < (evt.durationMs + GESTURE_FADE_TAIL_MS)
            }
            val anyParticleAlive = particleField.hasAlive(now)
            if (!anyGestureAlive && !anyParticleAlive) break
            withFrameNanos { }
        }
    }

    // Track user finger dragging directly on the preview canvas for instant tactile feedback
    var liveDragStart by remember { mutableStateOf<Offset?>(null) }
    var liveDragCurrent by remember { mutableStateOf<Offset?>(null) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val onSurface = MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = modifier.aspectRatio(deviceAspect),
        shape = RoundedCornerShape(22.dp),
        color = surfaceBg,
        border = BorderStroke(
            width = 1.6.dp,
            brush = Brush.linearGradient(
                listOf(
                    primaryColor.copy(alpha = 0.70f),
                    secondaryColor.copy(alpha = 0.40f),
                    tertiaryColor.copy(alpha = 0.55f)
                )
            )
        ),
        shadowElevation = 8.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            surfaceBg,
                            MaterialTheme.colorScheme.surfaceContainerLow
                        )
                    )
                )
                .semantics {
                    contentDescription = "Interactive device screen preview with real-time gesture overlay"
                }
                .pointerInput(
                    onTapNormalized,
                    onSwipeNormalized,
                    gestureAudioEnabled,
                    gestureHapticsEnabled,
                    primaryColor,
                    secondaryColor,
                    tertiaryColor
                ) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var lastPos = startPos
                        var prevPos = startPos
                        var isSwiping = false
                        liveDragStart = startPos
                        liveDragCurrent = startPos
                        GestureFeedbackEngine.playScreenMirrorTouchDown(
                            context = context,
                            audioEnabled = gestureAudioEnabled,
                            hapticsEnabled = gestureHapticsEnabled
                        )
                        particleField.emitSubtleRipple(
                            x = startPos.x,
                            y = startPos.y,
                            color = primaryColor,
                            maxRippleRadius = 46f,
                            perspectiveAspect = 0.86f
                        )
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastPos = change.position
                            val stepDx = lastPos.x - prevPos.x
                            val stepDy = lastPos.y - prevPos.y
                            liveDragCurrent = lastPos
                            val distSoFar = hypot(lastPos.x - startPos.x, lastPos.y - startPos.y)
                            if (distSoFar > slop) {
                                isSwiping = true
                                if (onSwipeNormalized != null) {
                                    change.consume()
                                }
                                if (hypot(stepDx, stepDy) > 2f) {
                                    particleField.emitTrailSparks(
                                        x = lastPos.x,
                                        y = lastPos.y,
                                        dx = stepDx,
                                        dy = stepDy,
                                        color = secondaryColor,
                                        secondaryColor = primaryColor,
                                        count = 3
                                    )
                                    GestureFeedbackEngine.playScreenMirrorDragTick(
                                        context = context,
                                        audioEnabled = gestureAudioEnabled,
                                        hapticsEnabled = gestureHapticsEnabled
                                    )
                                }
                            }
                            prevPos = lastPos
                            if (!change.pressed) break
                        }
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        val dx = lastPos.x - startPos.x
                        val dy = lastPos.y - startPos.y
                        val distPx = hypot(dx, dy)
                        val swipeThresholdPx = maxOf(slop * 1.4f, 18.dp.toPx())
                        if (isSwiping && distPx >= swipeThresholdPx) {
                            particleField.emitTapBurst(
                                x = lastPos.x,
                                y = lastPos.y,
                                color = secondaryColor,
                                secondaryColor = tertiaryColor,
                                maxRippleRadius = (minOf(w, h) * 0.20f).coerceIn(40f, 84f),
                                sparkCount = 12,
                                perspectiveAspect = 0.88f
                            )
                            if (onSwipeNormalized != null) {
                                onSwipeNormalized(
                                    (startPos.x / w).coerceIn(0.02f, 0.98f),
                                    (startPos.y / h).coerceIn(0.02f, 0.98f),
                                    (lastPos.x / w).coerceIn(0.02f, 0.98f),
                                    (lastPos.y / h).coerceIn(0.02f, 0.98f)
                                )
                            } else {
                                GestureFeedbackEngine.playGestureFeedback(
                                    context = context,
                                    type = GestureVisualType.SWIPE,
                                    audioEnabled = gestureAudioEnabled,
                                    hapticsEnabled = gestureHapticsEnabled
                                )
                            }
                        } else if (!isSwiping) {
                            particleField.emitTapBurst(
                                x = startPos.x,
                                y = startPos.y,
                                color = primaryColor,
                                secondaryColor = tertiaryColor,
                                maxRippleRadius = (minOf(w, h) * 0.24f).coerceIn(48f, 102f),
                                sparkCount = 18,
                                perspectiveAspect = 0.88f
                            )
                            if (onTapNormalized != null) {
                                onTapNormalized(
                                    (startPos.x / w).coerceIn(0.02f, 0.98f),
                                    (startPos.y / h).coerceIn(0.02f, 0.98f)
                                )
                            } else {
                                GestureFeedbackEngine.playGestureFeedback(
                                    context = context,
                                    type = GestureVisualType.TAP,
                                    audioEnabled = gestureAudioEnabled,
                                    hapticsEnabled = gestureHapticsEnabled
                                )
                            }
                        }
                        liveDragStart = null
                        liveDragCurrent = null
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cw = size.width
                val ch = size.height

                // 1. Subtle holographic coordinate grid
                val gridCols = 4
                val gridRows = 8
                for (c in 1 until gridCols) {
                    val gx = cw * (c.toFloat() / gridCols)
                    drawLine(
                        color = outlineColor.copy(alpha = 0.16f),
                        start = Offset(gx, 0f),
                        end = Offset(gx, ch),
                        strokeWidth = 0.8f
                    )
                }
                for (r in 1 until gridRows) {
                    val gy = ch * (r.toFloat() / gridRows)
                    drawLine(
                        color = outlineColor.copy(alpha = 0.16f),
                        start = Offset(0f, gy),
                        end = Offset(cw, gy),
                        strokeWidth = 0.8f
                    )
                }

                // 2. Device status bar & navigation pill cues
                drawRoundRect(
                    color = onSurface.copy(alpha = 0.22f),
                    topLeft = Offset(cw * 0.36f, ch * 0.015f),
                    size = Size(cw * 0.28f, (ch * 0.014f).coerceAtLeast(3f)),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = onSurface.copy(alpha = 0.20f),
                    topLeft = Offset(cw * 0.33f, ch * 0.972f),
                    size = Size(cw * 0.34f, (ch * 0.011f).coerceAtLeast(2.5f)),
                    cornerRadius = CornerRadius(6f, 6f)
                )

                // 3. Captured Accessibility UI Node Wireframes
                if (showNodeBounds && snapshot != null) {
                    val snapW = snapshot.screenWidth.coerceAtLeast(1).toFloat()
                    val snapH = snapshot.screenHeight.coerceAtLeast(1).toFloat()
                    for (node in snapshot.nodes) {
                        val b = node.bounds
                        val left = (b.left / snapW) * cw
                        val top = (b.top / snapH) * ch
                        val width = ((b.right - b.left) / snapW) * cw
                        val height = ((b.bottom - b.top) / snapH) * ch
                        if (width < 2f || height < 2f) continue

                        val isSelected = selectedNodeRefId != null && node.refId == selectedNodeRefId
                        val boxColor = when {
                            isSelected -> primaryColor
                            node.editable -> tertiaryColor
                            node.clickable -> secondaryColor
                            else -> outlineColor
                        }
                        val fillAlpha = when {
                            isSelected -> 0.24f
                            node.clickable || node.editable -> 0.09f
                            else -> 0.03f
                        }
                        val strokeAlpha = when {
                            isSelected -> 0.95f
                            node.clickable || node.editable -> 0.48f
                            else -> 0.22f
                        }
                        drawRoundRect(
                            color = boxColor.copy(alpha = fillAlpha),
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = CornerRadius(4f, 4f)
                        )
                        drawRoundRect(
                            color = boxColor.copy(alpha = strokeAlpha),
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = CornerRadius(4f, 4f),
                            style = Stroke(width = if (isSelected) 2.2f else 0.9f)
                        )
                    }
                }

                // 4. Interactive finger drag guide while user touches the preview
                val dStart = liveDragStart
                val dCurr = liveDragCurrent
                if (dStart != null && dCurr != null) {
                    drawLine(
                        color = primaryColor.copy(alpha = 0.72f),
                        start = dStart,
                        end = dCurr,
                        strokeWidth = 2.4f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.85f),
                        radius = 5.5f,
                        center = dCurr
                    )
                }

                // 5. Real-Time Animated Gesture Overlay
                if (showGestureOverlay) {
                    val now = frameNowMs
                    // Render oldest-to-newest so newest gesture sits vividly on top
                    gestureEvents.asReversed().forEach { evt ->
                        val elapsed = (now - evt.startedAtMs).coerceAtLeast(0L)
                        val activeWindow = evt.durationMs.coerceAtLeast(120L)
                        val totalLife = activeWindow + GESTURE_FADE_TAIL_MS
                        if (elapsed > totalLife && evt.status != GestureVisualStatus.ACTIVE) return@forEach

                        val motionProgress = (elapsed.toFloat() / activeWindow.toFloat()).coerceIn(0f, 1f)
                        val fadeProgress = if (elapsed <= activeWindow) {
                            1f
                        } else {
                            (1f - ((elapsed - activeWindow).toFloat() / GESTURE_FADE_TAIL_MS.toFloat())).coerceIn(0f, 1f)
                        }

                        val baseColor = when {
                            evt.status == GestureVisualStatus.FAILED -> errorColor
                            evt.type == GestureVisualType.SWIPE || evt.type == GestureVisualType.DRAG_DROP || evt.type == GestureVisualType.SCROLL -> secondaryColor
                            evt.type == GestureVisualType.PINCH_IN || evt.type == GestureVisualType.PINCH_OUT -> tertiaryColor
                            evt.type == GestureVisualType.LONG_PRESS -> tertiaryColor
                            else -> primaryColor
                        }

                        drawGestureVisualEvent(
                            event = evt,
                            motionProgress = motionProgress,
                            fadeAlpha = fadeProgress,
                            accentColor = baseColor,
                            highlightColor = onSurface
                        )
                    }
                }

                // 6. Live Interactive User Touch/Drag Glowing Particle Trails & Ripples
                drawInteractiveGestureField(
                    field = particleField,
                    nowMs = frameNowMs
                )
            }

            // Subtle corner hint when no nodes and no gestures yet
            if (snapshot == null && gestureEvents.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PanToolAlt,
                        contentDescription = null,
                        tint = primaryColor.copy(alpha = 0.55f),
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = "Tap or swipe\nhere",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawGestureVisualEvent(
    event: GestureVisualEvent,
    motionProgress: Float,
    fadeAlpha: Float,
    accentColor: Color,
    highlightColor: Color
) {
    val sw = event.screenWidth.coerceAtLeast(1).toFloat()
    val sh = event.screenHeight.coerceAtLeast(1).toFloat()
    fun mapPoint(pt: GesturePoint): Offset = Offset(
        x = (pt.x / sw).coerceIn(0f, 1f) * size.width,
        y = (pt.y / sh).coerceIn(0f, 1f) * size.height
    )

    val eventSeed = event.id.hashCode()
    when (event.type) {
        GestureVisualType.TAP,
        GestureVisualType.NODE_CLICK -> {
            val pt = event.strokes.firstOrNull()?.points?.firstOrNull() ?: return
            val center = mapPoint(pt)
            drawTapShockwave(
                center = center,
                progress = motionProgress,
                fadeAlpha = fadeAlpha,
                color = accentColor,
                coreColor = highlightColor,
                ringCount = 3,
                maxRadius = size.minDimension * 0.22f
            )
            draw2DGlowingParticleBurst(
                seed = eventSeed,
                center = center,
                progress = motionProgress,
                fadeAlpha = fadeAlpha,
                color = accentColor,
                coreColor = Color.White,
                maxRadius = size.minDimension * 0.22f,
                sparkCount = 14
            )
        }

        GestureVisualType.DOUBLE_TAP -> {
            val pt = event.strokes.firstOrNull()?.points?.firstOrNull() ?: return
            val center = mapPoint(pt)
            drawTapShockwave(
                center = center,
                progress = (motionProgress * 1.4f).coerceIn(0f, 1f),
                fadeAlpha = fadeAlpha,
                color = accentColor,
                coreColor = highlightColor,
                ringCount = 2,
                maxRadius = size.minDimension * 0.19f
            )
            val secondBeat = ((motionProgress - 0.30f) / 0.70f).coerceIn(0f, 1f)
            if (secondBeat > 0f) {
                drawTapShockwave(
                    center = center,
                    progress = secondBeat,
                    fadeAlpha = fadeAlpha,
                    color = accentColor,
                    coreColor = highlightColor,
                    ringCount = 3,
                    maxRadius = size.minDimension * 0.27f
                )
                draw2DGlowingParticleBurst(
                    seed = eventSeed + 23,
                    center = center,
                    progress = secondBeat,
                    fadeAlpha = fadeAlpha,
                    color = accentColor,
                    coreColor = Color.White,
                    maxRadius = size.minDimension * 0.27f,
                    sparkCount = 18
                )
            }
        }

        GestureVisualType.LONG_PRESS -> {
            val pt = event.strokes.firstOrNull()?.points?.firstOrNull() ?: return
            val center = mapPoint(pt)
            val radius = (size.minDimension * (0.11f + 0.08f * motionProgress)).coerceAtLeast(2f)
            val glowRadius = (radius * 1.6f).coerceAtLeast(2f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = (0.45f * fadeAlpha).coerceIn(0f, 1f)),
                        accentColor.copy(alpha = (0.06f * fadeAlpha).coerceIn(0f, 1f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = center
            )
            drawArc(
                color = accentColor.copy(alpha = 0.95f * fadeAlpha),
                startAngle = -90f,
                sweepAngle = 360f * motionProgress,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(width = 4.2f, cap = StrokeCap.Round)
            )
            drawCircle(
                color = highlightColor.copy(alpha = 0.9f * fadeAlpha),
                radius = 5.5f,
                center = center
            )
            draw2DGlowingParticleBurst(
                seed = eventSeed,
                center = center,
                progress = motionProgress,
                fadeAlpha = fadeAlpha,
                color = accentColor,
                coreColor = Color.White,
                maxRadius = size.minDimension * 0.24f,
                sparkCount = 12
            )
        }

        GestureVisualType.SWIPE,
        GestureVisualType.SCROLL,
        GestureVisualType.DRAG_DROP -> {
            val pts = event.strokes.firstOrNull()?.points ?: return
            if (pts.size < 2) return
            val start = mapPoint(pts.first())
            val end = mapPoint(pts.last())

            val holdFrac = if (event.type == GestureVisualType.DRAG_DROP && event.durationMs > 0L) {
                (event.holdDurationMs.toFloat() / event.durationMs.toFloat()).coerceIn(0.15f, 0.70f)
            } else {
                0f
            }

            if (holdFrac > 0f) {
                val holdProg = (motionProgress / holdFrac).coerceIn(0f, 1f)
                val r = size.minDimension * 0.10f
                drawArc(
                    color = accentColor.copy(alpha = 0.92f * fadeAlpha),
                    startAngle = -90f,
                    sweepAngle = 360f * holdProg,
                    useCenter = false,
                    topLeft = Offset(start.x - r, start.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )
            }

            val moveProg = if (holdFrac > 0f) {
                ((motionProgress - holdFrac) / (1f - holdFrac)).coerceIn(0f, 1f)
            } else {
                motionProgress
            }
            val head = Offset(
                x = start.x + (end.x - start.x) * moveProg,
                y = start.y + (end.y - start.y) * moveProg
            )
            drawAnimatedTrajectory(
                start = start,
                head = head,
                end = end,
                reachedEnd = moveProg >= 0.98f,
                fadeAlpha = fadeAlpha,
                color = accentColor,
                coreColor = highlightColor,
                sparkSeed = eventSeed
            )
        }

        GestureVisualType.PINCH_IN,
        GestureVisualType.PINCH_OUT -> {
            if (event.strokes.size < 2) return
            val heads = mutableListOf<Offset>()
            event.strokes.take(2).forEach { stroke ->
                val pts = stroke.points
                if (pts.size < 2) return@forEach
                val start = mapPoint(pts.first())
                val end = mapPoint(pts.last())
                val head = Offset(
                    x = start.x + (end.x - start.x) * motionProgress,
                    y = start.y + (end.y - start.y) * motionProgress
                )
                heads.add(head)
                drawAnimatedTrajectory(
                    start = start,
                    head = head,
                    end = end,
                    reachedEnd = motionProgress >= 0.98f,
                    fadeAlpha = fadeAlpha,
                    color = accentColor,
                    coreColor = highlightColor,
                    sparkSeed = eventSeed + heads.size * 37
                )
            }
            if (heads.size == 2) {
                val mid = Offset((heads[0].x + heads[1].x) / 2f, (heads[0].y + heads[1].y) / 2f)
                val halfSpan = hypot(heads[1].x - heads[0].x, heads[1].y - heads[0].y) / 2f
                drawCircle(
                    color = accentColor.copy(alpha = 0.32f * fadeAlpha),
                    radius = halfSpan.coerceAtLeast(8f),
                    center = mid,
                    style = Stroke(width = 1.6f)
                )
            }
        }

        GestureVisualType.MULTI_TOUCH -> {
            event.strokes.forEach { stroke ->
                val mapped = stroke.points.map(::mapPoint)
                if (mapped.isEmpty()) return@forEach
                if (mapped.size == 1) {
                    drawTapShockwave(
                        center = mapped.first(),
                        progress = motionProgress,
                        fadeAlpha = fadeAlpha,
                        color = accentColor,
                        coreColor = highlightColor,
                        ringCount = 2,
                        maxRadius = size.minDimension * 0.16f
                    )
                } else {
                    val path = Path().apply {
                        moveTo(mapped.first().x, mapped.first().y)
                        for (i in 1 until mapped.size) lineTo(mapped[i].x, mapped[i].y)
                    }
                    drawPath(
                        path = path,
                        color = accentColor.copy(alpha = 0.30f * fadeAlpha),
                        style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = path,
                        color = accentColor.copy(alpha = 0.90f * fadeAlpha),
                        style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    val segPos = motionProgress * (mapped.size - 1)
                    val segIdx = segPos.toInt().coerceIn(0, mapped.size - 2)
                    val localT = (segPos - segIdx).coerceIn(0f, 1f)
                    val head = Offset(
                        x = mapped[segIdx].x + (mapped[segIdx + 1].x - mapped[segIdx].x) * localT,
                        y = mapped[segIdx].y + (mapped[segIdx + 1].y - mapped[segIdx].y) * localT
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = 0.45f * fadeAlpha),
                        radius = 12f,
                        center = head
                    )
                    drawCircle(
                        color = highlightColor.copy(alpha = 0.95f * fadeAlpha),
                        radius = 5f,
                        center = head
                    )
                }
            }
        }

        GestureVisualType.BACK,
        GestureVisualType.NAVIGATION,
        GestureVisualType.TEXT_INPUT -> {
            val center = Offset(size.width * 0.5f, size.height * 0.12f)
            drawTapShockwave(
                center = center,
                progress = motionProgress,
                fadeAlpha = fadeAlpha,
                color = accentColor,
                coreColor = highlightColor,
                ringCount = 2,
                maxRadius = size.minDimension * 0.18f
            )
        }
    }
}

private fun DrawScope.drawTapShockwave(
    center: Offset,
    progress: Float,
    fadeAlpha: Float,
    color: Color,
    coreColor: Color,
    ringCount: Int,
    maxRadius: Float
) {
    if (size.width <= 1f || size.height <= 1f || maxRadius <= 1f) return
    val auraRadius = (maxRadius * 1.15f).coerceAtLeast(2f)
    // Glowing radial impact aura
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = (0.48f * fadeAlpha).coerceIn(0f, 1f)),
                color.copy(alpha = (0.10f * fadeAlpha).coerceIn(0f, 1f)),
                Color.Transparent
            ),
            center = center,
            radius = auraRadius
        ),
        radius = auraRadius,
        center = center
    )

    // Expanding concentric 3D ripple rings
    for (i in 0 until ringCount) {
        val delayFrac = i * 0.22f
        val ringProg = ((progress - delayFrac) / (1f - delayFrac).coerceAtLeast(0.2f)).coerceIn(0f, 1f)
        if (ringProg <= 0f) continue
        val eased = 1f - (1f - ringProg) * (1f - ringProg)
        val radius = 5f + maxRadius * eased
        val alpha = ((1f - ringProg * 0.65f) * fadeAlpha).coerceIn(0f, 1f)
        drawCircle(
            color = color.copy(alpha = alpha * 0.90f),
            radius = radius,
            center = center,
            style = Stroke(width = (3.4f - i * 0.7f).coerceAtLeast(1.2f))
        )
    }

    // Precision crosshair ticks
    val tickInner = 7f
    val tickOuter = 13f
    val tickAlpha = 0.80f * fadeAlpha
    drawLine(color.copy(alpha = tickAlpha), Offset(center.x - tickOuter, center.y), Offset(center.x - tickInner, center.y), 1.8f)
    drawLine(color.copy(alpha = tickAlpha), Offset(center.x + tickInner, center.y), Offset(center.x + tickOuter, center.y), 1.8f)
    drawLine(color.copy(alpha = tickAlpha), Offset(center.x, center.y - tickOuter), Offset(center.x, center.y - tickInner), 1.8f)
    drawLine(color.copy(alpha = tickAlpha), Offset(center.x, center.y + tickInner), Offset(center.x, center.y + tickOuter), 1.8f)

    // Crisp luminous core dot
    drawCircle(
        color = coreColor.copy(alpha = 0.95f * fadeAlpha),
        radius = 4.8f,
        center = center
    )
}

private fun DrawScope.drawAnimatedTrajectory(
    start: Offset,
    head: Offset,
    end: Offset,
    reachedEnd: Boolean,
    fadeAlpha: Float,
    color: Color,
    coreColor: Color,
    sparkSeed: Int = 7
) {
    // Faint destination guide line
    drawLine(
        color = color.copy(alpha = 0.16f * fadeAlpha),
        start = start,
        end = end,
        strokeWidth = 2f,
        cap = StrokeCap.Round
    )

    // Outer neon glow beam from start to traveling head
    drawLine(
        brush = Brush.linearGradient(
            colors = listOf(color.copy(alpha = 0.12f * fadeAlpha), color.copy(alpha = 0.55f * fadeAlpha)),
            start = start,
            end = head
        ),
        start = start,
        end = head,
        strokeWidth = 10f,
        cap = StrokeCap.Round
    )

    // Inner bright core laser beam
    drawLine(
        brush = Brush.linearGradient(
            colors = listOf(color.copy(alpha = 0.35f * fadeAlpha), coreColor.copy(alpha = 0.95f * fadeAlpha)),
            start = start,
            end = head
        ),
        start = start,
        end = head,
        strokeWidth = 3.2f,
        cap = StrokeCap.Round
    )

    // Glowing ember wake trailing behind the moving comet head
    draw2DGlowingTrailSparks(
        seed = sparkSeed,
        start = start,
        head = head,
        fadeAlpha = fadeAlpha,
        color = color,
        coreColor = Color.White,
        sparkCount = 14
    )

    // Start anchor ring
    drawCircle(
        color = color.copy(alpha = 0.72f * fadeAlpha),
        radius = 6f,
        center = start,
        style = Stroke(width = 2.2f)
    )

    // Directional arrowhead at traveling comet head
    val angle = atan2((head.y - start.y).toDouble(), (head.x - start.x).toDouble())
    if (hypot(head.x - start.x, head.y - start.y) > 8f) {
        val arrowLen = 11f
        val wingAngle = PI * 0.78
        val leftWing = Offset(
            x = head.x + (cos(angle + wingAngle) * arrowLen).toFloat(),
            y = head.y + (sin(angle + wingAngle) * arrowLen).toFloat()
        )
        val rightWing = Offset(
            x = head.x + (cos(angle - wingAngle) * arrowLen).toFloat(),
            y = head.y + (sin(angle - wingAngle) * arrowLen).toFloat()
        )
        drawLine(color.copy(alpha = 0.95f * fadeAlpha), head, leftWing, 2.6f, StrokeCap.Round)
        drawLine(color.copy(alpha = 0.95f * fadeAlpha), head, rightWing, 2.6f, StrokeCap.Round)
    }

    // Traveling comet orb
    drawCircle(
        color = color.copy(alpha = 0.42f * fadeAlpha),
        radius = 12f,
        center = head
    )
    drawCircle(
        color = coreColor.copy(alpha = 0.96f * fadeAlpha),
        radius = 5.2f,
        center = head
    )

    // Landing ring & burst once the swipe reaches its target
    if (reachedEnd) {
        drawCircle(
            color = color.copy(alpha = 0.65f * fadeAlpha),
            radius = 14f,
            center = end,
            style = Stroke(width = 2.2f)
        )
        draw2DGlowingParticleBurst(
            seed = sparkSeed + 19,
            center = end,
            progress = 0.72f,
            fadeAlpha = fadeAlpha * 0.85f,
            color = color,
            coreColor = Color.White,
            maxRadius = 28f,
            sparkCount = 8
        )
    }
}
