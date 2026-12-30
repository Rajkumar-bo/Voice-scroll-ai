package com.example.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.ai.AgentStepCallbacks
import com.example.ai.AiAgentOrchestrator
import com.example.ai.AutonomousWorkflowEngine
import com.example.ai.FirebaseRuntimeConfig
import com.example.ai.ParsedSpeechIntent
import com.example.data.AiProvider
import com.example.data.AppErrorCode
import com.example.data.AppStateRegistry
import com.example.data.AppThemeMode
import com.example.data.AuditLogEntry
import com.example.data.AuthMode
import com.example.data.DropIncidentRecord
import com.example.data.GlassmorphismStyle
import com.example.data.ReliabilitySanitizer
import com.example.data.ReliabilitySelfTestReport
import com.example.data.SelfTestStepResult
import com.example.data.StaticDomainHelper
import com.example.data.ThemeGlassDefaults
import com.example.playbook.FlowchartAudioConfig
import com.example.playbook.FlowchartAudioDefaults
import com.example.playbook.FlowchartAudioEngine
import com.example.playbook.FlowchartAudioPlaybackEvent
import com.example.playbook.FlowchartAudioSoundPack
import com.example.playbook.PlaybookNodeType
import com.example.data.AutomationMacroDoc
import com.example.data.ChatMessage
import com.example.data.CloudAuditLogDoc
import com.example.data.CloudSyncRepository
import com.example.data.CloudUiState
import com.example.data.DeviceDownloadEntry
import com.example.data.DeviceReadiness
import com.example.data.DownloadsRenderer3DConfig
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroPlaybackState
import com.example.data.GestureMacroRunRecord
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroTimelineOps
import com.example.data.MacroBackoffStrategy
import com.example.data.MacroLatencyThresholdDefaults
import com.example.data.MacroRetryDefaults
import com.example.data.MacroRetryPolicyConfig
import com.example.data.MonitoredPortsLiveSummary
import com.example.data.MountedPhoneFile
import com.example.data.MountedPhoneFolder
import com.example.data.NetworkLatencyTelemetry
import com.example.data.OAuthClientType
import com.example.data.OAuthScope
import com.example.data.OAuthSecurityPolicy
import com.example.data.OAuthTokenAlert
import com.example.data.OAuthTokenAlertSeverity
import com.example.data.PiiCategory
import com.example.data.ServerConfig
import com.example.data.SettingsRepository
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.data.TermuxBridgeStatus
import com.example.data.TermuxCommandHistoryItem
import com.example.data.TermuxLinkState
import com.example.data.TouchFeedbackDefaults
import com.example.data.TermuxPacketLog
import com.example.data.TokenOptimizationLevel
import com.example.data.ToolCallTrace
import com.example.data.TunnelAutoTurboDefaults
import com.example.data.TunnelConnectionMetrics
import com.example.data.TunnelMode
import com.example.data.TunnelStatus
import kotlin.math.abs
import com.example.mcp.UniversalSshTunnelClient
import com.example.mcp.ClientConfigGenerator
import com.example.mcp.ConnectionHealthState
import com.example.mcp.ConnectorClientProfile
import com.example.mcp.ConnectorHandshakeSimulator
import com.example.mcp.ConnectorSimulationReport
import com.example.mcp.DownloadsBridgeHelper
import com.example.mcp.LoopbackTestResult
import com.example.mcp.McpToolExecutor
import com.example.mcp.McpToolRegistry
import com.example.mcp.TermuxBridgeClient
import com.example.mcp.TunnelLatencyTester
import com.example.mcp.TunnelProbeState
import com.example.mcp.TurboRelayCandidate
import com.example.mcp.TurboRelayManager
import com.example.mcp.TurboTunnelState
import com.example.mcp.WebSocketMonitorStatus
import com.example.mcp.WebSocketPingMonitor
import com.example.mcp.WebSocketPingState
import com.example.mcp.WorkspaceFileManager
import com.example.security.OAuthManager
import com.example.security.OAuthTokenLifecycleHelper
import com.example.security.PiiPrivacyEngine
import com.example.security.TokenVaultStatus
import com.example.service.AccessibilityNodeInspector
import com.example.service.AgentSpeechToIntentEngine
import com.example.service.AgentVoiceConsoleState
import com.example.service.GestureFeedbackEngine
import com.example.service.GestureMacroJsonExporter
import com.example.service.GestureMacroPlayer
import com.example.service.GesturePoint
import com.example.service.GestureStrokeSpec
import com.example.service.GestureVisualEvent
import com.example.service.GestureVisualStatus
import com.example.service.GestureVisualType
import com.example.service.IndexedUiNode
import com.example.service.LocalPortMonitor
import com.example.service.VoiceMacroRecognizer
import com.example.service.VoiceMacroUiState
import com.example.service.McpServerService
import com.example.service.PortProbeState
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteNotificationListenerService
import com.example.service.ScreenSnapshot
import com.example.service.ServerPersistenceHelper
import com.example.shizuku.ShizukuAdbBridge
import com.example.shizuku.ShizukuBridgeState
import com.example.update.ApkInstallDiagnostics
import com.example.update.AppUpdateChecker
import com.example.update.GitHubReleaseInfo
import com.example.update.InstallCompatibilityStatus
import com.example.update.LiveAppHotSyncEngine
import com.example.update.LiveHotSyncSnapshot
import com.example.update.OtaDownloadState
import com.example.update.OtaUpdateDownloader
import com.example.update.UpdateCheckState
import com.example.vfs.SandboxedVfsService
import com.example.vfs.VfsEntry
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.UUID

private const val TAG = "MainViewModel"
private const val STOP_TIMEOUT_MS = 5000L

enum class AppDestination(val route: String) {
    CONTROL("control"),
    AGENT("agent"),
    PLAYGROUND("playground"),
    CONNECT("connect"),
    PRIVACY("privacy"),
    SECURITY("security"),
    TELEMETRY_LOGS("telemetry_logs"),
    MACRO_RETRY_CONFIG("macro_retry_config"),
    ACCESSIBILITY_VISUALIZER("accessibility_visualizer"),
    CONNECTOR_DIAGNOSTICS("connector_diagnostics"),
    PLAYBOOK_FLOWCHART("playbook_flowchart"),
    SPATIAL_3D_DASHBOARD("spatial_3d_dashboard")
}

enum class PlaygroundLogLevel {
    INFO,
    SUCCESS,
    ERROR,
    BLOCKED
}

data class PlaygroundLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val level: PlaygroundLogLevel,
    val toolName: String,
    val requestArgsJson: String,
    val outputText: String,
    val errorCategory: String? = null,
    val errorTrace: String? = null,
    val imageBase64: String? = null,
    val durationMs: Long = 0L,
    val piiRedactions: Int = 0,
    val estimatedTokensSaved: Int = 0,
    val inFlight: Boolean = false
)

data class PrivacySandboxState(
    val sampleInput: String = "Contact alex.morgan@example.com or +1 (415) 555-0192 with OTP 849201 from 192.168.1.42.",
    val redactedOutput: String = "",
    val restoredOutput: String = "",
    val redactionCount: Int = 0,
    val matchedLabels: Set<String> = emptySet()
)

data class ConnectorDiagnosticsUiState(
    val selectedProfile: ConnectorClientProfile = ConnectorClientProfile.GEMINI_CUSTOM,
    val targetUrlInput: String = "",
    val isRunning: Boolean = false,
    val latestReport: ConnectorSimulationReport? = null,
    val recentReports: List<ConnectorSimulationReport> = emptyList()
)

