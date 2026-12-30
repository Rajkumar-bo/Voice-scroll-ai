package com.example.ui

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AuditLogEntry
import com.example.data.CloudUiState
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthClientCredential
import com.example.data.OAuthPendingApproval
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.mcp.TunnelProbeState
import com.example.security.TokenVaultStatus
import com.example.ui.screens.AccessibilityVisualizerScreen
import com.example.ui.screens.AiAgentScreen
import com.example.ui.screens.ConnectAndToolsScreen
import com.example.ui.screens.ConnectorDiagnosticsScreen
import com.example.ui.screens.ControlDashboardScreen
import com.example.ui.screens.MacroRetryConfigScreen
import com.example.ui.screens.McpPlaygroundScreen
import com.example.ui.screens.PlaybookFlowchartScreen
import com.example.ui.screens.PrivacyAndLogsScreen
import com.example.ui.screens.SecurityAndTokensScreen
import com.example.ui.screens.Spatial3DDashboardScreen
import com.example.ui.screens.TelemetryLogsScreen
import com.example.update.UpdateCheckState

@Composable
internal fun ControlDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    tunnelProbeState: TunnelProbeState,
    pendingApprovals: List<OAuthPendingApproval>,
    isSigningIn: Boolean,
    authError: String?,
    onDismissAuthError: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onLaunchSystemSettings: (String) -> Unit,
    onRequestPostNotifications: () -> Unit,
    onPickPhoneFiles: () -> Unit,
    onMountPhoneFolder: () -> Unit,
    onOpenSafGuide: () -> Unit,
    onToggleVoiceListening: () -> Unit,
    onImportGestureMacrosJson: () -> Unit,
    onOpenSurvivalChecklist: () -> Unit = {}
) {
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val cloudSyncError by vm.cloudSyncError.collectAsStateWithLifecycle()
    val accessibilityTelemetry by vm.accessibilityTelemetry.collectAsStateWithLifecycle()
    val gestureVisualEvents by vm.gestureVisualEvents.collectAsStateWithLifecycle()
    val latestScreenSnapshot by vm.latestScreenSnapshot.collectAsStateWithLifecycle()
    val accessibilitySnapshot by vm.accessibilitySnapshot.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val workflowRuns by vm.workflowRuns.collectAsStateWithLifecycle()
    val workflowBackend by vm.workflowBackend.collectAsStateWithLifecycle()
    val firebaseImportFeedback by vm.firebaseImportFeedback.collectAsStateWithLifecycle()
    val vfsState by vm.vfsState.collectAsStateWithLifecycle()
    val vfsCurrentPath by vm.vfsCurrentPath.collectAsStateWithLifecycle()
    val vfsEntries by vm.vfsEntries.collectAsStateWithLifecycle()
    val vfsPreviewFile by vm.vfsPreviewFile.collectAsStateWithLifecycle()
    val vfsFeedback by vm.vfsFeedback.collectAsStateWithLifecycle()
    val deviceDownloads by vm.deviceDownloads.collectAsStateWithLifecycle()
    val isScanningDownloads by vm.isScanningDownloads.collectAsStateWithLifecycle()
    val downloadsLastSyncedMs by vm.downloadsLastSyncedMs.collectAsStateWithLifecycle()
    val isPhoneSearching by vm.isPhoneSearching.collectAsStateWithLifecycle()
    val phoneSearchResult by vm.phoneSearchResult.collectAsStateWithLifecycle()
    val phoneFilePreviewTitle by vm.phoneFilePreviewTitle.collectAsStateWithLifecycle()
    val phoneFilePreviewContent by vm.phoneFilePreviewContent.collectAsStateWithLifecycle()
    val isLoadingPhoneFilePreview by vm.isLoadingPhoneFilePreview.collectAsStateWithLifecycle()
    val termuxBridgeStatus by vm.termuxBridgeStatus.collectAsStateWithLifecycle()
    val termuxPacketLogs by vm.termuxPacketLogs.collectAsStateWithLifecycle()
    val termuxCommandHistory by vm.termuxCommandHistory.collectAsStateWithLifecycle()
    val shizukuState by vm.shizukuState.collectAsStateWithLifecycle()
    val gestureMacros by vm.gestureMacros.collectAsStateWithLifecycle()
    val gestureMacroPlayback by vm.gestureMacroPlayback.collectAsStateWithLifecycle()
    val gestureMacroRunHistory by vm.gestureMacroRunHistory.collectAsStateWithLifecycle()
    val voiceMacroState by vm.voiceMacroState.collectAsStateWithLifecycle()
    val macroTransferFeedback by vm.macroTransferFeedback.collectAsStateWithLifecycle()
    val wsPingState by vm.wsPingState.collectAsStateWithLifecycle()
    val turboTunnelState by vm.turboTunnelState.collectAsStateWithLifecycle()
    val tunnelMetrics by vm.tunnelMetrics.collectAsStateWithLifecycle()
    val authorizedClients by vm.authorizedClients.collectAsStateWithLifecycle()
    val lastOAuthAutoRefreshAtMs by vm.lastOAuthAutoRefreshAtMs.collectAsStateWithLifecycle()
    val monitoredPortsSummary by com.example.data.AppStateRegistry.monitoredPortsSummary.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    ControlDashboardScreen(
        config = config,
        stats = stats,
        readiness = readiness,
        pendingApprovals = pendingApprovals,
        isSignedIn = vm.isSignedIn,
        isSigningIn = isSigningIn,
        userDisplayName = vm.currentUserDisplayName,
        userEmail = vm.currentUserEmail,
        cloudSyncError = cloudSyncError,
        authError = authError,
        onDismissCloudError = vm::dismissCloudSyncError,
        onDismissAuthError = onDismissAuthError,
        onSignInWithGoogle = onSignInWithGoogle,
        onSignOut = onSignOut,
        onToggleServer = vm::toggleServer,
        onToggleContinuousServer = vm::updateContinuousServer,
        onToggleStartOnBoot = vm::updateStartOnBoot,
        onToggleContinuousAccessibility = vm::updateContinuousAccessibility,
        onToggleLockServerUrl = vm::updateLockServerUrl,
        onStartTunnel = { vm.startBuiltInTunnel() },
        onSaveStaticDomain = vm::saveStaticDomainConfig,
        onOpenAccessibilitySettings = { onLaunchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
        onOpenNotificationSettings = { onLaunchSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
        onOpenBatterySettings = { onLaunchSystemSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) },
        onRequestPostNotifications = onRequestPostNotifications,
        onApproveOAuth = vm::approveOAuthRequest,
        onDenyOAuth = vm::denyOAuthRequest,
        onToggleReadOnly = vm::toggleReadOnlyMode,
        onTogglePrivacy = vm::togglePrivacyEnabled,
        onSelectTokenOptimization = vm::updateTokenOptimization,
        onOpenConnectTab = { vm.selectDestination(AppDestination.CONNECT) },
        accessibilityTelemetry = accessibilityTelemetry,
        gestureVisualEvents = gestureVisualEvents,
        latestScreenSnapshot = accessibilitySnapshot ?: latestScreenSnapshot,
        onScanLiveScreen = vm::scanLiveAccessibilityNodes,
        onPreviewTap = vm::dispatchPreviewTap,
        onPreviewSwipe = vm::dispatchPreviewSwipe,
        onPreviewPinch = vm::dispatchPreviewPinch,
        onToggleGestureAudio = vm::toggleGestureAudio,
        onToggleGestureHaptics = vm::toggleGestureHaptics,
        onUpdateGestureHapticIntensity = vm::updateGestureHapticIntensity,
        onUpdateGestureClickFrequencyHz = vm::updateGestureClickFrequencyHz,
        onPreviewTouchFeedback = vm::previewTouchFeedback,
        onResetTouchFeedbackDefaults = vm::resetTouchFeedbackDefaults,
        onToggleScreenOverlay = vm::toggleScreenGestureOverlay,
        onScrollLive = vm::dispatchLiveScroll,
        onTriggerBack = vm::dispatchLiveBack,
        onTapLiveNode = vm::dispatchLiveNodeClick,
        onClearGestureTrails = vm::clearGestureVisualEvents,
        onOpenAccessibilityInspector = vm::openAccessibilityInspector,
        onOpenAccessibilityVisualizer = vm::openAccessibilityVisualizer,
        updateState = updateState,
        otaDownloadState = vm.otaDownloadState.collectAsStateWithLifecycle().value,
        onCheckForUpdates = { vm.checkForAppUpdates() },
        onOpenUpdatesSection = vm::openUpdatesSection,
        onOpenUpdatePrompt = vm::openUpdatePromptNow,
        onInstallDownloadedApk = { apkFile -> vm.installDownloadedApk(context, apkFile) },
        workflowRuns = workflowRuns,
        workflowBackend = workflowBackend,
        firebaseImportFeedback = firebaseImportFeedback,
        onLaunchAutonomousWorkflow = { goal, dryRun -> vm.launchAutonomousWorkflow(goal, dryRun) },
        onCancelAutonomousWorkflow = vm::cancelAutonomousWorkflow,
        onClearFinishedWorkflows = vm::clearFinishedWorkflowRuns,
        onImportGoogleServicesJson = vm::importGoogleServicesJson,
        onDismissFirebaseImportFeedback = vm::dismissFirebaseImportFeedback,
        vfsState = vfsState,
        vfsCurrentPath = vfsCurrentPath,
        vfsEntries = vfsEntries,
        vfsPreviewFile = vfsPreviewFile,
        vfsFeedback = vfsFeedback,
        onRefreshVfs = vm::refreshVfs,
        onSelectVfsPath = vm::navigateVfs,
        onNavigateVfsUp = vm::navigateVfsUp,
        onOpenVfsPreview = vm::previewVfsFile,
        onCloseVfsPreview = vm::closeVfsPreview,
        onCreateVfsSnapshot = vm::createVfsSnapshot,
        onRestoreVfsSnapshot = vm::restoreVfsSnapshot,
        onDeleteVfsSnapshot = vm::deleteVfsSnapshot,
        onExportVfsZip = vm::exportVfsPathZip,
        onClearVfsScratch = vm::clearVfsScratch,
        onDismissVfsFeedback = vm::dismissVfsFeedback,
        deviceDownloads = deviceDownloads,
        isScanningDownloads = isScanningDownloads,
        downloadsLastSyncedMs = downloadsLastSyncedMs,
        isPhoneSearching = isPhoneSearching,
        phoneSearchResult = phoneSearchResult,
        phoneFilePreviewTitle = phoneFilePreviewTitle,
        phoneFilePreviewContent = phoneFilePreviewContent,
        isLoadingPhoneFilePreview = isLoadingPhoneFilePreview,
        onRefreshDeviceDownloads = vm::refreshDeviceDownloads,
        onPickPhoneFiles = onPickPhoneFiles,
        onPreviewDeviceDownload = vm::previewDeviceDownload,
        onClosePhoneFilePreview = vm::closePhoneFilePreview,
        onRemoveDeviceDownload = { entry -> vm.removePhoneFile(entry.uri) },
        onMountPhoneFolder = onMountPhoneFolder,
        onRemovePhoneFolder = vm::removePhoneFolder,
        onOpenSafGuide = onOpenSafGuide,
        onRunPhoneSearch = vm::runQuickPhoneSearch,
        onClearPhoneSearchResult = vm::clearPhoneSearchResult,
        onCommitDownloadsRenderer3D = vm::updateDownloadsRenderer3D,
        onResetDownloadsRenderer3D = vm::resetDownloadsRenderer3D,
        termuxBridgeStatus = termuxBridgeStatus,
        termuxPacketLogs = termuxPacketLogs,
        termuxCommandHistory = termuxCommandHistory,
        onToggleTermuxBridgeEnabled = vm::toggleTermuxBridgeEnabled,
        onToggleTermuxAutoMonitor = vm::toggleTermuxAutoMonitor,
        onTestTermuxBridge = vm::checkTermuxBridgeStatus,
        onOpenTermuxApp = vm::openTermuxApp,
        onRegenerateTermuxToken = vm::regenerateTermuxBridgeToken,
        onRunTermuxOrPhoneShell = vm::runDashboardShellCommand,
        onClearTermuxOutput = vm::clearTermuxCommandOutput,
        onClearTermuxPackets = vm::clearTermuxPacketLogs,
        onRemoveTermuxHistoryItem = vm::removeTermuxHistoryItem,
        onClearTermuxHistory = vm::clearTermuxCommandHistory,
        shizukuState = shizukuState,
        onRequestShizukuPermission = vm::requestShizukuPermission,
        onOpenShizukuApp = vm::openShizukuManager,
        onRefreshShizukuStatus = vm::refreshShizukuStatus,
        onTestShizukuRebind = vm::testShizukuRebind,
        onBoostPermissionsWithShizuku = vm::boostPermissionsWithShizuku,
        onRunShizukuQuickInspect = vm::runShizukuQuickInspect,
        onRunShizukuAdbShell = vm::runShizukuAdbShell,
        onClearShizukuOutput = vm::clearShizukuOutput,
        gestureMacros = gestureMacros,
        gestureMacroPlayback = gestureMacroPlayback,
        gestureMacroRunHistory = gestureMacroRunHistory,
        voiceMacroState = voiceMacroState,
        gestureMacroTransferFeedback = macroTransferFeedback,
        onOpenGestureRecorder = vm::openGestureMacroRecorder,
        onPlayGestureMacro = { macro -> vm.playGestureMacro(macro) },
        onStopGesturePlayback = vm::stopGestureMacroPlayback,
        onClearGestureRunHistory = vm::clearGestureMacroRunHistory,
        onToggleVoiceListening = onToggleVoiceListening,
        onToggleVoiceContinuous = vm::setVoiceContinuousHandsFree,
        onToggleVoiceConfirmation = vm::setVoiceConfirmationEnabled,
        onClearVoiceCommands = vm::clearVoiceCommandHistory,
        onEditGestureTimeline = vm::openGestureTimelineEditor,
        onExportGestureMacros = vm::openGestureMacroExport,
        onImportGestureMacrosJson = onImportGestureMacrosJson,
        onDismissMacroTransferFeedback = vm::dismissMacroTransferFeedback,
        onRunGestureMacroWithAgent = vm::runGestureMacroWithAgent,
        onDeleteGestureMacro = vm::deleteGestureMacro,
        onUpdateMacroLatencyThresholds = vm::updateMacroLatencyThresholds,
        onUpdateMacroRetrySettings = vm::updateMacroLatencyRetrySettings,
        onResetMacroLatencyThresholds = vm::resetMacroLatencyThresholds,
        wsPingState = wsPingState,
        turboTunnelState = turboTunnelState,
        tunnelMetrics = tunnelMetrics,
        tunnelProbeState = tunnelProbeState,
        onToggleWsMonitor = vm::toggleWebSocketMonitor,
        onPingWsNow = vm::pingWebSocketNow,
        onToggleTurboTunnel = vm::toggleTurboTunnel,
        onRescanTurboRelays = vm::rescanTurboRelays,
        onSelectTurboRelay = vm::selectTurboRelayCandidate,
        onPingTunnel = vm::pingConfiguredTunnel,
        onBurstPingTunnel = vm::runTunnelBurstTest,
        onReconnectTunnel = vm::reconnectBuiltInTunnel,
        onOpenTelemetryLogs = vm::openTelemetryLogsScreen,
        onOpenMacroRetryConfig = vm::openMacroRetryConfigScreen,
        onEnableKeylessClaude = vm::enableKeylessClaudeAccess,
        onOpenPlaybookFlowchart = vm::openPlaybookScreen,
        onOpenSpatial3DDashboard = vm::openSpatial3DDashboard,
        onSelectThemeMode = vm::updateThemeMode,
        onSelectGlassStyle = vm::updateGlassStyle,
        onResetThemeAndGlass = vm::resetThemeAndGlassDefaults,
        authorizedClients = authorizedClients,
        lastOAuthAutoRefreshAtMs = lastOAuthAutoRefreshAtMs,
        onToggleOAuthAutoRefresh = vm::toggleOAuthAutoRefresh,
        onSelectOAuthLeadMinutes = vm::updateOAuthRotationLeadMinutes,
        onRefreshOAuthSession = vm::refreshOAuthSession,
        onRotateOAuthSession = vm::rotateOAuthSessionToken,
        onTriggerExpiringTokenPreview = vm::triggerExpiringTokenPreview,
        onOpenSecuritySessions = vm::openSecuritySessionsTab,
        monitoredPortsSummary = monitoredPortsSummary,
        onOpenSurvivalChecklist = onOpenSurvivalChecklist
    )
}

@Composable
internal fun AgentDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    onSignInWithGoogle: () -> Unit,
    onToggleVoiceListening: () -> Unit
) {
    val chatMessages by vm.chatMessages.collectAsStateWithLifecycle()
    val savedMacrosState by vm.savedMacrosState.collectAsStateWithLifecycle()
    val isAgentBusy by vm.isAgentBusy.collectAsStateWithLifecycle()
    val gestureMacros by vm.gestureMacros.collectAsStateWithLifecycle()
    val agentVoiceState by vm.agentVoiceState.collectAsStateWithLifecycle()

    AiAgentScreen(
        config = config,
        stats = stats,
        messages = chatMessages,
        savedMacrosState = savedMacrosState,
        isSignedIn = vm.isSignedIn,
        isBusy = isAgentBusy,
        onSelectProvider = vm::selectAiProvider,
        onSendPrompt = vm::sendAgentMessage,
        onSaveMacro = { title, prompt -> vm.saveAutomationMacro(title, prompt) },
        onDeleteMacro = vm::deleteAutomationMacro,
        onSignInWithGoogle = onSignInWithGoogle,
        onClearChat = vm::clearChat,
        onOpenApiKeys = { vm.selectDestination(AppDestination.CONNECT) },
        onConnectClaudeNoKey = vm::enableKeylessClaudeAccess,
        gestureMacros = gestureMacros,
        onOpenGestureRecorder = vm::openGestureMacroRecorder,
        onRunGestureMacro = vm::runGestureMacroWithAgent,
        voiceState = agentVoiceState,
        onToggleVoiceListening = onToggleVoiceListening,
        onToggleVoiceAutoExecute = vm::toggleAgentVoiceAutoExecute,
        onDispatchParsedIntent = vm::dispatchParsedSpeechIntent,
        onDismissParsedIntent = vm::dismissAgentParsedIntent
    )
}

