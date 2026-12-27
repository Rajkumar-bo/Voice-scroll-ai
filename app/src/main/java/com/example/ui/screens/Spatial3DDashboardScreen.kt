package com.example.ui.screens

import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.data.AppStateRegistry
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TunnelConnectionMetrics
import com.example.data.TunnelStatus
import com.example.service.AccessibilityTelemetry
import com.example.service.FloatingHolographicHudService
import com.example.ui.components.Accessibility3DActionGrid
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.Emoji3DReactionDock
import com.example.ui.components.Floating3DServerStatusNode
import com.example.ui.components.Icon3DAnimated
import com.example.ui.components.McpCore3DOrb
import com.example.ui.components.Spatial3DImageGalleryCard
import com.example.ui.components.Stereoscopic3DDepthCard
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.Volumetric3DBarChart
import com.example.ui.components.Volumetric3DDonutChart
import com.example.ui.components.VolumetricBarMetric
import com.example.ui.components.entrance3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassChromeContainerColor
import com.example.update.HotSyncStatus
import com.example.update.LiveHotSyncSnapshot

/**
 * Fully 3D interactive command deck featuring:
 * - Animated floating 3D MCP server status satellite indicators & central tappable core orb
 * - Stereoscopic depth cards with adjustable dual-plane parallax intensity
 * - Rotating volumetric 3D bar & donut telemetry charts backed by real live metrics
 * - Adaptive 3D grid of extruded tactile Accessibility automation buttons
 * - Instant zero-install Live Hot-Sync status & trigger card
 */
