package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.HelpOutline
import android.widget.Toast
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.AuthMode
import com.example.data.DeviceReadiness
import com.example.data.GlassmorphismStyle
import com.example.data.MacroRetryDefaults
import com.example.data.McpToolDescriptor
import com.example.data.OAuthAuthorizedClient
import com.example.data.ReliabilitySanitizer
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.ToolCategory
import com.example.data.TunnelAutoTurboDefaults
import com.example.data.TunnelConnectionMetrics
import com.example.data.TunnelMode
import com.example.data.TunnelProxyType
import com.example.data.TunnelReconnectDefaults
import com.example.data.TunnelStatus
import com.example.data.TunnelTransportProfile
import com.example.mcp.ClientConfigGenerator
import com.example.mcp.ClientGuideSnippet
import com.example.mcp.LoopbackTestResult
import com.example.mcp.McpToolRegistry
import com.example.mcp.TunnelProbeState
import com.example.mcp.WebSocketPingState
import com.example.service.GestureVisualType
import com.example.ui.components.AiClientConnectorsCard
import com.example.ui.components.AnimatedContent3D
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.LiquidBottomTab
import com.example.ui.components.LiquidBottomTabs
import com.example.ui.components.Media3DAnimatedFrame
import com.example.data.StaticDomainHelper
import com.example.ui.components.StaticDomainSetupCard
import com.example.ui.components.Terminal3DWaveGrid
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.ThemeGlassSwitcherCard
import com.example.ui.components.TouchFeedbackCustomizerCard
import com.example.ui.components.TunnelLiveMonitorChart
import com.example.ui.components.card3DDepth
import com.example.ui.components.entrance3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import com.example.update.GitHubReleaseInfo
import com.example.update.OtaDownloadState
import com.example.update.UpdateCheckState
import java.io.File