@Composable
internal fun PlaygroundDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig
) {
    val selectedPlaygroundTool by vm.selectedPlaygroundToolName.collectAsStateWithLifecycle()
    val playgroundLogs by vm.playgroundLogs.collectAsStateWithLifecycle()
    val isPlaygroundRunning by vm.isPlaygroundRunning.collectAsStateWithLifecycle()

    McpPlaygroundScreen(
        config = config,
        selectedToolName = selectedPlaygroundTool,
        logs = playgroundLogs,
        isRunning = isPlaygroundRunning,
        onSelectTool = vm::selectPlaygroundTool,
        onRunTool = vm::runPlaygroundTool,
        onRunDiagnosticSuite = vm::runSafeDiagnosticSuite,
        onClearLogs = vm::clearPlaygroundLogs,
        onClearLogsByIds = vm::clearPlaygroundLogsByIds,
        onTrimOlderLogs = vm::trimPlaygroundLogsKeepLatest
    )
}

@Composable
internal fun ConnectDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    tunnelProbeState: TunnelProbeState,
    authorizedClients: List<OAuthAuthorizedClient>,
    updateState: UpdateCheckState
) {
    val selectedSubTab by vm.selectedConnectSubTab.collectAsStateWithLifecycle()
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val tunnelMetrics by vm.tunnelMetrics.collectAsStateWithLifecycle()
    val wsPingState by vm.wsPingState.collectAsStateWithLifecycle()
    val loopbackTest by vm.loopbackTest.collectAsStateWithLifecycle()
    val isRunningSelfTest by vm.isRunningSelfTest.collectAsStateWithLifecycle()
    val toolTestOutput by vm.toolTestOutput.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    ConnectAndToolsScreen(
        config = config,
        stats = stats,
        authorizedClients = authorizedClients,
        loopbackTest = loopbackTest,
        isRunningSelfTest = isRunningSelfTest,
        toolTestOutput = toolTestOutput,
        selectedSubTab = selectedSubTab,
        updateState = updateState,
        tunnelProbeState = tunnelProbeState,
        tunnelMetrics = tunnelMetrics,
        wsPingState = wsPingState,
        readiness = readiness,
        onToggleServer = vm::toggleServer,
        onOpenAccessibilitySettings = {
            runCatching {
                context.startActivity(
                    android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
        onPingTunnel = vm::pingConfiguredTunnel,
        onSelectSubTab = vm::selectConnectSubTab,
        onCheckForUpdates = { vm.checkForAppUpdates() },
        onSaveUpdateSettings = vm::saveUpdateSettings,
        onOpenUpdatePrompt = vm::openUpdatePromptNow,
        onClearSkippedVersion = vm::clearSkippedUpdateVersion,
        otaDownloadState = vm.otaDownloadState.collectAsStateWithLifecycle().value,
        onDownloadAndInstall = { release -> vm.downloadAndInstallUpdate(release, context) },
        onCancelOtaDownload = vm::cancelOtaDownload,
        onInstallDownloadedApk = { apkFile -> vm.installDownloadedApk(context, apkFile) },
        onOpenInstallPermission = { vm.openUnknownAppSourcesSettings(context) },
        onRunSelfTest = vm::runLoopbackSelfTest,
        onUpdatePort = vm::updatePort,
        onUpdateBindAll = vm::updateBindAllInterfaces,
        onToggleContinuousServer = vm::updateContinuousServer,
        onToggleStartOnBoot = vm::updateStartOnBoot,
        onToggleContinuousAccessibility = vm::updateContinuousAccessibility,
        onToggleLockServerUrl = vm::updateLockServerUrl,
        onUpdateAuthMode = vm::updateAuthMode,
        onRegenerateToken = vm::regenerateBearerToken,
        onStartTunnel = vm::startBuiltInTunnel,
        onStopTunnel = vm::stopBuiltInTunnel,
        onUpdateTunnel = vm::updateTunnelConfig,
        onUpdateTunnelAuthToken = vm::updateTunnelAuthToken,
        onSaveStaticDomain = vm::saveStaticDomainConfig,
        onUpdateTunnelTransportSettings = vm::updateTunnelTransportSettings,
        onUpdatePersistentRelayConfig = vm::updatePersistentRelayConfig,
        onRegeneratePersistentRelaySecret = vm::regeneratePersistentRelaySecret,
        onEnableAlwaysOnHosting = vm::enableAlwaysOnHosting,
        onRevokeClient = vm::revokeAuthorizedClient,
        onTriggerOAuthDemo = {
            vm.triggerOAuthApprovalPreview()
            vm.selectDestination(AppDestination.CONTROL)
        },
        onUpdateApiKeys = vm::updateExternalApiKeys,
        onToggleTool = vm::toggleToolEnabled,
        onRunToolNow = vm::runToolNow,
        onOpenInPlayground = vm::openToolInPlayground,
        onOpenSecurityVault = vm::openSecurityScreen,
        onOptimizeForClaude = vm::optimizeForClaude,
        onToggleAutoStartTunnel = vm::setAutoStartTunnelOnLaunch,
        onToggleAutoCopyClaudeUrl = vm::setAutoCopyClaudeUrlOnConnect,
        onToggleConnectorLinkAudio = vm::setConnectorLinkAudioEnabled,
        onToggleConnectorLinkHaptics = vm::setConnectorLinkHapticsEnabled,
        onPreviewConnectorLinkCue = vm::previewConnectorLinkCue,
        onUpdateAutoTurboSettings = vm::updateAutoTurboSettings,
        onToggleAutoReconnectOnWsDrop = vm::updateAutoReconnectOnWsDrop,
        onUpdateMacroRetrySettings = vm::updateMacroLatencyRetrySettings,
        onOpenMacroRetryConfig = vm::openMacroRetryConfigScreen,
        onOpenConnectorDiagnostics = { vm.openConnectorDiagnostics() },
        onToggleGestureAudio = vm::toggleGestureAudio,
        onToggleGestureHaptics = vm::toggleGestureHaptics,
        onUpdateGestureHapticIntensity = vm::updateGestureHapticIntensity,
        onUpdateGestureClickFrequencyHz = vm::updateGestureClickFrequencyHz,
        onPreviewTouchFeedback = vm::previewTouchFeedback,
        onResetTouchFeedbackDefaults = vm::resetTouchFeedbackDefaults,
        onSelectThemeMode = vm::updateThemeMode,
        onSelectGlassStyle = vm::updateGlassStyle,
        onResetThemeAndGlass = vm::resetThemeAndGlassDefaults,
        onDismissToolOutput = vm::dismissToolTestOutput
    )
}

@Composable
internal fun PrivacyDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    tunnelProbeState: TunnelProbeState,
    authorizedClients: List<OAuthAuthorizedClient>
) {
    val privacySandbox by vm.privacySandbox.collectAsStateWithLifecycle()
    val localAuditLogs by vm.auditLogs.collectAsStateWithLifecycle()
    val cloudAuditLogsState by vm.cloudAuditLogsState.collectAsStateWithLifecycle()
    val telemetryEventLogs by vm.telemetryEventLogs.collectAsStateWithLifecycle()
    val tunnelMetrics by vm.tunnelMetrics.collectAsStateWithLifecycle()
    val wsPingState by vm.wsPingState.collectAsStateWithLifecycle()
    val gestureVisualEvents by vm.gestureVisualEvents.collectAsStateWithLifecycle()
    val gestureMacroRunHistory by vm.gestureMacroRunHistory.collectAsStateWithLifecycle()
    val isExportingDiagnostics by vm.isExportingDiagnostics.collectAsStateWithLifecycle()

    val mergedAuditLogs = remember(localAuditLogs, cloudAuditLogsState) {
        val cloudEntries = (cloudAuditLogsState as? CloudUiState.Success)?.data.orEmpty().map { doc ->
            AuditLogEntry(
                id = "cloud_${doc.id}",
                timestampMs = doc.createdAt?.toDate()?.time ?: System.currentTimeMillis(),
                source = doc.source,
                method = doc.method,
                toolName = doc.toolName,
                requestSummary = doc.requestSummary,
                responseSummary = doc.responseSummary,
                durationMs = doc.durationMs,
                success = doc.succeeded,
                piiRedactions = doc.piiRedactions.toInt(),
                estimatedTokensSaved = doc.tokensSaved.toInt()
            )
        }
        if (localAuditLogs.isNotEmpty()) localAuditLogs else cloudEntries
    }

    PrivacyAndLogsScreen(
        config = config,
        stats = stats,
        sandbox = privacySandbox,
        auditLogs = mergedAuditLogs,
        telemetryLogs = telemetryEventLogs,
        tunnelEventCount = tunnelMetrics.recentEvents.size + tunnelProbeState.history.size + wsPingState.history.size,
        gestureTraceCount = gestureVisualEvents.size + gestureMacroRunHistory.size,
        isExportingDiagnostics = isExportingDiagnostics,
        activeSessionCount = authorizedClients.size,
        onOpenSecurityVault = vm::openSecurityScreen,
        onOpenTelemetryLogs = vm::openTelemetryLogsScreen,
        onExportDiagnosticArchive = { vm.exportAndShareDiagnosticArchive(mergedAuditLogs) },
        onTogglePrivacy = vm::togglePrivacyEnabled,
        onToggleRestoreOnType = vm::togglePrivacyRestoreOnType,
        onToggleCategory = vm::togglePiiCategory,
        onAddKeyword = vm::addCustomKeyword,
        onRemoveKeyword = vm::removeCustomKeyword,
        onSandboxInputChange = vm::updatePrivacySandboxInput,
        onClearVault = vm::clearPrivacyVault,
        onClearLogs = vm::clearAuditLogs
    )
}

@Composable
internal fun SecurityDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    activeSessions: List<OAuthAuthorizedClient>,
    pendingApprovals: List<OAuthPendingApproval>
) {
    val registeredClients by vm.registeredOAuthClients.collectAsStateWithLifecycle()
    val oneTimeSecret by vm.oneTimeClientSecret.collectAsStateWithLifecycle()
    val feedbackMessage by vm.securityFeedback.collectAsStateWithLifecycle()
    val vaultStatus by vm.tokenVaultStatus.collectAsStateWithLifecycle()
    val selectedSubTab by vm.selectedSecuritySubTab.collectAsStateWithLifecycle()
    val lastOAuthAutoRefreshAtMs by vm.lastOAuthAutoRefreshAtMs.collectAsStateWithLifecycle()

    SecurityAndTokensScreen(
        config = config,
        stats = stats,
        registeredClients = registeredClients,
        activeSessions = activeSessions,
        pendingApprovals = pendingApprovals,
        oneTimeSecret = oneTimeSecret,
        feedbackMessage = feedbackMessage,
        vaultStatus = vaultStatus,
        selectedSubTab = selectedSubTab,
        onSelectSubTab = vm::selectSecuritySubTab,
        onBack = vm::closeSecurityScreen,
        onUpdateAuthMode = vm::updateAuthMode,
        onRegenerateBearerToken = vm::regenerateBearerToken,
        onCreateClient = vm::createOAuthClient,
        onRotateClientSecret = { clientId -> vm.rotateOAuthClientSecret(clientId, revokeExistingSessions = true) },
        onUpdateClientScopes = vm::updateOAuthClientScopes,
        onToggleClientEnabled = vm::toggleOAuthClientEnabled,
        onDeleteClient = vm::deleteOAuthClient,
        onIssueLocalSession = vm::issueLocalSessionForClient,
        onApproveOAuth = vm::approveOAuthRequest,
        onDenyOAuth = vm::denyOAuthRequest,
        onTriggerDemoApproval = vm::triggerOAuthApprovalPreview,
        onTriggerExpiringTokenPreview = vm::triggerExpiringTokenPreview,
        onRefreshSession = vm::refreshOAuthSession,
        onRotateSessionToken = vm::rotateOAuthSessionToken,
        onRevokeSession = vm::revokeSession,
        onRevokeAllSessions = vm::revokeAllSessions,
        onToggleDefaultScope = vm::toggleDefaultOAuthScope,
        onUpdatePolicy = vm::updateOAuthSecurityPolicy,
        onToggleAutoRefresh = vm::toggleOAuthAutoRefresh,
        onSelectLeadMinutes = vm::updateOAuthRotationLeadMinutes,
        lastAutoRefreshAtMs = lastOAuthAutoRefreshAtMs,
        onRotateVaultKey = vm::rotateVaultMasterKey,
        onRotateAllTokens = vm::rotateAllOAuthTokens,
        onDismissOneTimeSecret = vm::dismissOneTimeClientSecret,
        onDismissFeedback = vm::dismissSecurityFeedback,
        onOpenConnectorDiagnostics = { vm.openConnectorDiagnostics() }
    )
}

@Composable
internal fun TelemetryLogsDestinationBranch(vm: MainViewModel) {
    val logs by vm.telemetryEventLogs.collectAsStateWithLifecycle()
    val selectedCategory by vm.selectedTelemetryLogCategory.collectAsStateWithLifecycle()
    val warningsOnly by vm.telemetryWarningsOnly.collectAsStateWithLifecycle()
    val isExportingDiagnostics by vm.isExportingDiagnostics.collectAsStateWithLifecycle()
    val localAuditLogs by vm.auditLogs.collectAsStateWithLifecycle()

    TelemetryLogsScreen(
        logs = logs,
        selectedCategory = selectedCategory,
        onSelectCategory = vm::selectTelemetryLogCategory,
        onClearLogs = vm::clearTelemetryEventLogs,
        onBack = vm::closeTelemetryLogsScreen,
        isExportingDiagnostics = isExportingDiagnostics,
        onExportDiagnosticArchive = { vm.exportAndShareDiagnosticArchive(localAuditLogs) },
        initialWarningsOnly = warningsOnly,
        onWarningsOnlyChange = vm::setTelemetryWarningsOnly
    )
}

@Composable
internal fun MacroRetryDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig
) {
    MacroRetryConfigScreen(
        policy = config.toMacroRetryPolicy(),
        wsPingThresholdMs = config.wsPingWarningThresholdMs,
        macroLatencyWarnMs = config.macroLatencyWarningMs,
        onSavePolicy = vm::updateMacroRetryPolicy,
        onResetPolicy = vm::resetMacroRetryPolicy,
        onBack = vm::closeMacroRetryConfigScreen
    )
}