@Composable
fun Spatial3DDashboardScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    tunnelMetrics: TunnelConnectionMetrics,
    accessibilityTelemetry: AccessibilityTelemetry,
    activeClientCount: Int,
    hotSyncSnapshot: LiveHotSyncSnapshot,
    onToggleServer: () -> Unit,
    onTriggerHotSync: () -> Unit,
    onScanLiveScreen: () -> Unit,
    onOpenVisualizer: () -> Unit,
    onTapCenter: () -> Unit,
    onScrollDown: () -> Unit,
    onScrollUp: () -> Unit,
    onTriggerBack: () -> Unit,
    onSwipeRight: () -> Unit,
    onPinchZoom: () -> Unit,
    onOpenInspector: () -> Unit,
    onClearTrails: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenPlaybookFlowchart: () -> Unit,
    onOpenUpdatesSection: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val isFloatingHudActive by AppStateRegistry.isFloatingHudActive.collectAsState()
    var stereoDepth by remember { mutableFloatStateOf(1.0f) }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    val tunnelLive = stats.tunnelStatus == TunnelStatus.CONNECTED || config.hasPublicHttpsUrl(stats.liveTunnelUrl)
    val syncOk = hotSyncSnapshot.status is HotSyncStatus.Synced
    val isSyncing = hotSyncSnapshot.status is HotSyncStatus.Syncing

    val barMetrics = remember(stats, tunnelMetrics, accessibilityTelemetry, primary, secondary, tertiary) {
        listOf(
            VolumetricBarMetric("Req", stats.totalRequests.toFloat(), stats.totalRequests.toString(), primary),
            VolumetricBarMetric("Tools", stats.totalToolCalls.toFloat(), stats.totalToolCalls.toString(), secondary),
            VolumetricBarMetric("Gest", accessibilityTelemetry.gesturesDispatched.toFloat(), accessibilityTelemetry.gesturesDispatched.toString(), tertiary),
            VolumetricBarMetric("PII", stats.totalPiiRedactions.toFloat(), stats.totalPiiRedactions.toString(), primary),
            VolumetricBarMetric("Nodes", accessibilityTelemetry.cachedNodeCount.toFloat(), accessibilityTelemetry.cachedNodeCount.toString(), secondary),
            VolumetricBarMetric("Reconn", tunnelMetrics.reconnectCount.toFloat(), tunnelMetrics.reconnectCount.toString(), tertiary)
        )
    }

    val donutSegments = remember(stats, accessibilityTelemetry, tunnelMetrics, primary, secondary, tertiary) {
        listOf(
            "MCP Calls" to (stats.totalToolCalls.toFloat() to primary),
            "Gestures" to (accessibilityTelemetry.gesturesDispatched.toFloat() to secondary),
            "Redactions" to (stats.totalPiiRedactions.toFloat() to tertiary),
            "Reconnects" to (tunnelMetrics.reconnectCount.toFloat() to Color(0xFFA78BFA))
        )
    }

    val totalActivity = stats.totalToolCalls + accessibilityTelemetry.gesturesDispatched + stats.totalPiiRedactions

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 3D Command Deck Header Bar
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp),
            color = glassChromeContainerColor(),
            border = glassBorderStroke(accent = primary)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("spatial_3d_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.spatial_3d_back_desc)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text3DAnimated(
                            text = stringResource(R.string.spatial_3d_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            depthColor = primary.copy(alpha = 0.65f),
                            highlightColor = secondary.copy(alpha = 0.42f),
                            layers = 3,
                            depthStepDp = 0.9.dp,
                            animateFloat = true
                        )
                        Emoji3DAnimated(
                            emoji = "🧊",
                            size = 24.dp,
                            fontSize = 13.sp,
                            accentColor = primary
                        )
                    }
                    Text(
                        text = stringResource(R.string.spatial_3d_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon3DAnimated(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    containerSize = 36.dp,
                    iconSize = 18.dp,
                    accentColor = if (stats.isRunning) secondary else primary,
                    secondaryColor = tertiary,
                    showOrbitRing = true,
                    active = stats.isRunning
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .testTag("spatial_3d_lazy_column"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Stereoscopic Depth Mode Selector
            item(key = "stereo_depth_controls") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DEPTH",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(
                        "Subtle" to 0.5f,
                        "3D Standard" to 1.0f,
                        "Stereo MAX" to 1.55f
                    ).forEach { (label, level) ->
                        val selected = stereoDepth == level
                        FilterChip(
                            selected = selected,
                            onClick = { stereoDepth = level },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("stereo_depth_chip_${label.lowercase().replace(' ', '_')}"),
                            label = { Text(label, fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            // 2. Hero Floating 3D MCP Server Status Indicators Stage
            item(key = "floating_3d_status_stage") {
                Stereoscopic3DDepthCard(
                    stereoDepth = stereoDepth,
                    primaryRim = if (stats.isRunning) secondary else primary,
                    secondaryRim = if (stats.isRunning) primary else tertiary,
                    modifier = Modifier.entrance3D(index = 0)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        (if (stats.isRunning) secondary else primary).copy(alpha = 0.14f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text3DAnimated(
                                text = "Floating 3D MCP Orbit",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                layers = 2,
                                depthStepDp = 0.8.dp
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background((if (stats.isRunning) secondary else tertiary).copy(alpha = 0.18f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (stats.isRunning) "SERVER LIVE" else "STANDBY",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (stats.isRunning) secondary else tertiary
                                )
                            }
                        }

                        // Central interactive 3D core orb flanked by orbiting 3D satellite status nodes
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Floating3DServerStatusNode(
                                label = "Tunnel",
                                valueText = tunnelMetrics.lastHandshakeLatencyMs?.let { "${it}ms" }
                                    ?: if (tunnelLive) "LIVE" else "IDLE",
                                active = tunnelLive,
                                accentColor = if (tunnelLive) secondary else primary,
                                phaseOffset = 0.2f
                            )

                            // Interactive center MCP core orb — tap to start/stop server
                            Box(
                                modifier = Modifier
                                    .size(126.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .press3D(pressScale = 0.92f)
                                    .clickable(onClick = onToggleServer)
                                    .testTag("spatial_3d_core_orb_toggle"),
                                contentAlignment = Alignment.Center
                            ) {
                                McpCore3DOrb(
                                    isLive = stats.isRunning,
                                    primaryColor = primary,
                                    secondaryColor = secondary,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Rounded.PowerSettingsNew,
                                        contentDescription = if (stats.isRunning) "Stop MCP Server" else "Start MCP Server",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = if (stats.isRunning) "ON" else "OFF",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }

                            Floating3DServerStatusNode(
                                label = "A11y",
                                valueText = if (accessibilityTelemetry.connected) "READY" else "OFF",
                                active = accessibilityTelemetry.connected,
                                accentColor = if (accessibilityTelemetry.connected) secondary else errorColor,
                                phaseOffset = 1.4f
                            )
                        }

                        // Secondary floating satellite row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Floating3DServerStatusNode(
                                label = "Clients",
                                valueText = activeClientCount.toString(),
                                active = activeClientCount > 0,
                                accentColor = primary,
                                phaseOffset = 2.1f
                            )
                            Floating3DServerStatusNode(
                                label = "Shield",
                                valueText = if (config.privacy.enabled) "ON" else "OFF",
                                active = config.privacy.enabled,
                                accentColor = if (config.privacy.enabled) secondary else tertiary,
                                phaseOffset = 3.0f
                            )
                            Floating3DServerStatusNode(
                                label = "Hot-Sync",
                                valueText = when {
                                    isSyncing -> "SYNC..."
                                    syncOk -> "ZERO-DL"
                                    else -> "READY"
                                },
                                active = syncOk || isSyncing,
                                accentColor = if (syncOk) secondary else primary,
                                phaseOffset = 3.9f
                            )
                        }
                    }
                }
            }

            // 2b. Interactive 3D Rendered Images Stage & 3D Emoji Dock
            item(key = "spatial_3d_image_gallery") {
                Spatial3DImageGalleryCard()
            }

            item(key = "spatial_3d_emoji_dock") {
                Emoji3DReactionDock(
                    title = "3D Spatial Emoji Controls",
                    onEmojiSelected = { selected ->
                        when (selected.id) {
                            "robot", "bolt" -> onOpenPlaybookFlowchart()
                            "rocket" -> onTriggerHotSync()
                            "spark" -> onOpenVisualizer()
                            "ports" -> onScanLiveScreen()
                            "tunnel" -> onOpenUpdatesSection()
                        }
                    }
                )
            }

            // 3. Rotating Volumetric Telemetry Bar Chart (360° draggable)
            item(key = "volumetric_3d_bar_chart") {
                Stereoscopic3DDepthCard(
                    stereoDepth = stereoDepth,
                    primaryRim = primary,
                    secondaryRim = secondary,
                    modifier = Modifier.entrance3D(index = 1)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text3DAnimated(
                                    text = "Volumetric Telemetry",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    layers = 2,
                                    depthStepDp = 0.8.dp
                                )
                                Text(
                                    text = "Drag chart horizontally or vertically to spin in 3D",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Emoji3DAnimated(
                                emoji = "📊",
                                size = 30.dp,
                                fontSize = 15.sp,
                                accentColor = primary
                            )
                        }

                        Volumetric3DBarChart(
                            metrics = barMetrics,
                            height = 205.dp
                        )
                    }
                }
            }

            // 4. Rotating Volumetric Donut + Zero-Install Live Hot-Sync Card
            item(key = "volumetric_donut_and_hotsync") {
                Stereoscopic3DDepthCard(
                    stereoDepth = stereoDepth,
                    primaryRim = secondary,
                    secondaryRim = tertiary,
                    modifier = Modifier.entrance3D(index = 2)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text3DAnimated(
                                    text = "Activity Sphere & Live Sync",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    layers = 2,
                                    depthStepDp = 0.8.dp
                                )
                                Text(
                                    text = "${stats.totalTokensSaved} tokens saved • Rev ${hotSyncSnapshot.appliedConfig.manifestRevision}",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon3DAnimated(
                                imageVector = if (syncOk) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                                contentDescription = null,
                                containerSize = 36.dp,
                                iconSize = 18.dp,
                                accentColor = if (syncOk) secondary else primary,
                                secondaryColor = tertiary,
                                showOrbitRing = isSyncing,
                                active = syncOk || isSyncing
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Volumetric3DDonutChart(
                                segments = donutSegments,
                                centerTitle = totalActivity.toString(),
                                centerSubtitle = "LIVE EVENTS",
                                size = 166.dp
                            )

                            Column(
                                modifier = Modifier.padding(start = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LegendMiniRow("MCP Calls", stats.totalToolCalls, primary)
                                LegendMiniRow("Gestures", accessibilityTelemetry.gesturesDispatched, secondary)
                                LegendMiniRow("Redactions", stats.totalPiiRedactions, tertiary)
                                LegendMiniRow("Reconnects", tunnelMetrics.reconnectCount, Color(0xFFA78BFA))
                            }
                        }

                        // Zero-install Live Hot-Sync status bar
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, secondary.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.hot_sync_card_badge),
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = secondary
                                    )
                                    Text(
                                        text = when (val s = hotSyncSnapshot.status) {
                                            HotSyncStatus.Syncing -> "Syncing live config manifest…"
                                            is HotSyncStatus.Synced -> "Synced ${s.config.remoteLatestTag} • no APK needed"
                                            is HotSyncStatus.NotConfigured -> "Link repo in Updates for auto-sync"
                                            is HotSyncStatus.Error -> s.message
                                            HotSyncStatus.Idle -> "Auto-updates configs & presets with zero download"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = onTriggerHotSync,
                                    enabled = !isSyncing,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("spatial_3d_hot_sync_now_btn"),
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    if (isSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sync", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            // 5. Extruded 3D Tactile Accessibility Automation Action Grid
            item(key = "accessibility_3d_action_grid_section") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Emoji3DAnimated(
                                emoji = "🎛️",
                                size = 30.dp,
                                fontSize = 15.sp,
                                accentColor = primary
                            )
                            Column {
                                Text3DAnimated(
                                    text = stringResource(R.string.a11y_3d_grid_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    layers = 2,
                                    depthStepDp = 0.8.dp
                                )
                                Text(
                                    text = stringResource(R.string.a11y_3d_grid_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Accessibility3DActionGrid(
                        accessibilityConnected = accessibilityTelemetry.connected,
                        cachedNodeCount = accessibilityTelemetry.cachedNodeCount,
                        gestureCount = accessibilityTelemetry.gesturesDispatched,
                        floatingHudActive = isFloatingHudActive,
                        onScanLiveScreen = onScanLiveScreen,
                        onOpenVisualizer = onOpenVisualizer,
                        onTapCenter = onTapCenter,
                        onScrollDown = onScrollDown,
                        onScrollUp = onScrollUp,
                        onTriggerBack = onTriggerBack,
                        onSwipeRight = onSwipeRight,
                        onPinchZoom = onPinchZoom,
                        onToggleFloatingHud = {
                            if (isFloatingHudActive) {
                                FloatingHolographicHudService.stop(context)
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                                FloatingHolographicHudService.requestOverlayPermission(context)
                            } else {
                                FloatingHolographicHudService.start(context)
                            }
                        },
                        onOpenInspector = onOpenInspector,
                        onClearTrails = onClearTrails,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings
                    )
                }
            }

            // 6. Quick Jump Actions Row
            item(key = "spatial_3d_quick_links") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onOpenPlaybookFlowchart,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("spatial_3d_open_playbooks"),
                        colors = ButtonDefaults.buttonColors(containerColor = primary)
                    ) {
                        Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("3D Playbooks", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenUpdatesSection,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("spatial_3d_open_updates")
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Live Updates", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun LegendMiniRow(
    label: String,
    count: Int,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = count.toString(),
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}