@Composable
fun ConnectAndToolsScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    authorizedClients: List<OAuthAuthorizedClient>,
    loopbackTest: LoopbackTestResult?,
    isRunningSelfTest: Boolean,
    toolTestOutput: Pair<String, String>?,
    selectedSubTab: Int,
    updateState: UpdateCheckState,
    tunnelProbeState: TunnelProbeState = TunnelProbeState(),
    tunnelMetrics: TunnelConnectionMetrics = TunnelConnectionMetrics(),
    wsPingState: WebSocketPingState = WebSocketPingState(),
    readiness: DeviceReadiness = DeviceReadiness(),
    onToggleServer: () -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onPingTunnel: () -> Unit = {},
    onSelectSubTab: (Int) -> Unit,
    onCheckForUpdates: () -> Unit,
    onSaveUpdateSettings: (String, String, Boolean) -> Unit,
    onOpenUpdatePrompt: () -> Unit,
    onClearSkippedVersion: () -> Unit,
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onDownloadAndInstall: (GitHubReleaseInfo) -> Unit = {},
    onCancelOtaDownload: () -> Unit = {},
    onInstallDownloadedApk: (File) -> Unit = {},
    onOpenInstallPermission: () -> Unit = {},
    onRunSelfTest: () -> Unit,
    onUpdatePort: (Int) -> Unit,
    onUpdateBindAll: (Boolean) -> Unit,
    onToggleContinuousServer: (Boolean) -> Unit = {},
    onToggleStartOnBoot: (Boolean) -> Unit = {},
    onToggleContinuousAccessibility: (Boolean) -> Unit = {},
    onToggleLockServerUrl: (Boolean) -> Unit = {},
    onUpdateAuthMode: (AuthMode) -> Unit,
    onRegenerateToken: () -> Unit,
    onStartTunnel: (String?) -> Unit,
    onStopTunnel: () -> Unit,
    onUpdateTunnel: (TunnelMode, String, String) -> Unit,
    onUpdateTunnelAuthToken: (String) -> Unit = {},
    onSaveStaticDomain: (TunnelMode, String, String) -> Unit = { _, _, _ -> },
    onUpdateTunnelTransportSettings: (TunnelTransportProfile, TunnelProxyType, String, Int, Long, Long, Int) -> Unit = { _, _, _, _, _, _, _ -> },
    onUpdatePersistentRelayConfig: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onRegeneratePersistentRelaySecret: () -> Unit = {},
    onEnableAlwaysOnHosting: () -> Unit = {},
    onRevokeClient: (String) -> Unit,
    onTriggerOAuthDemo: () -> Unit,
    onUpdateApiKeys: (String, String, String, String) -> Unit,
    onToggleTool: (String, Boolean) -> Unit,
    onRunToolNow: (String, String) -> Unit,
    onOpenInPlayground: (String) -> Unit,
    onOpenSecurityVault: () -> Unit,
    onOptimizeForClaude: (Boolean) -> Unit = {},
    onToggleAutoStartTunnel: (Boolean) -> Unit = {},
    onToggleAutoCopyClaudeUrl: (Boolean) -> Unit = {},
    onToggleConnectorLinkAudio: (Boolean) -> Unit = {},
    onToggleConnectorLinkHaptics: (Boolean) -> Unit = {},
    onPreviewConnectorLinkCue: () -> Unit = {},
    onUpdateAutoTurboSettings: (Boolean, Long) -> Unit = { _, _ -> },
    onToggleAutoReconnectOnWsDrop: (Boolean) -> Unit = {},
    onUpdateMacroRetrySettings: (Boolean, Int) -> Unit = { _, _ -> },
    onOpenMacroRetryConfig: () -> Unit = {},
    onOpenConnectorDiagnostics: () -> Unit = {},
    onToggleGestureAudio: (Boolean) -> Unit = {},
    onToggleGestureHaptics: (Boolean) -> Unit = {},
    onUpdateGestureHapticIntensity: (Float, Boolean) -> Unit = { _, _ -> },
    onUpdateGestureClickFrequencyHz: (Int, Boolean) -> Unit = { _, _ -> },
    onPreviewTouchFeedback: (GestureVisualType) -> Unit = {},
    onResetTouchFeedbackDefaults: () -> Unit = {},
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    onSelectGlassStyle: (GlassmorphismStyle) -> Unit = {},
    onResetThemeAndGlass: () -> Unit = {},
    onDismissToolOutput: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (toolTestOutput != null) {
        AlertDialog(
            onDismissRequest = onDismissToolOutput,
            title = {
                Text(
                    text = "Tool Output: ${toolTestOutput.first}",
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Text(
                        text = toolTestOutput.second.take(2000),
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    copyText(context, toolTestOutput.first, toolTestOutput.second)
                    onDismissToolOutput()
                }) {
                    Text("Copy & Close")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissToolOutput) { Text("Close") }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
        ) {
            LiquidBottomTabs(
                selectedTabIndex = { selectedSubTab },
                onTabSelected = { onSelectSubTab(it) },
                tabsCount = 3,
                accentColor = MaterialTheme.colorScheme.primary,
                capsuleHeight = 56.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                LiquidBottomTab(
                    selected = selectedSubTab == 0,
                    onClick = { onSelectSubTab(0) },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("subtab_clients"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.Link, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.tab_clients),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                LiquidBottomTab(
                    selected = selectedSubTab == 1,
                    onClick = { onSelectSubTab(1) },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("subtab_tools"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.Terminal, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = "${stringResource(R.string.tab_tools)} (${McpToolRegistry.allTools.size})",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                val hasUpdate = updateState is UpdateCheckState.UpdateAvailable
                LiquidBottomTab(
                    selected = selectedSubTab == 2,
                    onClick = { onSelectSubTab(2) },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("subtab_updates"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = if (hasUpdate) "${stringResource(R.string.tab_updates)} •" else stringResource(R.string.tab_updates),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            AnimatedContent3D(
                targetState = selectedSubTab,
                directionOf = { a, b -> b.compareTo(a) },
                label = "connect_subtab_3d"
            ) { tab ->
                when (tab) {
                    0 -> ClientsAndTunnelTab(
                        config = config,
                        stats = stats,
                        tunnelProbeState = tunnelProbeState,
                        tunnelMetrics = tunnelMetrics,
                        wsPingState = wsPingState,
                        readiness = readiness,
                        onToggleServer = onToggleServer,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                        onPingTunnel = onPingTunnel,
                        authorizedClients = authorizedClients,
                        loopbackTest = loopbackTest,
                        isRunningSelfTest = isRunningSelfTest,
                        onRunSelfTest = onRunSelfTest,
                        onUpdatePort = onUpdatePort,
                        onUpdateBindAll = onUpdateBindAll,
                        onToggleContinuousServer = onToggleContinuousServer,
                        onToggleStartOnBoot = onToggleStartOnBoot,
                        onToggleContinuousAccessibility = onToggleContinuousAccessibility,
                        onToggleLockServerUrl = onToggleLockServerUrl,
                        onUpdateAuthMode = onUpdateAuthMode,
                        onRegenerateToken = onRegenerateToken,
                        onStartTunnel = onStartTunnel,
                        onStopTunnel = onStopTunnel,
                        onUpdateTunnel = onUpdateTunnel,
                        onUpdateTunnelAuthToken = onUpdateTunnelAuthToken,
                        onSaveStaticDomain = onSaveStaticDomain,
                        onUpdateTunnelTransportSettings = onUpdateTunnelTransportSettings,
                        onUpdatePersistentRelayConfig = onUpdatePersistentRelayConfig,
                        onRegeneratePersistentRelaySecret = onRegeneratePersistentRelaySecret,
                        onEnableAlwaysOnHosting = onEnableAlwaysOnHosting,
                        onRevokeClient = onRevokeClient,
                        onTriggerOAuthDemo = onTriggerOAuthDemo,
                        onOpenSecurityVault = onOpenSecurityVault,
                        onOptimizeForClaude = onOptimizeForClaude,
                        onToggleAutoStartTunnel = onToggleAutoStartTunnel,
                        onToggleAutoCopyClaudeUrl = onToggleAutoCopyClaudeUrl,
                        onToggleConnectorLinkAudio = onToggleConnectorLinkAudio,
                        onToggleConnectorLinkHaptics = onToggleConnectorLinkHaptics,
                        onPreviewConnectorLinkCue = onPreviewConnectorLinkCue,
                        onUpdateAutoTurboSettings = onUpdateAutoTurboSettings,
                        onToggleAutoReconnectOnWsDrop = onToggleAutoReconnectOnWsDrop,
                        onUpdateMacroRetrySettings = onUpdateMacroRetrySettings,
                        onOpenMacroRetryConfig = onOpenMacroRetryConfig,
                        onOpenConnectorDiagnostics = onOpenConnectorDiagnostics,
                        onToggleGestureAudio = onToggleGestureAudio,
                        onToggleGestureHaptics = onToggleGestureHaptics,
                        onUpdateGestureHapticIntensity = onUpdateGestureHapticIntensity,
                        onUpdateGestureClickFrequencyHz = onUpdateGestureClickFrequencyHz,
                        onPreviewTouchFeedback = onPreviewTouchFeedback,
                        onResetTouchFeedbackDefaults = onResetTouchFeedbackDefaults,
                        onSelectThemeMode = onSelectThemeMode,
                        onSelectGlassStyle = onSelectGlassStyle,
                        onResetThemeAndGlass = onResetThemeAndGlass,
                        onUpdateApiKeys = onUpdateApiKeys
                    )
                    1 -> McpToolsTab(
                        config = config,
                        onToggleTool = onToggleTool,
                        onRunToolNow = onRunToolNow,
                        onOpenInPlayground = onOpenInPlayground
                    )
                    else -> AppUpdatesTab(
                        config = config,
                        updateState = updateState,
                        onCheckForUpdates = onCheckForUpdates,
                        onSaveUpdateSettings = onSaveUpdateSettings,
                        onOpenUpdatePrompt = onOpenUpdatePrompt,
                        onClearSkippedVersion = onClearSkippedVersion,
                        otaDownloadState = otaDownloadState,
                        onDownloadAndInstall = onDownloadAndInstall,
                        onCancelDownload = onCancelOtaDownload,
                        onInstallApk = onInstallDownloadedApk,
                        onOpenInstallPermission = onOpenInstallPermission
                    )
                }
            }
        }
    }
}

@Composable
private fun ClientsAndTunnelTab(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    tunnelProbeState: TunnelProbeState,
    tunnelMetrics: TunnelConnectionMetrics,
    wsPingState: WebSocketPingState,
    readiness: DeviceReadiness,
    onToggleServer: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onPingTunnel: () -> Unit,
    authorizedClients: List<OAuthAuthorizedClient>,
    loopbackTest: LoopbackTestResult?,
    isRunningSelfTest: Boolean,
    onRunSelfTest: () -> Unit,
    onUpdatePort: (Int) -> Unit,
    onUpdateBindAll: (Boolean) -> Unit,
    onToggleContinuousServer: (Boolean) -> Unit,
    onToggleStartOnBoot: (Boolean) -> Unit,
    onToggleContinuousAccessibility: (Boolean) -> Unit,
    onToggleLockServerUrl: (Boolean) -> Unit,
    onUpdateAuthMode: (AuthMode) -> Unit,
    onRegenerateToken: () -> Unit,
    onStartTunnel: (String?) -> Unit,
    onStopTunnel: () -> Unit,
    onUpdateTunnel: (TunnelMode, String, String) -> Unit,
    onUpdateTunnelAuthToken: (String) -> Unit,
    onSaveStaticDomain: (TunnelMode, String, String) -> Unit,
    onUpdateTunnelTransportSettings: (TunnelTransportProfile, TunnelProxyType, String, Int, Long, Long, Int) -> Unit,
    onUpdatePersistentRelayConfig: (String, String, Boolean) -> Unit,
    onRegeneratePersistentRelaySecret: () -> Unit,
    onEnableAlwaysOnHosting: () -> Unit,
    onRevokeClient: (String) -> Unit,
    onTriggerOAuthDemo: () -> Unit,
    onOpenSecurityVault: () -> Unit,
    onOptimizeForClaude: (Boolean) -> Unit,
    onToggleAutoStartTunnel: (Boolean) -> Unit,
    onToggleAutoCopyClaudeUrl: (Boolean) -> Unit,
    onToggleConnectorLinkAudio: (Boolean) -> Unit,
    onToggleConnectorLinkHaptics: (Boolean) -> Unit,
    onPreviewConnectorLinkCue: () -> Unit,
    onUpdateAutoTurboSettings: (Boolean, Long) -> Unit,
    onToggleAutoReconnectOnWsDrop: (Boolean) -> Unit,
    onUpdateMacroRetrySettings: (Boolean, Int) -> Unit,
    onOpenMacroRetryConfig: () -> Unit,
    onOpenConnectorDiagnostics: () -> Unit,
    onToggleGestureAudio: (Boolean) -> Unit,
    onToggleGestureHaptics: (Boolean) -> Unit,
    onUpdateGestureHapticIntensity: (Float, Boolean) -> Unit,
    onUpdateGestureClickFrequencyHz: (Int, Boolean) -> Unit,
    onPreviewTouchFeedback: (GestureVisualType) -> Unit,
    onResetTouchFeedbackDefaults: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSelectGlassStyle: (GlassmorphismStyle) -> Unit,
    onResetThemeAndGlass: () -> Unit,
    onUpdateApiKeys: (String, String, String, String) -> Unit
) {
    val context = LocalContext.current
    val guides = remember(config, stats.localIp, stats.liveTunnelUrl) {
        ClientConfigGenerator.buildClientGuides(config, stats.localIp, stats.liveTunnelUrl)
    }
    val activeEndpoint = config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl)
    val isHttpsLive = config.hasPublicHttpsUrl(stats.liveTunnelUrl)
    var showAllClientGuides by rememberSaveable { mutableStateOf(false) }

    var portInput by remember(config.port) { mutableStateOf(config.port.toString()) }
    var publicUrlInput by remember(config.customPublicUrl) { mutableStateOf(config.customPublicUrl) }
    var subdomainInput by remember(config.tunnelSubdomain) { mutableStateOf(config.tunnelSubdomain) }
    var tunnelAuthTokenInput by remember(config.tunnelAuthToken) { mutableStateOf(config.tunnelAuthToken) }
    var showTunnelAuthToken by rememberSaveable { mutableStateOf(false) }
    var claudeKeyInput by remember(config.claudeApiKey) { mutableStateOf(config.claudeApiKey) }
    var claudeModelInput by remember(config.claudeModel) { mutableStateOf(config.claudeModel) }
    var openAiKeyInput by remember(config.openAiApiKey) { mutableStateOf(config.openAiApiKey) }
    var openAiModelInput by remember(config.openAiModel) { mutableStateOf(config.openAiModel) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 0. 3D Quantum Network Relay Banner
        item(key = "connect_3d_network_banner") {
            val tunnelAccent = if (isHttpsLive) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.primary
            }
            Media3DAnimatedFrame(
                drawableResId = R.drawable.img_3d_network_relay,
                contentDescription = "3D glass network relay bridge",
                height = 122.dp,
                cornerRadius = 20.dp,
                accentColor = tunnelAccent,
                secondaryColor = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.testTag("connect_3d_network_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text3DAnimated(
                            text = "3D Quantum Relay Bridge",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                            color = androidx.compose.ui.graphics.Color.White,
                            depthColor = tunnelAccent.copy(alpha = 0.7f),
                            layers = 2,
                            depthStepDp = 0.9.dp
                        )
                        Text(
                            text = if (isHttpsLive) {
                                "HTTPS Live • ${authorizedClients.size} Linked Clients"
                            } else {
                                "Local Port ${config.port} • Auto-Failover Ready"
                            },
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Emoji3DAnimated(
                        emoji = "🌐",
                        size = 34.dp,
                        fontSize = 17.sp,
                        accentColor = tunnelAccent,
                        showOrbitGlow = isHttpsLive
                    )
                }
            }
        }

        // 1. Universal Single MCP URL & Instant Connector Hub (Top Priority)
        item {
            ClaudeQuickConnectCard(
                config = config,
                stats = stats,
                loopbackTest = loopbackTest,
                isRunningSelfTest = isRunningSelfTest,
                onRunSelfTest = onRunSelfTest,
                onOptimizeForClaude = onOptimizeForClaude,
                onSwitchToPermanentRelay = {
                    onUpdateTunnel(TunnelMode.PERSISTENT_RELAY, publicUrlInput, subdomainInput)
                },
                onToggleAutoStartTunnel = onToggleAutoStartTunnel,
                onToggleAutoCopyClaudeUrl = onToggleAutoCopyClaudeUrl,
                onToggleConnectorLinkAudio = onToggleConnectorLinkAudio,
                onToggleConnectorLinkHaptics = onToggleConnectorLinkHaptics,
                onPreviewConnectorLinkCue = onPreviewConnectorLinkCue,
                onOpenConnectorDiagnostics = onOpenConnectorDiagnostics
            )
        }

        // 1b. Android Remote Control MCP-Style AI Client Connectors (Claude, Gemini, ChatGPT, Cursor, VS Code, Windsurf, CLI)
        item {
            AiClientConnectorsCard(
                config = config,
                stats = stats,
                readiness = readiness,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onToggleServer = onToggleServer,
                onStartHttpsTunnel = { onOptimizeForClaude(true) },
                onOpenAuthSettings = onOpenSecurityVault
            )
        }

        // 1c. Primary Default Reserved Static Domain & Keystore Auth Token Card
        item(key = "connect_static_domain_setup") {
            StaticDomainSetupCard(
                config = config,
                stats = stats,
                onSaveStaticDomain = onSaveStaticDomain,
                onRunSelfTest = onRunSelfTest,
                isRunningSelfTest = isRunningSelfTest,
                testTagPrefix = "connect_static_domain"
            )
        }

        // 2. Public HTTPS Tunnel URL Card (For Claude.ai Web & ChatGPT)
        item {
            val tunnelAccent = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance3D(index = 1)
                    .card3DDepth(
                        tiltMultiplier = 1.0f,
                        cornerRadius = 20.dp,
                        accentColor = tunnelAccent
                    ),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(accent = tunnelAccent),
                border = glassBorderStroke(accent = tunnelAccent, isHighlighted = isHttpsLive)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Terminal3DWaveGrid(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Public HTTPS Tunnel URL", style = MaterialTheme.typography.titleLarge)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = when {
                                isHttpsLive -> MaterialTheme.colorScheme.secondaryContainer
                                stats.tunnelStatus == TunnelStatus.ERROR -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = when {
                                    isHttpsLive -> "HTTPS LIVE"
                                    config.tunnelMode == TunnelMode.BUILT_IN_HTTPS -> stats.tunnelStatus.label
                                    else -> config.tunnelMode.label.uppercase()
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    isHttpsLive -> MaterialTheme.colorScheme.onSecondaryContainer
                                    stats.tunnelStatus == TunnelStatus.ERROR -> MaterialTheme.colorScheme.onErrorContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = if (config.tunnelMode == TunnelMode.PERSISTENT_RELAY) {
                            "Cloudflare Worker Relay keeps your permanent *.workers.dev HTTPS /mcp URL online 24/7 — or use your free ngrok, Cloudflare Tunnel, or Tailscale Funnel static domain above."
                        } else {
                            "Claude.ai, ChatGPT, and remote Gemini clients require a fixed public HTTPS URL ending in /mcp. Use ngrok Static Domain (free), Cloudflare Tunnel, or Tailscale Funnel (free) so your URL never changes."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    TemporaryTunnelMigrationBanner(
                        config = config,
                        stats = stats,
                        onSwitchToPermanentRelay = {
                            onUpdateTunnel(TunnelMode.PERSISTENT_RELAY, publicUrlInput, subdomainInput)
                        },
                        onEnableAlwaysOnHosting = onEnableAlwaysOnHosting
                    )

                    // Active Tunnel / MCP URL Box
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { copyText(context, "Tunnel MCP URL", activeEndpoint) },
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            1.dp,
                            if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val durability = config.endpointDurability(stats.liveTunnelUrl)
                                Text(
                                    text = if (isHttpsLive) {
                                        "READY TO PASTE (${durability.badge})"
                                    } else {
                                        "CURRENT MCP URL (${durability.badge})"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isHttpsLive && !durability.isTemporary) {
                                        MaterialTheme.colorScheme.secondary
                                    } else if (durability.isTemporary) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (stats.tunnelStatus == TunnelStatus.CONNECTING && config.tunnelMode == TunnelMode.BUILT_IN_HTTPS) {
                                        stats.tunnelError?.takeIf { it.isNotBlank() }
                                            ?: "Allocating splash-free https://*.pinggy.link/mcp..."
                                    } else {
                                        activeEndpoint
                                    },
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.5.sp,
                                    color = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { copyText(context, "Tunnel MCP URL", activeEndpoint) },
                                modifier = Modifier.testTag("copy_tunnel_url_button")
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy tunnel URL",
                                    tint = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val connectorUrl = config.universalConnectorUrl(stats.localIp, stats.liveTunnelUrl)
                            copyText(context, "Claude Connector URL", connectorUrl)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("copy_connector_url_connect_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Copy connector URL")
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TunnelMode.entries
                            .filter { it != TunnelMode.BUILT_IN_HTTPS }
                            .forEach { mode ->
                                FilterChip(
                                    selected = config.tunnelMode == mode,
                                    onClick = { onUpdateTunnel(mode, publicUrlInput, subdomainInput) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("tunnel_mode_chip_${mode.name.lowercase()}")
                                )
                            }
                    }

                    if (config.tunnelMode == TunnelMode.PERSISTENT_RELAY) {
                        PersistentRelaySetupSection(
                            config = config,
                            stats = stats,
                            isHttpsLive = isHttpsLive,
                            onSaveRelayConfig = onUpdatePersistentRelayConfig,
                            onRegenerateSecret = onRegeneratePersistentRelaySecret,
                            onStopTunnel = onStopTunnel,
                            onSwitchToUniversalHttps = {
                                onUpdateTunnel(TunnelMode.NGROK, publicUrlInput, subdomainInput)
                            },
                            onSaveTransportSettings = onUpdateTunnelTransportSettings
                        )
                    } else if (config.tunnelMode == TunnelMode.BUILT_IN_HTTPS) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (config.lockServerUrl) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (config.lockServerUrl) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.url_lock_title),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = stringResource(R.string.url_lock_connect_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = config.lockServerUrl,
                                        onCheckedChange = onToggleLockServerUrl,
                                        modifier = Modifier.testTag("connect_lock_url_switch")
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = subdomainInput,
                            onValueChange = { raw ->
                                subdomainInput = raw.lowercase().filter { it.isLetterOrDigit() || it == '-' }.take(32)
                            },
                            label = {
                                Text(
                                    if (config.lockServerUrl) "Pinned Permanent Subdomain"
                                    else "Preferred Subdomain (optional)"
                                )
                            },
                            placeholder = {
                                Text(
                                    if (config.lockServerUrl) "e.g. rmcp-a1b2c3d4e5 (locked across restarts)"
                                    else "e.g. my-android-mcp (leave blank for random)"
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        TunnelTransportAndBackoffPanel(
                            config = config,
                            onSaveSettings = onUpdateTunnelTransportSettings
                        )

                        if (stats.tunnelStatus == TunnelStatus.ERROR && !stats.tunnelError.isNullOrBlank()) {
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
                                        text = "Tunnel relay error: ${stats.tunnelError}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    com.example.ui.components.CopyErrorIconButton(
                                        title = "Tunnel relay error",
                                        message = stats.tunnelError.orEmpty(),
                                        source = "UniversalSshTunnelClient",
                                        testTag = "connect_tunnel_copy_error_btn"
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onStartTunnel(subdomainInput) },
                                enabled = stats.tunnelStatus != TunnelStatus.CONNECTING,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("toggle_tunnel_button")
                            ) {
                                if (stats.tunnelStatus == TunnelStatus.CONNECTING) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Connecting Tunnel...")
                                } else {
                                    Text(if (isHttpsLive) "Reconnect Tunnel" else "Start HTTPS Tunnel")
                                }
                            }
                            if (isHttpsLive || stats.tunnelStatus == TunnelStatus.CONNECTING) {
                                OutlinedButton(
                                    onClick = onStopTunnel,
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Stop")
                                }
                            }
                        }
                    } else {
                        val cmd = ClientConfigGenerator.tunnelCommandHint(config.tunnelMode, config.port)
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = cmd,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { copyText(context, "Tunnel Command", cmd) }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy tunnel command")
                                }
                            }
                        }

                        if (config.tunnelMode != TunnelMode.LOCAL_LAN) {
                            OutlinedTextField(
                                value = publicUrlInput,
                                onValueChange = { publicUrlInput = it.trim() },
                                label = { Text("Permanent Public HTTPS Base URL") },
                                placeholder = {
                                    Text(
                                        when (config.tunnelMode) {
                                            TunnelMode.CLOUDFLARE -> "https://mcp.yourdomain.com"
                                            TunnelMode.NGROK -> "https://your-static-domain.ngrok-free.app"
                                            else -> "https://your-phone.tailnet.ts.net"
                                        }
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("permanent_public_url_input")
                            )
                            if (publicUrlInput.contains(".loca.lt", ignoreCase = true) ||
                                publicUrlInput.contains(".trycloudflare.com", ignoreCase = true)
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = stringResource(R.string.perm_tunnel_temp_url_warning),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                            ) {
                                OutlinedButton(
                                    onClick = onRunSelfTest,
                                    enabled = !isRunningSelfTest,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("verify_permanent_endpoint_btn")
                                ) {
                                    Text(stringResource(R.string.perm_tunnel_verify_btn))
                                }
                                Button(
                                    onClick = { onUpdateTunnel(config.tunnelMode, publicUrlInput, subdomainInput) },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("save_permanent_url_btn")
                                ) {
                                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save Permanent URL")
                                }
                            }
                        }
                    }

                    if (config.tunnelMode != TunnelMode.LOCAL_LAN && config.tunnelMode != TunnelMode.PERSISTENT_RELAY) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Tunnel Auth Token (Keystore Encrypted)",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                OutlinedTextField(
                                    value = tunnelAuthTokenInput,
                                    onValueChange = { tunnelAuthTokenInput = it },
                                    label = { Text("ngrok / Cloudflare / Tunnel Auth Token") },
                                    placeholder = { Text("Paste reserved tunnel token (encrypted in Android Keystore)") },
                                    supportingText = {
                                        Text(
                                            text = "Stored: ${ReliabilitySanitizer.maskSecret(config.tunnelAuthToken)}",
                                            fontFamily = MonoFontFamily
                                        )
                                    },
                                    visualTransformation = if (showTunnelAuthToken) {
                                        VisualTransformation.None
                                    } else {
                                        PasswordVisualTransformation()
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { showTunnelAuthToken = !showTunnelAuthToken },
                                            modifier = Modifier.testTag("toggle_tunnel_auth_token_visibility_btn")
                                        ) {
                                            Icon(
                                                imageVector = if (showTunnelAuthToken) {
                                                    Icons.Rounded.VisibilityOff
                                                } else {
                                                    Icons.Rounded.Visibility
                                                },
                                                contentDescription = if (showTunnelAuthToken) "Hide token" else "Show token"
                                            )
                                        }
                                    },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("tunnel_auth_token_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    Button(
                                        onClick = { onUpdateTunnelAuthToken(tunnelAuthTokenInput) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("save_tunnel_auth_token_btn")
                                    ) {
                                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Save Encrypted Token")
                                    }
                                }
                            }
                        }
                    }

                    TunnelLiveMonitorChart(
                        activeUrl = config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl),
                        tunnelStatus = stats.tunnelStatus,
                        probeState = tunnelProbeState,
                        tunnelMetrics = tunnelMetrics,
                        wsPingState = wsPingState,
                        onPingNow = onPingTunnel
                    )

                    // Auto-Turbo Failover Option on High WebSocket Ping
                    val wsWarnThreshold = TunnelAutoTurboDefaults.normalize(config.wsPingWarningThresholdMs)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (config.autoTurboOnHighWsPing) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.24f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        border = BorderStroke(
                            1.dp,
                            if (config.autoTurboOnHighWsPing) {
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = if (config.autoTurboOnHighWsPing) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.tunnel_auto_turbo_title),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = stringResource(R.string.tunnel_auto_turbo_hint, wsWarnThreshold),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = config.autoTurboOnHighWsPing,
                                    onCheckedChange = { enabled ->
                                        onUpdateAutoTurboSettings(enabled, wsWarnThreshold)
                                    },
                                    modifier = Modifier.testTag("connect_auto_turbo_ws_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.tunnel_auto_turbo_threshold_label),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${wsWarnThreshold}ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(2000L, 3000L, 4000L, 6000L).forEach { presetMs ->
                                    FilterChip(
                                        selected = wsWarnThreshold == presetMs,
                                        onClick = { onUpdateAutoTurboSettings(config.autoTurboOnHighWsPing, presetMs) },
                                        label = {
                                            Text(
                                                text = "${presetMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily
                                            )
                                        },
                                        modifier = Modifier.testTag("connect_auto_turbo_preset_$presetMs")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        onUpdateAutoTurboSettings(
                                            config.autoTurboOnHighWsPing,
                                            (wsWarnThreshold - 250L).coerceAtLeast(TunnelAutoTurboDefaults.MIN_WS_PING_THRESHOLD_MS)
                                        )
                                    },
                                    enabled = wsWarnThreshold > TunnelAutoTurboDefaults.MIN_WS_PING_THRESHOLD_MS,
                                    modifier = Modifier.testTag("connect_auto_turbo_minus")
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "-250 ms")
                                }
                                Slider(
                                    value = wsWarnThreshold.toFloat(),
                                    onValueChange = { raw ->
                                        val snapped = ((raw / 50f).toLong() * 50L)
                                            .coerceIn(
                                                TunnelAutoTurboDefaults.MIN_WS_PING_THRESHOLD_MS,
                                                TunnelAutoTurboDefaults.MAX_WS_PING_THRESHOLD_MS
                                            )
                                        onUpdateAutoTurboSettings(config.autoTurboOnHighWsPing, snapped)
                                    },
                                    valueRange = TunnelAutoTurboDefaults.MIN_WS_PING_THRESHOLD_MS.toFloat()..TunnelAutoTurboDefaults.MAX_WS_PING_THRESHOLD_MS.toFloat(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("connect_auto_turbo_threshold_slider")
                                )
                                IconButton(
                                    onClick = {
                                        onUpdateAutoTurboSettings(
                                            config.autoTurboOnHighWsPing,
                                            (wsWarnThreshold + 250L).coerceAtMost(TunnelAutoTurboDefaults.MAX_WS_PING_THRESHOLD_MS)
                                        )
                                    },
                                    enabled = wsWarnThreshold < TunnelAutoTurboDefaults.MAX_WS_PING_THRESHOLD_MS,
                                    modifier = Modifier.testTag("connect_auto_turbo_plus")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "+250 ms")
                                }
                            }
                        }
                    }

                    // Auto-Reconnect on WebSocket Drop
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (config.autoReconnectOnWsDrop) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        border = BorderStroke(
                            1.dp,
                            if (config.autoReconnectOnWsDrop) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = if (config.autoReconnectOnWsDrop) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.tunnel_auto_reconnect_ws_title),
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = stringResource(R.string.tunnel_auto_reconnect_ws_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = config.autoReconnectOnWsDrop,
                                onCheckedChange = onToggleAutoReconnectOnWsDrop,
                                modifier = Modifier.testTag("connect_auto_reconnect_ws_drop_switch")
                            )
                        }
                    }

                    // Auto-Retry Failed Macros on Network / Tunnel Latency Spike
                    val normalizedMaxRetries = MacroRetryDefaults.normalizeRetries(config.macroMaxLatencyRetries)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (config.autoRetryFailedMacrosOnLatencySpike) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.20f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        border = BorderStroke(
                            1.dp,
                            if (config.autoRetryFailedMacrosOnLatencySpike) {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.50f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RestartAlt,
                                        contentDescription = null,
                                        tint = if (config.autoRetryFailedMacrosOnLatencySpike) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.macro_auto_retry_title),
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = stringResource(R.string.macro_auto_retry_hint, normalizedMaxRetries),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = config.autoRetryFailedMacrosOnLatencySpike,
                                    onCheckedChange = { enabled ->
                                        onUpdateMacroRetrySettings(enabled, normalizedMaxRetries)
                                    },
                                    modifier = Modifier.testTag("connect_auto_retry_macros_switch")
                                )
                            }

                            AnimatedVisibility(visible = config.autoRetryFailedMacrosOnLatencySpike) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.macro_auto_retry_max_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        val quickCounts = remember(normalizedMaxRetries) {
                                            if (normalizedMaxRetries > 3) listOf(1, 2, 3, normalizedMaxRetries) else listOf(1, 2, 3)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            quickCounts.forEach { count ->
                                                FilterChip(
                                                    selected = normalizedMaxRetries == count,
                                                    onClick = { onUpdateMacroRetrySettings(true, count) },
                                                    label = {
                                                        Text(
                                                            text = "${count}×",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = MonoFontFamily
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("connect_auto_retry_chip_$count")
                                                )
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onOpenMacroRetryConfig,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("connect_open_retry_config_btn"),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.RestartAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "${stringResource(R.string.macro_retry_config_open_btn)} • ${
                                                stringResource(
                                                    R.string.macro_retry_config_policy_summary,
                                                    normalizedMaxRetries,
                                                    config.macroBackoffStrategy.shortBadge,
                                                    config.macroInitialBackoffMs
                                                )
                                            }",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Loopback Self-Test Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 22.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Live MCP Protocol Verification", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Sends a real JSON-RPC 2.0 initialize & tools/list request to your local MCP server to verify connectivity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onRunSelfTest,
                        enabled = !isRunningSelfTest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("loopback_test_button")
                    ) {
                        if (isRunningSelfTest) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.run_self_test))
                    }
                    loopbackTest?.let { res ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (res.success) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (res.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (res.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = res.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (res.success) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenConnectorDiagnostics,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("connect_verify_open_diagnostics_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Science,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.connector_diag_open_btn))
                    }
                }
            }
        }

        // Client Guides (Collapsible advanced transport snippets)
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .glassPanelOverlay(cornerRadius = 16.dp)
                    .clickable { showAllClientGuides = !showAllClientGuides }
                    .testTag("toggle_client_guides_header"),
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                border = glassBorderStroke()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.universal_mcp_client_guides_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${guides.size} AI client profiles using your single MCP URL",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (showAllClientGuides) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (showAllClientGuides) "Collapse client guides" else "Expand client guides"
                    )
                }
            }
        }

        if (showAllClientGuides) {
            items(guides, key = { it.id }) { guide ->
                ClientGuideCard(guide = guide)
            }
        }

        // Server Network, Auth & OAuth 2.1 Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 22.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Server Binding & OAuth 2.1 Security", style = MaterialTheme.typography.titleLarge)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) portInput = it },
                            label = { Text("HTTP Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { portInput.toIntOrNull()?.let(onUpdatePort) },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text("Apply Port")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bind to Wi-Fi LAN (0.0.0.0)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Turn off to restrict server strictly to 127.0.0.1 (ADB / local tunnel)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.bindAllInterfaces,
                            onCheckedChange = onUpdateBindAll
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.continuous_server_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.continuous_server_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.continuousServerEnabled,
                            onCheckedChange = onToggleContinuousServer,
                            modifier = Modifier.testTag("connect_continuous_server_switch")
                        )
                    }

                    AnimatedVisibility(visible = config.continuousServerEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.continuous_boot_title),
                                    style = MaterialTheme.typography.titleSmall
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
                                modifier = Modifier.testTag("connect_auto_start_boot_switch")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.continuous_a11y_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.continuous_a11y_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.continuousAccessibilityEnabled,
                            onCheckedChange = onToggleContinuousAccessibility,
                            modifier = Modifier.testTag("connect_continuous_a11y_switch")
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Authentication Mode", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AuthMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = config.authMode == mode,
                                    onClick = { onUpdateAuthMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        Text(
                            text = config.authMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Bearer Token Display
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VpnKey,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("BEARER TOKEN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = config.bearerToken,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { copyText(context, "Bearer Token", config.bearerToken) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy token")
                            }
                            IconButton(onClick = onRegenerateToken) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate token")
                            }
                        }
                    }

                    // OAuth 2.1 Client Approval Test & Connected Clients
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Authorized OAuth Clients (${authorizedClients.size})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        TextButton(
                            onClick = onTriggerOAuthDemo,
                            modifier = Modifier.testTag("test_oauth_approval_button")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test 2-Digit Prompt")
                        }
                    }

                    if (authorizedClients.isEmpty()) {
                        Text(
                            text = "No external OAuth clients paired yet. Connect Claude.ai or ChatGPT to approve via 2-digit code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        authorizedClients.forEach { client ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(client.clientName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            client.clientId,
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onRevokeClient(client.clientId) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Revoke client",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenSecurityVault,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("connect_open_security_vault")
                    ) {
                        Icon(Icons.Rounded.VpnKey, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manage OAuth 2.1 Clients, Scopes & Sessions")
                    }
                }
            }
        }

        // Accessibility Touch Feedback Customizer Panel (Haptic Intensity & Synthesized Click Frequency)
        item {
            TouchFeedbackCustomizerCard(
                gestureAudioEnabled = config.gestureAudioEnabled,
                gestureHapticsEnabled = config.gestureHapticsEnabled,
                hapticIntensity = config.gestureHapticIntensity,
                clickFrequencyHz = config.gestureClickFrequencyHz,
                onToggleGestureAudio = onToggleGestureAudio,
                onToggleGestureHaptics = onToggleGestureHaptics,
                onUpdateHapticIntensity = onUpdateGestureHapticIntensity,
                onUpdateClickFrequencyHz = onUpdateGestureClickFrequencyHz,
                onPreviewFeedback = onPreviewTouchFeedback,
                onResetDefaults = onResetTouchFeedbackDefaults
            )
        }

        // Dynamic Theme & Glassmorphism Style Switcher
        item {
            ThemeGlassSwitcherCard(
                themeMode = config.themeMode,
                glassStyle = config.glassStyle,
                onSelectThemeMode = onSelectThemeMode,
                onSelectGlassStyle = onSelectGlassStyle,
                onResetDefaults = onResetThemeAndGlass
            )
        }

        // Optional Direct AI Keys for Built-in Agent Tab (Claude & ChatGPT BYOK)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 22.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Optional Direct AI Keys (AI Agent Tab)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Built-in Gemini requires no API key. Add your own Anthropic or OpenAI keys here if you also want to chat directly with Claude or ChatGPT inside the AI Agent tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = claudeKeyInput,
                        onValueChange = { claudeKeyInput = it },
                        label = { Text("Anthropic Claude API Key (sk-ant-...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = claudeModelInput,
                        onValueChange = { claudeModelInput = it },
                        label = { Text("Claude Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiKeyInput,
                        onValueChange = { openAiKeyInput = it },
                        label = { Text("OpenAI ChatGPT API Key (sk-...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiModelInput,
                        onValueChange = { openAiModelInput = it },
                        label = { Text("OpenAI Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onUpdateApiKeys(claudeKeyInput, claudeModelInput, openAiKeyInput, openAiModelInput)
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("save_api_keys_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Keys Locally")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ClientGuideCard(guide: ClientGuideSnippet) {
    var expanded by remember { mutableStateOf(guide.id == "claude_ai") }
    val context = LocalContext.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 16.dp),
        shape = MaterialTheme.shapes.medium,
        colors = glassCardColors(),
        border = glassBorderStroke()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(guide.clientName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        guide.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Expand guide"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    guide.steps.forEachIndexed { idx, step ->
                        Text(
                            text = "${idx + 1}. $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = guide.snippetLabel.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(
                                    onClick = { copyText(context, guide.snippetLabel, guide.snippetContent) }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy")
                                }
                            }
                            Text(
                                text = guide.snippetContent,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpToolsTab(
    config: ServerConfig,
    onToggleTool: (String, Boolean) -> Unit,
    onRunToolNow: (String, String) -> Unit,
    onOpenInPlayground: (String) -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = remember(selectedCategoryName) {
        selectedCategoryName?.let { name -> ToolCategory.entries.firstOrNull { it.name == name } }
    }

    val allTools = McpToolRegistry.allTools
    val enabledCount = remember(config.disabledTools, config.readOnlyMode) {
        allTools.count { tool ->
            tool.name !in config.disabledTools && !(config.readOnlyMode && tool.isWriteAction)
        }
    }

    val filteredTools = remember(searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        allTools.filter { tool ->
            val matchesCategory = selectedCategory == null || tool.category == selectedCategory
            val matchesQuery = q.isEmpty() ||
                tool.name.lowercase().contains(q) ||
                tool.title.lowercase().contains(q) ||
                tool.description.lowercase().contains(q)
            matchesCategory && matchesQuery
        }
    }
    val grouped = remember(filteredTools) { filteredTools.groupBy { it.category } }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mcp_tools_search_input"),
                singleLine = true,
                placeholder = { Text("Search ${allTools.size} MCP tools (tap, volume, alarm, settings...)") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search MCP tools"
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategoryName = null },
                    label = { Text("All (${allTools.size})") },
                    modifier = Modifier.testTag("filter_tools_all")
                )
                ToolCategory.entries.forEach { category ->
                    val count = remember(category) { allTools.count { it.category == category } }
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = {
                            selectedCategoryName = if (selectedCategory == category) null else category.name
                        },
                        label = { Text("${category.label} ($count)") },
                        modifier = Modifier.testTag("filter_tools_${category.name.lowercase()}")
                    )
                }
            }

            Text(
                text = "$enabledCount of ${allTools.size} tools active" +
                    if (config.readOnlyMode) " (Read-Only Mode locks write actions)" else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (filteredTools.isEmpty()) {
                item(key = "empty_tools_state") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = "No MCP tools match \"$searchQuery\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                ToolCategory.entries.forEach { category ->
                    val tools = grouped[category].orEmpty()
                    if (tools.isNotEmpty()) {
                        item(key = "header_${category.name}") {
                            Text(
                                text = "${category.label} (${tools.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(tools, key = { it.name }) { tool ->
                            val enabled = tool.name !in config.disabledTools
                            val blockedByReadOnly = config.readOnlyMode && tool.isWriteAction
                            McpToolCard(
                                tool = tool,
                                enabled = enabled && !blockedByReadOnly,
                                blockedByReadOnly = blockedByReadOnly,
                                onToggle = { onToggleTool(tool.name, it) },
                                onRun = { onRunToolNow(tool.name, tool.sampleArgsJson) },
                                onOpenPlayground = { onOpenInPlayground(tool.name) }
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun McpToolCard(
    tool: McpToolDescriptor,
    enabled: Boolean,
    blockedByReadOnly: Boolean,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit,
    onOpenPlayground: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 16.dp),
        shape = MaterialTheme.shapes.medium,
        colors = glassCardColors(),
        border = glassBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tool.name,
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (tool.isWriteAction) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Text(
                                text = if (tool.isWriteAction) "ACTION" else "READ",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tool.isWriteAction) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(tool.title, style = MaterialTheme.typography.titleMedium)
                }

                Switch(
                    checked = enabled,
                    enabled = !blockedByReadOnly,
                    onCheckedChange = onToggle
                )
            }

            Text(
                text = tool.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (blockedByReadOnly) "Locked by Read-Only Mode" else "Sample: ${tool.sampleArgsJson}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = onOpenPlayground,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("playground_tool_${tool.name}"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Test")
                    }
                    OutlinedButton(
                        onClick = onRun,
                        enabled = enabled,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("run_tool_${tool.name}"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Run")
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaudeQuickConnectCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    loopbackTest: LoopbackTestResult?,
    isRunningSelfTest: Boolean,
    onRunSelfTest: () -> Unit,
    onOptimizeForClaude: (Boolean) -> Unit,
    onSwitchToPermanentRelay: () -> Unit = {},
    onToggleAutoStartTunnel: (Boolean) -> Unit = {},
    onToggleAutoCopyClaudeUrl: (Boolean) -> Unit = {},
    onToggleConnectorLinkAudio: (Boolean) -> Unit = {},
    onToggleConnectorLinkHaptics: (Boolean) -> Unit = {},
    onPreviewConnectorLinkCue: () -> Unit = {},
    onOpenConnectorDiagnostics: () -> Unit = {}
) {
    val context = LocalContext.current
    var selectedClaudeTab by rememberSaveable { mutableIntStateOf(3) }
    var showTroubleshooting by rememberSaveable { mutableStateOf(false) }
    var showAdvancedSnippets by rememberSaveable { mutableStateOf(false) }
    var pendingAutoCopyHttps by rememberSaveable { mutableStateOf(false) }

    val sseUrl = remember(config, stats.localIp, stats.liveTunnelUrl) {
        ClientConfigGenerator.claudeSseUrl(config, stats.localIp, stats.liveTunnelUrl)
    }
    val universalUrl = remember(config, stats.localIp, stats.liveTunnelUrl) {
        ClientConfigGenerator.universalMcpUrl(config, stats.localIp, stats.liveTunnelUrl)
    }
    val httpsClaudeMcpUrl = remember(config, stats.liveTunnelUrl) {
        ClientConfigGenerator.claudeHttpsMcpUrl(config, stats.liveTunnelUrl)
    }
    val isRunning = stats.isRunning
    val isTunnelLive = httpsClaudeMcpUrl != null
    val isTunnelConnecting = stats.tunnelStatus == TunnelStatus.CONNECTING
    val autoCopiedToast = stringResource(R.string.claude_https_autocopied_toast)
    val startingHttpsToast = stringResource(R.string.claude_https_starting_toast)
    val universalCopiedToast = stringResource(R.string.universal_mcp_copied_toast)

    LaunchedEffect(httpsClaudeMcpUrl, pendingAutoCopyHttps) {
        if (pendingAutoCopyHttps && httpsClaudeMcpUrl != null) {
            pendingAutoCopyHttps = false
            val toCopy = config.universalConnectorUrl(stats.localIp, stats.liveTunnelUrl)
            copyText(context, "Universal MCP URL", toCopy)
            Toast.makeText(context, autoCopiedToast, Toast.LENGTH_LONG).show()
        }
    }

    val quickConnectAccent = if (isRunning && isTunnelLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 0)
            .card3DDepth(
                tiltMultiplier = 1.1f,
                cornerRadius = 22.dp,
                accentColor = quickConnectAccent
            ),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(accent = quickConnectAccent),
        border = glassBorderStroke(
            accent = if (isRunning && isTunnelLive) MaterialTheme.colorScheme.secondary
            else if (isRunning) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.error,
            isHighlighted = isRunning,
            width = 1.5.dp
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Terminal3DWaveGrid(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FlashOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.universal_mcp_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "1 URL • Streamable HTTP + SSE • Any AI",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isRunning && isTunnelLive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else if (isRunning) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(8.dp),
                            shape = RoundedCornerShape(50),
                            color = if (isRunning && isTunnelLive) MaterialTheme.colorScheme.secondary
                            else if (isRunning) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.error
                        ) {}
                        Text(
                            text = when {
                                isRunning && isTunnelLive -> stringResource(R.string.universal_mcp_ready_badge)
                                isRunning -> "SERVER ONLINE"
                                else -> "SERVER STOPPED"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isRunning && isTunnelLive -> MaterialTheme.colorScheme.onSecondaryContainer
                                isRunning -> MaterialTheme.colorScheme.onPrimaryContainer
                                else -> MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.universal_mcp_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Supported AI connector badges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Claude", "ChatGPT", "Cursor", "Gemini", "VS Code", "Windsurf", "Any MCP").forEach { aiName ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = aiName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (stats.lastLinkedClientName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                    modifier = Modifier.testTag("last_linked_client_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.universal_mcp_linked_client_badge, stats.lastLinkedClientName),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Single Canonical MCP URL Box (Tap to Copy)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable {
                        copyText(context, "Universal MCP URL", universalUrl)
                        val msg = if (isTunnelLive) universalCopiedToast
                            else context.getString(R.string.universal_mcp_copied_local_warning_toast)
                        Toast.makeText(context, msg, if (isTunnelLive) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                    }
                    .testTag("universal_single_url_box"),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    1.dp,
                    if (isTunnelLive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isTunnelLive) {
                                "SINGLE UNIVERSAL MCP URL (HTTPS LIVE)"
                            } else {
                                stringResource(R.string.claude_https_http_only_label)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isTunnelLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = universalUrl,
                            fontFamily = MonoFontFamily,
                            fontSize = 12.5.sp,
                            color = if (isTunnelLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    IconButton(
                        onClick = {
                            copyText(context, "Universal MCP URL", universalUrl)
                            val msg = if (isTunnelLive) universalCopiedToast
                                else context.getString(R.string.universal_mcp_copied_local_warning_toast)
                            Toast.makeText(context, msg, if (isTunnelLive) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                        },
                        modifier = Modifier.testTag("copy_universal_mcp_url_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy Universal MCP URL",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (config.isSplashWallBlocked(stats.liveTunnelUrl)) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cloud_connector_localt_warning_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.gemini_loca_lt_warning_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Text(
                            text = stringResource(R.string.gemini_loca_lt_warning_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        OutlinedButton(
                            onClick = onSwitchToPermanentRelay,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("universal_switch_permanent_relay_btn")
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.gemini_loca_lt_switch_btn))
                        }
                    }
                }
            }

            if (!isTunnelLive) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("claude_https_required_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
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
                                modifier = Modifier.size(18.dp)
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
                        val tunnelErr = stats.tunnelError?.trim().orEmpty()
                        if (tunnelErr.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.universal_mcp_tunnel_error_label, tunnelErr),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                pendingAutoCopyHttps = true
                                selectedClaudeTab = 3
                                onOptimizeForClaude(true)
                                Toast.makeText(context, startingHttpsToast, Toast.LENGTH_LONG).show()
                            },
                            enabled = !isTunnelConnecting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("claude_enable_https_button")
                        ) {
                            if (isTunnelConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (isTunnelConnecting) R.string.claude_https_connecting_btn
                                    else R.string.claude_https_enable_btn
                                )
                            )
                        }
                    }
                }
            }

            if (config.authMode != AuthMode.OPEN_LAN) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("claude_auth_key_warning_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.claude_nokey_auth_warn_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Text(
                            text = stringResource(R.string.claude_nokey_auth_warn_body, config.authMode.label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Button(
                            onClick = {
                                if (!isTunnelLive) pendingAutoCopyHttps = true
                                onOptimizeForClaude(true)
                                Toast.makeText(
                                    context,
                                    "Switched to Instant No-Key Direct & HTTPS — paste your single URL into any AI connector!",
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("claude_enable_nokey_button")
                        ) {
                            Icon(Icons.Rounded.FlashOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.claude_nokey_enable_btn))
                        }
                    }
                }
            }

            // Primary Instant-Connect Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onOptimizeForClaude(true)
                        val cleanHttpsMcp = config.claudeHttpsMcpEndpoint(stats.liveTunnelUrl)
                        if (cleanHttpsMcp != null) {
                            val single = config.universalConnectorUrl(stats.localIp, stats.liveTunnelUrl)
                            copyText(context, "Universal MCP URL", single)
                            Toast.makeText(context, universalCopiedToast, Toast.LENGTH_LONG).show()
                        } else {
                            pendingAutoCopyHttps = true
                            Toast.makeText(context, startingHttpsToast, Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("fix_for_claude_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.universal_mcp_copy_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onRunSelfTest,
                    enabled = !isRunningSelfTest,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("claude_quick_self_test_button")
                ) {
                    if (isRunningSelfTest) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.universal_mcp_verify_btn), maxLines = 1)
                }
            }

            OutlinedButton(
                onClick = onOpenConnectorDiagnostics,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("open_connector_diagnostics_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Science,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.connector_diag_open_btn), maxLines = 1)
            }

            // Auto-Start & Auto-Copy Controls
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.universal_mcp_auto_start_title), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.universal_mcp_auto_start_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.autoStartTunnelOnLaunch,
                            onCheckedChange = onToggleAutoStartTunnel,
                            modifier = Modifier.testTag("universal_auto_start_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.universal_mcp_auto_copy_title), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.universal_mcp_auto_copy_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.autoCopyClaudeUrlOnConnect,
                            onCheckedChange = onToggleAutoCopyClaudeUrl,
                            modifier = Modifier.testTag("universal_auto_copy_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(stringResource(R.string.universal_mcp_link_audio_title), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(R.string.universal_mcp_link_audio_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = config.connectorLinkAudioEnabled,
                            onCheckedChange = onToggleConnectorLinkAudio,
                            modifier = Modifier.testTag("connector_link_audio_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Vibration,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(stringResource(R.string.universal_mcp_link_haptics_title), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    stringResource(R.string.universal_mcp_link_haptics_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = config.connectorLinkHapticsEnabled,
                            onCheckedChange = onToggleConnectorLinkHaptics,
                            modifier = Modifier.testTag("connector_link_haptics_switch")
                        )
                    }
                    OutlinedButton(
                        onClick = onPreviewConnectorLinkCue,
                        enabled = config.connectorLinkAudioEnabled || config.connectorLinkHapticsEnabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("test_connector_link_cue_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.universal_mcp_test_cue_btn))
                    }
                }
            }

            loopbackTest?.let { res ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (res.success) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (res.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (res.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = res.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (res.success) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (!res.success) {
                            com.example.ui.components.CopyErrorIconButton(
                                title = "Endpoint Verification Error",
                                message = res.summary,
                                source = "LoopbackTest",
                                testTag = "connect_loopback_copy_error_btn"
                            )
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable { showAdvancedSnippets = !showAdvancedSnippets }
                    .testTag("toggle_advanced_snippets_button"),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.universal_mcp_snippets_toggle),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Icon(
                        imageVector = if (showAdvancedSnippets) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            AnimatedVisibility(visible = showAdvancedSnippets) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        val tabs = listOf("Desktop", "Bridge", "CLI", "Web", "USB")
                        tabs.forEachIndexed { idx, title ->
                            SegmentedButton(
                                selected = selectedClaudeTab == idx,
                                onClick = { selectedClaudeTab = idx },
                                shape = SegmentedButtonDefaults.itemShape(idx, tabs.size)
                            ) {
                                Text(text = title, maxLines = 1, fontSize = 11.sp, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    when (selectedClaudeTab) {
                        0 -> {
                            val snippet = """
                                {
                                  "mcpServers": {
                                    "android-remote": {
                                      "url": "$universalUrl"
                                    }
                                  }
                                }
                            """.trimIndent()
                            ClaudeSnippetBox(
                                title = "claude_desktop_config.json (Universal URL)",
                                pathHint = "macOS: ~/Library/Application Support/Claude/claude_desktop_config.json\nWindows: %APPDATA%\\Claude\\claude_desktop_config.json",
                                snippet = snippet,
                                testTag = "copy_claude_desktop_native_button"
                            )
                        }
                        1 -> {
                            val snippet = """
                                {
                                  "mcpServers": {
                                    "android-remote": {
                                      "command": "npx",
                                      "args": [
                                        "-y",
                                        "mcp-remote",
                                        "$universalUrl"
                                      ]
                                    }
                                  }
                                }
                            """.trimIndent()
                            ClaudeSnippetBox(
                                title = "claude_desktop_config.json (Universal stdio Bridge)",
                                pathHint = "Works on any Claude Desktop version. Requires Node.js / npx on computer.",
                                snippet = snippet,
                                testTag = "copy_claude_desktop_bridge_button"
                            )
                        }
                        2 -> {
                            val cmd = "claude mcp add android-remote \"$universalUrl\""
                            ClaudeSnippetBox(
                                title = "Claude Code CLI Command",
                                pathHint = "Run in terminal on your computer. Registers Remote MCP with 1 command.",
                                snippet = cmd,
                                testTag = "copy_claude_code_button"
                            )
                        }
                        3 -> {
                            if (httpsClaudeMcpUrl != null) {
                                ClaudeSnippetBox(
                                    title = "Claude / ChatGPT / Gemini Universal HTTPS URL",
                                    pathHint = "Public HTTPS tunnel is LIVE — ${stringResource(R.string.claude_nokey_web_hint)}",
                                    snippet = universalUrl,
                                    testTag = "copy_claude_ai_url_button"
                                )
                            } else {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.claude_https_required_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = stringResource(R.string.claude_https_web_placeholder),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(
                                            onClick = {
                                                pendingAutoCopyHttps = true
                                                onOptimizeForClaude(true)
                                                Toast.makeText(context, startingHttpsToast, Toast.LENGTH_LONG).show()
                                            },
                                            enabled = !isTunnelConnecting,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("copy_claude_ai_url_button")
                                        ) {
                                            if (isTunnelConnecting) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(
                                                    if (isTunnelConnecting) R.string.claude_https_connecting_btn
                                                    else R.string.claude_https_enable_btn
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            val usbSnippet = """
                                # 1. Connect phone via USB cable and run in terminal:
                                adb reverse tcp:${config.port} tcp:${config.port}

                                # 2. In claude_desktop_config.json or any local MCP client, use:
                                "url": "https://localhost:${config.port}/mcp"
                            """.trimIndent()
                            ClaudeSnippetBox(
                                title = "USB Cable Zero-Lag Bridge (ADB)",
                                pathHint = "100% immune to Wi-Fi router isolation and firewall blocks. Supports $sseUrl too.",
                                snippet = usbSnippet,
                                testTag = "copy_adb_usb_button"
                            )
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { showTroubleshooting = !showTroubleshooting },
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Fix 'Trouble Connecting to This Server' (Gemini / Claude)",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Icon(
                        imageVector = if (showTroubleshooting) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            AnimatedVisibility(visible = showTroubleshooting) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TroubleshootItem(
                        num = "1",
                        title = "Gemini / Claude says 'We had trouble connecting to this server'?",
                        desc = "Ensure Universal HTTPS (Pinggy / localhost.run) is live or use Permanent Cloud Relay / Cloudflare Tunnel / Tailscale Funnel. Legacy *.loca.lt domains inject an HTML splash page that blocks cloud AI connectors."
                    )
                    TroubleshootItem(
                        num = "2",
                        title = "Use No API Key (Direct) Auth",
                        desc = "If Gemini or Claude rejects auth or asks for OAuth credentials, switch Auth Mode to No API Key (Direct) so your single /mcp URL connects with zero API keys."
                    )
                    TroubleshootItem(
                        num = "3",
                        title = "Verify Public Handshake First",
                        desc = "Tap 'Verify Instant Connect' above — it sends real initialize, notifications/initialized, and tools/list calls over your public HTTPS URL to catch relay walls before you paste."
                    )
                    TroubleshootItem(
                        num = "4",
                        title = "Restart Desktop Clients",
                        desc = "Claude Desktop only reloads claude_desktop_config.json on full app launch. Completely quit and reopen it after editing config."
                    )
                }
            }
        }
    }
}

@Composable
private fun ClaudeSnippetBox(
    title: String,
    pathHint: String,
    snippet: String,
    testTag: String
) {
    val context = LocalContext.current
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(
                    onClick = {
                        copyText(context, title, snippet)
                        Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag(testTag)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy")
                }
            }
            if (pathHint.isNotBlank()) {
                Text(
                    text = pathHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            Text(
                text = snippet,
                fontFamily = MonoFontFamily,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun TroubleshootItem(num: String, title: String, desc: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(20.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = num,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontSize = 12.5.sp)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
        }
    }
}

