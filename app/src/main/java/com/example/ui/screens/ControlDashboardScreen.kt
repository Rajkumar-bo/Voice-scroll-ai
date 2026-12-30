package com.example.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.AuthMode
import com.example.data.AutonomousWorkflowRun
import com.example.data.DeviceDownloadEntry
import com.example.data.DeviceReadiness
import com.example.data.DownloadsRenderer3DConfig
import com.example.data.GestureMacro
import com.example.data.GestureMacroPlaybackState
import com.example.data.GestureMacroRunRecord
import com.example.data.GlassmorphismStyle
import com.example.data.MonitoredPortsLiveSummary
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthPendingApproval
import com.example.data.ReliabilitySanitizer
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TermuxBridgeStatus
import com.example.data.TermuxCommandHistoryItem
import com.example.data.TermuxPacketLog
import com.example.data.TelemetryLogCategory
import com.example.data.TokenOptimizationLevel
import com.example.data.TunnelConnectionMetrics
import com.example.data.TunnelMode
import com.example.data.TunnelStatus
import com.example.mcp.TunnelProbeState
import com.example.mcp.TurboRelayCandidate
import com.example.mcp.TurboTunnelState
import com.example.mcp.WebSocketPingState
import com.example.service.GestureVisualEvent
import com.example.service.GestureVisualType
import com.example.service.IndexedUiNode
import com.example.service.LocalPortMonitor
import com.example.service.ScreenSnapshot
import com.example.service.FloatingHolographicHudService
import com.example.service.McpServerService
import com.example.service.VoiceMacroUiState
import com.example.security.OAuthTokenLifecycleHelper
import com.example.shizuku.ShizukuBridgeState
import com.example.ui.components.Accessibility3DActionGrid
import com.example.ui.components.AutonomousWorkflowCard
import com.example.ui.components.DashboardMonitoredPortsCard
import com.example.ui.components.DeviceScreenPreviewCard
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.Emoji3DReactionDock
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.GestureMacroStudioCard
import com.example.ui.components.Hero3DMotionShowcaseCard
import com.example.ui.components.HyperOsWatchdogGuardCard
import com.example.ui.components.Icon3DAnimated
import com.example.ui.components.LiveTunnelStatusCard
import com.example.ui.components.MacroStatisticsDashboardCard
import com.example.ui.components.McpCore3DOrb
import com.example.ui.components.OAuthTokenCountdownCard
import com.example.ui.components.PhoneSearchAccessCard
import com.example.ui.components.PlaybookQuickLauncherCard
import com.example.ui.components.ShizukuAdbBridgeCard
import com.example.ui.components.StaticDomainSetupCard
import com.example.ui.components.TermuxShellBridgeCard
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.ThemeGlassSwitcherCard
import com.example.ui.components.VfsExplorerCard
import com.example.ui.components.WebSocketTurboDashboardWidget
import com.example.ui.components.depthLayer3D
import com.example.ui.components.entrance3D
import com.example.ui.components.floating3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import com.example.update.OtaDownloadState
import com.example.update.UpdateCheckState
import com.example.vfs.VfsEntry
import com.example.vfs.VfsTelemetryState
import java.io.File