@Composable
internal fun AccessibilityVisualizerDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    onOpenAccessibilitySettings: () -> Unit
) {
    val accessibilityTelemetry by vm.accessibilityTelemetry.collectAsStateWithLifecycle()
    val accessibilitySnapshot by vm.accessibilitySnapshot.collectAsStateWithLifecycle()
    val latestScreenSnapshot by vm.latestScreenSnapshot.collectAsStateWithLifecycle()
    val gestureVisualEvents by vm.gestureVisualEvents.collectAsStateWithLifecycle()
    val accessibilityTestStatus by vm.accessibilityTestStatus.collectAsStateWithLifecycle()

    AccessibilityVisualizerScreen(
        telemetry = accessibilityTelemetry,
        snapshot = accessibilitySnapshot ?: latestScreenSnapshot,
        gestureEvents = gestureVisualEvents,
        readOnlyMode = config.readOnlyMode,
        remoteVisualizerUrl = "${config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl).trimEnd('/')}/visualizer",
        actionFeedback = accessibilityTestStatus,
        onScanNow = vm::scanVisualizerNodes,
        onPerformNodeAction = vm::performVisualizerNodeAction,
        onTypeTextIntoNode = vm::typeTextIntoVisualizerNode,
        onPerformSystemNav = vm::performVisualizerSystemNav,
        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
        onBack = vm::closeAccessibilityVisualizer,
        gestureAudioEnabled = config.gestureAudioEnabled,
        gestureHapticsEnabled = config.gestureHapticsEnabled,
        gestureHapticIntensity = config.gestureHapticIntensity,
        gestureClickFrequencyHz = config.gestureClickFrequencyHz,
        onToggleGestureAudio = vm::toggleGestureAudio,
        onToggleGestureHaptics = vm::toggleGestureHaptics,
        onUpdateGestureHapticIntensity = vm::updateGestureHapticIntensity,
        onUpdateGestureClickFrequencyHz = vm::updateGestureClickFrequencyHz,
        onPreviewTouchFeedback = vm::previewTouchFeedback,
        onResetTouchFeedbackDefaults = vm::resetTouchFeedbackDefaults,
        onPreviewTap = vm::dispatchPreviewTap
    )
}