class MainViewModel(
    private val appContext: Context,
    private val cloudRepository: CloudSyncRepository?,
    val currentUserId: String?,
    val currentUserDisplayName: String,
    val currentUserEmail: String
) : ViewModel() {

    val isSignedIn: Boolean = cloudRepository != null && !currentUserId.isNullOrBlank()

    private val settingsRepo = SettingsRepository(appContext)
    private val toolExecutor = McpToolExecutor(appContext)
    private val aiOrchestrator = AiAgentOrchestrator(toolExecutor)
    private val vfsService = SandboxedVfsService.getInstance(appContext)
    private val workspaceFileManager = WorkspaceFileManager(appContext)
    private val voiceMacroRecognizer = VoiceMacroRecognizer(
        context = appContext,
        getMacros = { AppStateRegistry.gestureMacros.value },
        isReadOnlyMode = { config.value.readOnlyMode },
        isPlaybackActive = { AppStateRegistry.gestureMacroPlayback.value.isPlaying },
        onTriggerMacro = { macro, repeatOverride, _, _ ->
            playGestureMacro(macro = macro, repeatOverride = repeatOverride)
        },
        onStopPlayback = { stopGestureMacroPlayback() }
    )
    val voiceMacroState: StateFlow<VoiceMacroUiState> = voiceMacroRecognizer.state

    private val agentSpeechEngine = AgentSpeechToIntentEngine(
        context = appContext,
        getSavedMacroNames = { AppStateRegistry.gestureMacros.value.map { it.name } },
        onBeforeStart = {
            if (voiceMacroRecognizer.state.value.isActivelyListening) {
                voiceMacroRecognizer.stopListening()
            }
        },
        onFinalTranscript = { transcript, previewIntent ->
            refineAndMaybeExecuteAgentSpeechIntent(transcript, previewIntent)
        }
    )
    val agentVoiceState: StateFlow<AgentVoiceConsoleState> = agentSpeechEngine.state

    val config = AppStateRegistry.config
    val runtimeStats = AppStateRegistry.runtimeStats
    val auditLogs = AppStateRegistry.auditLogs
    val pendingApprovals = AppStateRegistry.pendingApprovals
    val authorizedClients = AppStateRegistry.authorizedClients
    val registeredOAuthClients = AppStateRegistry.registeredOAuthClients
    val oauthReauthNotices = AppStateRegistry.oauthReauthNotices
    val accessibilityTelemetry = AppStateRegistry.accessibilityTelemetry

    private val _selectedSecuritySubTab = MutableStateFlow(0)
    val selectedSecuritySubTab: StateFlow<Int> = _selectedSecuritySubTab.asStateFlow()

    private val _oauthTokenAlerts = MutableStateFlow<List<OAuthTokenAlert>>(emptyList())
    val oauthTokenAlerts: StateFlow<List<OAuthTokenAlert>> = _oauthTokenAlerts.asStateFlow()

    private val dismissedOAuthAlertKeys = MutableStateFlow<Set<String>>(emptySet())
    val gestureVisualEvents = AppStateRegistry.gestureVisualEvents
    val latestScreenSnapshot = AppStateRegistry.latestScreenSnapshot
    val workflowRuns = AppStateRegistry.workflowRuns
    val vfsState = AppStateRegistry.vfsState
    val termuxBridgeStatus: StateFlow<TermuxBridgeStatus> = AppStateRegistry.termuxBridgeStatus
    val termuxPacketLogs: StateFlow<List<TermuxPacketLog>> = AppStateRegistry.termuxPacketLogs
    val termuxCommandHistory: StateFlow<List<TermuxCommandHistoryItem>> = AppStateRegistry.termuxCommandHistory

    private val _vfsCurrentPath = MutableStateFlow(SandboxedVfsService.MOUNT_PROJECTS)
    val vfsCurrentPath: StateFlow<String> = _vfsCurrentPath.asStateFlow()

    private val _vfsEntries = MutableStateFlow<List<VfsEntry>>(emptyList())
    val vfsEntries: StateFlow<List<VfsEntry>> = _vfsEntries.asStateFlow()

    private val _vfsPreviewFile = MutableStateFlow<Pair<String, String>?>(null)
    val vfsPreviewFile: StateFlow<Pair<String, String>?> = _vfsPreviewFile.asStateFlow()

    private val _vfsFeedback = MutableStateFlow<String?>(null)
    val vfsFeedback: StateFlow<String?> = _vfsFeedback.asStateFlow()

    private val _isPhoneSearching = MutableStateFlow(false)
    val isPhoneSearching: StateFlow<Boolean> = _isPhoneSearching.asStateFlow()

    private val _phoneSearchResult = MutableStateFlow<String?>(null)
    val phoneSearchResult: StateFlow<String?> = _phoneSearchResult.asStateFlow()

    private val _phoneFilePreviewTitle = MutableStateFlow<String?>(null)
    val phoneFilePreviewTitle: StateFlow<String?> = _phoneFilePreviewTitle.asStateFlow()

    private val _phoneFilePreviewContent = MutableStateFlow<String?>(null)
    val phoneFilePreviewContent: StateFlow<String?> = _phoneFilePreviewContent.asStateFlow()

    private val _isLoadingPhoneFilePreview = MutableStateFlow(false)
    val isLoadingPhoneFilePreview: StateFlow<Boolean> = _isLoadingPhoneFilePreview.asStateFlow()

    private val _deviceDownloads = MutableStateFlow<List<DeviceDownloadEntry>>(emptyList())
    val deviceDownloads: StateFlow<List<DeviceDownloadEntry>> = _deviceDownloads.asStateFlow()

    private val _isScanningDownloads = MutableStateFlow(false)
    val isScanningDownloads: StateFlow<Boolean> = _isScanningDownloads.asStateFlow()

    private val _downloadsLastSyncedMs = MutableStateFlow(0L)
    val downloadsLastSyncedMs: StateFlow<Long> = _downloadsLastSyncedMs.asStateFlow()

    private val _workflowBackend = MutableStateFlow(AutonomousWorkflowEngine.resolveBackend(appContext))
    val workflowBackend: StateFlow<AutonomousWorkflowEngine.WorkflowBackend> = _workflowBackend.asStateFlow()

    private val _firebaseImportFeedback = MutableStateFlow<String?>(null)
    val firebaseImportFeedback: StateFlow<String?> = _firebaseImportFeedback.asStateFlow()

    // Two-tier Flow error handling unwrapping FirebaseFirestoreException from CancellationException.
    // Strictly gated behind non-blank authenticated UID — zero Firestore listeners in Local Mode.
    val savedMacrosState: StateFlow<CloudUiState<List<AutomationMacroDoc>>> =
        if (cloudRepository != null && !currentUserId.isNullOrBlank()) {
            cloudRepository.observeMacros(currentUserId)
                .map<List<AutomationMacroDoc>, CloudUiState<List<AutomationMacroDoc>>> { CloudUiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing saved macros", rootError)
                    emit(CloudUiState.Error(rootError.message ?: "Failed to sync macros"))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                    initialValue = CloudUiState.Loading
                )
        } else {
            MutableStateFlow<CloudUiState<List<AutomationMacroDoc>>>(CloudUiState.Success(emptyList())).asStateFlow()
        }

    val cloudAuditLogsState: StateFlow<CloudUiState<List<CloudAuditLogDoc>>> =
        if (cloudRepository != null && !currentUserId.isNullOrBlank()) {
            cloudRepository.observeAuditLogs(currentUserId)
                .map<List<CloudAuditLogDoc>, CloudUiState<List<CloudAuditLogDoc>>> { CloudUiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing cloud audit logs", rootError)
                    emit(CloudUiState.Error(rootError.message ?: "Failed to sync audit logs"))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                    initialValue = CloudUiState.Loading
                )
        } else {
            MutableStateFlow<CloudUiState<List<CloudAuditLogDoc>>>(CloudUiState.Success(emptyList())).asStateFlow()
        }

    private val _cloudSyncError = MutableStateFlow<String?>(null)
    val cloudSyncError: StateFlow<String?> = _cloudSyncError.asStateFlow()

    private val _selectedDestination = MutableStateFlow(AppDestination.CONTROL)
    val selectedDestination: StateFlow<AppDestination> = _selectedDestination.asStateFlow()

    private var previousTabDestination: AppDestination = AppDestination.CONTROL

    private val _selectedConnectSubTab = MutableStateFlow(0)
    val selectedConnectSubTab: StateFlow<Int> = _selectedConnectSubTab.asStateFlow()

    private val _oneTimeClientSecret = MutableStateFlow<Triple<String, String, String>?>(null)
    val oneTimeClientSecret: StateFlow<Triple<String, String, String>?> = _oneTimeClientSecret.asStateFlow()

    private val _securityFeedback = MutableStateFlow<String?>(null)
    val securityFeedback: StateFlow<String?> = _securityFeedback.asStateFlow()

    private val _tokenVaultStatus = MutableStateFlow(TokenVaultStatus())
    val tokenVaultStatus: StateFlow<TokenVaultStatus> = _tokenVaultStatus.asStateFlow()

    private val _lastOAuthAutoRefreshAtMs = MutableStateFlow<Long?>(null)
    val lastOAuthAutoRefreshAtMs: StateFlow<Long?> = _lastOAuthAutoRefreshAtMs.asStateFlow()

    private val _uiToastEvents = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val uiToastEvents: kotlinx.coroutines.flow.SharedFlow<String> = _uiToastEvents

    private var hasAutoCopiedLaunchUrl = false

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val _showUpdatePromptDialog = MutableStateFlow(false)
    val showUpdatePromptDialog: StateFlow<Boolean> = _showUpdatePromptDialog.asStateFlow()

    val otaDownloadState: StateFlow<OtaDownloadState> = OtaUpdateDownloader.downloadState

    val hotSyncSnapshot: StateFlow<LiveHotSyncSnapshot> = LiveAppHotSyncEngine.snapshot

    private var dismissedUpdateKeyThisSession: String? = null
    private var autoStagedReleaseKey: String? = null
    private var activeOtaDownloadJob: Job? = null

    private val _tunnelProbeState = MutableStateFlow(TunnelProbeState())
    val tunnelProbeState: StateFlow<TunnelProbeState> = _tunnelProbeState.asStateFlow()

    val tunnelMetrics: StateFlow<TunnelConnectionMetrics> = AppStateRegistry.tunnelMetrics

    private val wsPingMonitor = WebSocketPingMonitor()
    val wsPingState: StateFlow<WebSocketPingState> = wsPingMonitor.state

    private val _turboTunnelState = MutableStateFlow(TurboTunnelState())
    val turboTunnelState: StateFlow<TurboTunnelState> = _turboTunnelState.asStateFlow()

    private val _readiness = MutableStateFlow(DeviceReadiness())
    val readiness: StateFlow<DeviceReadiness> = _readiness.asStateFlow()

    private val _showAccessibilityInspector = MutableStateFlow(false)
    val showAccessibilityInspector: StateFlow<Boolean> = _showAccessibilityInspector.asStateFlow()

    private val _accessibilitySnapshot = MutableStateFlow<ScreenSnapshot?>(null)
    val accessibilitySnapshot: StateFlow<ScreenSnapshot?> = _accessibilitySnapshot.asStateFlow()

    private val _selectedNodeInspectionJson = MutableStateFlow<String?>(null)
    val selectedNodeInspectionJson: StateFlow<String?> = _selectedNodeInspectionJson.asStateFlow()

    private val _accessibilityTestStatus = MutableStateFlow<String?>(null)
    val accessibilityTestStatus: StateFlow<String?> = _accessibilityTestStatus.asStateFlow()

    private val _loopbackTest = MutableStateFlow<LoopbackTestResult?>(null)
    val loopbackTest: StateFlow<LoopbackTestResult?> = _loopbackTest.asStateFlow()

    private val _isRunningSelfTest = MutableStateFlow(false)
    val isRunningSelfTest: StateFlow<Boolean> = _isRunningSelfTest.asStateFlow()

    val dropIncidents: StateFlow<List<DropIncidentRecord>> = AppStateRegistry.dropIncidents
    val reliabilitySelfTestReport: StateFlow<ReliabilitySelfTestReport?> = AppStateRegistry.selfTestReport

    private val _isRunningReliabilitySelfTest = MutableStateFlow(false)
    val isRunningReliabilitySelfTest: StateFlow<Boolean> = _isRunningReliabilitySelfTest.asStateFlow()

    private val _connectorDiagnostics = MutableStateFlow(ConnectorDiagnosticsUiState())
    val connectorDiagnostics: StateFlow<ConnectorDiagnosticsUiState> = _connectorDiagnostics.asStateFlow()

    private val _toolTestOutput = MutableStateFlow<Pair<String, String>?>(null)
    val toolTestOutput: StateFlow<Pair<String, String>?> = _toolTestOutput.asStateFlow()

    private val _selectedPlaygroundToolName = MutableStateFlow(
        McpToolRegistry.findByName("get_device_info")?.name ?: McpToolRegistry.allTools.first().name
    )
    val selectedPlaygroundToolName: StateFlow<String> = _selectedPlaygroundToolName.asStateFlow()

    private val _playgroundLogs = MutableStateFlow(
        listOf(
            PlaygroundLogEntry(
                level = PlaygroundLogLevel.INFO,
                toolName = "playground",
                requestArgsJson = "{}",
                outputText = "Interactive MCP Playground ready. ${McpToolRegistry.allTools.size} local Android tools loaded. Pick any tool above, customize parameters or raw JSON, and tap Run Tool to inspect live output."
            )
        )
    )
    val playgroundLogs: StateFlow<List<PlaygroundLogEntry>> = _playgroundLogs.asStateFlow()

    private val _isPlaygroundRunning = MutableStateFlow(false)
    val isPlaygroundRunning: StateFlow<Boolean> = _isPlaygroundRunning.asStateFlow()

    private val _privacySandbox = MutableStateFlow(PrivacySandboxState())
    val privacySandbox: StateFlow<PrivacySandboxState> = _privacySandbox.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(
        listOf(
            ChatMessage(
                isUser = false,
                providerLabel = "Remote MCP",
                text = if (isSignedIn) {
                    "Signed in and ready to inspect or control your Android device via MCP tools. Ask me to check device info, list installed apps, read the screen, or save reusable automation macros to your cloud account."
                } else {
                    "Running in Local Mode — ready to inspect or control your Android device via MCP tools with Gemini, Claude, or ChatGPT. Sign in with Google anytime from the Control tab if you want to sync macros and audit logs to the cloud."
                }
            )
        )
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isAgentBusy = MutableStateFlow(false)
    val isAgentBusy: StateFlow<Boolean> = _isAgentBusy.asStateFlow()

    private val syncedAuditLogIds = mutableSetOf<String>()

    val shizukuState: StateFlow<ShizukuBridgeState> = ShizukuAdbBridge.state

    val gestureMacros: StateFlow<List<GestureMacro>> = AppStateRegistry.gestureMacros
    val gestureMacroPlayback: StateFlow<GestureMacroPlaybackState> = AppStateRegistry.gestureMacroPlayback
    val gestureMacroRunHistory: StateFlow<List<GestureMacroRunRecord>> = AppStateRegistry.gestureMacroRunHistory
    val telemetryEventLogs: StateFlow<List<TelemetryEventLog>> = AppStateRegistry.telemetryEventLogs

    private val _selectedTelemetryLogCategory = MutableStateFlow<TelemetryLogCategory?>(null)
    val selectedTelemetryLogCategory: StateFlow<TelemetryLogCategory?> = _selectedTelemetryLogCategory.asStateFlow()

    private val _telemetryWarningsOnly = MutableStateFlow(false)
    val telemetryWarningsOnly: StateFlow<Boolean> = _telemetryWarningsOnly.asStateFlow()

    private val _showGestureMacroRecorder = MutableStateFlow(false)
    val showGestureMacroRecorder: StateFlow<Boolean> = _showGestureMacroRecorder.asStateFlow()

    private val _editingTimelineMacro = MutableStateFlow<GestureMacro?>(null)
    val editingTimelineMacro: StateFlow<GestureMacro?> = _editingTimelineMacro.asStateFlow()

    private val _exportingGestureMacros = MutableStateFlow<List<GestureMacro>?>(null)
    val exportingGestureMacros: StateFlow<List<GestureMacro>?> = _exportingGestureMacros.asStateFlow()

    private val _macroTransferFeedback = MutableStateFlow<String?>(null)
    val macroTransferFeedback: StateFlow<String?> = _macroTransferFeedback.asStateFlow()

    private val _isExportingDiagnostics = MutableStateFlow(false)
    val isExportingDiagnostics: StateFlow<Boolean> = _isExportingDiagnostics.asStateFlow()

    init {
        ShizukuAdbBridge.initialize(appContext)
        viewModelScope.launch {
            val loaded = settingsRepo.ensureInitialized()
            val persistedDownloads = withContext(Dispatchers.IO) {
                settingsRepo.loadPersistedDownloadsIndex()
            }
            if (persistedDownloads.isNotEmpty() && _deviceDownloads.value.isEmpty()) {
                _deviceDownloads.value = persistedDownloads
            }
            val persistedHistory = withContext(Dispatchers.IO) {
                settingsRepo.loadTermuxCommandHistory()
            }
            if (persistedHistory.isNotEmpty()) {
                AppStateRegistry.setTermuxCommandHistory(persistedHistory)
            }
            val persistedGestureMacros = withContext(Dispatchers.IO) {
                settingsRepo.loadGestureMacros()
            }
            if (persistedGestureMacros.isNotEmpty()) {
                AppStateRegistry.setGestureMacros(persistedGestureMacros)
            }
            val persistedRunHistory = withContext(Dispatchers.IO) {
                settingsRepo.loadGestureMacroRunHistory()
            }
            if (persistedRunHistory.isNotEmpty()) {
                AppStateRegistry.setGestureMacroRunHistory(persistedRunHistory)
            }
            val persistedTelemetryLogs = withContext(Dispatchers.IO) {
                settingsRepo.loadTelemetryEventLogs()
            }
            if (persistedTelemetryLogs.isNotEmpty()) {
                AppStateRegistry.setTelemetryEventLogs(persistedTelemetryLogs)
            }
            launch {
                AppStateRegistry.telemetryEventLogs.drop(1).collectLatest { updatedLogs ->
                    delay(250L)
                    withContext(Dispatchers.IO) {
                        settingsRepo.saveTelemetryEventLogs(updatedLogs)
                    }
                }
            }
            OAuthManager.setSessionPersistenceCallback { sessions ->
                viewModelScope.launch(Dispatchers.IO) {
                    val status = settingsRepo.saveEncryptedOAuthSessions(sessions)
                    _tokenVaultStatus.value = status
                }
            }
            OAuthManager.loadPersistedClients(settingsRepo.loadOAuthClients())
            val persistedSessions = withContext(Dispatchers.IO) {
                settingsRepo.loadEncryptedOAuthSessions()
            }
            if (persistedSessions.isNotEmpty()) {
                OAuthManager.loadPersistedSessions(persistedSessions)
            }
            _tokenVaultStatus.value = withContext(Dispatchers.IO) {
                settingsRepo.readVaultStatus(OAuthManager.getActiveSessions().size)
            }
            AppStateRegistry.updateRuntimeStats { it.copy(localIp = McpServerService.discoverLocalIpv4()) }
            if (loaded.autoStartTunnelOnLaunch) {
                val needsManagedTunnel = loaded.tunnelMode == TunnelMode.PERSISTENT_RELAY &&
                    loaded.normalizedPersistentRelayBase().startsWith("https://")
                if (!AppStateRegistry.runtimeStats.value.isRunning) {
                    McpServerService.start(appContext)
                }
                if (loaded.isStaticDomainMode() && loaded.normalizedCustomPublicBase().startsWith("https://")) {
                    val fixedUrl = loaded.normalizedCustomPublicBase()
                    AppStateRegistry.updateRuntimeStats { cur ->
                        cur.copy(
                            liveTunnelUrl = fixedUrl,
                            tunnelStatus = TunnelStatus.CONNECTED,
                            tunnelError = null,
                            activeRelayLabel = StaticDomainHelper.specFor(loaded.tunnelMode).shortName
                        )
                    }
                    AppStateRegistry.updateTunnelMetrics { cur ->
                        cur.copy(
                            status = TunnelStatus.CONNECTED,
                            activeUrl = fixedUrl,
                            isUrlLocked = true,
                            relayLabel = StaticDomainHelper.specFor(loaded.tunnelMode).shortName,
                            connectedSinceMs = cur.connectedSinceMs ?: System.currentTimeMillis()
                        )
                    }
                } else if (needsManagedTunnel) {
                    val st = AppStateRegistry.runtimeStats.value
                    val liveHttps = st.liveTunnelUrl.trim().startsWith("https://")
                    if (st.tunnelStatus != TunnelStatus.CONNECTED || !liveHttps) {
                        McpServerService.startTunnel(appContext)
                    }
                }
            } else if ((loaded.continuousServerEnabled || loaded.continuousAccessibilityEnabled) &&
                ServerPersistenceHelper.shouldKeepAlive(appContext) &&
                !AppStateRegistry.runtimeStats.value.isRunning
            ) {
                McpServerService.start(appContext)
            }
            runPrivacySandbox(_privacySandbox.value.sampleInput, loaded)
            launch(Dispatchers.IO) {
                DownloadsBridgeHelper.ensureSafeDownloadsSubfolder(appContext)
                syncPersistedSafPermissions()
                refreshDeviceDownloads()
                AppStateRegistry.updateTermuxBridgeStatus {
                    it.copy(
                        isTermuxInstalled = TermuxBridgeClient.isTermuxInstalled(appContext),
                        linkState = if (loaded.termuxBridge.enabled) TermuxLinkState.PROBING else TermuxLinkState.STANDBY
                    )
                }
                TermuxBridgeClient.checkHealth(appContext, loaded.termuxBridge)
                refreshMonitoredPortsSummaryNow()
            }
            if (isSignedIn) {
                syncProfileToCloud(loaded)
            }
            if (loaded.autoCheckUpdatesOnLaunch) {
                setContinuousUpdateChecking(true)
            }
            LiveAppHotSyncEngine.initialize(appContext)
            LiveAppHotSyncEngine.startAutoPolling(
                context = appContext,
                repoProvider = { config.value.githubUpdateRepo.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO } },
                tokenProvider = { config.value.githubUpdateToken }
            )

            settingsRepo.configFlow.collect { latest ->
                AppStateRegistry.updateConfig(latest)
                _workflowBackend.value = AutonomousWorkflowEngine.resolveBackend(appContext)
                runPrivacySandbox(_privacySandbox.value.sampleInput, latest)
                _turboTunnelState.update { state ->
                    state.copy(
                        enabled = latest.turboTunnelEnabled,
                        selectedRegionId = latest.turboRelayRegionId,
                        selectedRegionLabel = latest.turboRelayLabel.ifBlank {
                            if (latest.turboTunnelEnabled) "Fastest Auto Relay" else "Standard Global Relay"
                        },
                        selectedRelayHost = latest.turboRelayHost.ifBlank { UniversalSshTunnelClient.DEFAULT_RELAY_HOST },
                        selectedRelayIp = latest.turboRelayIp.takeIf { it.isNotBlank() }
                    )
                }
            }
        }

        // Keep live WebSocket ping monitor synchronized with active local/tunnel MCP endpoint
        viewModelScope.launch {
            combine(AppStateRegistry.config, AppStateRegistry.runtimeStats) { cfg, st ->
                val isPublicLive = cfg.hasPublicHttpsUrl(st.liveTunnelUrl) &&
                    (cfg.tunnelMode != TunnelMode.BUILT_IN_HTTPS || st.tunnelStatus == TunnelStatus.CONNECTED)
                val wsTargetBase = cfg.probeTargetBaseUrl(st.localIp, st.liveTunnelUrl)
                Triple(cfg, st, wsTargetBase to isPublicLive)
            }.distinctUntilChanged().collect { (cfg, st, targetInfo) ->
                val (baseUrl, isPublicLive) = targetInfo
                val token = if (cfg.authMode == AuthMode.OPEN_LAN) null else cfg.bearerToken
                wsPingMonitor.updateTarget(
                    httpBaseUrl = baseUrl,
                    bearerToken = token,
                    isServerRunning = st.isRunning,
                    isPublicTunnelLive = isPublicLive,
                    tunnelModeLabel = if (cfg.turboTunnelEnabled) "TURBO" else cfg.tunnelMode.label.uppercase().take(12),
                    autoReconnectOnDrop = cfg.autoReconnectOnWsDrop
                )
            }
        }

        // Auto-trigger Turbo Tunnel when WebSocket ping exceeds the user's warning threshold
        viewModelScope.launch {
            var lastAutoTurboTriggerAtMs = 0L
            wsPingMonitor.state.collect { wsState ->
                AppStateRegistry.updateNetworkLatency(
                    NetworkLatencyTelemetry(
                        wsStatusLabel = wsState.status.label,
                        lastRttMs = wsState.lastRttMs,
                        avgRttMs = wsState.avgRttMs,
                        jitterMs = wsState.jitterMs,
                        packetLossPercent = wsState.packetLossPercent,
                        isPublicWss = wsState.isPublicWss,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                val cfg = config.value
                val st = runtimeStats.value
                if (!cfg.autoTurboOnHighWsPing) return@collect
                if (!st.isRunning || cfg.tunnelMode != TunnelMode.BUILT_IN_HTTPS) return@collect
                if (wsState.status != WebSocketMonitorStatus.CONNECTED) return@collect
                if (_turboTunnelState.value.isScanning) return@collect

                val thresholdMs = TunnelAutoTurboDefaults.normalize(cfg.wsPingWarningThresholdMs)
                val lastRtt = wsState.lastRttMs ?: return@collect
                val recent = wsState.history.takeLast(2)
                val sustainedBreach = recent.size >= 2 && recent.all { it.success && it.rttMs >= thresholdMs }
                val severeSpike = lastRtt >= thresholdMs * 2L
                if (!sustainedBreach && !severeSpike) return@collect

                val now = System.currentTimeMillis()
                if (now - lastAutoTurboTriggerAtMs < 300_000L) return@collect

                // Never rotate a working Gemini/Claude HTTPS URL purely for a brief latency spike;
                // only trigger Auto-Turbo switching if the active public endpoint actually fails health.
                val liveUrl = st.liveTunnelUrl.trim()
                if (st.tunnelStatus == TunnelStatus.CONNECTED && liveUrl.startsWith("https://")) {
                    val health = TunnelLatencyTester.probeEndpoint(liveUrl)
                    val isGatewayDown = health.httpCode in setOf(502, 503, 504)
                    if (health.reachable && !isGatewayDown) {
                        return@collect
                    }
                }
                lastAutoTurboTriggerAtMs = now

                _turboTunnelState.update {
                    it.copy(
                        statusMessage = "WS ping ${lastRtt}ms > ${thresholdMs}ms threshold — reconnecting fixed tunnel domain"
                    )
                }
                AppStateRegistry.recordTelemetryEvent(
                    TelemetryEventLog(
                        category = TelemetryLogCategory.WARNING_ALERT,
                        severity = if (severeSpike) TelemetryLogSeverity.ERROR else TelemetryLogSeverity.WARNING,
                        title = "High WS ping triggered fixed-domain reconnect",
                        message = "Live WS ping ${lastRtt}ms exceeded ${thresholdMs}ms threshold.",
                        source = "TunnelAutoTurbo",
                        detail = "Endpoint: ${wsState.wsEndpointUrl} • Reconnecting same domain"
                    )
                )
                McpServerService.reconnectTunnel(appContext)
            }
        }

        // Auto-reconnect Built-in HTTPS tunnel only after sustained confirmed public failures so
        // Gemini/Claude/ChatGPT never suffer unnecessary URL churn on transient mobile hiccups.
        viewModelScope.launch {
            var lastHandledDropCount = 0
            var lastDropTunnelReconnectAtMs = 0L
            wsPingMonitor.state.collect { wsState ->
                val cfg = config.value
                val st = runtimeStats.value
                val dropCount = wsState.reconnectCount
                if (dropCount <= lastHandledDropCount) {
                    if (dropCount < lastHandledDropCount) {
                        lastHandledDropCount = dropCount
                    }
                    return@collect
                }
                lastHandledDropCount = dropCount

                if (!cfg.autoReconnectOnWsDrop) return@collect
                if (!st.isRunning || cfg.tunnelMode != TunnelMode.BUILT_IN_HTTPS) return@collect
                if (st.tunnelStatus == TunnelStatus.CONNECTING || tunnelMetrics.value.nextRetryAtMs != null) {
                    return@collect
                }

                val now = System.currentTimeMillis()
                val liveUrl = st.liveTunnelUrl.trim()
                val isServeo = com.example.mcp.UniversalSshTunnelClient.isServeoHost(liveUrl)
                if (!isServeo && now - lastDropTunnelReconnectAtMs < 180_000L) return@collect

                // Before tearing down an active HTTPS tunnel (which changes the URL in Gemini/Claude!),
                // require 3 consecutive failed /health checks spaced 3s apart.
                if (st.tunnelStatus == TunnelStatus.CONNECTED && liveUrl.startsWith("http")) {
                    var confirmedHealthy = false
                    var lastProbeDetail = ""
                    for (probeIdx in 0 until 3) {
                        val healthCheck = TunnelLatencyTester.probeEndpoint(liveUrl)
                        val isGatewayError = healthCheck.httpCode in setOf(502, 503, 504)
                        lastProbeDetail = "HTTP ${healthCheck.httpCode ?: "--"} (${healthCheck.latencyMs ?: 0}ms)"
                        if (healthCheck.reachable && !isGatewayError) {
                            confirmedHealthy = true
                            break
                        }
                        if (probeIdx < 2) {
                            kotlinx.coroutines.delay(3_000L)
                        }
                    }
                    if (confirmedHealthy) {
                        AppStateRegistry.recordTelemetryEvent(
                            TelemetryEventLog(
                                category = TelemetryLogCategory.WS_RECONNECT,
                                severity = TelemetryLogSeverity.INFO,
                                title = "WS drop ignored — HTTPS URL kept stable",
                                message = "Kept the same live HTTPS URL open after WebSocket drop #$dropCount ($lastProbeDetail) so Gemini/Claude stay connected.",
                                source = "TunnelAutoReconnect",
                                detail = "Verified $liveUrl/health"
                            )
                        )
                        return@collect
                    }
                }

                lastDropTunnelReconnectAtMs = now

                AppStateRegistry.recordTelemetryEvent(
                    TelemetryEventLog(
                        category = TelemetryLogCategory.WS_RECONNECT,
                        severity = TelemetryLogSeverity.INFO,
                        title = "Tunnel auto-recovery started",
                        message = AppErrorCode.TUNNEL_DOWN.formatMessage(
                            detail = "3 failed health probes after WS drop #$dropCount"
                        ),
                        source = "TunnelAutoReconnect",
                        detail = "Keeping same fixed domain/route"
                    )
                )
                McpServerService.reconnectTunnel(appContext)
            }
        }

        startOAuthTokenExpiryMonitor()

        val repo = cloudRepository
        val uid = currentUserId?.takeIf { it.isNotBlank() }
        if (repo != null && uid != null) {
            // Pull cloud preferences when profile updates on another device
            viewModelScope.launch {
                repo.observeProfile(uid)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        _cloudSyncError.value = (firestoreError ?: error).message
                    }
                    .collect { profile ->
                        if (profile != null) {
                            val parsedOpt = TokenOptimizationLevel.entries
                                .firstOrNull { it.name == profile.tokenOptimization }
                                ?: TokenOptimizationLevel.BALANCED
                            settingsRepo.saveConfig { current ->
                                current.copy(
                                    readOnlyMode = profile.readOnlyMode,
                                    tokenOptimization = parsedOpt,
                                    privacy = current.privacy.copy(
                                        enabled = profile.privacyEnabled,
                                        restoreOnType = profile.restoreOnType,
                                        customKeywords = profile.customKeywords
                                    )
                                )
                            }
                        }
                    }
            }

            // Mirror newly recorded local MCP audit entries into the user's private cloud log
            viewModelScope.launch {
                AppStateRegistry.auditLogs.collect { entries ->
                    val newest = entries.firstOrNull() ?: return@collect
                    if (syncedAuditLogIds.add(newest.id)) {
                        repo.appendAuditLog(uid, newest).onFailure { err ->
                            _cloudSyncError.value = err.localizedMessage
                        }
                    }
                }
            }

            // Sync recorded multi-tap touch gesture macros from Firestore
            viewModelScope.launch {
                repo.observeGestureMacros(uid)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        _cloudSyncError.value = (firestoreError ?: error).message
                    }
                    .collect { cloudDocs ->
                        val cloudMacros = cloudDocs.mapNotNull { GestureMacroCodec.fromFirestoreDoc(it) }
                        val cloudIds = cloudMacros.map { it.id }.toSet()
                        val localUnsynced = AppStateRegistry.gestureMacros.value.filter {
                            !it.syncedToCloud && it.id !in cloudIds
                        }
                        val merged = (cloudMacros + localUnsynced)
                            .sortedByDescending { it.updatedAtMs }
                            .take(GestureMacroCodec.MAX_MACROS)
                        AppStateRegistry.setGestureMacros(merged)
                        withContext(Dispatchers.IO) {
                            settingsRepo.saveGestureMacros(merged)
                        }
                    }
            }
        }

        // React to server/tunnel URL transitions for real-time header status & automatic initial ping
        viewModelScope.launch {
            var lastProbedEndpoint = ""
            combine(AppStateRegistry.config, AppStateRegistry.runtimeStats) { cfg, st ->
                Triple(
                    cfg.probeTargetBaseUrl(st.localIp, st.liveTunnelUrl),
                    st.isRunning,
                    st.tunnelStatus
                )
            }.distinctUntilChanged().collect { (baseUrl, isRunning, tunnelStatus) ->
                val isPublic = config.value.hasPublicHttpsUrl(runtimeStats.value.liveTunnelUrl)
                when {
                    tunnelStatus == TunnelStatus.CONNECTING -> {
                        val liveDetail = runtimeStats.value.tunnelError?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: "Establishing public HTTPS tunnel..."
                        _tunnelProbeState.update {
                            it.copy(
                                targetBaseUrl = baseUrl,
                                isPublicTunnel = isPublic,
                                health = ConnectionHealthState.CONNECTING,
                                lastMessage = liveDetail
                            )
                        }
                    }
                    tunnelStatus == TunnelStatus.ERROR -> {
                        _tunnelProbeState.update {
                            it.copy(
                                targetBaseUrl = baseUrl,
                                isPublicTunnel = isPublic,
                                health = ConnectionHealthState.ERROR,
                                lastMessage = runtimeStats.value.tunnelError ?: "Tunnel connection error"
                            )
                        }
                    }
                    !isRunning && !isPublic -> {
                        lastProbedEndpoint = ""
                        _tunnelProbeState.update {
                            it.copy(
                                targetBaseUrl = baseUrl,
                                isPublicTunnel = false,
                                health = ConnectionHealthState.OFFLINE,
                                lastLatencyMs = null,
                                lastHttpCode = null,
                                latestTlsInfo = null,
                                lastMessage = "Server standby. Start MCP Server or tap Ping to test."
                            )
                        }
                    }
                    else -> {
                        val endpointChanged = baseUrl != lastProbedEndpoint
                        if (config.value.autoCopyClaudeUrlOnConnect && !hasAutoCopiedLaunchUrl && isRunning) {
                            val liveHttpsUrl = config.value.claudeHttpsMcpEndpoint(runtimeStats.value.liveTunnelUrl)
                            if (liveHttpsUrl != null) {
                                hasAutoCopiedLaunchUrl = true
                                val universalUrl = config.value.universalConnectorUrl(
                                    runtimeStats.value.localIp,
                                    runtimeStats.value.liveTunnelUrl
                                )
                                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Universal MCP URL", universalUrl))
                                _uiToastEvents.tryEmit(appContext.getString(R.string.universal_mcp_copied_toast))
                            }
                        }
                        _tunnelProbeState.update { current ->
                            if (endpointChanged) {
                                current.copy(
                                    targetBaseUrl = baseUrl,
                                    isPublicTunnel = isPublic,
                                    health = ConnectionHealthState.ONLINE,
                                    isProbing = false,
                                    consecutiveFailures = 0,
                                    lastMessage = if (isPublic) "HTTPS tunnel connected" else "Local MCP server connected",
                                    history = emptyList(),
                                    latestTlsInfo = null,
                                    lastLatencyMs = null,
                                    avgLatencyMs = null,
                                    minLatencyMs = null,
                                    maxLatencyMs = null
                                )
                            } else {
                                current.copy(
                                    targetBaseUrl = baseUrl,
                                    isPublicTunnel = isPublic,
                                    health = ConnectionHealthState.ONLINE,
                                    isProbing = false,
                                    consecutiveFailures = 0,
                                    lastMessage = if (isPublic) "HTTPS tunnel connected" else "Local MCP server connected"
                                )
                            }
                        }
                        if (baseUrl.startsWith("http") && (endpointChanged || tunnelStatus == TunnelStatus.CONNECTED)) {
                            lastProbedEndpoint = baseUrl
                            delay(650L)
                            TunnelLatencyTester.warmUp(baseUrl)
                            executeSingleTunnelProbe(silent = true)
                        }
                    }
                }
            }
        }

        // Keep header/card progress text in sync with live per-route tunnel status while connecting
        viewModelScope.launch {
            AppStateRegistry.runtimeStats
                .map { it.tunnelStatus to it.tunnelError.orEmpty() }
                .distinctUntilChanged()
                .collect { (status, err) ->
                    if (status == TunnelStatus.CONNECTING && err.isNotBlank()) {
                        _tunnelProbeState.update { current ->
                            if (current.health == ConnectionHealthState.CONNECTING && current.lastMessage != err) {
                                current.copy(lastMessage = err)
                            } else current
                        }
                    } else if (status == TunnelStatus.ERROR && err.isNotBlank()) {
                        _tunnelProbeState.update { current ->
                            if (current.health == ConnectionHealthState.ERROR && current.lastMessage != err) {
                                current.copy(lastMessage = err)
                            } else current
                        }
                    }
                }
        }

        // Periodic 12s keep-warm & live latency heartbeat while server/tunnel is active
        viewModelScope.launch {
            var quietWarmTicks = 0
            while (isActive) {
                delay(12_000L)
                val probe = _tunnelProbeState.value
                val st = runtimeStats.value
                val cfg = config.value
                if (st.tunnelStatus == TunnelStatus.CONNECTING) continue
                val activeUrl = cfg.probeTargetBaseUrl(st.localIp, st.liveTunnelUrl)
                val hasTarget = (st.isRunning || cfg.hasPublicHttpsUrl(st.liveTunnelUrl)) &&
                    activeUrl.startsWith("http")
                if (!hasTarget) continue

                if (probe.autoMonitorEnabled && !probe.isProbing) {
                    executeSingleTunnelProbe(silent = true)
                    quietWarmTicks = 0
                } else {
                    quietWarmTicks++
                    if (quietWarmTicks >= 2) {
                        quietWarmTicks = 0
                        TunnelLatencyTester.warmUp(activeUrl)
                    }
                }
            }
        }

        // Real-time Termux bridge connection monitor (6s cadence when active/connected, 15s on dashboard standby)
        viewModelScope.launch {
            while (isActive) {
                val status = AppStateRegistry.termuxBridgeStatus.value
                val bridgeCfg = config.value.termuxBridge
                val cadenceMs = if (bridgeCfg.enabled || status.isConnected) 6_000L else 15_000L
                delay(cadenceMs)
                val currentStatus = AppStateRegistry.termuxBridgeStatus.value
                val currentCfg = config.value.termuxBridge
                val onDashboard = _selectedDestination.value == AppDestination.CONTROL
                if (currentStatus.autoMonitorEnabled &&
                    !currentStatus.isChecking &&
                    !currentStatus.isRunningCommand &&
                    (currentCfg.enabled || currentStatus.isConnected || onDashboard)
                ) {
                    TermuxBridgeClient.checkHealth(appContext, currentCfg)
                }
            }
        }

        // Automatically refresh visible directory entries when remote MCP agents mutate the VFS
        viewModelScope.launch {
            AppStateRegistry.vfsState.collect {
                loadVfsDirectoryEntries(_vfsCurrentPath.value)
            }
        }

        refreshVfs()
        refreshReadiness()
    }

    private fun syncProfileToCloud(cfg: ServerConfig) {
        val repo = cloudRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            val name = currentUserDisplayName.ifBlank {
                currentUserEmail.substringBefore("@").ifBlank { "Remote MCP Operator" }
            }
            repo.syncUserPreferences(uid, name, cfg)
                .onSuccess { _cloudSyncError.value = null }
                .onFailure { err -> _cloudSyncError.value = err.localizedMessage }
        }
    }

    fun dismissCloudSyncError() {
        _cloudSyncError.value = null
    }

    fun saveAutomationMacro(title: String, prompt: String, category: String = "automation") {
        val repo = cloudRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            repo.createMacro(
                userId = uid,
                title = title,
                prompt = prompt,
                provider = config.value.activeAiProvider,
                category = category
            ).onFailure { err ->
                _cloudSyncError.value = err.localizedMessage ?: "Failed to save macro"
            }
        }
    }

    fun deleteAutomationMacro(macroId: String) {
        val repo = cloudRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            repo.deleteMacro(uid, macroId).onFailure { err ->
                _cloudSyncError.value = err.localizedMessage ?: "Failed to delete macro"
            }
        }
    }

    private fun isSecondaryDestination(dest: AppDestination): Boolean =
        dest == AppDestination.SECURITY ||
            dest == AppDestination.TELEMETRY_LOGS ||
            dest == AppDestination.MACRO_RETRY_CONFIG ||
            dest == AppDestination.ACCESSIBILITY_VISUALIZER ||
            dest == AppDestination.CONNECTOR_DIAGNOSTICS

    fun selectDestination(dest: AppDestination) {
        if (!isSecondaryDestination(dest)) {
            previousTabDestination = dest
        }
        _selectedDestination.value = dest
        if (dest == AppDestination.CONTROL) {
            refreshReadiness()
        }
    }

    fun openSecurityScreen() {
        val current = _selectedDestination.value
        if (!isSecondaryDestination(current)) {
            previousTabDestination = current
        }
        _selectedDestination.value = AppDestination.SECURITY
    }

    fun selectSecuritySubTab(index: Int) {
        _selectedSecuritySubTab.value = index.coerceIn(0, 2)
    }

    fun openSecuritySessionsTab() {
        _selectedSecuritySubTab.value = 2
        openSecurityScreen()
    }

    fun closeSecurityScreen() {
        _selectedDestination.value = previousTabDestination
    }

    fun openTelemetryLogsScreen(
        initialCategory: TelemetryLogCategory? = null,
        warningsOnly: Boolean = false
    ) {
        val current = _selectedDestination.value
        if (!isSecondaryDestination(current)) {
            previousTabDestination = current
        }
        _selectedTelemetryLogCategory.value = initialCategory
        _telemetryWarningsOnly.value = warningsOnly
        _selectedDestination.value = AppDestination.TELEMETRY_LOGS
    }

    fun setTelemetryWarningsOnly(enabled: Boolean) {
        _telemetryWarningsOnly.value = enabled
    }

    fun selectTelemetryLogCategory(category: TelemetryLogCategory?) {
        _selectedTelemetryLogCategory.value = category
    }

    fun closeTelemetryLogsScreen() {
        _selectedDestination.value = previousTabDestination
    }

    fun openMacroRetryConfigScreen() {
        val current = _selectedDestination.value
        if (!isSecondaryDestination(current)) {
            previousTabDestination = current
        }
        _selectedDestination.value = AppDestination.MACRO_RETRY_CONFIG
    }

    fun closeMacroRetryConfigScreen() {
        _selectedDestination.value = previousTabDestination
    }

    fun openConnectorDiagnostics(initialProfile: ConnectorClientProfile? = null) {
        val current = _selectedDestination.value
        if (!isSecondaryDestination(current)) {
            previousTabDestination = current
        }
        val activeUrl = config.value.universalConnectorUrl(
            localIp = runtimeStats.value.localIp,
            liveTunnelUrl = runtimeStats.value.liveTunnelUrl
        )
        _connectorDiagnostics.update { state ->
            state.copy(
                selectedProfile = initialProfile ?: state.selectedProfile,
                targetUrlInput = state.targetUrlInput.ifBlank { activeUrl }
            )
        }
        _selectedDestination.value = AppDestination.CONNECTOR_DIAGNOSTICS
    }

    fun closeConnectorDiagnostics() {
        _selectedDestination.value = previousTabDestination
    }

    fun selectDiagnosticsProfile(profile: ConnectorClientProfile) {
        _connectorDiagnostics.update { it.copy(selectedProfile = profile) }
    }

    fun updateDiagnosticsTargetUrl(url: String) {
        _connectorDiagnostics.update { it.copy(targetUrlInput = url) }
    }

    fun clearDiagnosticsReports() {
        _connectorDiagnostics.update { it.copy(latestReport = null, recentReports = emptyList()) }
    }

    fun selectDiagnosticsReport(reportId: String) {
        _connectorDiagnostics.update { state ->
            val picked = state.recentReports.firstOrNull { it.id == reportId } ?: return@update state
            state.copy(
                latestReport = picked,
                selectedProfile = picked.profile,
                targetUrlInput = picked.targetUrl
            )
        }
    }

    fun clearTelemetryEventLogs(category: TelemetryLogCategory? = null) {
        val remaining = AppStateRegistry.clearTelemetryEventLogs(category)
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepo.saveTelemetryEventLogs(remaining)
        }
    }

    fun selectConnectSubTab(index: Int) {
        _selectedConnectSubTab.value = index.coerceIn(0, 2)
    }

    fun openUpdatesSection() {
        _selectedConnectSubTab.value = 2
        _selectedDestination.value = AppDestination.CONNECT
        if (_updateState.value is UpdateCheckState.Idle) {
            checkForAppUpdates()
        }
    }

    fun openTunnelConfigSection() {
        _selectedConnectSubTab.value = 0
        _selectedDestination.value = AppDestination.CONNECT
    }

    fun toggleTunnelAutoMonitor() {
        _tunnelProbeState.update { it.copy(autoMonitorEnabled = !it.autoMonitorEnabled) }
    }

    fun pingConfiguredTunnel() {
        if (_tunnelProbeState.value.isProbing) return
        viewModelScope.launch {
            executeSingleTunnelProbe()
        }
    }

    fun runTunnelBurstTest() {
        if (_tunnelProbeState.value.isProbing) return
        viewModelScope.launch {
            repeat(3) { idx ->
                executeSingleTunnelProbe()
                if (idx < 2) delay(250L)
            }
        }
    }

    private suspend fun executeSingleTunnelProbe(silent: Boolean = false) {
        val cfg = config.value
        val st = runtimeStats.value
        val targetBase = cfg.probeTargetBaseUrl(st.localIp, st.liveTunnelUrl)
        val isPublic = cfg.hasPublicHttpsUrl(st.liveTunnelUrl)

        _tunnelProbeState.update {
            it.copy(
                targetBaseUrl = targetBase,
                isPublicTunnel = isPublic,
                isProbing = !silent,
                health = if (silent && (st.tunnelStatus == TunnelStatus.CONNECTED || it.health == ConnectionHealthState.ONLINE)) {
                    ConnectionHealthState.ONLINE
                } else {
                    ConnectionHealthState.CHECKING
                }
            )
        }

        val sample = TunnelLatencyTester.probeEndpoint(targetBase)
        _tunnelProbeState.update { current ->
            val updatedHistory = (current.history + sample).takeLast(20)
            val validLatencies = updatedHistory.mapNotNull { if (it.reachable) it.latencyMs else null }
            val nextFailures = if (sample.reachable) 0 else current.consecutiveFailures + 1
            val classifiedHealth = TunnelLatencyTester.classifyHealth(sample, isPublic)
            val nextHealth = if (silent && !sample.reachable && runtimeStats.value.tunnelStatus == TunnelStatus.CONNECTED && nextFailures < 3) {
                ConnectionHealthState.ONLINE
            } else {
                classifiedHealth
            }
            val sortedValid = validLatencies.sorted()
            val p95 = if (sortedValid.isNotEmpty()) {
                val idx = ((sortedValid.size - 1) * 0.95f).toInt().coerceIn(0, sortedValid.lastIndex)
                sortedValid[idx]
            } else null
            val jitter = if (validLatencies.size >= 2) {
                var sumDiff = 0L
                for (i in 1 until validLatencies.size) {
                    sumDiff += abs(validLatencies[i] - validLatencies[i - 1])
                }
                sumDiff / (validLatencies.size - 1)
            } else {
                0L
            }
            val nextTotal = current.totalProbes + 1
            val nextSuccess = current.successfulProbes + if (sample.reachable) 1 else 0
            current.copy(
                targetBaseUrl = targetBase,
                isPublicTunnel = isPublic,
                health = nextHealth,
                isProbing = false,
                lastLatencyMs = sample.latencyMs ?: current.lastLatencyMs,
                avgLatencyMs = if (validLatencies.isNotEmpty()) validLatencies.sum() / validLatencies.size else null,
                minLatencyMs = validLatencies.minOrNull(),
                maxLatencyMs = validLatencies.maxOrNull(),
                p95LatencyMs = p95,
                jitterMs = if (validLatencies.isNotEmpty()) jitter else null,
                totalProbes = nextTotal,
                successfulProbes = nextSuccess,
                consecutiveFailures = nextFailures,
                lastHttpCode = sample.httpCode,
                lastCheckedAtMs = sample.timestampMs,
                lastMessage = sample.detail,
                history = updatedHistory,
                latestTlsInfo = sample.tlsInfo ?: current.latestTlsInfo
            )
        }
    }

    fun toggleWebSocketMonitor(enabled: Boolean) {
        wsPingMonitor.setMonitoringEnabled(enabled)
    }

    fun pingWebSocketNow() {
        wsPingMonitor.pingNow()
    }

    fun toggleTurboTunnel() {
        val currentlyEnabled = config.value.turboTunnelEnabled
        if (currentlyEnabled) {
            viewModelScope.launch {
                settingsRepo.saveConfig {
                    it.copy(
                        turboTunnelEnabled = false,
                        turboRelayRegionId = "",
                        turboRelayLabel = "",
                        turboRelayHost = "",
                        turboRelayIp = ""
                    )
                }
                _turboTunnelState.update { state ->
                    state.copy(
                        enabled = false,
                        selectedRegionId = "",
                        selectedRegionLabel = "Standard Global Relay",
                        selectedRelayHost = UniversalSshTunnelClient.DEFAULT_RELAY_HOST,
                        selectedRelayIp = null,
                        statusMessage = "Turbo Tunnel off — using default Pinggy / localhost.run global relay"
                    )
                }
                if (runtimeStats.value.isRunning && config.value.tunnelMode == TunnelMode.BUILT_IN_HTTPS) {
                    McpServerService.switchTunnelRelay(appContext)
                }
            }
        } else {
            activateTurboTunnelAndSwitch()
        }
    }

    fun rescanTurboRelays(customRelayUrl: String? = null) {
        if (_turboTunnelState.value.isScanning) return
        viewModelScope.launch {
            if (customRelayUrl != null) {
                val cleaned = customRelayUrl.trim().trimEnd('/')
                settingsRepo.saveConfig { it.copy(customRelayHost = cleaned) }
            }
            val cfg = config.value
            val customHost = (customRelayUrl ?: cfg.customRelayHost).trim()
            _turboTunnelState.update {
                it.copy(
                    isScanning = true,
                    statusMessage = "Benchmarking regional & edge relay servers..."
                )
            }
            val results = TurboRelayManager.benchmarkRelays(
                currentSelectedId = cfg.turboRelayRegionId,
                customRelayHost = customHost
            )
            val fastest = results.firstOrNull { it.reachable && it.isFastest }
                ?: results.firstOrNull { it.reachable }
            if (fastest != null && cfg.turboTunnelEnabled) {
                applyWinningRelay(fastest, results, enableTurbo = true, restartTunnel = true)
            } else {
                _turboTunnelState.update { state ->
                    state.copy(
                        isScanning = false,
                        fastestLatencyMs = fastest?.latencyMs,
                        lastScannedAtMs = System.currentTimeMillis(),
                        candidates = results,
                        statusMessage = if (fastest != null) {
                            "Fastest relay: ${fastest.regionLabel} (${fastest.latencyMs}ms)"
                        } else {
                            "No reachable relay found — check internet connection"
                        }
                    )
                }
            }
        }
    }

    fun selectTurboRelayCandidate(candidate: TurboRelayCandidate) {
        if (!candidate.reachable) return
        viewModelScope.launch {
            val existing = _turboTunnelState.value.candidates.map {
                it.copy(isSelected = it.id == candidate.id)
            }
            applyWinningRelay(candidate, existing, enableTurbo = true, restartTunnel = true)
        }
    }

    private fun activateTurboTunnelAndSwitch() {
        if (_turboTunnelState.value.isScanning) return
        viewModelScope.launch {
            val cfg = config.value
            _turboTunnelState.update {
                it.copy(
                    isScanning = true,
                    statusMessage = "Scanning regional relays to lock onto fastest server..."
                )
            }
            val results = TurboRelayManager.benchmarkRelays(
                currentSelectedId = "",
                customRelayHost = cfg.customRelayHost
            )
            val winner = results.firstOrNull { it.reachable && it.isFastest }
                ?: results.firstOrNull { it.reachable }
            if (winner != null) {
                applyWinningRelay(winner, results, enableTurbo = true, restartTunnel = true)
            } else {
                _turboTunnelState.update {
                    it.copy(
                        isScanning = false,
                        lastScannedAtMs = System.currentTimeMillis(),
                        candidates = results,
                        statusMessage = "Relay scan failed — no reachable regional edge responded"
                    )
                }
            }
        }
    }

    private suspend fun applyWinningRelay(
        winner: TurboRelayCandidate,
        candidates: List<TurboRelayCandidate>,
        enableTurbo: Boolean,
        restartTunnel: Boolean
    ) {
        val prevCfg = config.value
        val prevStats = runtimeStats.value
        val alreadyConnectedOnSameRelay = prevStats.tunnelStatus == TunnelStatus.CONNECTED &&
            prevCfg.tunnelMode == TunnelMode.BUILT_IN_HTTPS &&
            prevCfg.turboRelayHost.ifBlank { UniversalSshTunnelClient.DEFAULT_RELAY_HOST }
                .equals(winner.relayHost, ignoreCase = true) &&
            prevCfg.turboRelayIp.equals(winner.resolvedIp.orEmpty(), ignoreCase = true)

        val markedCandidates = candidates.map { it.copy(isSelected = it.id == winner.id) }
        settingsRepo.saveConfig { current ->
            val stored = UniversalSshTunnelClient.sanitizeSubdomain(current.tunnelSubdomain)
            val effectiveSub = when {
                stored.isNotBlank() -> stored
                current.lockServerUrl -> settingsRepo.generateStableSubdomain()
                else -> ""
            }
            current.copy(
                tunnelMode = TunnelMode.BUILT_IN_HTTPS,
                tunnelSubdomain = effectiveSub,
                turboTunnelEnabled = enableTurbo,
                turboRelayRegionId = winner.id,
                turboRelayLabel = winner.regionLabel,
                turboRelayHost = winner.relayHost,
                turboRelayIp = winner.resolvedIp.orEmpty()
            )
        }
        _turboTunnelState.update {
            it.copy(
                enabled = enableTurbo,
                isScanning = false,
                selectedRegionId = winner.id,
                selectedRegionLabel = winner.regionLabel,
                selectedRelayHost = winner.relayHost,
                selectedRelayIp = winner.resolvedIp,
                fastestLatencyMs = winner.latencyMs,
                lastScannedAtMs = System.currentTimeMillis(),
                candidates = markedCandidates,
                statusMessage = "Turbo locked: ${winner.regionLabel} (${winner.latencyMs ?: "--"}ms)"
            )
        }
        if (restartTunnel && !alreadyConnectedOnSameRelay) {
            McpServerService.switchTunnelRelay(appContext)
        }
    }

    fun checkForAppUpdates(
        repoOverride: String? = null,
        tokenOverride: String? = null,
        isManualCheck: Boolean = true
    ) {
        if (_updateState.value is UpdateCheckState.Checking) return
        val cfg = config.value
        val repo = (repoOverride ?: cfg.githubUpdateRepo).ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
        val token = tokenOverride ?: cfg.githubUpdateToken
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Checking
            val result = AppUpdateChecker.checkForUpdates(repo, token)
            _updateState.value = result
            maybeTriggerUpdatePrompt(result, isManualCheck)
        }
    }

    fun saveUpdateSettings(repoInput: String, tokenInput: String, autoCheck: Boolean) {
        val normalized = AppUpdateChecker.normalizeRepoSlug(repoInput) ?: repoInput.trim()
        val cleanToken = tokenInput.trim()
        viewModelScope.launch {
            settingsRepo.saveConfig {
                it.copy(
                    githubUpdateRepo = normalized,
                    githubUpdateToken = cleanToken,
                    autoCheckUpdatesOnLaunch = autoCheck
                )
            }
            _updateState.value = UpdateCheckState.Checking
            val result = AppUpdateChecker.checkForUpdates(normalized, cleanToken)
            _updateState.value = result
            maybeTriggerUpdatePrompt(result, isManualCheck = true)
        }
    }

    private fun maybeTriggerUpdatePrompt(result: UpdateCheckState, isManualCheck: Boolean) {
        if (result !is UpdateCheckState.UpdateAvailable) return
        val release = result.release
        val releaseKey = AppUpdateChecker.releaseIdentityKey(release)
        val savedSkip = config.value.skippedUpdateTag.trim()
        val isSkipped = savedSkip.isNotBlank() && (
            savedSkip.equals(releaseKey, ignoreCase = true) ||
                (!release.tagName.equals(AppUpdateChecker.ROLLING_DEV_TAG, ignoreCase = true) &&
                    savedSkip.equals(release.tagName, ignoreCase = true))
            )
        val isDismissedThisSession = releaseKey.equals(dismissedUpdateKeyThisSession, ignoreCase = true)
        if (isManualCheck || (!isSkipped && !isDismissedThisSession)) {
            _showUpdatePromptDialog.value = true
        }
        if (config.value.autoCheckUpdatesOnLaunch && !isSkipped) {
            maybeAutoStageReleaseApk(release, releaseKey)
        }
    }

    private fun maybeAutoStageReleaseApk(release: GitHubReleaseInfo, releaseKey: String) {
        if (release.apkDownloadUrl.isNullOrBlank()) return
        if (autoStagedReleaseKey.equals(releaseKey, ignoreCase = true)) return
        if (activeOtaDownloadJob?.isActive == true) return
        val currentDownload = otaDownloadState.value
        if (currentDownload is OtaDownloadState.Downloading ||
            currentDownload is OtaDownloadState.VerifyingChecksum
        ) {
            return
        }
        val compat = ApkInstallDiagnostics.checkReleaseCompatibility(appContext, release)
        if (compat.status == InstallCompatibilityStatus.DOWNGRADE_BLOCKED ||
            compat.status == InstallCompatibilityStatus.SIGNING_KEY_MISMATCH
        ) {
            return
        }
        autoStagedReleaseKey = releaseKey
        val token = config.value.githubUpdateToken
        activeOtaDownloadJob = viewModelScope.launch {
            OtaUpdateDownloader.startDownload(appContext, release, token)
        }
    }

    fun openUpdatePromptNow() {
        if (_updateState.value is UpdateCheckState.UpdateAvailable) {
            _showUpdatePromptDialog.value = true
        }
    }

    fun dismissUpdatePrompt() {
        val currentRelease = (_updateState.value as? UpdateCheckState.UpdateAvailable)?.release
        if (currentRelease != null) {
            dismissedUpdateKeyThisSession = AppUpdateChecker.releaseIdentityKey(currentRelease)
        }
        _showUpdatePromptDialog.value = false
    }

    fun skipUpdateVersion(versionOrTagKey: String) {
        val cleanKey = versionOrTagKey.trim()
        dismissedUpdateKeyThisSession = cleanKey
        _showUpdatePromptDialog.value = false
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(skippedUpdateTag = cleanKey) }
        }
    }

    fun clearSkippedUpdateVersion() {
        dismissedUpdateKeyThisSession = null
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(skippedUpdateTag = "") }
        }
    }

    fun downloadAndInstallUpdate(release: GitHubReleaseInfo, context: Context) {
        val token = config.value.githubUpdateToken
        autoStagedReleaseKey = AppUpdateChecker.releaseIdentityKey(release)
        activeOtaDownloadJob?.cancel()
        activeOtaDownloadJob = viewModelScope.launch {
            val apk = OtaUpdateDownloader.startDownload(context, release, token)
            if (apk != null) {
                OtaUpdateDownloader.installApk(context, apk, release.versionName)
            }
        }
    }

    fun cancelOtaDownload() {
        activeOtaDownloadJob?.cancel()
        activeOtaDownloadJob = null
        OtaUpdateDownloader.resetState()
    }

    fun installDownloadedApk(context: Context, apkFile: File) {
        val version = (_updateState.value as? UpdateCheckState.UpdateAvailable)?.release?.versionName.orEmpty()
        OtaUpdateDownloader.installApk(context, apkFile, version)
    }

    fun openUnknownAppSourcesSettings(context: Context) {
        OtaUpdateDownloader.openUnknownSourcesSettings(context)
    }

    private var continuousUpdateJob: Job? = null

    fun setContinuousUpdateChecking(enabled: Boolean) {
        continuousUpdateJob?.cancel()
        if (!enabled) return
        continuousUpdateJob = viewModelScope.launch {
            while (isActive) {
                val cfg = config.value
                val repo = cfg.githubUpdateRepo.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
                val token = cfg.githubUpdateToken
                if (repo.isNotBlank()) {
                    val result = AppUpdateChecker.checkForUpdates(repo, token)
                    _updateState.value = result
                    if (result is UpdateCheckState.UpdateAvailable) {
                        maybeTriggerUpdatePrompt(result, isManualCheck = false)
                    }
                    val pollDelayMs = if (result is UpdateCheckState.BuildInProgress) {
                        20_000L
                    } else {
                        15 * 60 * 1000L
                    }
                    delay(pollDelayMs)
                } else {
                    delay(60_000L)
                }
            }
        }
    }

    fun openPlaybookScreen() {
        _selectedDestination.value = AppDestination.PLAYBOOK_FLOWCHART
    }

    fun openSpatial3DDashboard() {
        _selectedDestination.value = AppDestination.SPATIAL_3D_DASHBOARD
    }

    fun closeSpatial3DDashboard() {
        _selectedDestination.value = AppDestination.CONTROL
    }

    fun triggerHotSyncNow() {
        viewModelScope.launch {
            val cfg = config.value
            val repo = cfg.githubUpdateRepo.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
            LiveAppHotSyncEngine.syncNow(appContext, repo, cfg.githubUpdateToken)
        }
    }

    fun setHotSyncAutoEnabled(enabled: Boolean) {
        LiveAppHotSyncEngine.setAutoSyncEnabled(
            context = appContext,
            enabled = enabled,
            repoProvider = { config.value.githubUpdateRepo.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO } },
            tokenProvider = { config.value.githubUpdateToken }
        )
    }

    fun refreshReadiness() {
        val a11yActive = RemoteControlAccessibilityService.instance != null || isAccessibilityServiceEnabled(appContext)
        val notifActive = RemoteNotificationListenerService.instance != null || isNotificationListenerEnabled(appContext)
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryExempt = pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        val postNotifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        AppStateRegistry.setAccessibilityConnected(a11yActive)
        AppStateRegistry.setNotificationListenerConnected(notifActive)
        AppStateRegistry.updateRuntimeStats { it.copy(localIp = McpServerService.discoverLocalIpv4()) }

        _readiness.value = DeviceReadiness(
            accessibilityEnabled = a11yActive,
            notificationListenerEnabled = notifActive,
            batteryOptimizationIgnored = batteryExempt,
            postNotificationsGranted = postNotifGranted
        )
        ShizukuAdbBridge.refreshStatus(appContext, autoBindIfAuthorized = true)
    }

    fun openAccessibilityVisualizer() {
        _showAccessibilityInspector.value = false
        refreshReadiness()
        _selectedDestination.value = AppDestination.ACCESSIBILITY_VISUALIZER
        if (RemoteControlAccessibilityService.instance != null) {
            scanVisualizerNodes(includeAllWindows = true)
        }
    }

    fun closeAccessibilityVisualizer() {
        _selectedDestination.value = AppDestination.CONTROL
    }

    fun scanVisualizerNodes(includeAllWindows: Boolean = true) {
        val svc = RemoteControlAccessibilityService.instance
        if (svc == null) {
            _accessibilityTestStatus.value = "Accessibility Service is not connected. Enable Remote MCP Control in Android Settings."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val snap = svc.readScreenTree(
                level = TokenOptimizationLevel.DETAILED,
                includeAllWindows = includeAllWindows
            )
            _accessibilitySnapshot.value = snap
        }
    }

    fun performVisualizerNodeAction(refId: String, action: String) {
        viewModelScope.launch {
            val args = JSONObject()
            val toolName = when (action) {
                "click" -> {
                    args.put("target", refId)
                    args.put("click_type", "click")
                    args.put("strategy", "auto")
                    "accessibility_node_click"
                }
                "long_click" -> {
                    args.put("target", refId)
                    args.put("click_type", "long_click")
                    args.put("strategy", "auto")
                    "accessibility_node_click"
                }
                "double_tap" -> {
                    args.put("target", refId)
                    args.put("click_type", "double_tap")
                    args.put("strategy", "auto")
                    "accessibility_node_click"
                }
                else -> {
                    args.put("target", refId)
                    args.put("action", action)
                    "perform_node_action"
                }
            }
            val result = withContext(Dispatchers.IO) {
                toolExecutor.execute(toolName, args, "Accessibility Visualizer")
            }
            _accessibilityTestStatus.value = if (result.success) {
                "Executed $action on $refId."
            } else {
                result.text
            }
            delay(220L)
            scanVisualizerNodes(includeAllWindows = true)
        }
    }

    fun typeTextIntoVisualizerNode(refId: String, text: String, submit: Boolean = false) {
        if (text.isEmpty()) return
        viewModelScope.launch {
            val args = JSONObject().apply {
                put("target", refId)
                put("text", text)
                put("clear_first", false)
                put("submit", submit)
            }
            val result = withContext(Dispatchers.IO) {
                toolExecutor.execute("type_text", args, "Accessibility Visualizer")
            }
            _accessibilityTestStatus.value = if (result.success) {
                "Typed text into $refId."
            } else {
                result.text
            }
            delay(220L)
            scanVisualizerNodes(includeAllWindows = true)
        }
    }

    fun performVisualizerSystemNav(action: String) {
        val toolName = when (action) {
            "back" -> "press_back"
            "home" -> "press_home"
            "recents" -> "press_recents"
            else -> return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                toolExecutor.execute(toolName, JSONObject(), "Accessibility Visualizer")
            }
            _accessibilityTestStatus.value = if (result.success) {
                "Triggered system $action."
            } else {
                result.text
            }
            delay(260L)
            scanVisualizerNodes(includeAllWindows = true)
        }
    }

    fun openAccessibilityInspector() {
        refreshReadiness()
        _showAccessibilityInspector.value = true
        if (RemoteControlAccessibilityService.instance != null) {
            scanLiveAccessibilityNodes()
        }
    }

    fun closeAccessibilityInspector() {
        _showAccessibilityInspector.value = false
        _selectedNodeInspectionJson.value = null
    }

    fun scanLiveAccessibilityNodes() {
        val svc = RemoteControlAccessibilityService.instance
        if (svc == null) {
            _accessibilityTestStatus.value = "Accessibility Service is not connected. Enable Remote MCP Control in Android Settings."
            return
        }
        val snap = svc.readScreenTree(config.value.tokenOptimization, includeAllWindows = true)
        _accessibilitySnapshot.value = snap
        _accessibilityTestStatus.value = "Scanned ${snap.nodeCount} UI nodes across ${snap.windowCount} window(s) in ${snap.packageName}."
    }

    fun inspectAccessibilityNode(refId: String) {
        val svc = RemoteControlAccessibilityService.instance ?: return
        val details = svc.inspectNode(target = refId)
        _selectedNodeInspectionJson.value = details?.let {
            AccessibilityNodeInspector.formatInspectionJson(it)
        } ?: "Node $refId is no longer visible. Tap Scan Nodes to refresh."
    }

    fun clearSelectedNodeInspection() {
        _selectedNodeInspectionJson.value = null
    }

    fun runAccessibilityGestureSelfTest() {
        val svc = RemoteControlAccessibilityService.instance
        if (svc == null) {
            _accessibilityTestStatus.value = "Enable Remote MCP Control in Android Accessibility Settings first."
            return
        }
        viewModelScope.launch {
            _accessibilityTestStatus.value = "Dispatching Accessibility touch gesture self-test..."
            val (w, h) = svc.getDisplayDimensions()
            // Dispatch a harmless non-interactive micro-tap near the top status margin
            val ok = svc.performTap(x = w * 0.5f, y = (h * 0.02f).coerceAtLeast(8f), durationMs = 50L)
            _accessibilityTestStatus.value = if (ok) {
                "Gesture simulation verified! Touch injection & Accessibility dispatcher are working properly."
            } else {
                "Gesture dispatch was cancelled by the system. Ensure no system overlay is blocking touch injection."
            }
        }
    }

    fun dispatchPreviewTap(normX: Float, normY: Float) {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null) {
            viewModelScope.launch {
                val (w, h) = svc.getDisplayDimensions()
                val px = (normX.coerceIn(0.02f, 0.98f) * w)
                val py = (normY.coerceIn(0.02f, 0.98f) * h)
                val ok = svc.performTap(x = px, y = py, durationMs = 55L)
                _accessibilityTestStatus.value = if (ok) {
                    "Live tap injected at (${px.toInt()}, ${py.toInt()})."
                } else {
                    "Live tap at (${px.toInt()}, ${py.toInt()}) was cancelled."
                }
            }
        } else {
            val dm = appContext.resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1080)
            val h = dm.heightPixels.coerceAtLeast(2400)
            val px = normX.coerceIn(0.02f, 0.98f) * w
            val py = normY.coerceIn(0.02f, 0.98f) * h
            val id = UUID.randomUUID().toString()
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = GestureVisualType.TAP,
                audioEnabled = cfg.gestureAudioEnabled,
                hapticsEnabled = cfg.gestureHapticsEnabled,
                eventId = id
            )
            AppStateRegistry.emitGestureVisualEvent(
                GestureVisualEvent(
                    id = id,
                    type = GestureVisualType.TAP,
                    label = "Preview tap (${px.toInt()},${py.toInt()})",
                    strokes = listOf(GestureStrokeSpec(listOf(GesturePoint(px, py)), 0L, 260L)),
                    screenWidth = w,
                    screenHeight = h,
                    durationMs = 260L,
                    status = GestureVisualStatus.ACTIVE,
                    isLiveInjection = false
                )
            )
            viewModelScope.launch {
                delay(260L)
                AppStateRegistry.completeGestureVisualEvent(id, true)
            }
            _accessibilityTestStatus.value = "Visual preview tap at (${px.toInt()}, ${py.toInt()}). Enable Accessibility for live OS touch injection."
        }
    }

    fun dispatchPreviewSwipe(startNormX: Float, startNormY: Float, endNormX: Float, endNormY: Float) {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null) {
            viewModelScope.launch {
                val (w, h) = svc.getDisplayDimensions()
                val sx = startNormX.coerceIn(0.02f, 0.98f) * w
                val sy = startNormY.coerceIn(0.02f, 0.98f) * h
                val ex = endNormX.coerceIn(0.02f, 0.98f) * w
                val ey = endNormY.coerceIn(0.02f, 0.98f) * h
                val ok = svc.performSwipe(sx, sy, ex, ey, durationMs = 360L)
                _accessibilityTestStatus.value = if (ok) {
                    "Live swipe injected (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})."
                } else {
                    "Live swipe was cancelled by the system."
                }
            }
        } else {
            val dm = appContext.resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1080)
            val h = dm.heightPixels.coerceAtLeast(2400)
            val sx = startNormX.coerceIn(0.02f, 0.98f) * w
            val sy = startNormY.coerceIn(0.02f, 0.98f) * h
            val ex = endNormX.coerceIn(0.02f, 0.98f) * w
            val ey = endNormY.coerceIn(0.02f, 0.98f) * h
            val id = UUID.randomUUID().toString()
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = GestureVisualType.SWIPE,
                audioEnabled = cfg.gestureAudioEnabled,
                hapticsEnabled = cfg.gestureHapticsEnabled,
                eventId = id
            )
            AppStateRegistry.emitGestureVisualEvent(
                GestureVisualEvent(
                    id = id,
                    type = GestureVisualType.SWIPE,
                    label = "Preview swipe (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})",
                    strokes = listOf(GestureStrokeSpec(listOf(GesturePoint(sx, sy), GesturePoint(ex, ey)), 0L, 420L)),
                    screenWidth = w,
                    screenHeight = h,
                    durationMs = 420L,
                    status = GestureVisualStatus.ACTIVE,
                    isLiveInjection = false
                )
            )
            viewModelScope.launch {
                delay(420L)
                AppStateRegistry.completeGestureVisualEvent(id, true)
            }
            _accessibilityTestStatus.value = "Visual preview swipe rendered. Enable Accessibility for live OS touch injection."
        }
    }

    fun dispatchPreviewPinch(zoomIn: Boolean) {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null) {
            viewModelScope.launch {
                val (w, h) = svc.getDisplayDimensions()
                val ok = svc.performPinchZoom(w * 0.5f, h * 0.5f, zoomIn = zoomIn, spanPx = w * 0.28f, durationMs = 440L)
                _accessibilityTestStatus.value = if (ok) {
                    "Live pinch ${if (zoomIn) "in" else "out"} injected."
                } else {
                    "Live pinch gesture was cancelled."
                }
            }
        } else {
            val dm = appContext.resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1080)
            val h = dm.heightPixels.coerceAtLeast(2400)
            val cx = w * 0.5f
            val cy = h * 0.5f
            val span = w * 0.30f
            val startOff = if (zoomIn) span * 0.22f else span
            val endOff = if (zoomIn) span else span * 0.22f
            val id = UUID.randomUUID().toString()
            val pinchType = if (zoomIn) GestureVisualType.PINCH_IN else GestureVisualType.PINCH_OUT
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = pinchType,
                audioEnabled = cfg.gestureAudioEnabled,
                hapticsEnabled = cfg.gestureHapticsEnabled,
                eventId = id
            )
            AppStateRegistry.emitGestureVisualEvent(
                GestureVisualEvent(
                    id = id,
                    type = pinchType,
                    label = "Preview pinch ${if (zoomIn) "in" else "out"} (${cx.toInt()},${cy.toInt()})",
                    strokes = listOf(
                        GestureStrokeSpec(listOf(GesturePoint(cx - startOff, cy), GesturePoint(cx - endOff, cy)), 0L, 480L),
                        GestureStrokeSpec(listOf(GesturePoint(cx + startOff, cy), GesturePoint(cx + endOff, cy)), 0L, 480L)
                    ),
                    screenWidth = w,
                    screenHeight = h,
                    durationMs = 480L,
                    status = GestureVisualStatus.ACTIVE,
                    isLiveInjection = false
                )
            )
            viewModelScope.launch {
                delay(480L)
                AppStateRegistry.completeGestureVisualEvent(id, true)
            }
            _accessibilityTestStatus.value = "Visual preview pinch rendered. Enable Accessibility for live OS touch injection."
        }
    }

    fun toggleGestureAudio(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(gestureAudioEnabled = enabled) }
        }
        if (enabled) {
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = GestureVisualType.TAP,
                audioEnabled = true,
                hapticsEnabled = false,
                hapticIntensity = cfg.gestureHapticIntensity,
                clickFrequencyHz = cfg.gestureClickFrequencyHz
            )
        }
    }

    fun toggleGestureHaptics(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(gestureHapticsEnabled = enabled) }
        }
        if (enabled) {
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = GestureVisualType.TAP,
                audioEnabled = false,
                hapticsEnabled = true,
                hapticIntensity = cfg.gestureHapticIntensity,
                clickFrequencyHz = cfg.gestureClickFrequencyHz
            )
        }
    }

    fun updateGestureHapticIntensity(intensity: Float, previewPulse: Boolean = false) {
        val safeIntensity = TouchFeedbackDefaults.normalizeHapticIntensity(intensity)
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(gestureHapticIntensity = safeIntensity) }
        }
        if (previewPulse) {
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = GestureVisualType.TAP,
                audioEnabled = false,
                hapticsEnabled = true,
                hapticIntensity = safeIntensity,
                clickFrequencyHz = cfg.gestureClickFrequencyHz
            )
        }
    }

    fun updateGestureClickFrequencyHz(frequencyHz: Int, previewClick: Boolean = false) {
        val safeFreq = TouchFeedbackDefaults.normalizeClickFrequencyHz(frequencyHz)
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(gestureClickFrequencyHz = safeFreq) }
        }
        if (previewClick) {
            val cfg = config.value
            GestureFeedbackEngine.playGestureFeedback(
                context = appContext,
                type = GestureVisualType.TAP,
                audioEnabled = true,
                hapticsEnabled = false,
                hapticIntensity = cfg.gestureHapticIntensity,
                clickFrequencyHz = safeFreq
            )
        }
    }

    fun previewTouchFeedback(type: GestureVisualType = GestureVisualType.TAP) {
        val cfg = config.value
        val hasAudio = cfg.gestureAudioEnabled
        val hasHaptics = cfg.gestureHapticsEnabled
        GestureFeedbackEngine.playGestureFeedback(
            context = appContext,
            type = type,
            audioEnabled = hasAudio || !hasHaptics,
            hapticsEnabled = hasHaptics || !hasAudio,
            hapticIntensity = cfg.gestureHapticIntensity,
            clickFrequencyHz = cfg.gestureClickFrequencyHz
        )
    }

    fun resetTouchFeedbackDefaults() {
        viewModelScope.launch {
            settingsRepo.saveConfig {
                it.copy(
                    gestureHapticIntensity = TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY,
                    gestureClickFrequencyHz = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
                )
            }
        }
        GestureFeedbackEngine.playGestureFeedback(
            context = appContext,
            type = GestureVisualType.TAP,
            audioEnabled = config.value.gestureAudioEnabled,
            hapticsEnabled = config.value.gestureHapticsEnabled,
            hapticIntensity = TouchFeedbackDefaults.DEFAULT_HAPTIC_INTENSITY,
            clickFrequencyHz = TouchFeedbackDefaults.DEFAULT_CLICK_FREQ_HZ
        )
    }

    fun updateThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(themeMode = mode) }
        }
        val cfg = config.value
        GestureFeedbackEngine.playGestureFeedback(
            context = appContext,
            type = GestureVisualType.TAP,
            audioEnabled = cfg.gestureAudioEnabled,
            hapticsEnabled = cfg.gestureHapticsEnabled,
            hapticIntensity = cfg.gestureHapticIntensity,
            clickFrequencyHz = cfg.gestureClickFrequencyHz
        )
    }

    fun updateGlassStyle(style: GlassmorphismStyle) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(glassStyle = style) }
        }
        val cfg = config.value
        GestureFeedbackEngine.playGestureFeedback(
            context = appContext,
            type = GestureVisualType.TAP,
            audioEnabled = cfg.gestureAudioEnabled,
            hapticsEnabled = cfg.gestureHapticsEnabled,
            hapticIntensity = cfg.gestureHapticIntensity,
            clickFrequencyHz = cfg.gestureClickFrequencyHz
        )
    }

    fun cycleThemeMode() {
        val next = ThemeGlassDefaults.nextThemeMode(config.value.themeMode)
        updateThemeMode(next)
    }

    fun resetThemeAndGlassDefaults() {
        viewModelScope.launch {
            settingsRepo.saveConfig {
                it.copy(
                    themeMode = ThemeGlassDefaults.DEFAULT_THEME_MODE,
                    glassStyle = ThemeGlassDefaults.DEFAULT_GLASS_STYLE
                )
            }
        }
        val cfg = config.value
        GestureFeedbackEngine.playGestureFeedback(
            context = appContext,
            type = GestureVisualType.TAP,
            audioEnabled = cfg.gestureAudioEnabled,
            hapticsEnabled = cfg.gestureHapticsEnabled,
            hapticIntensity = cfg.gestureHapticIntensity,
            clickFrequencyHz = cfg.gestureClickFrequencyHz
        )
    }

    fun toggleScreenGestureOverlay(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(screenGestureOverlayEnabled = enabled) }
        }
    }

    val flowchartAudioPlaybackEvent: StateFlow<FlowchartAudioPlaybackEvent?> = FlowchartAudioEngine.lastPlaybackEvent

    fun updateFlowchartSoundPack(pack: FlowchartAudioSoundPack) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(flowchartSoundPack = pack) }
        }
    }

    fun toggleFlowchartAudio(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(flowchartAudioEnabled = enabled) }
        }
    }

    fun updateFlowchartAudioVolume(volume: Float) {
        val safeVolume = FlowchartAudioDefaults.normalizeVolume(volume)
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(flowchartAudioVolume = safeVolume) }
        }
    }

    fun updateFlowchartAudioPitchMultiplier(multiplier: Float) {
        val safePitch = FlowchartAudioDefaults.normalizePitchMultiplier(multiplier)
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(flowchartAudioPitchMultiplier = safePitch) }
        }
    }

    fun toggleFlowchartNodeHaptics(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(flowchartNodeHapticsEnabled = enabled) }
        }
    }

    fun toggleFlowchartMelodicProgression(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(flowchartMelodicProgressionEnabled = enabled) }
        }
    }

    fun resetFlowchartAudioDefaults() {
        viewModelScope.launch {
            settingsRepo.saveConfig {
                it.copy(
                    flowchartSoundPack = FlowchartAudioSoundPack.CYBER_SYNTH,
                    flowchartAudioEnabled = true,
                    flowchartAudioVolume = FlowchartAudioDefaults.DEFAULT_VOLUME,
                    flowchartAudioPitchMultiplier = FlowchartAudioDefaults.DEFAULT_PITCH_MULTIPLIER,
                    flowchartNodeHapticsEnabled = true,
                    flowchartMelodicProgressionEnabled = true
                )
            }
        }
    }

    fun auditionFlowchartSoundPack(
        pack: FlowchartAudioSoundPack,
        nodeType: PlaybookNodeType = PlaybookNodeType.TAP_ELEMENT
    ) {
        val currentCfg = config.value.toFlowchartAudioConfig().copy(soundPack = pack)
        FlowchartAudioEngine.auditionSoundPack(
            context = appContext,
            pack = pack,
            nodeType = nodeType,
            config = currentCfg
        )
    }

    fun dispatchLiveScroll(direction: String) {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null) {
            viewModelScope.launch {
                val ok = svc.performScroll(direction)
                _accessibilityTestStatus.value = if (ok) "Live scrolled $direction." else "Live scroll $direction failed."
            }
        } else {
            _accessibilityTestStatus.value = "Accessibility service disconnected. Enable in Settings."
        }
    }

    fun dispatchLiveBack() {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null) {
            viewModelScope.launch {
                val ok = svc.triggerGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                _accessibilityTestStatus.value = if (ok) "Live back triggered." else "Live back failed."
            }
        } else {
            _accessibilityTestStatus.value = "Accessibility service disconnected. Enable in Settings."
        }
    }

    fun dispatchLiveNodeClick(node: IndexedUiNode) {
        val svc = RemoteControlAccessibilityService.instance
        if (svc != null) {
            viewModelScope.launch {
                val ok = svc.performTap(node.centerX.toFloat(), node.centerY.toFloat(), 55L)
                _accessibilityTestStatus.value = if (ok) "Live clicked ${node.refId} (${node.text.ifBlank { node.contentDesc }})." else "Live click failed."
            }
        } else {
            _accessibilityTestStatus.value = "Accessibility service disconnected. Enable in Settings."
        }
    }

    fun clearGestureVisualEvents() {
        AppStateRegistry.clearGestureVisualEvents()
    }

    fun mountPhoneFolder(treeUri: Uri) {
        val uriStr = treeUri.toString()
        val rawDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        val displayName = rawDocId.substringAfter(':', rawDocId)
            .trim('/')
            .ifBlank { treeUri.lastPathSegment?.substringAfter(':')?.ifBlank { "Phone Folder" } ?: "Phone Folder" }

        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                val deduped = cfg.mountedPhoneFolders.filterNot { it.uri == uriStr }
                cfg.copy(
                    mountedPhoneFolders = deduped + MountedPhoneFolder(
                        uri = uriStr,
                        displayName = displayName
                    )
                )
            }
            _phoneSearchResult.value = "Mounted phone folder '$displayName' for Claude & MCP search."
            refreshDeviceDownloads()
        }
    }

    fun removePhoneFolder(uriStr: String) {
        runCatching {
            appContext.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriStr),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(mountedPhoneFolders = cfg.mountedPhoneFolders.filterNot { it.uri == uriStr })
            }
            refreshDeviceDownloads()
        }
    }

    fun mountPhoneFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val resolved = withContext(Dispatchers.IO) {
                uris.map { uri ->
                    var displayName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Phone File" } ?: "Phone File"
                    var sizeBytes = 0L
                    var lastModMs = 0L
                    val mime = appContext.contentResolver.getType(uri).orEmpty()
                    runCatching {
                        appContext.contentResolver.query(
                            uri,
                            arrayOf(
                                OpenableColumns.DISPLAY_NAME,
                                OpenableColumns.SIZE,
                                DocumentsContract.Document.COLUMN_LAST_MODIFIED
                            ),
                            null,
                            null,
                            null
                        )?.use { c ->
                            if (c.moveToFirst()) {
                                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                                val modIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                                if (nameIdx >= 0 && !c.isNull(nameIdx)) displayName = c.getString(nameIdx)
                                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) sizeBytes = c.getLong(sizeIdx)
                                if (modIdx >= 0 && !c.isNull(modIdx)) lastModMs = c.getLong(modIdx)
                            }
                        }
                    }
                    // Mirror a durable local copy into downloads_bridge/ so Claude & previews never lose file data
                    val cached = DownloadsBridgeHelper.importSharedUriToBridge(
                        context = appContext,
                        uri = uri,
                        preferredName = displayName
                    )
                    MountedPhoneFile(
                        uri = uri.toString(),
                        displayName = displayName,
                        mimeType = DownloadsBridgeHelper.resolveMimeType(displayName, mime),
                        sizeBytes = cached?.length() ?: sizeBytes,
                        cachedBridgeFileName = cached?.name.orEmpty(),
                        lastModifiedMs = cached?.lastModified() ?: lastModMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        relativePath = if (cached != null) "Downloads Vault" else "Download"
                    )
                }
            }
            settingsRepo.saveConfig { cfg ->
                val incomingUris = resolved.map { it.uri }.toSet()
                val incomingCachedNames = resolved.mapNotNull { it.cachedBridgeFileName.ifBlank { null } }.toSet()
                val kept = cfg.mountedPhoneFiles.filterNot {
                    it.uri in incomingUris || (it.cachedBridgeFileName.isNotBlank() && it.cachedBridgeFileName in incomingCachedNames)
                }
                cfg.copy(mountedPhoneFiles = kept + resolved)
            }
            refreshDeviceDownloads()
            val cachedCount = resolved.count { it.cachedBridgeFileName.isNotBlank() }
            val names = resolved.joinToString(", ") { it.displayName }
            _phoneSearchResult.value =
                "Held ${resolved.size} file(s) ($cachedCount cached in Downloads Vault) for Claude & /downloads shell: $names"
        }
    }

    fun removePhoneFile(uriStr: String) {
        val existing = config.value.mountedPhoneFiles.firstOrNull { it.uri == uriStr }
        if (!uriStr.startsWith("bridge:")) {
            runCatching {
                appContext.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uriStr),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val cachedName = existing?.cachedBridgeFileName?.takeIf { it.isNotBlank() }
                    ?: uriStr.takeIf { it.startsWith("bridge:") }?.removePrefix("bridge:")
                if (!cachedName.isNullOrBlank()) {
                    DownloadsBridgeHelper.deleteBridgeFile(appContext, cachedName)
                }
            }
            if (existing != null && _phoneFilePreviewTitle.value == existing.displayName) {
                closePhoneFilePreview()
            }
            settingsRepo.saveConfig { cfg ->
                cfg.copy(mountedPhoneFiles = cfg.mountedPhoneFiles.filterNot { it.uri == uriStr })
            }
            refreshDeviceDownloads()
        }
    }

    fun refreshDeviceDownloads() {
        if (!_isScanningDownloads.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                val cfg = config.value
                val scanned = withContext(Dispatchers.IO) {
                    DownloadsBridgeHelper.scanDeviceDownloads(
                        context = appContext,
                        mountedFolders = cfg.mountedPhoneFolders.toList(),
                        mountedFiles = cfg.mountedPhoneFiles.toList()
                    )
                }
                _deviceDownloads.value = scanned
                _downloadsLastSyncedMs.value = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    settingsRepo.savePersistedDownloadsIndex(scanned)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "refreshDeviceDownloads failed safely", e)
            } finally {
                _isScanningDownloads.value = false
            }
        }
    }

    fun previewDeviceDownload(entry: DeviceDownloadEntry) {
        if (_isLoadingPhoneFilePreview.value) return
        viewModelScope.launch {
            _isLoadingPhoneFilePreview.value = true
            _phoneFilePreviewTitle.value = entry.displayName
            _phoneFilePreviewContent.value = null
            val targetUri = if (entry.cachedBridgeFileName.isNotBlank()) {
                "bridge:${entry.cachedBridgeFileName}"
            } else {
                entry.uri
            }
            val result = withContext(Dispatchers.IO) {
                toolExecutor.execute(
                    toolName = "read_phone_file",
                    args = JSONObject()
                        .put("content_uri", targetUri)
                        .put("max_bytes", 32768),
                    source = "Dashboard Downloads Preview"
                )
            }
            val formatted = runCatching {
                val obj = JSONObject(result.text)
                if (obj.has("content")) {
                    val effectiveSize = obj.optLong("size_bytes", entry.sizeBytes)
                    val effectiveMime = obj.optString("mime_type", entry.mimeType).ifBlank { entry.mimeType }
                    val header = buildString {
                        appendLine("Source: ${entry.source.label} • Path: ${entry.relativePath}")
                        append("Type: $effectiveMime • Size: $effectiveSize bytes")
                        if (obj.optBoolean("truncated", false)) append(" (preview truncated)")
                    }
                    "$header\n────────────────────────────────\n${obj.optString("content")}"
                } else {
                    result.text
                }
            }.getOrDefault(result.text)
            _phoneFilePreviewContent.value = formatted
            _isLoadingPhoneFilePreview.value = false
        }
    }

    fun previewPhoneFile(file: MountedPhoneFile) {
        previewDeviceDownload(
            DeviceDownloadEntry(
                id = file.uri,
                uri = file.uri,
                displayName = file.displayName,
                relativePath = file.relativePath.ifBlank { "Downloads Vault" },
                mimeType = DownloadsBridgeHelper.resolveMimeType(file.displayName, file.mimeType),
                sizeBytes = file.sizeBytes,
                lastModifiedMs = file.lastModifiedMs.takeIf { it > 0L } ?: file.addedAtMs,
                cachedBridgeFileName = file.cachedBridgeFileName,
                canRemove = true
            )
        )
    }

    fun closePhoneFilePreview() {
        _phoneFilePreviewTitle.value = null
        _phoneFilePreviewContent.value = null
        _isLoadingPhoneFilePreview.value = false
    }

    /**
     * Automatically restores any already-granted Android SAF folder or file URI permissions
     * AND indexes durably cached Downloads Vault files so Claude and the UI never lose files across launches.
     */
    private suspend fun syncPersistedSafPermissions() {
        val persisted = runCatching {
            appContext.contentResolver.persistedUriPermissions.filter { it.isReadPermission }
        }.getOrDefault(emptyList())

        val restoredFolders = mutableListOf<MountedPhoneFolder>()
        val restoredFiles = mutableListOf<MountedPhoneFile>()
        for (perm in persisted) {
            val uri = perm.uri
            val uriStr = uri.toString()
            val isTree = runCatching { DocumentsContract.isTreeUri(uri) }.getOrDefault(false)
            if (isTree) {
                val rawDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
                val displayName = rawDocId.substringAfter(':', rawDocId)
                    .trim('/')
                    .ifBlank { "Downloads Folder" }
                restoredFolders.add(MountedPhoneFolder(uri = uriStr, displayName = displayName))
            } else {
                var displayName = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Shared File" } ?: "Shared File"
                var sizeBytes = 0L
                val mime = appContext.contentResolver.getType(uri).orEmpty()
                runCatching {
                    appContext.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0 && !c.isNull(nameIdx)) displayName = c.getString(nameIdx)
                            if (sizeIdx >= 0 && !c.isNull(sizeIdx)) sizeBytes = c.getLong(sizeIdx)
                        }
                    }
                }
                val existingLocal = DownloadsBridgeHelper.resolveBridgeFileSafe(appContext, displayName)
                    ?: DownloadsBridgeHelper.importSharedUriToBridge(appContext, uri, displayName)
                restoredFiles.add(
                    MountedPhoneFile(
                        uri = uriStr,
                        displayName = displayName,
                        mimeType = mime,
                        sizeBytes = existingLocal?.length() ?: sizeBytes,
                        cachedBridgeFileName = existingLocal?.name.orEmpty()
                    )
                )
            }
        }

        // Also surface any files cached in downloads_bridge/ (e.g. from Share -> Remote MCP)
        val bridgeFiles = DownloadsBridgeHelper.listBridgeFiles(appContext)
        settingsRepo.saveConfig { cfg ->
            val existingFolderUris = cfg.mountedPhoneFolders.map { it.uri }.toSet()
            val existingFileUris = cfg.mountedPhoneFiles.map { it.uri }.toSet()
            val existingCachedNames = cfg.mountedPhoneFiles
                .mapNotNull { it.cachedBridgeFileName.ifBlank { null } }
                .toMutableSet()

            val newFolders = restoredFolders.filterNot { it.uri in existingFolderUris }
            val newSafFiles = restoredFiles.filterNot { it.uri in existingFileUris }
            newSafFiles.forEach { f ->
                if (f.cachedBridgeFileName.isNotBlank()) existingCachedNames.add(f.cachedBridgeFileName)
            }

            val newBridgeEntries = bridgeFiles
                .filterNot { it.name in existingCachedNames || "bridge:${it.name}" in existingFileUris }
                .map { f ->
                    MountedPhoneFile(
                        uri = "bridge:${f.name}",
                        displayName = f.name,
                        mimeType = "",
                        sizeBytes = f.length(),
                        addedAtMs = f.lastModified(),
                        cachedBridgeFileName = f.name
                    )
                }

            if (newFolders.isEmpty() && newSafFiles.isEmpty() && newBridgeEntries.isEmpty()) {
                cfg
            } else {
                cfg.copy(
                    mountedPhoneFolders = cfg.mountedPhoneFolders + newFolders,
                    mountedPhoneFiles = cfg.mountedPhoneFiles + newSafFiles + newBridgeEntries
                )
            }
        }
    }

    /**
     * Imports files/APKs shared from Downloads, Chrome, or Files via Android's Share Sheet
     * ("Share -> Remote MCP") so Claude can automatically search, read, and inspect them,
     * and surfaces them directly inside the 3D Downloads Vault file list.
     */
    fun importSharedFilesForClaude(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val importedFiles = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    DownloadsBridgeHelper.importSharedUriToBridge(appContext, uri)
                }
            }
            if (importedFiles.isNotEmpty()) {
                val entries = importedFiles.map { f ->
                    MountedPhoneFile(
                        uri = "bridge:${f.name}",
                        displayName = f.name,
                        mimeType = DownloadsBridgeHelper.resolveMimeType(f.name, ""),
                        sizeBytes = f.length(),
                        addedAtMs = f.lastModified(),
                        cachedBridgeFileName = f.name,
                        lastModifiedMs = f.lastModified(),
                        relativePath = "Downloads Vault"
                    )
                }
                settingsRepo.saveConfig { cfg ->
                    val incomingNames = entries.map { it.cachedBridgeFileName }.toSet()
                    val kept = cfg.mountedPhoneFiles.filterNot {
                        it.cachedBridgeFileName in incomingNames || it.uri in entries.map { e -> e.uri }.toSet()
                    }
                    cfg.copy(mountedPhoneFiles = kept + entries)
                }
                refreshDeviceDownloads()
                _phoneSearchResult.value =
                    "Held ${entries.size} shared file(s) in Downloads Vault for Claude: ${entries.joinToString(", ") { it.displayName }}"
            }
        }
    }

    fun runQuickPhoneSearch(query: String, searchInsideApks: Boolean) {
        if (_isPhoneSearching.value) return
        viewModelScope.launch {
            _isPhoneSearching.value = true
            val res = withContext(Dispatchers.IO) {
                toolExecutor.execute(
                    toolName = "search_phone",
                    args = JSONObject()
                        .put("query", query)
                        .put("search_inside_apks", searchInsideApks)
                        .put("max_results_per_scope", 15),
                    source = "Dashboard Phone Search"
                )
            }
            _phoneSearchResult.value = res.text
            _isPhoneSearching.value = false
        }
    }

    fun clearPhoneSearchResult() {
        _phoneSearchResult.value = null
    }

    fun updateDownloadsRenderer3D(updated: DownloadsRenderer3DConfig) {
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(downloadsRenderer3D = updated)
            }
        }
    }

    fun resetDownloadsRenderer3D() {
        updateDownloadsRenderer3D(DownloadsRenderer3DConfig())
    }

    fun updateMacroLatencyThresholds(
        enabled: Boolean,
        warningMs: Long,
        criticalMs: Long,
        audioEnabled: Boolean = config.value.macroLatencyAudioAlertEnabled,
        vibrationEnabled: Boolean = config.value.macroLatencyVibrationAlertEnabled
    ) {
        val (safeWarn, safeCrit) = MacroLatencyThresholdDefaults.normalize(warningMs, criticalMs)
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(
                    macroLatencyWarningEnabled = enabled,
                    macroLatencyWarningMs = safeWarn,
                    macroLatencyCriticalMs = safeCrit,
                    macroLatencyAudioAlertEnabled = audioEnabled,
                    macroLatencyVibrationAlertEnabled = vibrationEnabled
                )
            }
        }
    }

    fun resetMacroLatencyThresholds() {
        updateMacroLatencyThresholds(
            enabled = true,
            warningMs = MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
            criticalMs = MacroLatencyThresholdDefaults.DEFAULT_CRITICAL_MS,
            audioEnabled = true,
            vibrationEnabled = true
        )
    }

    fun updateAutoTurboSettings(enabled: Boolean, thresholdMs: Long) {
        val safeThreshold = TunnelAutoTurboDefaults.normalize(thresholdMs)
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(
                    autoTurboOnHighWsPing = enabled,
                    wsPingWarningThresholdMs = safeThreshold
                )
            }
        }
    }

    fun updateAutoReconnectOnWsDrop(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(autoReconnectOnWsDrop = enabled)
            }
        }
    }

    fun updateMacroLatencyRetrySettings(enabled: Boolean, maxRetries: Int) {
        val safeRetries = MacroRetryDefaults.normalizeRetries(maxRetries)
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(
                    autoRetryFailedMacrosOnLatencySpike = enabled,
                    macroMaxLatencyRetries = safeRetries
                )
            }
        }
    }

    fun updateMacroRetryPolicy(policy: MacroRetryPolicyConfig) {
        val safeRetries = MacroRetryDefaults.normalizeRetries(policy.maxRetries)
        val safeBase = MacroRetryDefaults.normalizeBackoffMs(policy.initialBackoffMs)
        val safeCap = MacroRetryDefaults.normalizeMaxBackoffMs(policy.maxBackoffMs, safeBase)
        val safeMult = MacroRetryDefaults.normalizeMultiplier(policy.multiplier)
        val safeJitter = MacroRetryDefaults.normalizeJitterPercent(policy.jitterPercent)
        val safeCustom = MacroRetryDefaults.normalizeCustomIntervals(
            policy.customIntervalsMs,
            safeRetries,
            safeBase
        )
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(
                    autoRetryFailedMacrosOnLatencySpike = policy.enabled,
                    macroMaxLatencyRetries = safeRetries,
                    macroBackoffStrategy = policy.strategy,
                    macroInitialBackoffMs = safeBase,
                    macroBackoffMultiplier = safeMult,
                    macroMaxBackoffMs = safeCap,
                    macroBackoffJitterPercent = safeJitter,
                    macroCustomBackoffIntervalsMs = safeCustom
                )
            }
        }
    }

    fun resetMacroRetryPolicy() {
        updateMacroRetryPolicy(MacroRetryPolicyConfig())
    }

    // ==================== WHOLE-PHONE TERMUX & MOUNTED SHELL BRIDGE ====================

    fun toggleTermuxBridgeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                cfg.copy(termuxBridge = cfg.termuxBridge.copy(enabled = enabled))
            }
            if (enabled) {
                checkTermuxBridgeStatus()
            } else {
                AppStateRegistry.updateTermuxBridgeStatus {
                    it.copy(
                        linkState = TermuxLinkState.STANDBY,
                        statusMessage = "Termux Whole-Phone Bridge disabled. Built-in /downloads & /phone shell remains available."
                    )
                }
            }
        }
    }

    fun toggleTermuxAutoMonitor(enabled: Boolean) {
        AppStateRegistry.updateTermuxBridgeStatus {
            it.copy(autoMonitorEnabled = enabled)
        }
        if (enabled) {
            checkTermuxBridgeStatus()
        }
    }

    fun refreshTermuxBridgeOnResume() {
        val installed = TermuxBridgeClient.isTermuxInstalled(appContext)
        AppStateRegistry.updateTermuxBridgeStatus { it.copy(isTermuxInstalled = installed) }
        val status = AppStateRegistry.termuxBridgeStatus.value
        if (status.autoMonitorEnabled && config.value.termuxBridge.enabled) {
            checkTermuxBridgeStatus()
        }
    }

    fun autoResumeImportantFunctionsIfNeeded() {
        val cfg = config.value
        if (!ServerPersistenceHelper.wasExplicitlyStoppedByUser(appContext)) {
            if ((cfg.autoStartTunnelOnLaunch || cfg.continuousServerEnabled || cfg.continuousAccessibilityEnabled) &&
                !runtimeStats.value.isRunning
            ) {
                McpServerService.start(appContext)
                if (cfg.autoStartTunnelOnLaunch && cfg.isManagedOnDeviceTunnel()) {
                    val st = runtimeStats.value
                    val liveHttps = st.liveTunnelUrl.trim().startsWith("https://")
                    if (st.tunnelStatus != TunnelStatus.CONNECTED || !liveHttps) {
                        McpServerService.startTunnel(appContext)
                    }
                }
            }
        }
        if (cfg.autoCheckUpdatesOnLaunch && continuousUpdateJob?.isActive != true) {
            setContinuousUpdateChecking(true)
        }
        val lastPortCheckMs = AppStateRegistry.monitoredPortsSummary.value.lastCheckedAtMs ?: 0L
        if (System.currentTimeMillis() - lastPortCheckMs >= 5_000L) {
            viewModelScope.launch(Dispatchers.IO) {
                refreshMonitoredPortsSummaryNow()
            }
        }
    }

    private suspend fun refreshMonitoredPortsSummaryNow() {
        runCatching {
            val ports = LocalPortMonitor.loadPorts(appContext)
            val intervalMs = LocalPortMonitor.loadMonitorIntervalMs(appContext)
            if (ports.isEmpty()) {
                AppStateRegistry.updateMonitoredPortsSummary(
                    MonitoredPortsLiveSummary(
                        totalPorts = 0,
                        onlinePorts = 0,
                        offlinePorts = 0,
                        pausedPorts = 0,
                        intervalMs = intervalMs,
                        lastCheckedAtMs = System.currentTimeMillis()
                    )
                )
                return
            }
            val results = LocalPortMonitor.probeAll(ports, connectTimeoutMs = 700, readTimeoutMs = 900)
            LocalPortMonitor.recordProbeStats(appContext, results)
            results.filter { it.state != PortProbeState.OFFLINE }.forEach { online ->
                LocalPortMonitor.markPortOnline(appContext, online.entry.port)
            }
            val failureStates = LocalPortMonitor.loadFailureStates(appContext)
            val onlineCount = results.count { it.state != PortProbeState.OFFLINE }
            val pausedCount = ports.count { failureStates[it.port]?.isPaused == true }
            val offlineCount = (ports.size - onlineCount).coerceAtLeast(0)
            AppStateRegistry.updateMonitoredPortsSummary(
                MonitoredPortsLiveSummary(
                    totalPorts = ports.size,
                    onlinePorts = onlineCount,
                    offlinePorts = offlineCount,
                    pausedPorts = pausedCount,
                    intervalMs = intervalMs,
                    lastCheckedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun refreshShizukuStatus() {
        ShizukuAdbBridge.refreshStatus(appContext, autoBindIfAuthorized = true)
    }

    fun testShizukuRebind() {
        val msg = ShizukuAdbBridge.testRebind(appContext)
        ShizukuAdbBridge.recordActionOutput(msg)
    }

    fun requestShizukuPermission() {
        val msg = ShizukuAdbBridge.requestPermission(appContext)
        ShizukuAdbBridge.recordActionOutput(msg)
    }

    fun openShizukuManager() {
        val opened = ShizukuAdbBridge.openShizukuManager(appContext)
        if (!opened) {
            ShizukuAdbBridge.recordActionOutput("Unable to open Shizuku. Install Shizuku from Play Store or GitHub first.")
        }
    }

    fun boostPermissionsWithShizuku() {
        if (config.value.readOnlyMode) {
            ShizukuAdbBridge.recordActionOutput("Blocked: Disable Read-Only Mode first to apply ADB-level permission boost.")
            return
        }
        viewModelScope.launch {
            ShizukuAdbBridge.boostRemoteMcpWithShizuku(appContext)
            refreshReadiness()
        }
    }

    fun runShizukuQuickInspect(target: String) {
        viewModelScope.launch {
            ShizukuAdbBridge.setBusy(true)
            val result = if (target == "apps") {
                ShizukuAdbBridge.listPackages(filter = "third_party")
            } else {
                ShizukuAdbBridge.inspectSystem(target = target)
            }
            val header = "[ADB $target • exit=${result.exitCode} • ${result.durationMs}ms]"
            ShizukuAdbBridge.recordActionOutput("$header\n${result.formattedOutput().take(4000)}")
        }
    }

    fun runShizukuAdbShell(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        if (config.value.readOnlyMode) {
            ShizukuAdbBridge.recordActionOutput("Blocked: Disable Read-Only Mode to execute custom ADB shell commands.")
            return
        }
        viewModelScope.launch {
            ShizukuAdbBridge.setBusy(true)
            val result = ShizukuAdbBridge.execValidatedShell(trimmed)
            val header = "$ $trimmed\n[exit=${result.exitCode} • ${result.durationMs}ms]"
            ShizukuAdbBridge.recordActionOutput("$header\n${result.formattedOutput().take(4000)}")
        }
    }

    fun clearShizukuOutput() {
        ShizukuAdbBridge.clearLastActionOutput()
    }

    fun openGestureMacroRecorder() {
        if (RemoteControlAccessibilityService.instance != null) {
            scanLiveAccessibilityNodes()
        }
        _showGestureMacroRecorder.value = true
    }

    fun closeGestureMacroRecorder() {
        _showGestureMacroRecorder.value = false
    }

    fun saveGestureMacro(
        name: String,
        description: String,
        targetPackage: String,
        tags: List<String> = emptyList(),
        voiceTriggerPhrase: String = "",
        steps: List<GestureMacroStep>,
        repeatCount: Int,
        speedMultiplier: Float
    ) {
        persistNewGestureMacro(
            name = name,
            description = description,
            targetPackage = targetPackage,
            tags = tags,
            voiceTriggerPhrase = voiceTriggerPhrase,
            steps = steps,
            repeatCount = repeatCount,
            speedMultiplier = speedMultiplier
        )
    }

    fun saveAndReplayGestureMacro(
        name: String,
        description: String,
        targetPackage: String,
        tags: List<String> = emptyList(),
        voiceTriggerPhrase: String = "",
        steps: List<GestureMacroStep>,
        repeatCount: Int,
        speedMultiplier: Float
    ) {
        val saved = persistNewGestureMacro(
            name = name,
            description = description,
            targetPackage = targetPackage,
            tags = tags,
            voiceTriggerPhrase = voiceTriggerPhrase,
            steps = steps,
            repeatCount = repeatCount,
            speedMultiplier = speedMultiplier
        ) ?: return
        playGestureMacro(saved)
    }

    private fun persistNewGestureMacro(
        name: String,
        description: String,
        targetPackage: String,
        tags: List<String>,
        voiceTriggerPhrase: String,
        steps: List<GestureMacroStep>,
        repeatCount: Int,
        speedMultiplier: Float
    ): GestureMacro? {
        val cleanName = name.trim().take(80)
        val boundedSteps = steps.take(GestureMacroCodec.MAX_STEPS)
        if (cleanName.isEmpty() || boundedSteps.isEmpty()) return null

        val now = System.currentTimeMillis()
        val macro = GestureMacro(
            id = GestureMacroCodec.sanitizeMacroId(null),
            name = cleanName,
            description = description.trim().take(300),
            targetPackage = targetPackage.trim().take(120),
            tags = GestureMacroCodec.sanitizeTags(tags),
            voiceTriggerPhrase = GestureMacroCodec.sanitizeVoicePhrase(voiceTriggerPhrase),
            steps = boundedSteps,
            repeatCount = repeatCount.coerceIn(1, 10),
            speedMultiplier = speedMultiplier.coerceIn(0.25f, 3.0f),
            syncedToCloud = false,
            createdAtMs = now,
            updatedAtMs = now
        )
        val updated = AppStateRegistry.upsertGestureMacro(macro)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsRepo.saveGestureMacros(updated)
            }
            val repo = cloudRepository
            val uid = currentUserId?.takeIf { it.isNotBlank() }
            if (repo != null && uid != null) {
                repo.upsertGestureMacro(uid, macro)
                    .onSuccess {
                        val synced = AppStateRegistry.upsertGestureMacro(macro.copy(syncedToCloud = true))
                        withContext(Dispatchers.IO) {
                            settingsRepo.saveGestureMacros(synced)
                        }
                    }
                    .onFailure { err ->
                        _cloudSyncError.value = err.localizedMessage ?: "Saved locally; cloud sync failed."
                    }
            }
        }
        return macro
    }

    fun openGestureTimelineEditor(macro: GestureMacro) {
        _editingTimelineMacro.value = macro
    }

    fun closeGestureTimelineEditor() {
        _editingTimelineMacro.value = null
    }

    fun updateGestureMacro(updatedMacro: GestureMacro) {
        val cleanName = updatedMacro.name.trim().take(80)
        val boundedSteps = updatedMacro.steps.take(GestureMacroCodec.MAX_STEPS)
        if (cleanName.isEmpty() || boundedSteps.isEmpty()) return

        val normalized = updatedMacro.copy(
            name = cleanName,
            description = updatedMacro.description.trim().take(300),
            targetPackage = updatedMacro.targetPackage.trim().take(120),
            tags = GestureMacroCodec.sanitizeTags(updatedMacro.tags),
            voiceTriggerPhrase = GestureMacroCodec.sanitizeVoicePhrase(updatedMacro.voiceTriggerPhrase),
            steps = boundedSteps.mapIndexed { idx, step -> step.copy(index = idx + 1) },
            repeatCount = updatedMacro.repeatCount.coerceIn(1, 10),
            speedMultiplier = updatedMacro.speedMultiplier.coerceIn(0.25f, 3.0f),
            updatedAtMs = System.currentTimeMillis()
        )
        _editingTimelineMacro.value = null

        val updatedList = AppStateRegistry.upsertGestureMacro(normalized)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsRepo.saveGestureMacros(updatedList)
            }
            val repo = cloudRepository
            val uid = currentUserId?.takeIf { it.isNotBlank() }
            if (repo != null && uid != null) {
                repo.upsertGestureMacro(uid, normalized)
                    .onSuccess {
                        val synced = AppStateRegistry.upsertGestureMacro(normalized.copy(syncedToCloud = true))
                        withContext(Dispatchers.IO) {
                            settingsRepo.saveGestureMacros(synced)
                        }
                    }
                    .onFailure { err ->
                        _cloudSyncError.value = err.localizedMessage ?: "Timeline saved locally; cloud sync failed."
                    }
            }
        }
    }

    fun openGestureMacroExport(macros: List<GestureMacro>) {
        if (macros.isEmpty()) return
        _exportingGestureMacros.value = macros
    }

    fun closeGestureMacroExport() {
        _exportingGestureMacros.value = null
    }

    fun dismissMacroTransferFeedback() {
        _macroTransferFeedback.value = null
    }

    fun notifyGestureJsonCopied(count: Int) {
        _macroTransferFeedback.value = "Copied $count touch macro${if (count == 1) "" else "s"} as JSON to clipboard."
        _exportingGestureMacros.value = null
    }

    fun shareGestureMacrosAsJsonFile(macros: List<GestureMacro>, chooserTitle: String) {
        if (macros.isEmpty()) return
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                GestureMacroJsonExporter.prepareShareableExportFile(appContext, macros)
            }
            prepared.onSuccess { exportFile ->
                GestureMacroJsonExporter.launchShareSheet(appContext, exportFile, chooserTitle)
                    .onSuccess {
                        _exportingGestureMacros.value = null
                        _macroTransferFeedback.value =
                            "Ready to share ${exportFile.fileName} (${exportFile.macroCount} macro${if (exportFile.macroCount == 1) "" else "s"})."
                    }
                    .onFailure { err ->
                        _macroTransferFeedback.value = err.localizedMessage ?: "Unable to open Android share sheet."
                    }
            }.onFailure { err ->
                _macroTransferFeedback.value = err.localizedMessage ?: "Failed to create shareable JSON file."
            }
        }
    }

    fun saveGestureMacrosToSafUri(uri: Uri, macros: List<GestureMacro>) {
        if (macros.isEmpty()) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                GestureMacroJsonExporter.writeJsonToSafUri(appContext, uri, macros)
            }
            result.onSuccess { count ->
                _exportingGestureMacros.value = null
                _macroTransferFeedback.value = "Saved $count touch macro${if (count == 1) "" else "s"} to JSON backup file."
            }.onFailure { err ->
                _macroTransferFeedback.value = err.localizedMessage ?: "Failed to save JSON backup file."
            }
        }
    }

    fun importGestureMacrosFromSafUri(uri: Uri) {
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                GestureMacroJsonExporter.readMacrosFromSafUri(appContext, uri)
            }
            parsed.onSuccess { importedList ->
                val existingIds = AppStateRegistry.gestureMacros.value.map { it.id }.toMutableSet()
                var latestList = AppStateRegistry.gestureMacros.value
                val savedMacros = mutableListOf<GestureMacro>()
                importedList.forEach { rawMacro ->
                    val uniqueId = if (rawMacro.id in existingIds) {
                        GestureMacroCodec.sanitizeMacroId(null)
                    } else {
                        rawMacro.id
                    }
                    existingIds.add(uniqueId)
                    val normalized = rawMacro.copy(
                        id = uniqueId,
                        tags = GestureMacroCodec.sanitizeTags(rawMacro.tags),
                        steps = GestureMacroTimelineOps.reindex(rawMacro.steps),
                        syncedToCloud = false,
                        updatedAtMs = System.currentTimeMillis()
                    )
                    latestList = AppStateRegistry.upsertGestureMacro(normalized)
                    savedMacros.add(normalized)
                }
                withContext(Dispatchers.IO) {
                    settingsRepo.saveGestureMacros(latestList)
                }
                _macroTransferFeedback.value =
                    "Imported ${savedMacros.size} touch macro${if (savedMacros.size == 1) "" else "s"} from JSON."

                val repo = cloudRepository
                val uid = currentUserId?.takeIf { it.isNotBlank() }
                if (repo != null && uid != null) {
                    savedMacros.forEach { macro ->
                        repo.upsertGestureMacro(uid, macro).onSuccess {
                            val synced = AppStateRegistry.upsertGestureMacro(macro.copy(syncedToCloud = true))
                            withContext(Dispatchers.IO) {
                                settingsRepo.saveGestureMacros(synced)
                            }
                        }
                    }
                }
            }.onFailure { err ->
                _macroTransferFeedback.value = err.localizedMessage ?: "Unable to import gesture macros JSON."
            }
        }
    }

    fun deleteGestureMacro(macro: GestureMacro) {
        val updated = AppStateRegistry.removeGestureMacro(macro.id)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsRepo.saveGestureMacros(updated)
            }
            val repo = cloudRepository
            val uid = currentUserId?.takeIf { it.isNotBlank() }
            if (repo != null && uid != null) {
                repo.deleteGestureMacro(uid, macro.id).onFailure { err ->
                    _cloudSyncError.value = err.localizedMessage
                }
            }
        }
    }

    fun playGestureMacro(macro: GestureMacro, repeatOverride: Int? = null) {
        if (config.value.readOnlyMode) {
            AppStateRegistry.updateGestureMacroPlayback {
                GestureMacroPlaybackState(
                    isPlaying = false,
                    activeMacroId = macro.id,
                    activeMacroName = macro.name,
                    statusMessage = "Blocked: Disable Read-Only Mode to replay live touch gesture macros.",
                    lastSuccess = false
                )
            }
            voiceMacroRecognizer.onMacroPlaybackFinished()
            return
        }
        viewModelScope.launch {
            try {
                GestureMacroPlayer.play(
                    context = appContext,
                    macro = macro,
                    repeatOverride = repeatOverride,
                    launchTargetApp = macro.targetPackage.isNotBlank()
                )
            } finally {
                voiceMacroRecognizer.onMacroPlaybackFinished()
            }
        }
    }

    fun hasMicrophonePermission(): Boolean = voiceMacroRecognizer.checkMicPermission()

    fun refreshVoiceRecognitionCapabilities() {
        voiceMacroRecognizer.refreshCapabilities()
        agentSpeechEngine.refreshCapabilities()
    }

    fun startVoiceMacroListening() {
        if (agentSpeechEngine.state.value.isListening) {
            agentSpeechEngine.stopListening()
        }
        voiceMacroRecognizer.startListening()
    }

    fun stopVoiceMacroListening() {
        voiceMacroRecognizer.stopListening()
    }

    fun onRecordAudioPermissionResult(granted: Boolean) {
        voiceMacroRecognizer.onPermissionResult(granted)
        if (granted) {
            agentSpeechEngine.refreshCapabilities()
        }
    }

    fun startAgentVoiceListening() {
        if (voiceMacroRecognizer.state.value.isActivelyListening) {
            voiceMacroRecognizer.stopListening()
        }
        agentSpeechEngine.startListening()
    }

    fun stopAgentVoiceListening() {
        agentSpeechEngine.stopListening()
    }

    fun onAgentMicPermissionResult(granted: Boolean) {
        agentSpeechEngine.onPermissionResult(granted)
        if (granted) {
            voiceMacroRecognizer.refreshCapabilities()
        }
    }

    fun toggleAgentVoiceAutoExecute(enabled: Boolean) {
        agentSpeechEngine.setAutoExecuteOnFinal(enabled)
    }

    fun dismissAgentParsedIntent() {
        agentSpeechEngine.clearLiveIntent()
    }

    fun dispatchParsedSpeechIntent(intent: ParsedSpeechIntent) {
        if (_isAgentBusy.value) return
        if (agentSpeechEngine.state.value.isListening) {
            agentSpeechEngine.stopListening()
        }
        agentSpeechEngine.clearLiveIntent()
        val promptToRun = intent.suggestedPrompt.ifBlank { intent.rawTranscript }.trim()
        if (promptToRun.isNotEmpty()) {
            sendAgentMessage(promptToRun)
        }
    }

    private fun refineAndMaybeExecuteAgentSpeechIntent(
        transcript: String,
        previewIntent: ParsedSpeechIntent?
    ) {
        agentSpeechEngine.setRefiningWithGemini(true)
        viewModelScope.launch {
            try {
                val macroNames = AppStateRegistry.gestureMacros.value.map { it.name }
                val refined = aiOrchestrator.parseSpeechIntent(
                    transcript = transcript,
                    fastPreview = previewIntent,
                    savedMacroNames = macroNames
                )
                agentSpeechEngine.applyRefinedIntent(refined.intent, refined.geminiError)
                if (agentSpeechEngine.state.value.autoExecuteOnFinal &&
                    !_isAgentBusy.value &&
                    refined.intent.confidence >= 0.55f
                ) {
                    dispatchParsedSpeechIntent(refined.intent)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected error refining speech intent", e)
                previewIntent?.let { agentSpeechEngine.applyRefinedIntent(it, e.localizedMessage) }
                    ?: agentSpeechEngine.setRefiningWithGemini(false)
            }
        }
    }

    fun setVoiceContinuousHandsFree(enabled: Boolean) {
        voiceMacroRecognizer.setContinuousHandsFree(enabled)
    }

    fun setVoiceConfirmationEnabled(enabled: Boolean) {
        voiceMacroRecognizer.setVoiceConfirmationEnabled(enabled)
    }

    fun clearVoiceCommandHistory() {
        voiceMacroRecognizer.clearRecentCommands()
    }

    fun stopGestureMacroPlayback() {
        GestureMacroPlayer.requestStop()
    }

    fun clearGestureMacroRunHistory() {
        AppStateRegistry.clearGestureMacroRunHistory()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsRepo.saveGestureMacroRunHistory(emptyList())
            }
        }
    }

    fun runGestureMacroWithAgent(macro: GestureMacro) {
        selectDestination(AppDestination.AGENT)
        val appNote = if (macro.targetPackage.isNotBlank()) {
            " (launch_target_app=true)"
        } else {
            ""
        }
        sendAgentMessage("Run my saved touch gesture macro \"${macro.name}\" using play_gesture_macro$appNote.")
    }

    fun checkTermuxBridgeStatus() {
        if (AppStateRegistry.termuxBridgeStatus.value.isChecking) return
        viewModelScope.launch {
            AppStateRegistry.updateTermuxBridgeStatus {
                it.copy(isChecking = true, linkState = TermuxLinkState.PROBING)
            }
            TermuxBridgeClient.checkHealth(appContext, config.value.termuxBridge)
        }
    }

    fun openTermuxApp() {
        val opened = TermuxBridgeClient.openTermuxApp(appContext)
        if (!opened) {
            AppStateRegistry.updateTermuxBridgeStatus {
                it.copy(
                    isTermuxInstalled = false,
                    statusMessage = "Termux app is not installed yet. Install Termux from F-Droid or GitHub Releases, then paste the 1-tap setup command."
                )
            }
        }
    }

    fun regenerateTermuxBridgeToken() {
        viewModelScope.launch {
            settingsRepo.regenerateTermuxBridgeToken()
            AppStateRegistry.updateTermuxBridgeStatus {
                it.copy(
                    isConnected = false,
                    linkState = TermuxLinkState.AUTH_ERROR,
                    statusMessage = "Rotated bridge bearer key. Tap 'Copy Setup' and re-run it in Termux to reconnect."
                )
            }
        }
    }

    fun runDashboardShellCommand(rawCommand: String) {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty() || AppStateRegistry.termuxBridgeStatus.value.isRunningCommand) return
        viewModelScope.launch {
            AppStateRegistry.updateTermuxBridgeStatus { it.copy(isRunningCommand = true) }
            val cfg = config.value
            val useVirtualLocalShell = cmd.contains("/downloads") || cmd.startsWith("ls /phone") || !cfg.termuxBridge.enabled
            val result = withContext(Dispatchers.IO) {
                if (useVirtualLocalShell) {
                    toolExecutor.execute(
                        toolName = "run_shell",
                        args = JSONObject()
                            .put("command", cmd)
                            .put("target", "workspace"),
                        source = "Dashboard Shell"
                    )
                } else {
                    toolExecutor.execute(
                        toolName = "run_termux_shell",
                        args = JSONObject().put("command", cmd),
                        source = "Dashboard Termux Bridge"
                    )
                }
            }
            var parsedTarget = if (useVirtualLocalShell) "workspace+/downloads" else "termux_whole_phone"
            var parsedExit = if (result.success) 0 else 1
            var parsedDuration = 0L
            val blockOutput = runCatching {
                val obj = JSONObject(result.text)
                parsedTarget = obj.optString("target", parsedTarget)
                parsedExit = obj.optInt("exit_code", parsedExit)
                parsedDuration = obj.optLong("duration_ms", 0L)
                val stdout = obj.optString("stdout", "")
                val stderr = obj.optString("stderr", "")
                buildString {
                    appendLine("$ $cmd")
                    val durTag = if (parsedDuration > 0L) " • ${parsedDuration}ms" else ""
                    appendLine("[$parsedTarget • exit=$parsedExit$durTag]")
                    if (stdout.isNotBlank()) appendLine(stdout.trimEnd())
                    if (stderr.isNotBlank()) appendLine("STDERR: ${stderr.trimEnd()}")
                }.trimEnd()
            }.getOrDefault("$ $cmd\n${result.text}")

            val updatedHistory = AppStateRegistry.recordTermuxCommandHistory(
                TermuxCommandHistoryItem(
                    command = cmd,
                    target = parsedTarget,
                    exitCode = parsedExit,
                    success = result.success && parsedExit == 0,
                    durationMs = parsedDuration,
                    outputPreview = blockOutput.lines().drop(2).joinToString("\n").take(240)
                )
            )
            withContext(Dispatchers.IO) {
                settingsRepo.saveTermuxCommandHistory(updatedHistory)
            }

            AppStateRegistry.updateTermuxBridgeStatus { current ->
                val combined = if (current.lastCommandOutput.isNullOrBlank()) {
                    blockOutput
                } else {
                    "${current.lastCommandOutput.trimEnd()}\n\n$blockOutput"
                }
                val bounded = if (combined.length > 12_000) {
                    "…(truncated older output)\n" + combined.takeLast(11_500)
                } else {
                    combined
                }
                current.copy(
                    isRunningCommand = false,
                    isConnected = if (!useVirtualLocalShell && result.success) true else current.isConnected,
                    lastCommandOutput = bounded
                )
            }
        }
    }

    fun clearTermuxCommandOutput() {
        AppStateRegistry.updateTermuxBridgeStatus { it.copy(lastCommandOutput = null) }
    }

    fun clearTermuxPacketLogs() {
        AppStateRegistry.clearTermuxPackets()
    }

    fun removeTermuxHistoryItem(id: String) {
        val next = AppStateRegistry.removeTermuxCommandHistoryItem(id)
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepo.saveTermuxCommandHistory(next)
        }
    }

    fun clearTermuxCommandHistory() {
        AppStateRegistry.clearTermuxCommandHistory()
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepo.saveTermuxCommandHistory(emptyList())
        }
    }

    fun toggleServer() {
        if (runtimeStats.value.isRunning) {
            McpServerService.stop(appContext)
        } else {
            McpServerService.start(appContext)
        }
    }

    fun updateContinuousServer(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(continuousServerEnabled = enabled) }
            if (enabled) {
                ServerPersistenceHelper.markExplicitUserStop(appContext, false)
                if (!runtimeStats.value.isRunning) {
                    McpServerService.start(appContext)
                } else {
                    McpServerService.syncContinuousMode(appContext)
                }
            } else {
                if (!config.value.continuousAccessibilityEnabled) {
                    ServerPersistenceHelper.cancelWatchdog(appContext)
                }
                if (runtimeStats.value.isRunning) {
                    McpServerService.syncContinuousMode(appContext)
                }
            }
        }
    }

    fun updateStartOnBoot(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(startOnBootEnabled = enabled) }
        }
    }

    fun updateContinuousAccessibility(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(continuousAccessibilityEnabled = enabled) }
            if (enabled) {
                ServerPersistenceHelper.markExplicitUserStop(appContext, false)
                if (!runtimeStats.value.isRunning) {
                    McpServerService.start(appContext)
                } else {
                    McpServerService.syncContinuousMode(appContext)
                }
                refreshReadiness()
                val a11yOk = RemoteControlAccessibilityService.instance != null ||
                    ServerPersistenceHelper.isAccessibilityEnabledInSystem(appContext)
                if (a11yOk) {
                    ServerPersistenceHelper.clearAccessibilityRecoveryNotification(appContext)
                }
            } else {
                ServerPersistenceHelper.clearAccessibilityRecoveryNotification(appContext)
                if (!config.value.continuousServerEnabled) {
                    ServerPersistenceHelper.cancelWatchdog(appContext)
                }
                if (runtimeStats.value.isRunning) {
                    McpServerService.syncContinuousMode(appContext)
                }
            }
        }
    }

    fun updateLockServerUrl(enabled: Boolean) {
        viewModelScope.launch {
            var resolvedSub = ""
            settingsRepo.saveConfig { current ->
                val sanitizedCurrent = UniversalSshTunnelClient.sanitizeSubdomain(current.tunnelSubdomain)
                val ensuredSub = if (enabled && sanitizedCurrent.isBlank()) {
                    val liveSub = UniversalSshTunnelClient.extractSubdomain(runtimeStats.value.liveTunnelUrl)
                    liveSub.ifBlank { settingsRepo.generateStableSubdomain() }
                } else {
                    sanitizedCurrent
                }
                resolvedSub = ensuredSub
                current.copy(
                    lockServerUrl = enabled,
                    tunnelSubdomain = ensuredSub
                )
            }
            val stats = runtimeStats.value
            val latestCfg = config.value
            if (enabled && stats.isRunning && latestCfg.tunnelMode == TunnelMode.BUILT_IN_HTTPS) {
                val liveSub = UniversalSshTunnelClient.extractSubdomain(stats.liveTunnelUrl)
                val alreadyBound = stats.tunnelStatus == TunnelStatus.CONNECTED &&
                    liveSub.isNotBlank() &&
                    liveSub.equals(resolvedSub, ignoreCase = true)
                if (!alreadyBound) {
                    McpServerService.reconnectTunnel(appContext)
                }
            }
        }
    }

    fun launchAutonomousWorkflow(goal: String, dryRun: Boolean = false, maxSteps: Int = 8) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty()) return
        McpServerService.runAutonomousWorkflow(
            context = appContext,
            goal = trimmed,
            maxSteps = maxSteps.coerceIn(1, 12),
            dryRun = dryRun || config.value.readOnlyMode
        )
    }

    fun cancelAutonomousWorkflow(runId: String? = null) {
        McpServerService.cancelAutonomousWorkflow(appContext, runId)
    }

    fun clearFinishedWorkflowRuns() {
        AppStateRegistry.clearFinishedWorkflowRuns()
    }

    fun importGoogleServicesJson(rawJson: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                FirebaseRuntimeConfig.importGoogleServicesJson(appContext, rawJson)
            }
            result.fold(
                onSuccess = { projectId ->
                    _workflowBackend.value = AutonomousWorkflowEngine.resolveBackend(appContext)
                    _firebaseImportFeedback.value = "Firebase AI initialized for project '$projectId'."
                },
                onFailure = { err ->
                    _firebaseImportFeedback.value = err.localizedMessage ?: "Invalid google-services.json."
                }
            )
        }
    }

    fun dismissFirebaseImportFeedback() {
        _firebaseImportFeedback.value = null
    }

    fun refreshVfs() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                vfsService.refreshTelemetry()
            }
            loadVfsDirectoryEntries(_vfsCurrentPath.value)
        }
    }

    fun navigateVfs(virtualPath: String) {
        val clean = virtualPath.trim().ifBlank { SandboxedVfsService.MOUNT_PROJECTS }
        _vfsCurrentPath.value = clean
        _vfsPreviewFile.value = null
        viewModelScope.launch {
            loadVfsDirectoryEntries(clean)
        }
    }

    fun navigateVfsUp() {
        val current = _vfsCurrentPath.value.trimEnd('/')
        val mountRoot = when {
            current.startsWith(SandboxedVfsService.MOUNT_SCRATCH) -> SandboxedVfsService.MOUNT_SCRATCH
            current.startsWith(SandboxedVfsService.MOUNT_EXPORTS) -> SandboxedVfsService.MOUNT_EXPORTS
            current.startsWith(SandboxedVfsService.MOUNT_SNAPSHOTS) -> SandboxedVfsService.MOUNT_SNAPSHOTS
            else -> SandboxedVfsService.MOUNT_PROJECTS
        }
        if (current == mountRoot) return
        val parent = current.substringBeforeLast('/', mountRoot).ifBlank { mountRoot }
        val safeParent = if (parent.startsWith(mountRoot)) parent else mountRoot
        navigateVfs(safeParent)
    }

    fun previewVfsFile(virtualPath: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                vfsService.readFileText(virtualPath, maxBytes = 128 * 1024)
            }
            result.fold(
                onSuccess = { text -> _vfsPreviewFile.value = virtualPath to text },
                onFailure = { err -> _vfsFeedback.value = err.localizedMessage ?: "Unable to preview file." }
            )
        }
    }

    fun closeVfsPreview() {
        _vfsPreviewFile.value = null
    }

    fun createVfsSnapshot(virtualPath: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                vfsService.createSnapshot(
                    sourceVirtualPath = virtualPath,
                    label = virtualPath.substringAfterLast('/').ifBlank { "workspace" },
                    source = "Dashboard"
                )
            }
            result.fold(
                onSuccess = { snap ->
                    _vfsFeedback.value = "Created snapshot '${snap.label}' (${snap.fileCount} files)."
                },
                onFailure = { err ->
                    _vfsFeedback.value = err.localizedMessage ?: "Snapshot failed."
                }
            )
        }
    }

    fun restoreVfsSnapshot(snapshotId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                vfsService.restoreSnapshot(snapshotId = snapshotId, source = "Dashboard")
            }
            result.fold(
                onSuccess = { json ->
                    val count = json.optInt("files_restored", 0)
                    val target = json.optString("target_path", SandboxedVfsService.MOUNT_PROJECTS)
                    _vfsFeedback.value = "Restored $count file(s) to $target."
                },
                onFailure = { err ->
                    _vfsFeedback.value = err.localizedMessage ?: "Restore failed."
                }
            )
        }
    }

    fun deleteVfsSnapshot(snapshotId: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                vfsService.deleteSnapshot(snapshotId = snapshotId, source = "Dashboard")
            }
            result.fold(
                onSuccess = { _vfsFeedback.value = "Deleted snapshot $snapshotId." },
                onFailure = { err -> _vfsFeedback.value = err.localizedMessage ?: "Delete failed." }
            )
        }
    }

    fun exportVfsPathZip(virtualPath: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val args = JSONObject().apply {
                    put("path", virtualPath)
                    put("save_to_downloads", true)
                }
                workspaceFileManager.exportProjectZip(args)
            }
            _vfsFeedback.value = if (result.success) {
                val parsed = runCatching { JSONObject(result.text) }.getOrNull()
                val archive = parsed?.optString("archive_name").orEmpty().ifBlank { "workspace.zip" }
                val files = parsed?.optInt("files_archived", 0) ?: 0
                "Exported $archive ($files files) to Downloads/RemoteMCP."
            } else {
                result.text
            }
            refreshVfs()
            refreshDeviceDownloads()
        }
    }

    fun clearVfsScratch() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                vfsService.clearScratch(source = "Dashboard")
            }
            _vfsFeedback.value = if (count > 0) "Cleared $count item(s) from /scratch." else "/scratch is already empty."
            if (_vfsCurrentPath.value.startsWith(SandboxedVfsService.MOUNT_SCRATCH)) {
                _vfsCurrentPath.value = SandboxedVfsService.MOUNT_SCRATCH
            }
        }
    }

    fun dismissVfsFeedback() {
        _vfsFeedback.value = null
    }

    private suspend fun loadVfsDirectoryEntries(virtualPath: String) {
        val result = withContext(Dispatchers.IO) {
            vfsService.listDirectory(virtualPath, includeHidden = false)
        }
        result.fold(
            onSuccess = { list -> _vfsEntries.value = list },
            onFailure = {
                // Fall back to mount root if a remote agent deleted the currently browsed folder
                val fallbackRoot = when {
                    virtualPath.startsWith(SandboxedVfsService.MOUNT_SCRATCH) -> SandboxedVfsService.MOUNT_SCRATCH
                    virtualPath.startsWith(SandboxedVfsService.MOUNT_EXPORTS) -> SandboxedVfsService.MOUNT_EXPORTS
                    virtualPath.startsWith(SandboxedVfsService.MOUNT_SNAPSHOTS) -> SandboxedVfsService.MOUNT_SNAPSHOTS
                    else -> SandboxedVfsService.MOUNT_PROJECTS
                }
                if (virtualPath != fallbackRoot) {
                    _vfsCurrentPath.value = fallbackRoot
                    _vfsEntries.value = withContext(Dispatchers.IO) {
                        vfsService.listDirectory(fallbackRoot, includeHidden = false).getOrDefault(emptyList())
                    }
                } else {
                    _vfsEntries.value = emptyList()
                }
            }
        )
    }

    fun runLoopbackSelfTest() {
        viewModelScope.launch {
            _isRunningSelfTest.value = true
            _loopbackTest.value = ClientConfigGenerator.runLoopbackSelfTest(
                config = config.value,
                liveTunnelUrl = runtimeStats.value.liveTunnelUrl
            )
            _isRunningSelfTest.value = false
        }
    }

    fun clearDropIncidents() {
        AppStateRegistry.clearDropIncidents()
    }

    fun runReliabilitySelfTest() {
        if (_isRunningReliabilitySelfTest.value) return
        viewModelScope.launch {
            _isRunningReliabilitySelfTest.value = true
            val suiteStartMs = System.currentTimeMillis()
            val cfg = config.value
            val st = runtimeStats.value
            val port = cfg.port
            val steps = mutableListOf<SelfTestStepResult>()

            // Step 1: Local server port is listening
            val s1Start = System.currentTimeMillis()
            val portListeningResult = withContext(Dispatchers.IO) {
                runCatching {
                    Socket().use { sock ->
                        sock.connect(InetSocketAddress("127.0.0.1", port), 2_000)
                    }
                    true to "TCP 127.0.0.1:$port is listening."
                }.getOrElse { err ->
                    val detail = ReliabilitySanitizer.sanitizeUiMessage(err.message, port = port)
                    false to "Port $port not listening ($detail)."
                }
            }
            steps.add(
                SelfTestStepResult(
                    stepNumber = 1,
                    title = "Local server port listening",
                    passed = portListeningResult.first,
                    detail = portListeningResult.second,
                    durationMs = (System.currentTimeMillis() - s1Start).coerceAtLeast(1L)
                )
            )

            // Step 2: /health returns HTTP 200 locally
            val s2Start = System.currentTimeMillis()
            val healthResult = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 2_000
                        readTimeout = 2_000
                    }
                    try {
                        val code = conn.responseCode
                        if (code == 200) {
                            true to "Local /health returned HTTP 200."
                        } else {
                            false to "Local /health returned HTTP $code."
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrElse { err ->
                    val detail = ReliabilitySanitizer.sanitizeUiMessage(err.message, port = port)
                    false to "Local /health failed ($detail)."
                }
            }
            steps.add(
                SelfTestStepResult(
                    stepNumber = 2,
                    title = "Local /health returns HTTP 200",
                    passed = healthResult.first,
                    detail = healthResult.second,
                    durationMs = (System.currentTimeMillis() - s2Start).coerceAtLeast(1L)
                )
            )

            // Step 3: Accessibility service is enabled
            val s3Start = System.currentTimeMillis()
            val a11yLive = RemoteControlAccessibilityService.instance != null
            val a11yEnabledInSettings = ServerPersistenceHelper.isAccessibilityEnabledInSystem(appContext)
            val a11yOk = a11yLive || a11yEnabledInSettings
            steps.add(
                SelfTestStepResult(
                    stepNumber = 3,
                    title = "Accessibility service enabled",
                    passed = a11yOk,
                    detail = when {
                        a11yLive -> "Remote MCP accessibility service is active and bound."
                        a11yEnabledInSettings -> "Accessibility enabled in Android Settings (reconnecting binder)."
                        else -> AppErrorCode.ACCESSIBILITY_DISABLED.formatMessage()
                    },
                    durationMs = (System.currentTimeMillis() - s3Start).coerceAtLeast(1L)
                )
            )

            // Step 4: Fixed tunnel URL is reachable from outside
            val s4Start = System.currentTimeMillis()
            val hasPublicHttps = cfg.hasPublicHttpsUrl(st.liveTunnelUrl)
            val publicBase = cfg.effectiveBaseUrl(st.localIp, st.liveTunnelUrl).trimEnd('/')
            val tunnelProbe = if (hasPublicHttps && publicBase.startsWith("https://", ignoreCase = true)) {
                val probe = TunnelLatencyTester.probeEndpoint(publicBase)
                if (probe.reachable && (probe.httpCode ?: 0) in 200..299) {
                    true to "Public URL $publicBase/health returned HTTP ${probe.httpCode} (${probe.latencyMs ?: 0}ms)."
                } else {
                    false to AppErrorCode.TUNNEL_DOWN.formatMessage(detail = probe.detail)
                }
            } else {
                false to AppErrorCode.TUNNEL_DOWN.formatMessage(detail = "No public HTTPS tunnel URL is active.")
            }
            steps.add(
                SelfTestStepResult(
                    stepNumber = 4,
                    title = "Tunnel URL reachable externally",
                    passed = tunnelProbe.first,
                    detail = tunnelProbe.second,
                    durationMs = (System.currentTimeMillis() - s4Start).coerceAtLeast(1L)
                )
            )

            // Step 5: One read_screen tool call succeeds
            val s5Start = System.currentTimeMillis()
            val readResult = runCatching {
                toolExecutor.execute("read_screen", JSONObject(), "self-test")
            }.getOrElse { err ->
                com.example.mcp.ToolExecutionResult(
                    success = false,
                    text = ReliabilitySanitizer.sanitizeUiMessage(err.message, port = port)
                )
            }
            steps.add(
                SelfTestStepResult(
                    stepNumber = 5,
                    title = "read_screen tool call succeeds",
                    passed = readResult.success,
                    detail = if (readResult.success) {
                        readResult.text.lineSequence().firstOrNull().orEmpty().ifBlank { "read_screen succeeded." }.take(160)
                    } else {
                        ReliabilitySanitizer.sanitizeUiMessage(readResult.text, port = port)
                    },
                    durationMs = (System.currentTimeMillis() - s5Start).coerceAtLeast(1L)
                )
            )

            AppStateRegistry.updateSelfTestReport(
                ReliabilitySelfTestReport(
                    ranAtMs = System.currentTimeMillis(),
                    steps = steps,
                    totalDurationMs = (System.currentTimeMillis() - suiteStartMs).coerceAtLeast(1L)
                )
            )
            _isRunningReliabilitySelfTest.value = false
        }
    }

    fun runConnectorHandshakeSimulation(startServerIfStopped: Boolean = false) {
        if (_connectorDiagnostics.value.isRunning) return
        viewModelScope.launch {
            val currentState = _connectorDiagnostics.value
            val currentConfig = config.value
            val fallbackUrl = currentConfig.universalConnectorUrl(
                localIp = runtimeStats.value.localIp,
                liveTunnelUrl = runtimeStats.value.liveTunnelUrl
            )
            val resolvedUrl = currentState.targetUrlInput.trim().ifEmpty { fallbackUrl }
            _connectorDiagnostics.update {
                it.copy(
                    isRunning = true,
                    targetUrlInput = resolvedUrl
                )
            }
            try {
                if (startServerIfStopped && !runtimeStats.value.isRunning) {
                    McpServerService.start(appContext)
                    var attempts = 0
                    while (!runtimeStats.value.isRunning && attempts < 25) {
                        delay(120L)
                        attempts++
                    }
                }
                val statsNow = runtimeStats.value
                val boundPort = statsNow.boundAddress
                    .substringAfterLast(':', "")
                    .toIntOrNull()
                    ?.takeIf { it in 1..65535 }
                    ?: currentConfig.port

                val report = ConnectorHandshakeSimulator.runSimulation(
                    targetUrl = resolvedUrl,
                    profile = currentState.selectedProfile,
                    config = config.value,
                    serverRunning = statsNow.isRunning,
                    actualBoundPort = boundPort
                )

                // Keep DataStore OAuth clients synced after ephemeral DCR/PKCE cleanup
                withContext(Dispatchers.IO) {
                    settingsRepo.saveOAuthClients(OAuthManager.getRegisteredClients())
                }

                _connectorDiagnostics.update { state ->
                    val updatedHistory = (listOf(report) + state.recentReports.filterNot { it.id == report.id }).take(5)
                    state.copy(
                        isRunning = false,
                        latestReport = report,
                        recentReports = updatedHistory
                    )
                }
            } catch (e: CancellationException) {
                _connectorDiagnostics.update { it.copy(isRunning = false) }
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Connector handshake simulation error", e)
                _connectorDiagnostics.update { it.copy(isRunning = false) }
                _uiToastEvents.tryEmit(e.localizedMessage ?: "Connector handshake simulation failed")
            }
        }
    }

    fun runToolNow(toolName: String, argsJson: String) {
        viewModelScope.launch {
            val args = runCatching { JSONObject(argsJson) }.getOrDefault(JSONObject())
            val result = toolExecutor.execute(toolName, args, "Manual Tester")
            _toolTestOutput.value = toolName to buildString {
                append(if (result.success) "SUCCESS" else "BLOCKED / ERROR")
                append(" (${result.durationMs}ms")
                if (result.piiRedactions > 0) append(", ${result.piiRedactions} PII redacted")
                if (result.estimatedTokensSaved > 0) append(", ~${result.estimatedTokensSaved} tokens saved")
                appendLine(")")
                append(result.text)
            }
        }
    }

    fun dismissToolTestOutput() {
        _toolTestOutput.value = null
    }

    fun selectPlaygroundTool(toolName: String) {
        if (McpToolRegistry.findByName(toolName) != null) {
            _selectedPlaygroundToolName.value = toolName
        }
    }

    fun openToolInPlayground(toolName: String) {
        selectPlaygroundTool(toolName)
        _selectedDestination.value = AppDestination.PLAYGROUND
    }

    fun clearPlaygroundLogs() {
        _playgroundLogs.value = listOf(
            PlaygroundLogEntry(
                level = PlaygroundLogLevel.INFO,
                toolName = "playground",
                requestArgsJson = "{}",
                outputText = "Console cleared. Ready for next local MCP tool execution."
            )
        )
    }

    fun clearPlaygroundLogsByIds(ids: Set<String>, summaryMessage: String? = null) {
        if (ids.isEmpty()) return
        _playgroundLogs.update { current ->
            val remaining = current.filterNot { it.id in ids }
            if (remaining.isEmpty()) {
                listOf(
                    PlaygroundLogEntry(
                        level = PlaygroundLogLevel.INFO,
                        toolName = "playground",
                        requestArgsJson = "{}",
                        outputText = summaryMessage
                            ?: "Cleared ${ids.size} log ${if (ids.size == 1) "entry" else "entries"}. Ready for next local MCP tool execution."
                    )
                )
            } else {
                remaining
            }
        }
    }

    fun trimPlaygroundLogsKeepLatest(keepCount: Int = 10) {
        val safeKeep = keepCount.coerceAtLeast(1)
        _playgroundLogs.update { current ->
            if (current.size <= safeKeep) current else current.take(safeKeep)
        }
    }

    fun runPlaygroundTool(toolName: String, argsJson: String) {
        viewModelScope.launch {
            executePlaygroundToolInternal(toolName, argsJson)
        }
    }

    fun runSafeDiagnosticSuite() {
        if (_isPlaygroundRunning.value) return
        val suite = listOf(
            "get_device_info" to "{}",
            "get_workspace_info" to "{}",
            "get_current_app" to "{}",
            "list_installed_apps" to """{"query":""}""",
            "read_screen" to """{"mode":"balanced"}""",
            "get_notifications" to """{"limit":10}""",
            "volume_control" to """{"action":"get","stream":"music"}""",
            "clipboard_control" to """{"action":"get"}"""
        )
        viewModelScope.launch {
            _isPlaygroundRunning.value = true
            appendPlaygroundEntry(
                PlaygroundLogEntry(
                    level = PlaygroundLogLevel.INFO,
                    toolName = "diagnostic_suite",
                    requestArgsJson = """{"tools":${suite.size}}""",
                    outputText = "Starting live on-device MCP diagnostic suite (${suite.size} read-only tools)..."
                )
            )
            var passed = 0
            for ((name, rawArgs) in suite) {
                val ok = executePlaygroundToolInternal(name, rawArgs, manageBusyFlag = false)
                if (ok) passed++
            }
            appendPlaygroundEntry(
                PlaygroundLogEntry(
                    level = if (passed == suite.size) PlaygroundLogLevel.SUCCESS else PlaygroundLogLevel.INFO,
                    toolName = "diagnostic_suite",
                    requestArgsJson = "{}",
                    outputText = "Diagnostic suite finished: $passed / ${suite.size} tools succeeded."
                )
            )
            _isPlaygroundRunning.value = false
        }
    }

    private suspend fun executePlaygroundToolInternal(
        toolName: String,
        argsJson: String,
        manageBusyFlag: Boolean = true
    ): Boolean {
        val trimmedArgs = argsJson.trim().ifEmpty { "{}" }
        val parsedArgs = runCatching { JSONObject(trimmedArgs) }.getOrElse { err ->
            appendPlaygroundEntry(
                PlaygroundLogEntry(
                    level = PlaygroundLogLevel.ERROR,
                    toolName = toolName,
                    requestArgsJson = trimmedArgs,
                    outputText = "Invalid JSON arguments: ${err.localizedMessage ?: "Syntax error"}",
                    errorCategory = "JSON Parse Error",
                    errorTrace = err.stackTraceToString().take(900)
                )
            )
            return false
        }

        val entryId = UUID.randomUUID().toString()
        val pendingEntry = PlaygroundLogEntry(
            id = entryId,
            level = PlaygroundLogLevel.INFO,
            toolName = toolName,
            requestArgsJson = parsedArgs.toString(),
            outputText = "Executing $toolName locally on device...",
            inFlight = true
        )
        appendPlaygroundEntry(pendingEntry)
        if (manageBusyFlag) _isPlaygroundRunning.value = true

        return try {
            val result = toolExecutor.execute(toolName, parsedArgs, "MCP Playground")
            val finalLevel = when {
                result.success -> PlaygroundLogLevel.SUCCESS
                result.text.contains("Blocked by Read-Only", ignoreCase = true) ||
                    result.text.contains("currently disabled", ignoreCase = true) -> PlaygroundLogLevel.BLOCKED
                else -> PlaygroundLogLevel.ERROR
            }
            val detectedCategory = if (result.success) null else classifyToolError(result.text)
            val syntheticTrace = if (!result.success) {
                "tool=$toolName\nlevel=${finalLevel.name}\ncategory=${detectedCategory ?: "Tool Error"}\nargs=${parsedArgs}\nmessage=${result.text}"
            } else {
                null
            }
            _playgroundLogs.update { list ->
                list.map { item ->
                    if (item.id == entryId) {
                        item.copy(
                            level = finalLevel,
                            outputText = result.text,
                            errorCategory = detectedCategory,
                            errorTrace = syntheticTrace,
                            imageBase64 = result.imageBase64,
                            durationMs = result.durationMs,
                            piiRedactions = result.piiRedactions,
                            estimatedTokensSaved = result.estimatedTokensSaved,
                            inFlight = false
                        )
                    } else {
                        item
                    }
                }
            }
            result.success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _playgroundLogs.update { list ->
                list.map { item ->
                    if (item.id == entryId) {
                        item.copy(
                            level = PlaygroundLogLevel.ERROR,
                            outputText = "Execution error: ${e.localizedMessage ?: e.javaClass.simpleName}",
                            errorCategory = e.javaClass.simpleName,
                            errorTrace = e.stackTraceToString().take(1200),
                            inFlight = false
                        )
                    } else {
                        item
                    }
                }
            }
            false
        } finally {
            if (manageBusyFlag) _isPlaygroundRunning.value = false
        }
    }

    private fun classifyToolError(message: String): String {
        val lower = message.lowercase()
        return when {
            "read-only" in lower -> "Read-Only Guardrail"
            "currently disabled" in lower -> "Tool Disabled"
            "accessibility" in lower -> "Accessibility Required"
            "notification" in lower && ("listener" in lower || "permission" in lower || "enable" in lower) -> "Notification Access"
            "requires android" in lower || "api " in lower -> "Android Version Gate"
            "missing" in lower || "required" in lower || "invalid" in lower -> "Invalid Parameters"
            "not found" in lower || "no matching" in lower -> "Target Not Found"
            "timed out" in lower || "timeout" in lower -> "Timeout"
            else -> "Execution Error"
        }
    }

    private fun appendPlaygroundEntry(entry: PlaygroundLogEntry) {
        _playgroundLogs.update { current ->
            (listOf(entry) + current).take(120)
        }
    }

    fun approveOAuthRequest(requestId: String) {
        OAuthManager.approveRequest(requestId)
    }

    fun denyOAuthRequest(requestId: String) {
        OAuthManager.denyRequest(requestId)
    }

    fun revokeAuthorizedClient(clientId: String) {
        OAuthManager.revokeClient(clientId)
    }

    fun revokeSession(sessionId: String) {
        if (OAuthManager.revokeSession(sessionId)) {
            _securityFeedback.value = "Session revoked immediately."
        }
    }

    fun revokeAllSessions() {
        val count = OAuthManager.revokeAllSessions()
        _securityFeedback.value = if (count > 0) {
            "Revoked all $count active OAuth 2.1 ${if (count == 1) "session" else "sessions"}."
        } else {
            "No active sessions to revoke."
        }
    }

    fun createOAuthClient(
        name: String,
        type: OAuthClientType,
        redirectUrisRaw: String,
        scopes: Set<OAuthScope>
    ) {
        val uris = redirectUrisRaw
            .split("\n", ",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        OAuthManager.createClientCredential(
            clientName = name,
            clientType = type,
            redirectUris = uris,
            allowedScopes = scopes
        ).fold(
            onSuccess = { created ->
                persistOAuthClientsAsync()
                if (!created.oneTimePlainSecret.isNullOrBlank()) {
                    _oneTimeClientSecret.value = Triple(
                        created.credential.clientName,
                        created.credential.clientId,
                        created.oneTimePlainSecret
                    )
                }
                _securityFeedback.value = "Registered OAuth client '${created.credential.clientName}'."
            },
            onFailure = { err ->
                _securityFeedback.value = err.localizedMessage ?: "Failed to create OAuth client."
            }
        )
    }

    fun rotateOAuthClientSecret(clientId: String, revokeExistingSessions: Boolean = true) {
        OAuthManager.rotateClientSecret(clientId, revokeExistingSessions).fold(
            onSuccess = { rotated ->
                persistOAuthClientsAsync()
                if (!rotated.oneTimePlainSecret.isNullOrBlank()) {
                    _oneTimeClientSecret.value = Triple(
                        rotated.credential.clientName,
                        rotated.credential.clientId,
                        rotated.oneTimePlainSecret
                    )
                }
                _securityFeedback.value = "Rotated client secret for '${rotated.credential.clientName}'."
            },
            onFailure = { err ->
                _securityFeedback.value = err.localizedMessage ?: "Unable to rotate secret."
            }
        )
    }

    fun updateOAuthClientScopes(clientId: String, scopes: Set<OAuthScope>) {
        if (OAuthManager.updateClientScopes(clientId, scopes) != null) {
            persistOAuthClientsAsync()
            _securityFeedback.value = "Updated client scopes (${scopes.size} active)."
        }
    }

    fun toggleOAuthClientEnabled(clientId: String, enabled: Boolean) {
        if (OAuthManager.setClientEnabled(clientId, enabled) != null) {
            persistOAuthClientsAsync()
            _securityFeedback.value = if (enabled) "Client enabled." else "Client disabled & active sessions revoked."
        }
    }

    fun deleteOAuthClient(clientId: String) {
        if (OAuthManager.deleteClientCredential(clientId)) {
            persistOAuthClientsAsync()
            _securityFeedback.value = "Deleted OAuth client and revoked its sessions."
        }
    }

    fun issueLocalSessionForClient(clientId: String) {
        OAuthManager.issueLocalScopedSession(clientId).fold(
            onSuccess = { session ->
                _securityFeedback.value = "Issued live scoped token (${session.tokenFingerprint}) for ${session.clientName}."
            },
            onFailure = { err ->
                _securityFeedback.value = err.localizedMessage ?: "Unable to issue token."
            }
        )
    }

    fun updateOAuthSecurityPolicy(transform: (OAuthSecurityPolicy) -> OAuthSecurityPolicy) {
        viewModelScope.launch {
            settingsRepo.saveConfig { current ->
                current.copy(oauthSecurity = transform(current.oauthSecurity))
            }
            val updatedStatus = withContext(Dispatchers.IO) {
                settingsRepo.saveEncryptedOAuthSessions(OAuthManager.getActiveSessions())
            }
            _tokenVaultStatus.value = updatedStatus
        }
    }

    fun rotateVaultMasterKey() {
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                settingsRepo.rotateVaultMasterKey(OAuthManager.getActiveSessions())
            }
            _tokenVaultStatus.value = status
            _securityFeedback.value = "Rotated Keystore vault master key to v${status.keyVersion} (${status.algorithm})."
        }
    }

    fun rotateOAuthSessionToken(sessionId: String) {
        OAuthManager.rotateSessionToken(sessionId).fold(
            onSuccess = { rotated ->
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        settingsRepo.markTokenRotatedNow()
                        _tokenVaultStatus.value = settingsRepo.readVaultStatus(OAuthManager.getActiveSessions().size)
                    }
                }
                dismissedOAuthAlertKeys.update { keys ->
                    keys.filterNot { it.startsWith("session_${sessionId}:") || it.startsWith("reauth_${rotated.clientId}:") }.toSet()
                }
                _securityFeedback.value = "Rotated OAuth 2.1 access token (${rotated.tokenFingerprint}) for ${rotated.clientName}."
                recomputeOAuthTokenAlerts()
            },
            onFailure = { err ->
                _securityFeedback.value = err.localizedMessage ?: "Unable to rotate session token."
            }
        )
    }

    fun rotateAllOAuthTokens() {
        val count = OAuthManager.rotateAllActiveTokens()
        if (count > 0) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    settingsRepo.markTokenRotatedNow()
                    _tokenVaultStatus.value = settingsRepo.readVaultStatus(OAuthManager.getActiveSessions().size)
                }
            }
            dismissedOAuthAlertKeys.value = emptySet()
            _securityFeedback.value = "Rotated $count active OAuth 2.1 token(s) and re-encrypted vault."
            recomputeOAuthTokenAlerts()
        } else {
            _securityFeedback.value = "No active OAuth sessions to rotate."
        }
    }

    fun toggleDefaultOAuthScope(scope: OAuthScope) {
        updateOAuthSecurityPolicy { policy ->
            val next = if (scope in policy.defaultScopes) {
                (policy.defaultScopes - scope).ifEmpty { setOf(OAuthScope.TOOLS_READ) }
            } else {
                policy.defaultScopes + scope
            }
            policy.copy(defaultScopes = next)
        }
    }

    fun dismissOneTimeClientSecret() {
        _oneTimeClientSecret.value = null
    }

    fun dismissSecurityFeedback() {
        _securityFeedback.value = null
    }

    private fun persistOAuthClientsAsync() {
        val snapshot = OAuthManager.getRegisteredClients()
        viewModelScope.launch {
            settingsRepo.saveOAuthClients(snapshot)
        }
    }

    fun triggerOAuthApprovalPreview() {
        OAuthManager.simulateDemoApprovalRequest()
    }

    fun toggleOAuthAutoRefresh(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { current ->
                current.copy(
                    oauthSecurity = current.oauthSecurity.copy(autoRotateExpiringTokens = enabled)
                )
            }
            val updatedConfig = config.value.let { current ->
                current.copy(oauthSecurity = current.oauthSecurity.copy(autoRotateExpiringTokens = enabled))
            }
            AppStateRegistry.updateConfig(updatedConfig)

            val rotatedNow = if (enabled) {
                OAuthManager.autoRotateExpiringSessions()
            } else {
                0
            }
            if (rotatedNow > 0) {
                val now = System.currentTimeMillis()
                _lastOAuthAutoRefreshAtMs.value = now
                withContext(Dispatchers.IO) {
                    settingsRepo.markTokenRotatedNow()
                    _tokenVaultStatus.value = settingsRepo.readVaultStatus(OAuthManager.getActiveSessions().size)
                }
                _securityFeedback.value = "Auto-refresh enabled and rotated $rotatedNow expiring OAuth 2.1 token(s)."
            } else {
                withContext(Dispatchers.IO) {
                    _tokenVaultStatus.value = settingsRepo.saveEncryptedOAuthSessions(OAuthManager.getActiveSessions())
                }
                _securityFeedback.value = if (enabled) {
                    "OAuth 2.1 auto-refresh enabled (${updatedConfig.oauthSecurity.rotationLeadMinutes}m lead window)."
                } else {
                    "OAuth 2.1 auto-refresh paused — manual refresh required before expiry."
                }
            }
            recomputeOAuthTokenAlerts()
        }
    }

    fun updateOAuthRotationLeadMinutes(minutes: Int) {
        val safeMinutes = minutes.coerceIn(5, 60)
        updateOAuthSecurityPolicy { policy ->
            policy.copy(rotationLeadMinutes = safeMinutes)
        }
    }

    fun refreshOAuthSession(sessionId: String) {
        OAuthManager.refreshSessionById(sessionId).fold(
            onSuccess = { rotated ->
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        settingsRepo.markTokenRotatedNow()
                        _tokenVaultStatus.value = settingsRepo.readVaultStatus(OAuthManager.getActiveSessions().size)
                    }
                }
                dismissedOAuthAlertKeys.update { keys ->
                    keys.filterNot { it.startsWith("session_${sessionId}:") || it.startsWith("reauth_${rotated.clientId}:") }.toSet()
                }
                _securityFeedback.value = "Refreshed OAuth 2.1 access token (${rotated.tokenFingerprint}) for ${rotated.clientName}."
                recomputeOAuthTokenAlerts()
            },
            onFailure = { err ->
                _securityFeedback.value = err.localizedMessage ?: "Unable to refresh token; manual re-authentication required."
                recomputeOAuthTokenAlerts()
            }
        )
    }

    fun extendOAuthSession(sessionId: String) {
        OAuthManager.extendSessionById(sessionId).fold(
            onSuccess = { updated ->
                dismissedOAuthAlertKeys.update { keys ->
                    keys.filterNot { it.startsWith("session_${sessionId}:") || it.startsWith("reauth_${updated.clientId}:") }.toSet()
                }
                val msg = "Extended token for ${updated.clientName} (${updated.tokenFingerprint}) without rotating key."
                _securityFeedback.value = msg
                _uiToastEvents.tryEmit(msg)
                recomputeOAuthTokenAlerts()
            },
            onFailure = { err ->
                val msg = err.localizedMessage ?: "Unable to extend token."
                _securityFeedback.value = msg
                _uiToastEvents.tryEmit(msg)
                recomputeOAuthTokenAlerts()
            }
        )
    }

    fun extendNextExpiringOAuthSession() {
        val target = OAuthTokenLifecycleHelper.selectTrackedSession(OAuthManager.getActiveSessions())
        if (target == null) {
            _uiToastEvents.tryEmit("No active OAuth sessions to extend.")
            openSecuritySessionsTab()
            return
        }
        extendOAuthSession(target.sessionId)
    }

    fun reauthenticateOAuthClient(clientId: String, clientName: String) {
        OAuthManager.startManualReauthentication(clientId, clientName).fold(
            onSuccess = { msg ->
                dismissedOAuthAlertKeys.update { keys ->
                    keys.filterNot { it.startsWith("reauth_${clientId}:") }.toSet()
                }
                _securityFeedback.value = msg
                openSecuritySessionsTab()
                recomputeOAuthTokenAlerts()
            },
            onFailure = { err ->
                _securityFeedback.value = err.localizedMessage ?: "Manual re-authentication failed."
                openSecuritySessionsTab()
            }
        )
    }

    fun dismissOAuthTokenAlert(alert: OAuthTokenAlert) {
        val dismissKey = "${alert.alertId}:${alert.severity.name}"
        dismissedOAuthAlertKeys.update { it + dismissKey }
        if (alert.sessionId == null && alert.severity == OAuthTokenAlertSeverity.REAUTH_REQUIRED) {
            OAuthManager.dismissReauthNotice(alert.clientId)
        }
        recomputeOAuthTokenAlerts()
    }

    fun triggerExpiringTokenPreview() {
        // Alternate between a refreshable expiring session and a non-refreshable session needing re-auth
        val hasRefreshableAlert = _oauthTokenAlerts.value.any { it.canRefresh }
        val allowRefresh = !hasRefreshableAlert
        val seconds = if (allowRefresh) 90L else 35L
        val session = OAuthManager.issueShortLivedSessionForPreview(
            allowRefresh = allowRefresh,
            remainingSeconds = seconds
        )
        dismissedOAuthAlertKeys.update { keys ->
            keys.filterNot { it.startsWith("reauth_${session.clientId}:") }.toSet()
        }
        _securityFeedback.value = if (allowRefresh) {
            "Minted 90s OAuth 2.1 token (${session.tokenFingerprint}) — expiration banner active."
        } else {
            "Minted 35s non-refreshable token (${session.tokenFingerprint}) — transitions to Re-Auth Required at 0s."
        }
        recomputeOAuthTokenAlerts()
    }

    private fun startOAuthTokenExpiryMonitor() {
        viewModelScope.launch {
            launch {
                authorizedClients.collect { recomputeOAuthTokenAlerts() }
            }
            launch {
                oauthReauthNotices.collect { recomputeOAuthTokenAlerts() }
            }
            launch {
                registeredOAuthClients.collect { recomputeOAuthTokenAlerts() }
            }
            launch {
                while (true) {
                    val hasTrackedTokens = authorizedClients.value.isNotEmpty() || oauthReauthNotices.value.isNotEmpty()
                    if (hasTrackedTokens) {
                        val rotatedCount = OAuthManager.autoRotateExpiringSessions()
                        if (rotatedCount > 0) {
                            _lastOAuthAutoRefreshAtMs.value = System.currentTimeMillis()
                            withContext(Dispatchers.IO) {
                                settingsRepo.markTokenRotatedNow()
                                _tokenVaultStatus.value = settingsRepo.readVaultStatus(OAuthManager.getActiveSessions().size)
                            }
                            _securityFeedback.value = "Auto-rotated $rotatedCount expiring OAuth 2.1 token(s)."
                        }
                        OAuthManager.checkExpiredSessions()
                        recomputeOAuthTokenAlerts()
                        delay(1000L)
                    } else {
                        if (_oauthTokenAlerts.value.isNotEmpty()) {
                            _oauthTokenAlerts.value = emptyList()
                        }
                        delay(2500L)
                    }
                }
            }
        }
    }

    private fun recomputeOAuthTokenAlerts(nowMs: Long = System.currentTimeMillis()) {
        val sessions = authorizedClients.value
        val notices = oauthReauthNotices.value
        val registeredById = registeredOAuthClients.value.associateBy { it.clientId }
        val policy = config.value.oauthSecurity
        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        val dismissed = dismissedOAuthAlertKeys.value
        val computed = mutableListOf<OAuthTokenAlert>()

        for (session in sessions) {
            val totalTtlMs = (session.expiresAtMs - session.grantedAtMs).coerceAtLeast(60_000L)
            val remainingMs = session.expiresAtMs - nowMs
            val warningWindowMs = OAuthTokenLifecycleHelper.preExpiryPromptWindowMs(totalTtlMs)
            val hasValidRefresh = !session.refreshToken.isNullOrBlank() &&
                (nowMs - session.grantedAtMs) <= refreshMaxAgeMs
            val canReissue = registeredById[session.clientId]?.enabled == true
            val alertId = "session_${session.sessionId}"

            when {
                remainingMs <= 0L -> {
                    val severity = OAuthTokenAlertSeverity.REAUTH_REQUIRED
                    if ("$alertId:${severity.name}" !in dismissed) {
                        val reason = if (hasValidRefresh) {
                            "Access token expired. Tap Refresh Token to renew immediately or re-authenticate."
                        } else {
                            "Access token expired without a valid refresh token. Manual re-authentication required."
                        }
                        computed.add(
                            OAuthTokenAlert(
                                alertId = alertId,
                                sessionId = session.sessionId,
                                clientId = session.clientId,
                                clientName = session.clientName,
                                tokenFingerprint = session.tokenFingerprint,
                                severity = severity,
                                reason = reason,
                                expiresAtMs = session.expiresAtMs,
                                remainingMs = 0L,
                                totalTtlMs = totalTtlMs,
                                canRefresh = hasValidRefresh,
                                canReissueLocally = canReissue
                            )
                        )
                    }
                }

                remainingMs <= warningWindowMs -> {
                    val severity = OAuthTokenAlertSeverity.EXPIRING_SOON
                    if ("$alertId:${severity.name}" !in dismissed) {
                        val reason = if (hasValidRefresh) {
                            "OAuth 2.1 access token nearing expiration. Refresh now to keep AI clients connected."
                        } else {
                            "Access token nearing expiration (no refresh token). Re-authenticate manually to avoid disconnect."
                        }
                        computed.add(
                            OAuthTokenAlert(
                                alertId = alertId,
                                sessionId = session.sessionId,
                                clientId = session.clientId,
                                clientName = session.clientName,
                                tokenFingerprint = session.tokenFingerprint,
                                severity = severity,
                                reason = reason,
                                expiresAtMs = session.expiresAtMs,
                                remainingMs = remainingMs,
                                totalTtlMs = totalTtlMs,
                                canRefresh = hasValidRefresh,
                                canReissueLocally = canReissue
                            )
                        )
                    }
                }
            }
        }

        val activeClientIdsWithAlert = computed.map { it.clientId }.toSet()
        for (notice in notices) {
            if (notice.clientId in activeClientIdsWithAlert) continue
            val alertId = "reauth_${notice.clientId}"
            val severity = OAuthTokenAlertSeverity.REAUTH_REQUIRED
            if ("$alertId:${severity.name}" !in dismissed) {
                computed.add(
                    OAuthTokenAlert(
                        alertId = alertId,
                        sessionId = null,
                        clientId = notice.clientId,
                        clientName = notice.clientName,
                        tokenFingerprint = notice.tokenFingerprint,
                        severity = severity,
                        reason = notice.reason,
                        expiresAtMs = notice.expiredAtMs,
                        remainingMs = 0L,
                        totalTtlMs = 0L,
                        canRefresh = false,
                        canReissueLocally = notice.canReissueLocally
                    )
                )
            }
        }

        _oauthTokenAlerts.value = computed.sortedWith(
            compareBy<OAuthTokenAlert> {
                if (it.severity == OAuthTokenAlertSeverity.REAUTH_REQUIRED) 0 else 1
            }.thenBy { it.remainingMs }
        )
    }

    fun updatePort(port: Int) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(port = port.coerceIn(1024, 65535)) }
        }
    }

    fun updateBindAllInterfaces(bindAll: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(bindAllInterfaces = bindAll) }
        }
    }

    fun updateAuthMode(mode: AuthMode) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(authMode = mode) }
        }
    }

    fun optimizeForClaude(useTunnel: Boolean = true) {
        viewModelScope.launch {
            var shouldStartManagedTunnel = false
            settingsRepo.saveConfig { current ->
                val hasConfiguredPermanentRelay =
                    current.tunnelMode == TunnelMode.PERSISTENT_RELAY &&
                        current.normalizedPersistentRelayBase().startsWith("https://")
                val hasConfiguredCustomHttps =
                    (current.tunnelMode == TunnelMode.CLOUDFLARE ||
                        current.tunnelMode == TunnelMode.NGROK ||
                        current.tunnelMode == TunnelMode.CUSTOM_E2E) &&
                        current.normalizedCustomPublicBase().startsWith("https://")

                val targetTunnelMode = when {
                    !useTunnel -> current.tunnelMode
                    hasConfiguredPermanentRelay -> {
                        shouldStartManagedTunnel = true
                        TunnelMode.PERSISTENT_RELAY
                    }
                    hasConfiguredCustomHttps -> current.tunnelMode
                    StaticDomainHelper.isStaticProvider(current.tunnelMode) -> current.tunnelMode
                    else -> TunnelMode.NGROK
                }
                current.copy(
                    authMode = AuthMode.OPEN_LAN,
                    bindAllInterfaces = true,
                    lockServerUrl = true,
                    tunnelMode = targetTunnelMode
                )
            }
            if (!AppStateRegistry.runtimeStats.value.isRunning) {
                McpServerService.start(appContext)
            }
            if (shouldStartManagedTunnel) {
                val stats = AppStateRegistry.runtimeStats.value
                val liveHttps = stats.liveTunnelUrl.trim().startsWith("https://")
                if (stats.tunnelStatus != TunnelStatus.CONNECTED || !liveHttps) {
                    McpServerService.startTunnel(appContext)
                }
            }
        }
    }

    fun enableKeylessClaudeAccess() {
        optimizeForClaude(useTunnel = true)
    }

    fun setAutoStartTunnelOnLaunch(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(autoStartTunnelOnLaunch = enabled) }
        }
    }

    fun setAutoCopyClaudeUrlOnConnect(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(autoCopyClaudeUrlOnConnect = enabled) }
        }
    }

    fun setConnectorLinkAudioEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(connectorLinkAudioEnabled = enabled) }
            if (enabled) {
                com.example.service.GestureFeedbackEngine.playConnectorLinkedFeedback(
                    context = appContext,
                    audioEnabled = true,
                    hapticsEnabled = config.value.connectorLinkHapticsEnabled,
                    bypassCooldown = true
                )
            }
        }
    }

    fun setConnectorLinkHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(connectorLinkHapticsEnabled = enabled) }
            if (enabled) {
                com.example.service.GestureFeedbackEngine.playConnectorLinkedFeedback(
                    context = appContext,
                    audioEnabled = config.value.connectorLinkAudioEnabled,
                    hapticsEnabled = true,
                    bypassCooldown = true
                )
            }
        }
    }

    fun previewConnectorLinkCue() {
        val cfg = config.value
        com.example.service.GestureFeedbackEngine.playConnectorLinkedFeedback(
            context = appContext,
            audioEnabled = cfg.connectorLinkAudioEnabled,
            hapticsEnabled = cfg.connectorLinkHapticsEnabled,
            bypassCooldown = true
        )
    }

    fun regenerateBearerToken() {
        viewModelScope.launch {
            settingsRepo.regenerateBearerToken()
        }
    }

    fun startBuiltInTunnel(subdomain: String? = null) {
        viewModelScope.launch {
            val currentBase = config.value.probeTargetBaseUrl(
                runtimeStats.value.localIp,
                runtimeStats.value.liveTunnelUrl
            )
            TunnelLatencyTester.invalidateEndpoint(currentBase)
            settingsRepo.saveConfig { current ->
                val requested = UniversalSshTunnelClient.sanitizeSubdomain(subdomain.orEmpty())
                val stored = UniversalSshTunnelClient.sanitizeSubdomain(current.tunnelSubdomain)
                val effectiveSub = when {
                    requested.isNotBlank() -> requested
                    stored.isNotBlank() -> stored
                    current.lockServerUrl -> settingsRepo.generateStableSubdomain()
                    else -> ""
                }
                current.copy(
                    tunnelMode = TunnelMode.BUILT_IN_HTTPS,
                    tunnelSubdomain = effectiveSub
                )
            }
            McpServerService.startTunnel(appContext)
        }
    }

    fun stopBuiltInTunnel() {
        McpServerService.stopTunnel(appContext)
    }

    fun reconnectBuiltInTunnel() {
        viewModelScope.launch {
            val base = config.value.probeTargetBaseUrl(
                runtimeStats.value.localIp,
                runtimeStats.value.liveTunnelUrl
            )
            TunnelLatencyTester.invalidateEndpoint(base)
            if (config.value.isManagedOnDeviceTunnel()) {
                McpServerService.reconnectTunnel(appContext)
            } else {
                startBuiltInTunnel()
            }
        }
    }

    fun updateTunnelConfig(mode: TunnelMode, publicUrl: String, subdomain: String = config.value.tunnelSubdomain) {
        viewModelScope.launch {
            val cleanUrl = if (publicUrl.isBlank()) "" else ServerConfig.normalizePublicHttpsUrl(publicUrl)
            val requestedSub = UniversalSshTunnelClient.sanitizeSubdomain(subdomain)
            settingsRepo.saveConfig { current ->
                val stored = UniversalSshTunnelClient.sanitizeSubdomain(current.tunnelSubdomain)
                val effectiveSub = when {
                    requestedSub.isNotBlank() -> requestedSub
                    current.lockServerUrl && stored.isNotBlank() -> stored
                    current.lockServerUrl -> settingsRepo.generateStableSubdomain()
                    else -> ""
                }
                current.copy(
                    tunnelMode = mode,
                    customPublicUrl = cleanUrl,
                    tunnelSubdomain = effectiveSub
                )
            }
            if (runtimeStats.value.isRunning) {
                if (mode == TunnelMode.BUILT_IN_HTTPS) {
                    McpServerService.startTunnel(appContext)
                } else if (mode == TunnelMode.PERSISTENT_RELAY) {
                    if (config.value.normalizedPersistentRelayBase().startsWith("http")) {
                        McpServerService.startTunnel(appContext)
                    } else {
                        McpServerService.stopTunnel(appContext)
                    }
                } else {
                    McpServerService.stopTunnel(appContext)
                }
            }
        }
    }

    fun updateTunnelAuthToken(token: String) {
        viewModelScope.launch {
            val clean = token.trim()
            settingsRepo.saveConfig { current ->
                current.copy(tunnelAuthToken = clean)
            }
            if (runtimeStats.value.isRunning && config.value.tunnelMode == TunnelMode.PERSISTENT_RELAY) {
                McpServerService.reconnectTunnel(appContext)
            }
        }
    }

    /**
     * Atomically saves a reserved static domain (ngrok / Cloudflare Tunnel / Tailscale Funnel)
     * and encrypts its auth token into the Android Keystore vault via [SettingsRepository].
     * Stops any legacy rotating SSH tunnel so the MCP connector URL never changes.
     */
    fun saveStaticDomainConfig(mode: TunnelMode, domainUrl: String, authToken: String) {
        viewModelScope.launch {
            val safeMode = if (StaticDomainHelper.isStaticProvider(mode)) mode else TunnelMode.NGROK
            val normalizedUrl = ServerConfig.normalizePublicHttpsUrl(domainUrl)
            val cleanToken = authToken.trim()
            val providerSpec = StaticDomainHelper.specFor(safeMode)

            settingsRepo.saveConfig { current ->
                current.copy(
                    tunnelMode = safeMode,
                    customPublicUrl = normalizedUrl,
                    tunnelAuthToken = cleanToken,
                    lockServerUrl = true,
                    autoStartTunnelOnLaunch = true,
                    autoTurboOnHighWsPing = false
                )
            }
            // Stop any rotating dynamic tunnel process immediately — keep the single fixed domain only.
            McpServerService.stopTunnel(appContext)

            val isValidStatic = normalizedUrl.startsWith("https://") &&
                !ServerConfig.isTemporaryTunnelDomain(normalizedUrl)
            if (isValidStatic) {
                val now = System.currentTimeMillis()
                AppStateRegistry.updateRuntimeStats { cur ->
                    cur.copy(
                        liveTunnelUrl = normalizedUrl,
                        tunnelStatus = TunnelStatus.CONNECTED,
                        tunnelError = null,
                        activeRelayLabel = providerSpec.shortName
                    )
                }
                AppStateRegistry.updateTunnelMetrics { cur ->
                    cur.copy(
                        status = TunnelStatus.CONNECTED,
                        activeUrl = normalizedUrl,
                        isUrlLocked = true,
                        relayLabel = providerSpec.shortName,
                        connectedSinceMs = now,
                        lastResetReason = null,
                        consecutiveFailures = 0,
                        currentRetryAttempt = 0,
                        nextRetryAtMs = null
                    )
                }
                AppStateRegistry.recordTelemetryEvent(
                    TelemetryEventLog(
                        category = TelemetryLogCategory.WS_RECONNECT,
                        severity = TelemetryLogSeverity.INFO,
                        title = "Fixed static domain locked (${providerSpec.shortName})",
                        message = "Active MCP URL locked to $normalizedUrl/mcp (token stored in Android Keystore).",
                        source = "StaticDomainConnector"
                    )
                )
            }
        }
    }

    fun updatePersistentRelayConfig(
        relayUrl: String,
        relaySecret: String,
        connectNow: Boolean = true
    ) {
        viewModelScope.launch {
            val cleanUrl = if (relayUrl.isBlank()) "" else ServerConfig.normalizePublicHttpsUrl(relayUrl)
            val cleanSecret = relaySecret.trim().ifBlank { settingsRepo.generateRelaySecret() }
            settingsRepo.saveConfig { current ->
                current.copy(
                    tunnelMode = TunnelMode.PERSISTENT_RELAY,
                    persistentRelayUrl = cleanUrl,
                    persistentRelaySecret = cleanSecret,
                    continuousServerEnabled = true,
                    startOnBootEnabled = true
                )
            }
            if (connectNow && cleanUrl.isNotBlank()) {
                McpServerService.startTunnel(appContext)
            }
        }
    }

    fun regeneratePersistentRelaySecret() {
        viewModelScope.launch {
            val freshSecret = settingsRepo.generateRelaySecret()
            settingsRepo.saveConfig { current ->
                current.copy(persistentRelaySecret = freshSecret)
            }
            if (runtimeStats.value.isRunning && config.value.tunnelMode == TunnelMode.PERSISTENT_RELAY &&
                config.value.normalizedPersistentRelayBase().startsWith("http")
            ) {
                McpServerService.reconnectTunnel(appContext)
            }
        }
    }

    fun enableAlwaysOnHosting() {
        viewModelScope.launch {
            settingsRepo.saveConfig { current ->
                current.copy(
                    continuousServerEnabled = true,
                    startOnBootEnabled = true
                )
            }
            if (runtimeStats.value.isRunning) {
                McpServerService.syncContinuousMode(appContext)
            } else {
                McpServerService.start(appContext)
            }
        }
    }

    fun updateTunnelTransportSettings(
        profile: com.example.data.TunnelTransportProfile,
        proxyType: com.example.data.TunnelProxyType,
        proxyHost: String,
        proxyPort: Int,
        backoffBaseMs: Long,
        backoffMaxMs: Long,
        backoffJitterPct: Int
    ) {
        viewModelScope.launch {
            val safeBase = com.example.data.TunnelReconnectDefaults.normalizeBaseMs(backoffBaseMs)
            val safeMax = com.example.data.TunnelReconnectDefaults.normalizeMaxMs(backoffMaxMs, safeBase)
            val safeJitter = com.example.data.TunnelReconnectDefaults.normalizeJitterPct(backoffJitterPct)
            val safePort = com.example.data.TunnelReconnectDefaults.normalizeProxyPort(proxyPort, proxyType)
            settingsRepo.saveConfig { current ->
                current.copy(
                    tunnelTransportProfile = profile,
                    tunnelProxyType = proxyType,
                    tunnelProxyHost = proxyHost.trim(),
                    tunnelProxyPort = safePort,
                    tunnelBackoffBaseMs = safeBase,
                    tunnelBackoffMaxMs = safeMax,
                    tunnelBackoffJitterPct = safeJitter
                )
            }
            if (runtimeStats.value.isRunning && config.value.isManagedOnDeviceTunnel()) {
                McpServerService.reconnectTunnel(appContext)
            }
        }
    }

    fun updateTokenOptimization(level: TokenOptimizationLevel) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(tokenOptimization = level) }
            syncProfileToCloud(config.value.copy(tokenOptimization = level))
        }
    }

    fun toggleReadOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(readOnlyMode = enabled) }
            syncProfileToCloud(config.value.copy(readOnlyMode = enabled))
        }
    }

    fun toggleToolEnabled(toolName: String, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                val updated = if (enabled) cfg.disabledTools - toolName else cfg.disabledTools + toolName
                cfg.copy(disabledTools = updated)
            }
        }
    }

    fun togglePrivacyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(privacy = it.privacy.copy(enabled = enabled)) }
            syncProfileToCloud(config.value.copy(privacy = config.value.privacy.copy(enabled = enabled)))
        }
    }

    fun togglePrivacyRestoreOnType(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(privacy = it.privacy.copy(restoreOnType = enabled)) }
            syncProfileToCloud(config.value.copy(privacy = config.value.privacy.copy(restoreOnType = enabled)))
        }
    }

    fun togglePiiCategory(category: PiiCategory) {
        viewModelScope.launch {
            settingsRepo.saveConfig { cfg ->
                val set = cfg.privacy.enabledCategories
                val next = if (category in set) set - category else set + category
                cfg.copy(privacy = cfg.privacy.copy(enabledCategories = next))
            }
        }
    }

    fun addCustomKeyword(keyword: String) {
        val clean = keyword.trim().take(80)
        if (clean.length < 2) return
        viewModelScope.launch {
            val nextKeywords = (config.value.privacy.customKeywords + clean).distinct().take(30)
            settingsRepo.saveConfig { cfg ->
                cfg.copy(privacy = cfg.privacy.copy(customKeywords = nextKeywords))
            }
            syncProfileToCloud(config.value.copy(privacy = config.value.privacy.copy(customKeywords = nextKeywords)))
        }
    }

    fun removeCustomKeyword(keyword: String) {
        viewModelScope.launch {
            val nextKeywords = config.value.privacy.customKeywords - keyword
            settingsRepo.saveConfig { cfg ->
                cfg.copy(privacy = cfg.privacy.copy(customKeywords = nextKeywords))
            }
            syncProfileToCloud(config.value.copy(privacy = config.value.privacy.copy(customKeywords = nextKeywords)))
        }
    }

    fun updatePrivacySandboxInput(text: String) {
        runPrivacySandbox(text, config.value)
    }

    fun clearPrivacyVault() {
        PiiPrivacyEngine.clearVault()
        runPrivacySandbox(_privacySandbox.value.sampleInput, config.value)
    }

    private fun runPrivacySandbox(sample: String, currentConfig: ServerConfig) {
        val redacted = PiiPrivacyEngine.redact(sample, currentConfig.privacy)
        val restored = PiiPrivacyEngine.restore(redacted.text, currentConfig.privacy)
        _privacySandbox.value = PrivacySandboxState(
            sampleInput = sample,
            redactedOutput = redacted.text,
            restoredOutput = restored,
            redactionCount = redacted.redactionCount,
            matchedLabels = redacted.matchedCategories
        )
    }

    fun clearAuditLogs() {
        AppStateRegistry.clearAuditLogs()
        val repo = cloudRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        val cloudState = cloudAuditLogsState.value
        if (cloudState is CloudUiState.Success && cloudState.data.isNotEmpty()) {
            viewModelScope.launch {
                repo.clearAuditLogs(uid, cloudState.data.map { it.id })
                    .onFailure { err -> _cloudSyncError.value = err.localizedMessage }
            }
        }
    }

    fun exportAndShareDiagnosticArchive(
        auditLogsOverride: List<AuditLogEntry>? = null
    ) {
        if (_isExportingDiagnostics.value) return
        _isExportingDiagnostics.value = true
        viewModelScope.launch {
            try {
                val input = com.example.service.DiagnosticArchiveInput(
                    config = config.value,
                    runtimeStats = runtimeStats.value,
                    tunnelMetrics = tunnelMetrics.value,
                    tunnelProbeState = _tunnelProbeState.value,
                    wsPingState = wsPingMonitor.state.value,
                    networkLatency = AppStateRegistry.networkLatency.value,
                    accessibilityTelemetry = accessibilityTelemetry.value,
                    gestureVisualEvents = gestureVisualEvents.value,
                    gestureMacroRunHistory = gestureMacroRunHistory.value,
                    telemetryEventLogs = telemetryEventLogs.value,
                    auditLogs = auditLogsOverride ?: auditLogs.value,
                    authorizedOAuthSessions = authorizedClients.value,
                    pendingOAuthApprovalsCount = pendingApprovals.value.size,
                    tokenVaultStatus = _tokenVaultStatus.value
                )
                val prepared = withContext(Dispatchers.IO) {
                    com.example.service.DiagnosticArchiveExporter.prepareDiagnosticArchiveFile(
                        context = appContext,
                        input = input
                    )
                }
                prepared.onSuccess { archive ->
                    val chooserTitle = appContext.getString(R.string.diag_export_chooser_title)
                    val launchResult = com.example.service.DiagnosticArchiveExporter.launchShareChooser(
                        context = appContext,
                        exportResult = archive,
                        chooserTitle = chooserTitle
                    )
                    launchResult.onSuccess {
                        val sizeKb = ((archive.byteSize + 1023) / 1024).coerceAtLeast(1)
                        _uiToastEvents.tryEmit(
                            appContext.getString(R.string.diag_export_success_toast, archive.fileName, sizeKb)
                        )
                    }.onFailure { err ->
                        _uiToastEvents.tryEmit(
                            appContext.getString(
                                R.string.diag_export_failed_toast,
                                err.localizedMessage ?: "Share sheet unavailable"
                            )
                        )
                    }
                }.onFailure { err ->
                    _uiToastEvents.tryEmit(
                        appContext.getString(
                            R.string.diag_export_failed_toast,
                            err.localizedMessage ?: "Failed to bundle JSON archive"
                        )
                    )
                }
            } finally {
                _isExportingDiagnostics.value = false
            }
        }
    }

    fun selectAiProvider(provider: AiProvider) {
        viewModelScope.launch {
            settingsRepo.saveConfig { it.copy(activeAiProvider = provider) }
        }
    }

    fun updateExternalApiKeys(
        claudeKey: String,
        claudeModel: String,
        openAiKey: String,
        openAiModel: String
    ) {
        viewModelScope.launch {
            settingsRepo.saveConfig {
                it.copy(
                    claudeApiKey = claudeKey.trim(),
                    claudeModel = claudeModel.trim().ifBlank { "claude-sonnet-4-20250514" },
                    openAiApiKey = openAiKey.trim(),
                    openAiModel = openAiModel.trim().ifBlank { "gpt-4o-mini" }
                )
            }
        }
    }

    fun sendAgentMessage(prompt: String) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty() || _isAgentBusy.value) return

        val provider = config.value.activeAiProvider
        val userMsg = ChatMessage(isUser = true, text = trimmed)
        val assistantMsg = ChatMessage(
            isUser = false,
            text = "",
            providerLabel = provider.label,
            isStreaming = true
        )

        val recentContext = _chatMessages.value
            .takeLast(6)
            .joinToString("\n") { msg ->
                val role = if (msg.isUser) "User" else msg.providerLabel.ifBlank { "Assistant" }
                "$role: ${msg.text.take(300)}"
            }

        _chatMessages.update { it + userMsg + assistantMsg }
        _isAgentBusy.value = true

        viewModelScope.launch {
            val collectedTraces = mutableListOf<ToolCallTrace>()
            try {
                val result = aiOrchestrator.runAgentTurn(
                    userPrompt = trimmed,
                    conversationSummary = recentContext,
                    callbacks = AgentStepCallbacks(
                        onToolTrace = { trace ->
                            collectedTraces.add(trace)
                            updateAssistantMessage(assistantMsg.id) { current ->
                                current.copy(toolTraces = collectedTraces.toList())
                            }
                        },
                        onStreamDelta = { partial ->
                            updateAssistantMessage(assistantMsg.id) { current ->
                                current.copy(text = partial, isStreaming = true)
                            }
                        }
                    )
                )
                updateAssistantMessage(assistantMsg.id) { current ->
                    current.copy(
                        text = result.finalText,
                        toolTraces = result.toolTraces,
                        isStreaming = false,
                        isError = false
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI agent timed out", e)
                updateAssistantMessage(assistantMsg.id) { current ->
                    current.copy(
                        text = "Request timed out while waiting for ${provider.label}. Please try again.",
                        isStreaming = false,
                        isError = true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI agent request failed", e)
                updateAssistantMessage(assistantMsg.id) { current ->
                    current.copy(
                        text = e.localizedMessage ?: "AI request failed.",
                        isStreaming = false,
                        isError = true
                    )
                }
            } finally {
                _isAgentBusy.value = false
            }
        }
    }

    fun clearChat() {
        _chatMessages.value = listOf(
            ChatMessage(
                isUser = false,
                providerLabel = "Remote MCP",
                text = "Conversation reset. Ready for your next Android automation command."
            )
        )
    }

    private fun updateAssistantMessage(id: String, transform: (ChatMessage) -> ChatMessage) {
        _chatMessages.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, RemoteControlAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun isNotificationListenerEnabled(context: Context): Boolean {
        val expected = ComponentName(context, RemoteNotificationListenerService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ).orEmpty()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    override fun onCleared() {
        voiceMacroRecognizer.release()
        agentSpeechEngine.release()
        wsPingMonitor.shutdown()
        super.onCleared()
    }
}