@Composable
fun ControlDashboardScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    readiness: DeviceReadiness,
    pendingApprovals: List<OAuthPendingApproval>,
    isSignedIn: Boolean,
    isSigningIn: Boolean,
    userDisplayName: String,
    userEmail: String,
    cloudSyncError: String?,
    authError: String?,
    onDismissCloudError: () -> Unit,
    onDismissAuthError: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onToggleServer: () -> Unit,
    onToggleContinuousServer: (Boolean) -> Unit = {},
    onToggleStartOnBoot: (Boolean) -> Unit = {},
    onToggleContinuousAccessibility: (Boolean) -> Unit = {},
    onToggleLockServerUrl: (Boolean) -> Unit = {},
    onStartTunnel: () -> Unit,
    onSaveStaticDomain: (TunnelMode, String, String) -> Unit = { _, _, _ -> },
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onApproveOAuth: (String) -> Unit,
    onDenyOAuth: (String) -> Unit,
    onToggleReadOnly: (Boolean) -> Unit,
    onTogglePrivacy: (Boolean) -> Unit,
    onSelectTokenOptimization: (TokenOptimizationLevel) -> Unit,
    onOpenConnectTab: () -> Unit,
    accessibilityTelemetry: com.example.service.AccessibilityTelemetry,
    gestureVisualEvents: List<GestureVisualEvent>,
    latestScreenSnapshot: ScreenSnapshot?,
    onScanLiveScreen: () -> Unit,
    onPreviewTap: (Float, Float) -> Unit,
    onPreviewSwipe: (Float, Float, Float, Float) -> Unit,
    onPreviewPinch: (Boolean) -> Unit,
    onToggleGestureAudio: (Boolean) -> Unit,
    onToggleGestureHaptics: (Boolean) -> Unit,
    onUpdateGestureHapticIntensity: (Float, Boolean) -> Unit = { _, _ -> },
    onUpdateGestureClickFrequencyHz: (Int, Boolean) -> Unit = { _, _ -> },
    onPreviewTouchFeedback: (GestureVisualType) -> Unit = {},
    onResetTouchFeedbackDefaults: () -> Unit = {},
    onToggleScreenOverlay: (Boolean) -> Unit = {},
    onScrollLive: (String) -> Unit = {},
    onTriggerBack: () -> Unit = {},
    onTapLiveNode: (IndexedUiNode) -> Unit = {},
    onClearGestureTrails: () -> Unit,
    onOpenAccessibilityInspector: () -> Unit,
    onOpenAccessibilityVisualizer: () -> Unit = {},
    updateState: UpdateCheckState,
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onCheckForUpdates: () -> Unit,
    onOpenUpdatesSection: () -> Unit,
    onOpenUpdatePrompt: () -> Unit,
    onInstallDownloadedApk: (File) -> Unit = {},
    workflowRuns: List<AutonomousWorkflowRun>,
    workflowBackend: com.example.ai.AutonomousWorkflowEngine.WorkflowBackend,
    firebaseImportFeedback: String?,
    onLaunchAutonomousWorkflow: (goal: String, dryRun: Boolean) -> Unit,
    onCancelAutonomousWorkflow: (runId: String?) -> Unit,
    onClearFinishedWorkflows: () -> Unit,
    onImportGoogleServicesJson: (String) -> Unit,
    onDismissFirebaseImportFeedback: () -> Unit,
    vfsState: VfsTelemetryState,
    vfsCurrentPath: String,
    vfsEntries: List<VfsEntry>,
    vfsPreviewFile: Pair<String, String>?,
    vfsFeedback: String?,
    onRefreshVfs: () -> Unit,
    onSelectVfsPath: (String) -> Unit,
    onNavigateVfsUp: () -> Unit,
    onOpenVfsPreview: (String) -> Unit,
    onCloseVfsPreview: () -> Unit,
    onCreateVfsSnapshot: (String) -> Unit,
    onRestoreVfsSnapshot: (String) -> Unit,
    onDeleteVfsSnapshot: (String) -> Unit,
    onExportVfsZip: (String) -> Unit,
    onClearVfsScratch: () -> Unit,
    onDismissVfsFeedback: () -> Unit,
    deviceDownloads: List<DeviceDownloadEntry>,
    isScanningDownloads: Boolean,
    downloadsLastSyncedMs: Long,
    isPhoneSearching: Boolean,
    phoneSearchResult: String?,
    phoneFilePreviewTitle: String?,
    phoneFilePreviewContent: String?,
    isLoadingPhoneFilePreview: Boolean,
    onRefreshDeviceDownloads: () -> Unit,
    onPickPhoneFiles: () -> Unit,
    onPreviewDeviceDownload: (DeviceDownloadEntry) -> Unit,
    onClosePhoneFilePreview: () -> Unit,
    onRemoveDeviceDownload: (DeviceDownloadEntry) -> Unit,
    onMountPhoneFolder: () -> Unit,
    onRemovePhoneFolder: (String) -> Unit,
    onOpenSafGuide: () -> Unit,
    onRunPhoneSearch: (String, Boolean) -> Unit,
    onClearPhoneSearchResult: () -> Unit,
    onCommitDownloadsRenderer3D: (DownloadsRenderer3DConfig) -> Unit,
    onResetDownloadsRenderer3D: () -> Unit,
    termuxBridgeStatus: TermuxBridgeStatus,
    termuxPacketLogs: List<TermuxPacketLog>,
    termuxCommandHistory: List<TermuxCommandHistoryItem>,
    onToggleTermuxBridgeEnabled: (Boolean) -> Unit,
    onToggleTermuxAutoMonitor: (Boolean) -> Unit,
    onTestTermuxBridge: () -> Unit,
    onOpenTermuxApp: () -> Unit,
    onRegenerateTermuxToken: () -> Unit,
    onRunTermuxOrPhoneShell: (String) -> Unit,
    onClearTermuxOutput: () -> Unit,
    onClearTermuxPackets: () -> Unit,
    onRemoveTermuxHistoryItem: (String) -> Unit,
    onClearTermuxHistory: () -> Unit,
    shizukuState: ShizukuBridgeState = ShizukuBridgeState(),
    onRequestShizukuPermission: () -> Unit = {},
    onOpenShizukuApp: () -> Unit = {},
    onRefreshShizukuStatus: () -> Unit = {},
    onTestShizukuRebind: () -> Unit = {},
    onBoostPermissionsWithShizuku: () -> Unit = {},
    onRunShizukuQuickInspect: (String) -> Unit = {},
    onRunShizukuAdbShell: (String) -> Unit = {},
    onClearShizukuOutput: () -> Unit = {},
    gestureMacros: List<GestureMacro> = emptyList(),
    gestureMacroPlayback: GestureMacroPlaybackState = GestureMacroPlaybackState(),
    gestureMacroRunHistory: List<GestureMacroRunRecord> = emptyList(),
    voiceMacroState: VoiceMacroUiState = VoiceMacroUiState(),
    gestureMacroTransferFeedback: String? = null,
    onOpenGestureRecorder: () -> Unit = {},
    onPlayGestureMacro: (GestureMacro) -> Unit = {},
    onStopGesturePlayback: () -> Unit = {},
    onClearGestureRunHistory: () -> Unit = {},
    onToggleVoiceListening: () -> Unit = {},
    onToggleVoiceContinuous: (Boolean) -> Unit = {},
    onToggleVoiceConfirmation: (Boolean) -> Unit = {},
    onClearVoiceCommands: () -> Unit = {},
    onEditGestureTimeline: (GestureMacro) -> Unit = {},
    onExportGestureMacros: (List<GestureMacro>) -> Unit = {},
    onImportGestureMacrosJson: () -> Unit = {},
    onDismissMacroTransferFeedback: () -> Unit = {},
    onRunGestureMacroWithAgent: (GestureMacro) -> Unit = {},
    onDeleteGestureMacro: (GestureMacro) -> Unit = {},
    onUpdateMacroLatencyThresholds: (Boolean, Long, Long, Boolean, Boolean) -> Unit = { _, _, _, _, _ -> },
    onUpdateMacroRetrySettings: (Boolean, Int) -> Unit = { _, _ -> },
    onResetMacroLatencyThresholds: () -> Unit = {},
    wsPingState: WebSocketPingState = WebSocketPingState(),
    turboTunnelState: TurboTunnelState = TurboTunnelState(),
    tunnelMetrics: TunnelConnectionMetrics = TunnelConnectionMetrics(),
    tunnelProbeState: TunnelProbeState = TunnelProbeState(),
    onToggleWsMonitor: (Boolean) -> Unit = {},
    onPingWsNow: () -> Unit = {},
    onToggleTurboTunnel: () -> Unit = {},
    onRescanTurboRelays: (String?) -> Unit = {},
    onSelectTurboRelay: (TurboRelayCandidate) -> Unit = {},
    onPingTunnel: () -> Unit = {},
    onBurstPingTunnel: () -> Unit = {},
    onReconnectTunnel: () -> Unit = {},
    onOpenTelemetryLogs: (TelemetryLogCategory?) -> Unit = {},
    onOpenMacroRetryConfig: () -> Unit = {},
    onEnableKeylessClaude: () -> Unit = {},
    onOpenPlaybookFlowchart: () -> Unit = {},
    onOpenSpatial3DDashboard: () -> Unit = {},
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    onSelectGlassStyle: (GlassmorphismStyle) -> Unit = {},
    onResetThemeAndGlass: () -> Unit = {},
    authorizedClients: List<OAuthAuthorizedClient> = emptyList(),
    lastOAuthAutoRefreshAtMs: Long? = null,
    onToggleOAuthAutoRefresh: (Boolean) -> Unit = {},
    onSelectOAuthLeadMinutes: (Int) -> Unit = {},
    onRefreshOAuthSession: (String) -> Unit = {},
    onRotateOAuthSession: (String) -> Unit = {},
    onTriggerExpiringTokenPreview: () -> Unit = {},
    onOpenSecuritySessions: () -> Unit = {},
    monitoredPortsSummary: MonitoredPortsLiveSummary = MonitoredPortsLiveSummary(),
    onOpenSurvivalChecklist: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val endpoint = config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl)
    val universalUrl = config.universalConnectorUrl(stats.localIp, stats.liveTunnelUrl)
    val allCollapsibleKeys = remember {
        listOf(
            "static_domain_connector",
            "server_power_hero",
            "oauth_token_countdown",
            "live_tunnel_status",
            "shizuku_adb_bridge",
            "device_screen_preview",
            "gesture_macro_studio",
            "macro_statistics_dashboard",
            "accessibility_3d_grid",
            "playbook_flowcharts",
            "autonomous_workflows",
            "vfs_explorer",
            "phone_search_access",
            "termux_shell_bridge",
            "readiness_checklist",
            "quick_guardrails",
            "theme_glass_studio",
            "dashboard_app_update"
        )
    }
    var expandedKeysCsv by rememberSaveable {
        mutableStateOf("static_domain_connector,server_power_hero,live_tunnel_status,accessibility_3d_grid")
    }
    val expandedCardKeys = remember(expandedKeysCsv) {
        expandedKeysCsv.split(",").filter { it.isNotBlank() }.toSet()
    }
    val allExpanded = expandedCardKeys.size >= allCollapsibleKeys.size
    fun toggleCard(key: String) {
        val next = if (key in expandedCardKeys) {
            expandedCardKeys - key
        } else {
            expandedCardKeys + key
        }
        expandedKeysCsv = next.joinToString(",")
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PinnedHeroStatusBar(
            config = config,
            stats = stats,
            universalUrl = universalUrl,
            allExpanded = allExpanded,
            onCopyUrl = {
                copyText(context, "Universal MCP URL", universalUrl)
                val isLiveHttps = config.hasPublicHttpsUrl(stats.liveTunnelUrl)
                val toastRes = if (isLiveHttps) R.string.universal_mcp_copied_toast
                    else R.string.universal_mcp_copied_local_warning_toast
                Toast.makeText(
                    context,
                    context.getString(toastRes),
                    if (isLiveHttps) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
                ).show()
            },
            onToggleServer = onToggleServer,
            onToggleExpandAll = {
                expandedKeysCsv = if (allExpanded) "" else allCollapsibleKeys.joinToString(",")
            },
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 680.dp)
                .testTag("dashboard_lazy_column"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "hero_3d_motion_showcase") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Hero3DMotionShowcaseCard(
                        isServerLive = stats.isRunning,
                        onOpenPlaybook = onOpenPlaybookFlowchart,
                        onOpenVisualizer = onOpenAccessibilityVisualizer,
                        onOpenUpdates = onOpenUpdatesSection
                    )
                    Button(
                        onClick = onOpenSpatial3DDashboard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .press3D(pressScale = 0.96f)
                            .testTag("open_spatial_3d_dashboard_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Emoji3DAnimated(
                            emoji = "🧊",
                            size = 24.dp,
                            fontSize = 13.sp,
                            accentColor = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.spatial_3d_launch_btn),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            item(key = "emoji_3d_reaction_dock") {
                Emoji3DReactionDock(
                    onEmojiSelected = { selected ->
                        when (selected.id) {
                            "robot", "bolt" -> onOpenPlaybookFlowchart()
                            "shield" -> onOpenSecuritySessions()
                            "tunnel" -> onOpenConnectTab()
                            "ports" -> onOpenSurvivalChecklist()
                            "rocket" -> onOpenUpdatesSection()
                            "spatial" -> onOpenSpatial3DDashboard()
                            "spark" -> onOpenAccessibilityVisualizer()
                        }
                    }
                )
            }

            item(key = "account_status_bar") {
                AccountStatusBar(
                    isSignedIn = isSignedIn,
                    isSigningIn = isSigningIn,
                    displayName = userDisplayName,
                    email = userEmail,
                    cloudSyncError = cloudSyncError,
                    authError = authError,
                    onDismissCloudError = onDismissCloudError,
                    onDismissAuthError = onDismissAuthError,
                    onSignInWithGoogle = onSignInWithGoogle,
                    onSignOut = onSignOut
                )
            }

            item(key = "static_domain_connector") {
                val staticBase = config.normalizedCustomPublicBase()
                val hasLockedDomain = config.isStaticDomainMode() &&
                    staticBase.startsWith("https://") &&
                    !ServerConfig.isTemporaryTunnelDomain(staticBase)
                CollapsibleDashboardCard(
                    cardKey = "static_domain_connector",
                    title = "Static Domain & Keystore Token",
                    badgeText = if (hasLockedDomain) "LOCKED" else "SETUP",
                    badgeColor = if (hasLockedDomain) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    isExpanded = "static_domain_connector" in expandedCardKeys,
                    onToggle = { toggleCard("static_domain_connector") }
                ) {
                    StaticDomainSetupCard(
                        config = config,
                        stats = stats,
                        onSaveStaticDomain = onSaveStaticDomain,
                        testTagPrefix = "dashboard_static_domain"
                    )
                }
            }

            item(key = "server_power_hero") {
                CollapsibleDashboardCard(
                    cardKey = "server_power_hero",
                    title = "MCP Server & Universal URL",
                    badgeText = if (stats.isRunning) "ONLINE" else "STANDBY",
                    badgeColor = if (stats.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    isExpanded = "server_power_hero" in expandedCardKeys,
                    onToggle = { toggleCard("server_power_hero") }
                ) {
                    ServerPowerHeroCard(
                        config = config,
                        stats = stats,
                        endpoint = endpoint,
                        accessibilityEnabled = readiness.accessibilityEnabled,
                        batteryOptimizationIgnored = readiness.batteryOptimizationIgnored,
                        onToggleServer = onToggleServer,
                        onToggleContinuousServer = onToggleContinuousServer,
                        onToggleStartOnBoot = onToggleStartOnBoot,
                        onToggleContinuousAccessibility = onToggleContinuousAccessibility,
                        onToggleLockServerUrl = onToggleLockServerUrl,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onStartTunnel = onStartTunnel,
                        onCopyEndpoint = { copyText(context, "Universal MCP URL", universalUrl) },
                        onCopyBearerToken = { copyText(context, "Bearer Token", config.bearerToken) },
                        onCopyAuthenticatedUrl = {
                            val authUrl = if (config.authMode == AuthMode.OPEN_LAN) universalUrl else "$universalUrl?token=${config.bearerToken}"
                            copyText(context, "Authenticated MCP URL", authUrl)
                        },
                        onEnableKeylessClaude = onEnableKeylessClaude,
                        onOpenConnectTab = onOpenConnectTab
                    )
                }
            }

            item(key = "oauth_pending_approvals") {
                AnimatedVisibility(
                    visible = pendingApprovals.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        pendingApprovals.forEach { approval ->
                            OAuthApprovalBanner(
                                approval = approval,
                                onApprove = { onApproveOAuth(approval.requestId) },
                                onDeny = { onDenyOAuth(approval.requestId) }
                            )
                        }
                    }
                }
            }

            item(key = "metrics_strip") {
                MetricsStrip(stats = stats, config = config)
            }

            item(key = "live_monitored_ports_pill") {
                DashboardMonitoredPortsCard(
                    monitoredPortsSummary = monitoredPortsSummary,
                    onOpenSurvivalChecklist = onOpenSurvivalChecklist
                )
            }

            item(key = "hyperos_watchdog_guard") {
                HyperOsWatchdogGuardCard(
                    isServerRunning = stats.isRunning,
                    watchedPort = config.port,
                    watchdog = stats.watchdog,
                    serverLastError = stats.lastError,
                    onRunHealthCheck = { McpServerService.runHealthSelfCheck(context) }
                )
            }

            item(key = "oauth_token_countdown") {
                val trackedSession = remember(authorizedClients) {
                    OAuthTokenLifecycleHelper.selectTrackedSession(authorizedClients)
                }
                val countdownBadge = when {
                    trackedSession != null -> {
                        val rem = (trackedSession.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
                        OAuthTokenLifecycleHelper.formatDetailedCountdown(rem)
                    }
                    config.oauthSecurity.autoRotateExpiringTokens -> "AUTO ON"
                    else -> "MANUAL"
                }
                val badgeColor = when {
                    trackedSession != null -> MaterialTheme.colorScheme.secondary
                    config.oauthSecurity.autoRotateExpiringTokens -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                CollapsibleDashboardCard(
                    cardKey = "oauth_token_countdown",
                    title = stringResource(R.string.oauth_countdown_title),
                    badgeText = countdownBadge,
                    badgeColor = badgeColor,
                    isExpanded = "oauth_token_countdown" in expandedCardKeys,
                    onToggle = { toggleCard("oauth_token_countdown") }
                ) {
                    OAuthTokenCountdownCard(
                        activeSessions = authorizedClients,
                        policy = config.oauthSecurity,
                        onToggleAutoRefresh = onToggleOAuthAutoRefresh,
                        onSelectLeadMinutes = onSelectOAuthLeadMinutes,
                        onRefreshSession = onRefreshOAuthSession,
                        onRotateSession = onRotateOAuthSession,
                        onTriggerDemoExpiry = onTriggerExpiringTokenPreview,
                        onOpenSecuritySessions = onOpenSecuritySessions,
                        lastAutoRefreshAtMs = lastOAuthAutoRefreshAtMs
                    )
                }
            }

            item(key = "live_tunnel_status") {
                val rttLabel = tunnelProbeState.lastLatencyMs?.let { "${it}ms" } ?: stats.tunnelStatus.label
                CollapsibleDashboardCard(
                    cardKey = "live_tunnel_status",
                    title = "HTTPS Tunnel & TLS Inspector",
                    badgeText = rttLabel,
                    badgeColor = if (config.hasPublicHttpsUrl(stats.liveTunnelUrl)) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    isExpanded = "live_tunnel_status" in expandedCardKeys,
                    onToggle = { toggleCard("live_tunnel_status") }
                ) {
                    LiveTunnelStatusCard(
                        config = config,
                        stats = stats,
                        tunnelMetrics = tunnelMetrics,
                        probeState = tunnelProbeState,
                        onPingTunnel = onPingTunnel,
                        onBurstPingTunnel = onBurstPingTunnel,
                        onReconnectTunnel = onReconnectTunnel,
                        onOpenTelemetryLogs = { onOpenTelemetryLogs(TelemetryLogCategory.WS_RECONNECT) }
                    )
                }
            }

            item(key = "shizuku_adb_bridge") {
                val shizukuBadge = when {
                    shizukuState.isReadyForAdb -> "ADB LIVE"
                    shizukuState.isBinderAlive -> "AUTHORIZE"
                    shizukuState.isShizukuInstalled -> "STOPPED"
                    else -> "MISSING"
                }
                CollapsibleDashboardCard(
                    cardKey = "shizuku_adb_bridge",
                    title = "Shizuku ADB Bridge",
                    badgeText = shizukuBadge,
                    badgeColor = if (shizukuState.isReadyForAdb) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                    isExpanded = "shizuku_adb_bridge" in expandedCardKeys,
                    onToggle = { toggleCard("shizuku_adb_bridge") }
                ) {
                    ShizukuAdbBridgeCard(
                        shizukuState = shizukuState,
                        readOnlyMode = config.readOnlyMode,
                        onRequestPermission = onRequestShizukuPermission,
                        onOpenShizukuApp = onOpenShizukuApp,
                        onRefreshStatus = onRefreshShizukuStatus,
                        onTestRebind = onTestShizukuRebind,
                        onBoostPermissions = onBoostPermissionsWithShizuku,
                        onQuickInspect = onRunShizukuQuickInspect,
                        onRunShellCommand = onRunShizukuAdbShell,
                        onClearOutput = onClearShizukuOutput
                    )
                }
            }

            item(key = "device_screen_preview") {
                CollapsibleDashboardCard(
                    cardKey = "device_screen_preview",
                    title = "Live Screen Preview & Inspector",
                    badgeText = if (readiness.accessibilityEnabled) "A11Y ON" else "A11Y OFF",
                    badgeColor = if (readiness.accessibilityEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    isExpanded = "device_screen_preview" in expandedCardKeys,
                    onToggle = { toggleCard("device_screen_preview") }
                ) {
                    DeviceScreenPreviewCard(
                        telemetry = accessibilityTelemetry,
                        snapshot = latestScreenSnapshot,
                        gestureEvents = gestureVisualEvents,
                        gestureAudioEnabled = config.gestureAudioEnabled,
                        gestureHapticsEnabled = config.gestureHapticsEnabled,
                        gestureHapticIntensity = config.gestureHapticIntensity,
                        gestureClickFrequencyHz = config.gestureClickFrequencyHz,
                        screenGestureOverlayEnabled = config.screenGestureOverlayEnabled,
                        onToggleGestureAudio = onToggleGestureAudio,
                        onToggleGestureHaptics = onToggleGestureHaptics,
                        onUpdateGestureHapticIntensity = onUpdateGestureHapticIntensity,
                        onUpdateGestureClickFrequencyHz = onUpdateGestureClickFrequencyHz,
                        onPreviewTouchFeedback = onPreviewTouchFeedback,
                        onResetTouchFeedbackDefaults = onResetTouchFeedbackDefaults,
                        onToggleScreenOverlay = onToggleScreenOverlay,
                        onScanScreen = onScanLiveScreen,
                        onPreviewTap = onPreviewTap,
                        onPreviewSwipe = onPreviewSwipe,
                        onPreviewPinch = onPreviewPinch,
                        onScrollLive = onScrollLive,
                        onTriggerBack = onTriggerBack,
                        onTapLiveNode = onTapLiveNode,
                        onClearGestures = onClearGestureTrails,
                        onOpenInspector = onOpenAccessibilityInspector,
                        onOpenVisualizer = onOpenAccessibilityVisualizer
                    )
                }
            }

            item(key = "gesture_macro_studio") {
                CollapsibleDashboardCard(
                    cardKey = "gesture_macro_studio",
                    title = "Gesture Macro Studio",
                    badgeText = "${gestureMacros.size} macros",
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "gesture_macro_studio" in expandedCardKeys,
                    onToggle = { toggleCard("gesture_macro_studio") }
                ) {
                    GestureMacroStudioCard(
                        macros = gestureMacros,
                        playbackState = gestureMacroPlayback,
                        runHistory = gestureMacroRunHistory,
                        voiceState = voiceMacroState,
                        transferFeedback = gestureMacroTransferFeedback,
                        readOnlyMode = config.readOnlyMode,
                        autoRetryOnSpike = config.autoRetryFailedMacrosOnLatencySpike,
                        maxRetries = config.macroMaxLatencyRetries,
                        backoffStrategy = config.macroBackoffStrategy,
                        initialBackoffMs = config.macroInitialBackoffMs,
                        wsPingThresholdMs = config.wsPingWarningThresholdMs,
                        macroLatencyWarnMs = config.macroLatencyWarningMs,
                        onOpenRecorder = onOpenGestureRecorder,
                        onPlayMacro = onPlayGestureMacro,
                        onStopPlayback = onStopGesturePlayback,
                        onClearRunHistory = onClearGestureRunHistory,
                        onToggleVoiceListening = onToggleVoiceListening,
                        onToggleVoiceContinuous = onToggleVoiceContinuous,
                        onToggleVoiceConfirmation = onToggleVoiceConfirmation,
                        onClearVoiceCommands = onClearVoiceCommands,
                        onUpdateRetrySettings = onUpdateMacroRetrySettings,
                        onOpenRetryConfig = onOpenMacroRetryConfig,
                        onEditTimeline = onEditGestureTimeline,
                        onExportMacros = onExportGestureMacros,
                        onImportMacrosJson = onImportGestureMacrosJson,
                        onDismissTransferFeedback = onDismissMacroTransferFeedback,
                        onRunMacroWithAgent = onRunGestureMacroWithAgent,
                        onDeleteMacro = onDeleteGestureMacro
                    )
                }
            }

            item(key = "macro_statistics_dashboard") {
                CollapsibleDashboardCard(
                    cardKey = "macro_statistics_dashboard",
                    title = "Macro Latency & Run Analytics",
                    badgeText = "${gestureMacroRunHistory.size} runs",
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "macro_statistics_dashboard" in expandedCardKeys,
                    onToggle = { toggleCard("macro_statistics_dashboard") }
                ) {
                    MacroStatisticsDashboardCard(
                        runHistory = gestureMacroRunHistory,
                        onClearHistory = onClearGestureRunHistory,
                        latencyWarningEnabled = config.macroLatencyWarningEnabled,
                        latencyWarningMs = config.macroLatencyWarningMs,
                        latencyCriticalMs = config.macroLatencyCriticalMs,
                        latencyAudioAlertEnabled = config.macroLatencyAudioAlertEnabled,
                        latencyVibrationAlertEnabled = config.macroLatencyVibrationAlertEnabled,
                        autoRetryOnSpike = config.autoRetryFailedMacrosOnLatencySpike,
                        maxRetries = config.macroMaxLatencyRetries,
                        onUpdateLatencyThresholds = onUpdateMacroLatencyThresholds,
                        onUpdateRetrySettings = onUpdateMacroRetrySettings,
                        onOpenRetryConfig = onOpenMacroRetryConfig,
                        onResetLatencyThresholds = onResetMacroLatencyThresholds,
                        onOpenLogs = onOpenTelemetryLogs
                    )
                }
            }

            item(key = "accessibility_3d_grid") {
                CollapsibleDashboardCard(
                    cardKey = "accessibility_3d_grid",
                    title = stringResource(R.string.a11y_3d_grid_title),
                    badgeText = if (accessibilityTelemetry.connected) "3D READY" else "OFFLINE",
                    badgeColor = if (accessibilityTelemetry.connected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    isExpanded = "accessibility_3d_grid" in expandedCardKeys,
                    onToggle = { toggleCard("accessibility_3d_grid") }
                ) {
                    val isHudLive = com.example.data.AppStateRegistry.isFloatingHudActive.value
                    Accessibility3DActionGrid(
                        accessibilityConnected = accessibilityTelemetry.connected,
                        cachedNodeCount = accessibilityTelemetry.cachedNodeCount,
                        gestureCount = accessibilityTelemetry.gesturesDispatched,
                        floatingHudActive = isHudLive,
                        onScanLiveScreen = onScanLiveScreen,
                        onOpenVisualizer = onOpenAccessibilityVisualizer,
                        onTapCenter = { onPreviewTap(0.5f, 0.5f) },
                        onScrollDown = { onScrollLive("down") },
                        onScrollUp = { onScrollLive("up") },
                        onTriggerBack = onTriggerBack,
                        onSwipeRight = { onPreviewSwipe(0.18f, 0.5f, 0.82f, 0.5f) },
                        onPinchZoom = { onPreviewPinch(true) },
                        onToggleFloatingHud = {
                            if (isHudLive) {
                                FloatingHolographicHudService.stop(context)
                            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                                !android.provider.Settings.canDrawOverlays(context)
                            ) {
                                FloatingHolographicHudService.requestOverlayPermission(context)
                            } else {
                                FloatingHolographicHudService.start(context)
                            }
                        },
                        onOpenInspector = onOpenAccessibilityInspector,
                        onClearTrails = onClearGestureTrails,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            item(key = "playbook_flowcharts") {
                CollapsibleDashboardCard(
                    cardKey = "playbook_flowcharts",
                    title = "3D Flowchart Playbooks & Floating HUD",
                    badgeText = "3D Runner",
                    badgeColor = MaterialTheme.colorScheme.secondary,
                    isExpanded = "playbook_flowcharts" in expandedCardKeys,
                    onToggle = { toggleCard("playbook_flowcharts") }
                ) {
                    PlaybookQuickLauncherCard(
                        onOpenFlowchart = onOpenPlaybookFlowchart
                    )
                }
            }

            item(key = "autonomous_workflows") {
                CollapsibleDashboardCard(
                    cardKey = "autonomous_workflows",
                    title = "Autonomous AI Workflows",
                    badgeText = "${workflowRuns.size} tasks",
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "autonomous_workflows" in expandedCardKeys,
                    onToggle = { toggleCard("autonomous_workflows") }
                ) {
                    AutonomousWorkflowCard(
                        workflowRuns = workflowRuns,
                        readOnlyMode = config.readOnlyMode,
                        workflowBackend = workflowBackend,
                        firebaseImportFeedback = firebaseImportFeedback,
                        onLaunchWorkflow = onLaunchAutonomousWorkflow,
                        onCancelWorkflow = onCancelAutonomousWorkflow,
                        onClearFinished = onClearFinishedWorkflows,
                        onImportGoogleServicesJson = onImportGoogleServicesJson,
                        onDismissFirebaseFeedback = onDismissFirebaseImportFeedback,
                        onOpenAiKeys = onOpenConnectTab
                    )
                }
            }

            item(key = "vfs_explorer") {
                CollapsibleDashboardCard(
                    cardKey = "vfs_explorer",
                    title = "Virtual Filesystem Explorer",
                    badgeText = vfsCurrentPath.ifBlank { "/" },
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "vfs_explorer" in expandedCardKeys,
                    onToggle = { toggleCard("vfs_explorer") }
                ) {
                    VfsExplorerCard(
                        vfsState = vfsState,
                        currentPath = vfsCurrentPath,
                        entries = vfsEntries,
                        previewFile = vfsPreviewFile,
                        feedbackMessage = vfsFeedback,
                        onRefresh = onRefreshVfs,
                        onSelectPath = onSelectVfsPath,
                        onNavigateUp = onNavigateVfsUp,
                        onOpenFilePreview = onOpenVfsPreview,
                        onCloseFilePreview = onCloseVfsPreview,
                        onCreateSnapshot = onCreateVfsSnapshot,
                        onRestoreSnapshot = onRestoreVfsSnapshot,
                        onDeleteSnapshot = onDeleteVfsSnapshot,
                        onExportZip = onExportVfsZip,
                        onClearScratch = onClearVfsScratch,
                        onDismissFeedback = onDismissVfsFeedback
                    )
                }
            }

            item(key = "phone_search_access") {
                CollapsibleDashboardCard(
                    cardKey = "phone_search_access",
                    title = "Phone Files & Downloads Bridge",
                    badgeText = "${deviceDownloads.size} files",
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "phone_search_access" in expandedCardKeys,
                    onToggle = { toggleCard("phone_search_access") }
                ) {
                    PhoneSearchAccessCard(
                        deviceDownloads = deviceDownloads,
                        mountedFolders = config.mountedPhoneFolders,
                        isScanningDownloads = isScanningDownloads,
                        downloadsLastSyncedMs = downloadsLastSyncedMs,
                        isSearching = isPhoneSearching,
                        searchResultText = phoneSearchResult,
                        previewFileTitle = phoneFilePreviewTitle,
                        previewFileContent = phoneFilePreviewContent,
                        isLoadingPreview = isLoadingPhoneFilePreview,
                        rendererConfig = config.downloadsRenderer3D,
                        onRefreshDownloads = onRefreshDeviceDownloads,
                        onPickPhoneFiles = onPickPhoneFiles,
                        onPreviewDownload = onPreviewDeviceDownload,
                        onCloseFilePreview = onClosePhoneFilePreview,
                        onRemoveDownload = onRemoveDeviceDownload,
                        onMountPhoneFolder = onMountPhoneFolder,
                        onRemovePhoneFolder = onRemovePhoneFolder,
                        onOpenSafGuide = onOpenSafGuide,
                        onRunPhoneSearch = onRunPhoneSearch,
                        onClearSearchResult = onClearPhoneSearchResult,
                        onCommitRendererConfig = onCommitDownloadsRenderer3D,
                        onResetRendererConfig = onResetDownloadsRenderer3D
                    )
                }
            }

            item(key = "termux_shell_bridge") {
                CollapsibleDashboardCard(
                    cardKey = "termux_shell_bridge",
                    title = "Termux & Shell Bridge",
                    badgeText = termuxBridgeStatus.linkState.name,
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "termux_shell_bridge" in expandedCardKeys,
                    onToggle = { toggleCard("termux_shell_bridge") }
                ) {
                    TermuxShellBridgeCard(
                        bridgeConfig = config.termuxBridge,
                        bridgeStatus = termuxBridgeStatus,
                        packetLogs = termuxPacketLogs,
                        commandHistory = termuxCommandHistory,
                        readOnlyMode = config.readOnlyMode,
                        onToggleEnabled = onToggleTermuxBridgeEnabled,
                        onToggleAutoMonitor = onToggleTermuxAutoMonitor,
                        onTestConnection = onTestTermuxBridge,
                        onOpenTermux = onOpenTermuxApp,
                        onRegenerateToken = onRegenerateTermuxToken,
                        onRunShellCommand = onRunTermuxOrPhoneShell,
                        onClearOutput = onClearTermuxOutput,
                        onClearPackets = onClearTermuxPackets,
                        onRemoveHistoryItem = onRemoveTermuxHistoryItem,
                        onClearHistory = onClearTermuxHistory
                    )
                }
            }

            item(key = "readiness_checklist") {
                val readyCount = listOf(
                    readiness.accessibilityEnabled,
                    readiness.notificationListenerEnabled,
                    readiness.batteryOptimizationIgnored,
                    readiness.postNotificationsGranted
                ).count { it }
                CollapsibleDashboardCard(
                    cardKey = "readiness_checklist",
                    title = "Device Readiness Checklist",
                    badgeText = "$readyCount/4 ready",
                    badgeColor = if (readyCount == 4) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                    isExpanded = "readiness_checklist" in expandedCardKeys,
                    onToggle = { toggleCard("readiness_checklist") }
                ) {
                    ReadinessChecklistCard(
                        readiness = readiness,
                        accessibilityTelemetry = accessibilityTelemetry,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onOpenAccessibilityInspector = onOpenAccessibilityInspector,
                        onOpenNotificationSettings = onOpenNotificationSettings,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onRequestPostNotifications = onRequestPostNotifications
                    )
                }
            }

            item(key = "quick_guardrails") {
                CollapsibleDashboardCard(
                    cardKey = "quick_guardrails",
                    title = "Quick Guardrails & Privacy",
                    badgeText = if (config.readOnlyMode) "READ-ONLY" else "FULL",
                    badgeColor = if (config.readOnlyMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                    isExpanded = "quick_guardrails" in expandedCardKeys,
                    onToggle = { toggleCard("quick_guardrails") }
                ) {
                    QuickGuardrailsCard(
                        config = config,
                        onToggleReadOnly = onToggleReadOnly,
                        onTogglePrivacy = onTogglePrivacy,
                        onSelectTokenOptimization = onSelectTokenOptimization
                    )
                }
            }

            item(key = "theme_glass_studio") {
                CollapsibleDashboardCard(
                    cardKey = "theme_glass_studio",
                    title = stringResource(R.string.theme_glass_title),
                    badgeText = "${config.themeMode.shortBadge} • ${config.glassStyle.shortBadge}",
                    badgeColor = MaterialTheme.colorScheme.primary,
                    isExpanded = "theme_glass_studio" in expandedCardKeys,
                    onToggle = { toggleCard("theme_glass_studio") }
                ) {
                    ThemeGlassSwitcherCard(
                        themeMode = config.themeMode,
                        glassStyle = config.glassStyle,
                        onSelectThemeMode = onSelectThemeMode,
                        onSelectGlassStyle = onSelectGlassStyle,
                        onResetDefaults = onResetThemeAndGlass
                    )
                }
            }

            item(key = "dashboard_app_update") {
                val updBadge = when (updateState) {
                    is UpdateCheckState.UpdateAvailable -> "UPDATE READY"
                    is UpdateCheckState.UpToDate -> "LATEST"
                    is UpdateCheckState.Checking -> "CHECKING"
                    else -> "IDLE"
                }
                CollapsibleDashboardCard(
                    cardKey = "dashboard_app_update",
                    title = "App Releases & Auto-Update",
                    badgeText = updBadge,
                    badgeColor = if (updateState is UpdateCheckState.UpdateAvailable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    isExpanded = "dashboard_app_update" in expandedCardKeys,
                    onToggle = { toggleCard("dashboard_app_update") }
                ) {
                    DashboardAppUpdateCard(
                        config = config,
                        updateState = updateState,
                        onCheckForUpdates = onCheckForUpdates,
                        onOpenUpdatesSection = onOpenUpdatesSection,
                        onOpenUpdatePrompt = onOpenUpdatePrompt,
                        otaDownloadState = otaDownloadState,
                        onInstallApk = onInstallDownloadedApk
                    )
                }
            }

            item(key = "bottom_spacer") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun PinnedHeroStatusBar(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    universalUrl: String,
    allExpanded: Boolean,
    onCopyUrl: () -> Unit,
    onToggleServer: () -> Unit,
    onToggleExpandAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHttps = config.hasPublicHttpsUrl(stats.liveTunnelUrl)
    val dotColor = when {
        stats.isRunning && isHttps -> MaterialTheme.colorScheme.secondary
        stats.isRunning -> MaterialTheme.colorScheme.primary
        stats.tunnelStatus == TunnelStatus.CONNECTING -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier
            .glassPanelOverlay(cornerRadius = 22.dp, accentColor = dotColor)
            .testTag("pinned_hero_status_bar"),
        shape = MaterialTheme.shapes.large,
        color = glassChromeContainerColor(base = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = glassBorderStroke(accent = dotColor, isHighlighted = true),
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onCopyUrl)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .testTag("pinned_hero_copy_button"),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = when {
                        isHttps -> "LIVE HTTPS • TAP TO COPY MCP URL"
                        stats.tunnelStatus == TunnelStatus.CONNECTING ->
                            stringResource(R.string.dashboard_pinned_connecting_label)
                        stats.isRunning ->
                            stringResource(R.string.dashboard_pinned_local_only_label)
                        else -> "STANDBY • TAP TO COPY URL"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.5.sp,
                    color = dotColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = universalUrl,
                    fontFamily = MonoFontFamily,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onToggleExpandAll,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dashboard_expand_collapse_all_button")
            ) {
                Text(
                    text = stringResource(
                        if (allExpanded) R.string.dashboard_collapse_all else R.string.dashboard_expand_all
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
            IconButton(
                onClick = onToggleServer,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("pinned_hero_toggle_button")
            ) {
                Icon3DAnimated(
                    imageVector = if (stats.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.dashboard_pinned_toggle_desc),
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    accentColor = if (stats.isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    secondaryColor = MaterialTheme.colorScheme.primary,
                    showOrbitRing = stats.isRunning,
                    active = stats.isRunning
                )
            }
        }
    }
}

@Composable
private fun CollapsibleDashboardCard(
    cardKey: String,
    title: String,
    badgeText: String,
    badgeColor: Color,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.medium)
                .glassPanelOverlay(cornerRadius = 16.dp, accentColor = badgeColor)
                .clickable(onClick = onToggle)
                .testTag("collapse_toggle_$cardKey"),
            shape = MaterialTheme.shapes.medium,
            color = glassInnerPanelColor(
                base = MaterialTheme.colorScheme.surfaceContainerLow,
                accent = if (isExpanded) badgeColor else Color.Unspecified
            ),
            border = glassBorderStroke(accent = badgeColor, isHighlighted = isExpanded)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val cardEmoji = remember(cardKey) {
                    when (cardKey) {
                        "server_power_hero" -> "⚡"
                        "live_tunnel_status" -> "🌐"
                        "shizuku_adb_bridge" -> "🛠️"
                        "ws_turbo_monitor" -> "📡"
                        "device_screen_preview" -> "📱"
                        "gesture_macro_studio" -> "🎬"
                        "macro_statistics_dashboard" -> "📊"
                        "playbook_flowcharts" -> "🤖"
                        "autonomous_workflows" -> "✨"
                        "vfs_explorer" -> "🗂️"
                        "phone_search_access" -> "🔍"
                        "termux_shell_bridge" -> "💻"
                        "readiness_checklist" -> "✅"
                        "quick_guardrails" -> "🛡️"
                        "theme_glass_studio" -> "🎨"
                        "dashboard_app_update" -> "🚀"
                        else -> "💎"
                    }
                }
                Emoji3DAnimated(
                    emoji = cardEmoji,
                    size = 28.dp,
                    fontSize = 14.sp,
                    accentColor = badgeColor,
                    phaseOffset = (cardKey.hashCode() and 0xFF) * 0.05f
                )
                Spacer(Modifier.width(9.dp))
                Text3DAnimated(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    depthColor = badgeColor.copy(alpha = 0.28f),
                    highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    layers = 2,
                    depthStepDp = 0.65.dp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = badgeColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            content()
        }
    }
}

@Composable
private fun ServerPowerHeroCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    endpoint: String,
    accessibilityEnabled: Boolean,
    batteryOptimizationIgnored: Boolean,
    onToggleServer: () -> Unit,
    onToggleContinuousServer: (Boolean) -> Unit,
    onToggleStartOnBoot: (Boolean) -> Unit,
    onToggleContinuousAccessibility: (Boolean) -> Unit,
    onToggleLockServerUrl: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onStartTunnel: () -> Unit,
    onCopyEndpoint: () -> Unit,
    onCopyBearerToken: () -> Unit,
    onCopyAuthenticatedUrl: () -> Unit,
    onEnableKeylessClaude: () -> Unit,
    onOpenConnectTab: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "server_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val glowColor = if (stats.isRunning) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 1),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = glassCardContainerColor(accent = glowColor),
        borderColor = if (stats.isRunning) {
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.58f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        accentColor = glowColor,
        tiltMultiplier = 1.1f,
        maxTiltDeg = 9.0f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (size.width <= 1f || size.height <= 1f) return@drawBehind
                    val glowRadius = (size.width * 0.65f).coerceAtLeast(1f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glowColor.copy(alpha = if (stats.isRunning) 0.18f else 0.10f),
                                glowColor.copy(alpha = 0f)
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.18f),
                            radius = glowRadius
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.18f),
                        radius = glowRadius
                    )
                }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.6f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (stats.isRunning) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = pulseAlpha)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                }
                            )
                    )
                    Text(
                        text = stringResource(
                            if (stats.isRunning) R.string.server_status_online else R.string.server_status_offline
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (stats.isRunning) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (config.hasPublicHttpsUrl(stats.liveTunnelUrl)) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = when {
                            config.hasPublicHttpsUrl(stats.liveTunnelUrl) -> "CONNECTED"
                            stats.tunnelStatus == TunnelStatus.CONNECTING -> "CONNECTING..."
                            stats.tunnelStatus == TunnelStatus.ERROR -> "TUNNEL ERROR"
                            else -> config.authMode.label
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            config.hasPublicHttpsUrl(stats.liveTunnelUrl) -> MaterialTheme.colorScheme.onSecondaryContainer
                            stats.tunnelStatus == TunnelStatus.ERROR -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .depthLayer3D(elevationLevel = 1.85f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Android Remote Control MCP",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Standalone on-device MCP server with built-in HTTPS tunnel for Claude, ChatGPT & Gemini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                McpCore3DOrb(
                    isLive = stats.isRunning,
                    modifier = Modifier
                        .size(90.dp)
                        .depthLayer3D(elevationLevel = 3.0f)
                        .floating3D(amplitudeDp = 4.dp, maxRotationDeg = 6f)
                )
            }

            val isHttpsLive = config.hasPublicHttpsUrl(stats.liveTunnelUrl)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(
                        elevationLevel = 1.15f,
                        castShadowColor = glowColor,
                        cornerRadius = 14.dp
                    )
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onCopyEndpoint),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    1.dp,
                    if (isHttpsLive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outlineVariant
                )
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
                            text = when {
                                isHttpsLive && config.lockServerUrl -> "LOCKED HTTPS TUNNEL URL (CLAUDE READY)"
                                isHttpsLive -> "PUBLIC HTTPS TUNNEL URL (CLAUDE / GEMINI / CHATGPT)"
                                stats.tunnelStatus == TunnelStatus.CONNECTING && config.lockServerUrl && config.tunnelSubdomain.isNotBlank() ->
                                    "RECLAIMING LOCKED HTTPS URL..."
                                stats.tunnelStatus == TunnelStatus.CONNECTING -> "STARTING PUBLIC HTTPS URL FOR CLAUDE..."
                                else -> stringResource(R.string.claude_https_http_only_label)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isHttpsLive -> MaterialTheme.colorScheme.secondary
                                stats.tunnelStatus == TunnelStatus.CONNECTING -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.error
                            }
                        )
                        Spacer(Modifier.height(2.dp))
                        if (stats.tunnelStatus == TunnelStatus.CONNECTING) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = stats.tunnelError?.takeIf { it.isNotBlank() }
                                        ?: "Connecting fixed HTTPS tunnel...",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text(
                                text = endpoint,
                                fontFamily = MonoFontFamily,
                                fontSize = 13.sp,
                                color = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onCopyEndpoint,
                        modifier = Modifier.testTag("copy_endpoint_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy MCP tunnel URL",
                            tint = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onCopyEndpoint,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .press3D()
                    .testTag("copy_connector_url_button"),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Copy connector URL")
            }

            if (!isHttpsLive && stats.tunnelStatus != TunnelStatus.CONNECTING) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_https_required_banner")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.claude_https_required_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Text(
                            text = stringResource(R.string.claude_https_required_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        val dashTunnelErr = stats.tunnelError?.trim().orEmpty()
                        if (dashTunnelErr.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.universal_mcp_tunnel_error_label, dashTunnelErr),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onEnableKeylessClaude,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .press3D()
                                .testTag("dashboard_enable_https_claude_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.claude_https_enable_btn),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (config.authMode != AuthMode.OPEN_LAN) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .depthLayer3D(elevationLevel = 0.95f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "AUTH TOKEN (${config.authMode.label.uppercase()})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        var showBearerToken by rememberSaveable { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (showBearerToken) {
                                    config.bearerToken
                                } else {
                                    ReliabilitySanitizer.maskSecret(config.bearerToken)
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { showBearerToken = !showBearerToken },
                                modifier = Modifier.testTag("toggle_bearer_token_visibility_btn")
                            ) {
                                Icon(
                                    imageVector = if (showBearerToken) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (showBearerToken) "Hide token" else "Show token",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onCopyBearerToken,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .press3D()
                                    .testTag("copy_bearer_token_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Token", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = onCopyAuthenticatedUrl,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .press3D()
                                    .testTag("copy_auth_url_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Copy ?token URL", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Button(
                            onClick = onEnableKeylessClaude,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .press3D()
                                .testTag("dashboard_enable_nokey_claude_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.claude_nokey_enable_btn),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (stats.tunnelStatus == TunnelStatus.ERROR && !stats.tunnelError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Tunnel error: ${stats.tunnelError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        com.example.ui.components.CopyErrorIconButton(
                            title = "Dashboard Tunnel Error",
                            message = stats.tunnelError.orEmpty(),
                            source = "ControlDashboardScreen",
                            testTag = "dashboard_tunnel_copy_error_btn"
                        )
                        OutlinedButton(
                            onClick = onStartTunnel,
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .press3D()
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }

            stats.lastError?.let { err ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        com.example.ui.components.CopyErrorIconButton(
                            title = "MCP Server Error",
                            message = err,
                            source = "McpServerService",
                            testTag = "dashboard_server_copy_error_btn"
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.9f),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onToggleServer,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .press3D()
                        .testTag("server_toggle_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = if (stats.isRunning) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                ) {
                    Icon(
                        imageVector = if (stats.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(if (stats.isRunning) R.string.server_stop else R.string.server_start),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onOpenConnectTab,
                    modifier = Modifier
                        .height(50.dp)
                        .press3D()
                        .testTag("open_connect_guide_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text("Setup")
                }
            }

            // Continuous 24/7 Server & Auto-Start After Reboot Panel
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.0f),
                shape = MaterialTheme.shapes.medium,
                color = if (config.continuousServerEnabled) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (config.continuousServerEnabled) {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Autorenew,
                            contentDescription = null,
                            tint = if (config.continuousServerEnabled) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.continuous_server_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (config.continuousServerEnabled) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = stringResource(R.string.continuous_badge_active),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = stringResource(R.string.continuous_server_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.continuousServerEnabled,
                            onCheckedChange = onToggleContinuousServer,
                            modifier = Modifier.testTag("continuous_server_switch")
                        )
                    }

                    AnimatedVisibility(
                        visible = config.continuousServerEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    tint = if (config.startOnBootEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.continuous_boot_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.continuous_boot_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = config.startOnBootEnabled,
                                    onCheckedChange = onToggleStartOnBoot,
                                    modifier = Modifier.testTag("auto_start_boot_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (config.startOnBootEnabled) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = stringResource(R.string.continuous_badge_boot_ready),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = stringResource(R.string.continuous_badge_wakelock),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                if (batteryOptimizationIgnored) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                    ) {
                                        Text(
                                            text = stringResource(R.string.continuous_badge_battery_ok),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }

                            if (!batteryOptimizationIgnored) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = stringResource(R.string.continuous_battery_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    OutlinedButton(
                                        onClick = onOpenBatterySettings,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("continuous_battery_settings_button"),
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.BatteryChargingFull,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.continuous_badge_battery_warn),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )

                    // Permanent Locked Server URL row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (config.lockServerUrl) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.url_lock_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (config.lockServerUrl) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = stringResource(R.string.url_lock_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = stringResource(R.string.url_lock_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.lockServerUrl,
                            onCheckedChange = onToggleLockServerUrl,
                            modifier = Modifier.testTag("lock_server_url_switch")
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )

                    // Continuous Accessibility Service Guard row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccessibilityNew,
                            contentDescription = null,
                            tint = when {
                                config.continuousAccessibilityEnabled && accessibilityEnabled -> MaterialTheme.colorScheme.secondary
                                config.continuousAccessibilityEnabled -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.continuous_a11y_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (config.continuousAccessibilityEnabled) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = if (accessibilityEnabled) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.errorContainer
                                        }
                                    ) {
                                        Text(
                                            text = stringResource(
                                                if (accessibilityEnabled) R.string.continuous_a11y_badge_live
                                                else R.string.continuous_a11y_badge_off
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (accessibilityEnabled) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = stringResource(R.string.continuous_a11y_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.continuousAccessibilityEnabled,
                            onCheckedChange = onToggleContinuousAccessibility,
                            modifier = Modifier.testTag("continuous_accessibility_switch")
                        )
                    }

                    AnimatedVisibility(
                        visible = config.continuousAccessibilityEnabled && !accessibilityEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.continuous_a11y_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            OutlinedButton(
                                onClick = onOpenAccessibilitySettings,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("continuous_a11y_enable_button"),
                                shape = MaterialTheme.shapes.small
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccessibilityNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.continuous_a11y_enable_btn),
                                    style = MaterialTheme.typography.labelLarge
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
private fun OAuthApprovalBanner(
    approval: OAuthPendingApproval,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 2),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = glassCardContainerColor(
            base = MaterialTheme.colorScheme.tertiaryContainer,
            accent = MaterialTheme.colorScheme.tertiary
        ),
        borderColor = MaterialTheme.colorScheme.tertiary,
        borderWidth = 1.5.dp,
        accentColor = MaterialTheme.colorScheme.tertiary,
        tiltMultiplier = 1.0f,
        maxTiltDeg = 8.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .size(26.dp)
                        .depthLayer3D(elevationLevel = 2.0f)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .depthLayer3D(elevationLevel = 1.3f)
                ) {
                    Text(
                        text = stringResource(R.string.oauth_approval_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "${approval.clientName} wants MCP access to this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                }
                Surface(
                    modifier = Modifier.depthLayer3D(
                        elevationLevel = 2.3f,
                        castShadowColor = MaterialTheme.colorScheme.tertiary,
                        cornerRadius = 14.dp
                    ),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Text(
                        text = approval.verificationCode,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        letterSpacing = 4.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.oauth_approval_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.6f),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("deny_oauth_button")
                ) {
                    Text(stringResource(R.string.deny))
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("approve_oauth_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Text(stringResource(R.string.approve))
                }
            }
        }
    }
}

@Composable
private fun MetricsStrip(stats: ServerRuntimeStats, config: ServerConfig) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 2),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricTile(
            label = "MCP CALLS",
            value = stats.totalRequests.toString(),
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            label = "TOKENS SAVED",
            value = if (stats.totalTokensSaved >= 1000) {
                "${"%.1f".format(stats.totalTokensSaved / 1000f)}k"
            } else {
                stats.totalTokensSaved.toString()
            },
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            label = "PII MASKED",
            value = if (config.privacy.enabled) stats.totalPiiRedactions.toString() else "OFF",
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Floating3DDepthCard(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        cornerRadius = 14.dp,
        containerColor = glassCardContainerColor(accent = accent),
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        accentColor = accent,
        tiltMultiplier = 1.25f,
        maxTiltDeg = 9.5f
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.depthLayer3D(elevationLevel = 1.0f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = MonoFontFamily,
                color = accent,
                modifier = Modifier.depthLayer3D(elevationLevel = 2.2f)
            )
        }
    }
}

@Composable
private fun ReadinessChecklistCard(
    readiness: DeviceReadiness,
    accessibilityTelemetry: com.example.service.AccessibilityTelemetry,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAccessibilityInspector: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestPostNotifications: () -> Unit
) {
    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 5),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = glassCardContainerColor(accent = MaterialTheme.colorScheme.primary),
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        accentColor = MaterialTheme.colorScheme.primary,
        tiltMultiplier = 0.9f,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.6f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.readiness_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedButton(
                    onClick = onOpenAccessibilityInspector,
                    modifier = Modifier
                        .height(48.dp)
                        .press3D()
                        .testTag("open_a11y_inspector_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.a11y_inspect_button),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            val a11ySubtitle = if (readiness.accessibilityEnabled && accessibilityTelemetry.screenWidth > 0) {
                "${accessibilityTelemetry.screenWidth}x${accessibilityTelemetry.screenHeight} • ${accessibilityTelemetry.cachedNodeCount} nodes • ${accessibilityTelemetry.gesturesDispatched} gestures"
            } else {
                stringResource(R.string.accessibility_subtitle)
            }

            ReadinessRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = stringResource(R.string.accessibility_title),
                subtitle = a11ySubtitle,
                isReady = readiness.accessibilityEnabled,
                required = true,
                onClick = if (readiness.accessibilityEnabled) onOpenAccessibilityInspector else onOpenAccessibilitySettings,
                tag = "readiness_accessibility_row"
            )
            ReadinessRow(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.notifications_title),
                subtitle = stringResource(R.string.notifications_subtitle),
                isReady = readiness.notificationListenerEnabled,
                required = false,
                onClick = onOpenNotificationSettings,
                tag = "readiness_notifications_row"
            )
            ReadinessRow(
                icon = Icons.Rounded.BatteryChargingFull,
                title = stringResource(R.string.battery_title),
                subtitle = stringResource(R.string.battery_subtitle),
                isReady = readiness.batteryOptimizationIgnored,
                required = false,
                onClick = onOpenBatterySettings,
                tag = "readiness_battery_row"
            )
            if (!readiness.postNotificationsGranted) {
                ReadinessRow(
                    icon = Icons.Rounded.NotificationsNone,
                    title = stringResource(R.string.post_notifications_title),
                    subtitle = stringResource(R.string.post_notifications_subtitle),
                    isReady = false,
                    required = false,
                    onClick = onRequestPostNotifications,
                    tag = "readiness_post_notifications_row"
                )
            }
        }
    }
}

@Composable
private fun ReadinessRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isReady: Boolean,
    required: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .depthLayer3D(elevationLevel = 0.95f)
            .press3D(pressScale = 0.98f)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isReady) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else if (required) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isReady) {
                            MaterialTheme.colorScheme.secondary
                        } else if (required) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isReady) "ACTIVE" else if (required) "REQUIRED" else "OPTIONAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isReady) {
                            MaterialTheme.colorScheme.secondary
                        } else if (required) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Icon(
                imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = if (isReady) "Active" else "Open Android settings",
                tint = if (isReady) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun QuickGuardrailsCard(
    config: ServerConfig,
    onToggleReadOnly: (Boolean) -> Unit,
    onTogglePrivacy: (Boolean) -> Unit,
    onSelectTokenOptimization: (TokenOptimizationLevel) -> Unit
) {
    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 6),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = glassCardContainerColor(accent = MaterialTheme.colorScheme.tertiary),
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        accentColor = MaterialTheme.colorScheme.tertiary,
        tiltMultiplier = 0.9f,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Runtime Guardrails & Token Mode",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.depthLayer3D(elevationLevel = 1.6f)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.0f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Column {
                        Text("Privacy Mode (PII Redaction)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Pseudonymizes emails, phones, cards & OTPs locally",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = config.privacy.enabled,
                    onCheckedChange = onTogglePrivacy,
                    modifier = Modifier.testTag("dashboard_privacy_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Read-Only Safety Lock", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Allows screen reading & telemetry, blocks taps and typing",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = config.readOnlyMode,
                    onCheckedChange = onToggleReadOnly,
                    modifier = Modifier.testTag("dashboard_readonly_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Screen Tree Token Optimization",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TokenOptimizationLevel.entries.forEach { level ->
                        FilterChip(
                            selected = config.tokenOptimization == level,
                            onClick = { onSelectTokenOptimization(level) },
                            label = { Text(level.label, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    text = config.tokenOptimization.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AccountStatusBar(
    isSignedIn: Boolean,
    isSigningIn: Boolean,
    displayName: String,
    email: String,
    cloudSyncError: String?,
    authError: String?,
    onDismissCloudError: () -> Unit,
    onDismissAuthError: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit
) {
    val accountAccent = if (isSignedIn) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 0),
        shape = MaterialTheme.shapes.medium,
        cornerRadius = 16.dp,
        containerColor = glassCardContainerColor(accent = accountAccent),
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        accentColor = accountAccent,
        tiltMultiplier = 0.85f,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.4f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isSignedIn) {
                                displayName.ifBlank { "Google Operator" }
                            } else {
                                "Local Mode"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isSignedIn) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = if (isSignedIn) "CLOUD SYNC" else "DEVICE ONLY",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSignedIn) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isSignedIn) {
                            email.ifBlank { "Synced with Firebase Firestore" }
                        } else {
                            "Sign in anytime to sync macros & audit logs"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                if (isSignedIn) {
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("sign_out_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("Sign out", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Button(
                        onClick = onSignInWithGoogle,
                        enabled = !isSigningIn,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("dashboard_sign_in_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        if (isSigningIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text("Sign in", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (isSignedIn && !cloudSyncError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismissCloudError)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Cloud Sync: $cloudSyncError (tap to dismiss)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        com.example.ui.components.CopyErrorIconButton(
                            title = "Cloud Sync Error",
                            message = cloudSyncError,
                            source = "CloudSync",
                            testTag = "dashboard_cloud_sync_copy_error_btn"
                        )
                    }
                }
            }

            if (!isSignedIn && !authError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismissAuthError)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Sign-in: $authError (tap to dismiss)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        com.example.ui.components.CopyErrorIconButton(
                            title = "Dashboard Sign-in Error",
                            message = authError,
                            source = "DashboardAuth",
                            testTag = "dashboard_auth_copy_error_btn"
                        )
                    }
                }
            }
        }
    }
}

internal fun copyText(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