@Composable
internal fun ConnectorDiagnosticsBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats
) {
    val state by vm.connectorDiagnostics.collectAsStateWithLifecycle()
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val wsPingState by vm.wsPingState.collectAsStateWithLifecycle()
    val dropIncidents by vm.dropIncidents.collectAsStateWithLifecycle()
    val selfTestReport by vm.reliabilitySelfTestReport.collectAsStateWithLifecycle()
    val isRunningSelfTest by vm.isRunningReliabilitySelfTest.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    ConnectorDiagnosticsScreen(
        state = state,
        config = config,
        stats = stats,
        accessibilityEnabled = readiness.accessibilityEnabled,
        wsPingState = wsPingState,
        dropIncidents = dropIncidents,
        selfTestReport = selfTestReport,
        isRunningSelfTest = isRunningSelfTest,
        onRunSelfTest = vm::runReliabilitySelfTest,
        onClearDropIncidents = vm::clearDropIncidents,
        onOpenAccessibilitySettings = {
            runCatching {
                context.startActivity(
                    android.content.Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        },
        onSelectProfile = vm::selectDiagnosticsProfile,
        onTargetUrlChange = vm::updateDiagnosticsTargetUrl,
        onRunSimulation = vm::runConnectorHandshakeSimulation,
        onSelectReport = vm::selectDiagnosticsReport,
        onClearReports = vm::clearDiagnosticsReports,
        onBack = vm::closeConnectorDiagnostics
    )
}

@Composable
internal fun Spatial3DDashboardDestinationBranch(
    vm: MainViewModel,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    activeClientCount: Int,
    onOpenAccessibilitySettings: () -> Unit
) {
    val tunnelMetrics by vm.tunnelMetrics.collectAsStateWithLifecycle()
    val accessibilityTelemetry by vm.accessibilityTelemetry.collectAsStateWithLifecycle()
    val hotSyncSnapshot by vm.hotSyncSnapshot.collectAsStateWithLifecycle()

    Spatial3DDashboardScreen(
        config = config,
        stats = stats,
        tunnelMetrics = tunnelMetrics,
        accessibilityTelemetry = accessibilityTelemetry,
        activeClientCount = activeClientCount,
        hotSyncSnapshot = hotSyncSnapshot,
        onToggleServer = vm::toggleServer,
        onTriggerHotSync = vm::triggerHotSyncNow,
        onScanLiveScreen = vm::scanLiveAccessibilityNodes,
        onOpenVisualizer = vm::openAccessibilityVisualizer,
        onTapCenter = { vm.dispatchPreviewTap(0.5f, 0.5f) },
        onScrollDown = { vm.dispatchLiveScroll("down") },
        onScrollUp = { vm.dispatchLiveScroll("up") },
        onTriggerBack = vm::dispatchLiveBack,
        onSwipeRight = { vm.dispatchPreviewSwipe(0.18f, 0.5f, 0.82f, 0.5f) },
        onPinchZoom = { vm.dispatchPreviewPinch(true) },
        onOpenInspector = vm::openAccessibilityInspector,
        onClearTrails = vm::clearGestureVisualEvents,
        onOpenAccessibilitySettings = onOpenAccessibilitySettings,
        onOpenPlaybookFlowchart = vm::openPlaybookScreen,
        onOpenUpdatesSection = vm::openUpdatesSection,
        onBack = vm::closeSpatial3DDashboard
    )
}
