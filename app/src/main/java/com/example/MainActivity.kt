package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.configureAppCheck
import com.example.auth.authStateFlow
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutUser
import com.example.data.AppStateRegistry
import com.example.data.CloudSyncRepository
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.data.OAuthTokenAlertSeverity
import com.example.service.GestureMacroJsonExporter
import com.example.ui.AccessibilityVisualizerDestinationBranch
import com.example.ui.AgentDestinationBranch
import com.example.ui.AppDestination
import com.example.ui.ConnectDestinationBranch
import com.example.ui.ConnectorDiagnosticsBranch
import com.example.ui.ControlDestinationBranch
import com.example.ui.MacroRetryDestinationBranch
import com.example.ui.MainViewModel
import com.example.ui.PlaygroundDestinationBranch
import com.example.ui.PrivacyDestinationBranch
import com.example.ui.SecurityDestinationBranch
import com.example.ui.Spatial3DDashboardDestinationBranch
import com.example.ui.TelemetryLogsDestinationBranch
import androidx.compose.ui.graphics.Color
import com.example.ui.components.AccessibilityInspectorSheet
import com.example.ui.components.AnimatedContent3D
import com.example.ui.components.CyberGrid3DBackground
import com.example.ui.components.GestureMacroExportDialog
import com.example.ui.components.GestureMacroRecorderDialog
import com.example.ui.components.GestureMacroTimelineEditorDialog
import com.example.ui.components.GlobalSearchDialog
import com.example.ui.components.Icon3DAnimated
import com.example.ui.components.LiquidBottomTab
import com.example.ui.components.LiquidBottomTabs
import com.example.ui.components.LiquidGlassBackground
import com.example.ui.components.LiveHealthAlertBanner
import com.example.ui.components.OAuthTokenAlertBannerStack
import com.example.ui.components.ProvideTilt3DSensor
import com.example.ui.components.SafPermissionGuideSheet
import com.example.ui.components.SurvivalChecklistDialog
import com.example.ui.components.ThemeGlassQuickDialog
import com.example.ui.components.TunnelStatusHeaderBar
import com.example.ui.components.UpdatePromptDialog
import com.example.ui.components.blenderStudioChromeBar
import com.example.ui.components.press3D
import com.example.ui.components.selected3DNavIcon
import com.example.ui.search.GlobalSearchSnapshot
import com.example.ui.search.SearchActionTarget
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.PlaybookFlowchartScreen
import com.example.ui.theme.RemoteMcpTheme
import com.example.ui.theme.glassChromeContainerColor
import com.example.mcp.DownloadsBridgeHelper
import com.example.mcp.OpenDownloadsFilesContract
import com.example.mcp.OpenSafeDownloadsFolderContract
import com.example.mcp.TermuxBridgeClient
import com.example.automation.ClaudeWebConnectorAutomator
import com.example.automation.GeminiWebConnectorAutomator
import com.example.service.HealthAlertAction
import com.example.service.LocalPortMonitor
import com.example.service.McpServerService
import com.example.service.RuntimeHealthEvaluator
import com.example.service.SurvivalDeepLinkAction
import com.example.service.SurvivalDeepLinks
import com.example.update.UpdateCheckState
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val _incomingSharedUris = MutableStateFlow<List<Uri>>(emptyList())
    private val incomingSharedUris: StateFlow<List<Uri>> = _incomingSharedUris.asStateFlow()
    private val _pendingDeepLinkTarget = MutableStateFlow<String?>(null)
    private val pendingDeepLinkTarget: StateFlow<String?> = _pendingDeepLinkTarget.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        captureSharedIntent(intent)
        captureNotificationDeepLink(intent)

        enableEdgeToEdge()

        setContent {
            val rootConfig by AppStateRegistry.config.collectAsStateWithLifecycle()
            RemoteMcpTheme(
                themeMode = rootConfig.themeMode,
                glassStyle = rootConfig.glassStyle
            ) {
                ProvideTilt3DSensor {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        AppNavigationRoot(
                            incomingSharedUris = incomingSharedUris,
                            onConsumeSharedUris = { _incomingSharedUris.value = emptyList() },
                            pendingDeepLinkTarget = pendingDeepLinkTarget,
                            onConsumeDeepLinkTarget = { _pendingDeepLinkTarget.value = null }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureSharedIntent(intent)
        captureNotificationDeepLink(intent)
    }

    private fun captureNotificationDeepLink(intent: Intent?) {
        if (intent == null) return
        when {
            intent.getBooleanExtra(McpServerService.EXTRA_OPEN_ERROR_LOGS, false) -> {
                _pendingDeepLinkTarget.value = McpServerService.EXTRA_OPEN_ERROR_LOGS
                intent.removeExtra(McpServerService.EXTRA_OPEN_ERROR_LOGS)
            }
            intent.getBooleanExtra(McpServerService.EXTRA_OPEN_SURVIVAL_CHECKLIST, false) -> {
                _pendingDeepLinkTarget.value = McpServerService.EXTRA_OPEN_SURVIVAL_CHECKLIST
                intent.removeExtra(McpServerService.EXTRA_OPEN_SURVIVAL_CHECKLIST)
            }
            intent.getBooleanExtra(McpServerService.EXTRA_OPEN_OAUTH_SESSIONS, false) -> {
                _pendingDeepLinkTarget.value = McpServerService.EXTRA_OPEN_OAUTH_SESSIONS
                intent.removeExtra(McpServerService.EXTRA_OPEN_OAUTH_SESSIONS)
            }
        }
    }

    private fun captureSharedIntent(intent: Intent?) {
        if (intent == null) return
        val extracted = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val singleUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                singleUri?.let { extracted.add(it) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val multipleUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                multipleUris?.let { extracted.addAll(it) }
            }
        }
        if (extracted.isNotEmpty()) {
            _incomingSharedUris.value = _incomingSharedUris.value + extracted
        }
    }
}

@Composable
private fun AppNavigationRoot(
    incomingSharedUris: StateFlow<List<Uri>>,
    onConsumeSharedUris: () -> Unit,
    pendingDeepLinkTarget: StateFlow<String?>,
    onConsumeDeepLinkTarget: () -> Unit
) {
    val context = LocalContext.current
    val firebaseAvailable = remember(context) { FirebaseApp.getApps(context).isNotEmpty() }
    val auth = remember(firebaseAvailable) { if (firebaseAvailable) Firebase.auth else null }
    val authFlow = remember(auth) { auth?.authStateFlow() ?: flowOf(null) }
    val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = auth?.currentUser)
    var continueWithoutSignIn by rememberSaveable { mutableStateOf(!firebaseAvailable) }
    val user = currentUser

    if (firebaseAvailable && user == null && !continueWithoutSignIn) {
        Box(modifier = Modifier.fillMaxSize()) {
            CyberGrid3DBackground(isServerLive = false)
            AuthScreen(
                onAuthSuccess = { /* AuthStateListener updates currentUser reactively */ },
                onContinueWithoutSignIn = { continueWithoutSignIn = true }
            )
        }
    } else {
        // Key composition & ViewModel by uid (or local_guest) so signing in/out or switching accounts
        // cleanly creates/destroys Firestore listeners and never queries Firestore while signed out.
        val sessionKey = user?.uid ?: "local_guest"
        key(sessionKey) {
            val vm: MainViewModel = viewModel(
                key = sessionKey,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val cloudRepo = if (user != null) {
                            val databaseId = app.getString(R.string.firestore_database_id)
                            CloudSyncRepository(FirebaseFirestore.getInstance(databaseId))
                        } else {
                            null
                        }
                        MainViewModel(
                            appContext = app.applicationContext,
                            cloudRepository = cloudRepo,
                            currentUserId = user?.uid,
                            currentUserDisplayName = user?.displayName.orEmpty(),
                            currentUserEmail = user?.email.orEmpty()
                        )
                    }
                }
            )
            RemoteMcpAppShell(
                vm = vm,
                incomingSharedUris = incomingSharedUris,
                onConsumeSharedUris = onConsumeSharedUris,
                pendingDeepLinkTarget = pendingDeepLinkTarget,
                onConsumeDeepLinkTarget = onConsumeDeepLinkTarget,
                onSignOutToAuth = { continueWithoutSignIn = false }
            )
        }
    }
}

private data class NavItemSpec(
    val destination: AppDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val NAV_ITEMS = listOf(
    NavItemSpec(AppDestination.CONTROL, R.string.nav_control, Icons.Rounded.Router, Icons.Outlined.Router),
    NavItemSpec(AppDestination.AGENT, R.string.nav_agent, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    NavItemSpec(AppDestination.PLAYGROUND, R.string.nav_playground, Icons.Rounded.Terminal, Icons.Outlined.Terminal),
    NavItemSpec(AppDestination.CONNECT, R.string.nav_connect, Icons.Rounded.Hub, Icons.Outlined.Hub),
    NavItemSpec(AppDestination.PRIVACY, R.string.nav_privacy, Icons.Rounded.Shield, Icons.Outlined.Shield)
)

@Composable
private fun RemoteMcpAppShell(
    vm: MainViewModel,
    incomingSharedUris: StateFlow<List<Uri>>,
    onConsumeSharedUris: () -> Unit,
    pendingDeepLinkTarget: StateFlow<String?>,
    onConsumeDeepLinkTarget: () -> Unit,
    onSignOutToAuth: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var showSafPermissionGuide by rememberSaveable { mutableStateOf(false) }
    var showThemeSwitcherDialog by rememberSaveable { mutableStateOf(false) }
    var showGlobalSearch by rememberSaveable { mutableStateOf(false) }
    var showSurvivalChecklist by rememberSaveable { mutableStateOf(false) }
    var openImportPortsOnShow by rememberSaveable { mutableStateOf(false) }
    var dismissedHealthAlertIds by remember { mutableStateOf(setOf<String>()) }
    var memorySnapshot by remember { mutableStateOf(RuntimeHealthEvaluator.readMemorySnapshot(context)) }
    val isHyperOsDevice = remember { RuntimeHealthEvaluator.isXiaomiOrHyperOs() }

    fun triggerGoogleSignIn() {
        if (isSigningIn) return
        authError = null
        isSigningIn = true
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                isSigningIn = false
            },
            onAuthError = { err ->
                isSigningIn = false
                authError = err
            },
            scope = scope,
            onAuthCancelled = {
                isSigningIn = false
            }
        )
    }

    val selectedDest by vm.selectedDestination.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val stats by vm.runtimeStats.collectAsStateWithLifecycle()
    val pendingApprovals by vm.pendingApprovals.collectAsStateWithLifecycle()
    val authorizedClients by vm.authorizedClients.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val otaDownloadState by vm.otaDownloadState.collectAsStateWithLifecycle()
    val showUpdatePrompt by vm.showUpdatePromptDialog.collectAsStateWithLifecycle()
    val hasAppUpdate = updateState is UpdateCheckState.UpdateAvailable
    val tunnelProbeState by vm.tunnelProbeState.collectAsStateWithLifecycle()
    val oauthTokenAlerts by vm.oauthTokenAlerts.collectAsStateWithLifecycle()
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val termuxStatus by vm.termuxBridgeStatus.collectAsStateWithLifecycle()
    val liveTelemetryLogs by vm.telemetryEventLogs.collectAsStateWithLifecycle()

    val rawHealthAlerts = remember(
        config,
        stats.isRunning,
        stats.tunnelStatus,
        stats.tunnelError,
        stats.lastError,
        stats.activeRelayLabel,
        readiness,
        termuxStatus,
        liveTelemetryLogs,
        memorySnapshot
    ) {
        RuntimeHealthEvaluator.evaluateAlerts(
            config = config,
            stats = stats,
            readiness = readiness,
            termuxStatus = termuxStatus,
            telemetryLogs = liveTelemetryLogs,
            memory = memorySnapshot
        )
    }

    // Automatically un-dismiss any alert that resolves so future regressions re-appear immediately.
    LaunchedEffect(rawHealthAlerts) {
        val activeIds = rawHealthAlerts.mapTo(mutableSetOf()) { it.id }
        val pruned = dismissedHealthAlertIds.intersect(activeIds)
        if (pruned != dismissedHealthAlertIds) {
            dismissedHealthAlertIds = pruned
        }
    }

    val visibleHealthAlerts = remember(rawHealthAlerts, dismissedHealthAlertIds) {
        rawHealthAlerts.filterNot { it.id in dismissedHealthAlertIds }
    }

    val survivalChecklistItems = remember(
        config,
        stats.isRunning,
        stats.tunnelStatus,
        readiness,
        termuxStatus,
        memorySnapshot,
        isHyperOsDevice
    ) {
        RuntimeHealthEvaluator.buildSurvivalChecklist(
            config = config,
            stats = stats,
            readiness = readiness,
            termuxStatus = termuxStatus,
            memory = memorySnapshot,
            isHyperOsDevice = isHyperOsDevice
        )
    }

    val watchdogCopiedMsg = stringResource(R.string.survival_watchdog_copied)
    val localHttpCopiedMsg = stringResource(R.string.survival_local_http_copied)

    fun copyPlainText(label: String, text: String, toast: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
    }

    fun handleHealthAlertAction(action: HealthAlertAction) {
        when (action) {
            HealthAlertAction.ReconnectTunnel -> vm.reconnectBuiltInTunnel()
            HealthAlertAction.OpenSurvivalChecklist -> {
                memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                showSurvivalChecklist = true
            }
            HealthAlertAction.OpenBatteryUnrestricted -> SurvivalDeepLinks.openUnrestrictedBattery(context)
            HealthAlertAction.CopyTermuxWatchdog -> {
                copyPlainText(
                    "Termux Watchdog",
                    TermuxBridgeClient.buildTermuxSetupCommand(config.termuxBridge),
                    watchdogCopiedMsg
                )
            }
            HealthAlertAction.CopyLocalHttpUrl -> {
                copyPlainText("Local HTTP URL", "http://127.0.0.1:${config.port}", localHttpCopiedMsg)
            }
            HealthAlertAction.OpenTermuxApp -> vm.openTermuxApp()
            HealthAlertAction.PingTunnel -> vm.pingConfiguredTunnel()
            HealthAlertAction.OpenErrorLogs -> vm.openTelemetryLogsScreen(warningsOnly = true)
        }
    }

    fun handleSurvivalAction(action: SurvivalDeepLinkAction) {
        when (action) {
            SurvivalDeepLinkAction.IGNORE_BATTERY_OPTIMIZATIONS -> SurvivalDeepLinks.openUnrestrictedBattery(context)
            SurvivalDeepLinkAction.HYPEROS_AUTOSTART -> SurvivalDeepLinks.openHyperOsAutostart(context)
            SurvivalDeepLinkAction.HYPEROS_BATTERY_SAVER -> SurvivalDeepLinks.openHyperOsBatterySaver(context)
            SurvivalDeepLinkAction.APP_INFO_SELF -> SurvivalDeepLinks.openAppInfo(context, context.packageName)
            SurvivalDeepLinkAction.TERMUX_APP_INFO -> SurvivalDeepLinks.openAppInfo(context, TermuxBridgeClient.TERMUX_PACKAGE)
            SurvivalDeepLinkAction.OPEN_TERMUX -> SurvivalDeepLinks.openTermux(context)
            SurvivalDeepLinkAction.COPY_TERMUX_WATCHDOG -> {
                copyPlainText(
                    "Termux Watchdog",
                    TermuxBridgeClient.buildTermuxSetupCommand(config.termuxBridge),
                    watchdogCopiedMsg
                )
            }
            SurvivalDeepLinkAction.COPY_LOCAL_HTTP_URL -> {
                copyPlainText("Local HTTP URL", "http://127.0.0.1:${config.port}", localHttpCopiedMsg)
            }
            SurvivalDeepLinkAction.OPEN_CHROME_SETTINGS -> SurvivalDeepLinks.openChrome(context)
            SurvivalDeepLinkAction.ACCESSIBILITY_SETTINGS -> SurvivalDeepLinks.openAccessibilitySettings(context)
            SurvivalDeepLinkAction.RECONNECT_TUNNEL -> vm.reconnectBuiltInTunnel()
        }
    }

    LaunchedEffect(vm) {
        vm.uiToastEvents.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
    val deepLinkTarget by pendingDeepLinkTarget.collectAsStateWithLifecycle()
    LaunchedEffect(deepLinkTarget) {
        when (deepLinkTarget) {
            McpServerService.EXTRA_OPEN_ERROR_LOGS -> {
                vm.openTelemetryLogsScreen(warningsOnly = true)
                onConsumeDeepLinkTarget()
            }
            McpServerService.EXTRA_OPEN_SURVIVAL_CHECKLIST -> {
                memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                showSurvivalChecklist = true
                onConsumeDeepLinkTarget()
            }
            McpServerService.EXTRA_OPEN_OAUTH_SESSIONS -> {
                vm.openSecuritySessionsTab()
                onConsumeDeepLinkTarget()
            }
        }
    }
    val accessibilityTelemetry by vm.accessibilityTelemetry.collectAsStateWithLifecycle()
    val gestureVisualEvents by vm.gestureVisualEvents.collectAsStateWithLifecycle()
    val latestScreenSnapshot by vm.latestScreenSnapshot.collectAsStateWithLifecycle()
    val showAccessibilityInspector by vm.showAccessibilityInspector.collectAsStateWithLifecycle()
    val accessibilitySnapshot by vm.accessibilitySnapshot.collectAsStateWithLifecycle()
    val selectedNodeInspectionJson by vm.selectedNodeInspectionJson.collectAsStateWithLifecycle()
    val accessibilityTestStatus by vm.accessibilityTestStatus.collectAsStateWithLifecycle()
    val gestureMacros by vm.gestureMacros.collectAsStateWithLifecycle()
    val voiceMacroState by vm.voiceMacroState.collectAsStateWithLifecycle()
    val agentVoiceState by vm.agentVoiceState.collectAsStateWithLifecycle()
    val showGestureMacroRecorder by vm.showGestureMacroRecorder.collectAsStateWithLifecycle()
    val editingTimelineMacro by vm.editingTimelineMacro.collectAsStateWithLifecycle()
    val exportingGestureMacros by vm.exportingGestureMacros.collectAsStateWithLifecycle()
    val existingLibraryTags = remember(gestureMacros) {
        GestureMacroCodec.collectLibraryTags(gestureMacros).map { it.first }
    }
    var pendingSafSaveMacros by remember { mutableStateOf<List<GestureMacro>>(emptyList()) }
    var pendingMicPermissionForAgent by remember { mutableStateOf(false) }

    val pendingShared by incomingSharedUris.collectAsStateWithLifecycle()
    LaunchedEffect(pendingShared) {
        if (pendingShared.isNotEmpty()) {
            vm.importSharedFilesForClaude(pendingShared)
            onConsumeSharedUris()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        vm.refreshReadiness()
    }

    val mountPhoneFolderLauncher = rememberLauncherForActivityResult(
        contract = OpenSafeDownloadsFolderContract()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.mountPhoneFolder(treeUri)
        }
    }

    val pickPhoneFilesLauncher = rememberLauncherForActivityResult(
        contract = OpenDownloadsFilesContract()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            vm.mountPhoneFiles(uris)
        }
    }

    val saveMacroJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val toSave = pendingSafSaveMacros
        pendingSafSaveMacros = emptyList()
        if (uri != null && toSave.isNotEmpty()) {
            vm.saveGestureMacrosToSafUri(uri, toSave)
        }
    }

    val importMacroJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importGestureMacrosFromSafUri(uri)
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (pendingMicPermissionForAgent) {
            pendingMicPermissionForAgent = false
            vm.onAgentMicPermissionResult(granted)
        } else {
            vm.onRecordAudioPermissionResult(granted)
        }
    }

    fun handleToggleVoiceListening() {
        if (voiceMacroState.isActivelyListening) {
            vm.stopVoiceMacroListening()
        } else if (!vm.hasMicrophonePermission()) {
            pendingMicPermissionForAgent = false
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            vm.startVoiceMacroListening()
        }
    }

    fun handleToggleAgentVoiceListening() {
        if (agentVoiceState.isListening) {
            vm.stopAgentVoiceListening()
        } else if (!vm.hasMicrophonePermission()) {
            pendingMicPermissionForAgent = true
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            vm.startAgentVoiceListening()
        }
    }

    fun launchSafeDownloadsFolderPicker() {
        scope.launch {
            withContext(Dispatchers.IO) {
                DownloadsBridgeHelper.ensureSafeDownloadsSubfolder(context)
            }
            mountPhoneFolderLauncher.launch(DownloadsBridgeHelper.safeDownloadsSubfolderDocumentUri)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshReadiness()
                vm.refreshDeviceDownloads()
                vm.refreshTermuxBridgeOnResume()
                vm.refreshShizukuStatus()
                vm.refreshVoiceRecognitionCapabilities()
                vm.autoResumeImportantFunctionsIfNeeded()
                memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (selectedDest != AppDestination.CONTROL) {
        BackHandler {
            when (selectedDest) {
                AppDestination.SECURITY -> vm.closeSecurityScreen()
                AppDestination.TELEMETRY_LOGS -> vm.closeTelemetryLogsScreen()
                AppDestination.MACRO_RETRY_CONFIG -> vm.closeMacroRetryConfigScreen()
                AppDestination.ACCESSIBILITY_VISUALIZER -> vm.closeAccessibilityVisualizer()
                AppDestination.CONNECTOR_DIAGNOSTICS -> vm.closeConnectorDiagnostics()
                AppDestination.PLAYBOOK_FLOWCHART -> vm.selectDestination(AppDestination.CONTROL)
                AppDestination.SPATIAL_3D_DASHBOARD -> vm.closeSpatial3DDashboard()
                else -> vm.selectDestination(AppDestination.CONTROL)
            }
        }
    }

    fun launchSystemSettings(action: String) {
        runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    val availableUpdate = updateState as? UpdateCheckState.UpdateAvailable
    if (showUpdatePrompt && availableUpdate != null) {
        UpdatePromptDialog(
            updateAvailable = availableUpdate,
            onDismissLater = vm::dismissUpdatePrompt,
            onSkipVersion = vm::skipUpdateVersion,
            onViewAllUpdates = vm::openUpdatesSection,
            otaDownloadState = otaDownloadState,
            onDownloadAndInstall = { release -> vm.downloadAndInstallUpdate(release, context) },
            onCancelDownload = vm::cancelOtaDownload,
            onInstallApk = { apkFile -> vm.installDownloadedApk(context, apkFile) },
            onOpenInstallPermission = { vm.openUnknownAppSourcesSettings(context) }
        )
    }

    if (showAccessibilityInspector) {
        AccessibilityInspectorSheet(
            telemetry = accessibilityTelemetry,
            snapshot = accessibilitySnapshot ?: latestScreenSnapshot,
            gestureEvents = gestureVisualEvents,
            gestureAudioEnabled = config.gestureAudioEnabled,
            gestureHapticsEnabled = config.gestureHapticsEnabled,
            onToggleGestureAudio = vm::toggleGestureAudio,
            onToggleGestureHaptics = vm::toggleGestureHaptics,
            selectedNodeJson = selectedNodeInspectionJson,
            testStatus = accessibilityTestStatus,
            onInspectNodes = vm::scanLiveAccessibilityNodes,
            onSelectNode = vm::inspectAccessibilityNode,
            onClearSelectedNode = vm::clearSelectedNodeInspection,
            onRunGestureTest = vm::runAccessibilityGestureSelfTest,
            onPreviewTap = vm::dispatchPreviewTap,
            onPreviewSwipe = vm::dispatchPreviewSwipe,
            onClearGestures = vm::clearGestureVisualEvents,
            onOpenAccessibilitySettings = { launchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            onOpenVisualizer = vm::openAccessibilityVisualizer,
            onDismiss = vm::closeAccessibilityInspector
        )
    }

    if (showSafPermissionGuide) {
        SafPermissionGuideSheet(
            mountedFolders = config.mountedPhoneFolders,
            mountedFiles = config.mountedPhoneFiles,
            onPickPhoneFiles = { pickPhoneFilesLauncher.launch(arrayOf("*/*")) },
            onMountPhoneFolder = ::launchSafeDownloadsFolderPicker,
            onDismiss = { showSafPermissionGuide = false }
        )
    }

    if (showThemeSwitcherDialog) {
        ThemeGlassQuickDialog(
            themeMode = config.themeMode,
            glassStyle = config.glassStyle,
            onSelectThemeMode = vm::updateThemeMode,
            onSelectGlassStyle = vm::updateGlassStyle,
            onResetDefaults = vm::resetThemeAndGlassDefaults,
            onDismiss = { showThemeSwitcherDialog = false }
        )
    }

    if (showSurvivalChecklist) {
        val checklistTelemetryLogs by vm.telemetryEventLogs.collectAsStateWithLifecycle()
        SurvivalChecklistDialog(
            items = survivalChecklistItems,
            memory = memorySnapshot,
            isHyperOsDevice = isHyperOsDevice,
            copyableReport = remember(config, stats, readiness, termuxStatus, memorySnapshot, rawHealthAlerts) {
                RuntimeHealthEvaluator.buildCopyableSurvivalReport(
                    config = config,
                    stats = stats,
                    readiness = readiness,
                    termuxStatus = termuxStatus,
                    memory = memorySnapshot,
                    alerts = rawHealthAlerts
                )
            },
            tunnelStatus = stats.tunnelStatus,
            activeRelayLabel = stats.activeRelayLabel,
            tunnelError = stats.tunnelError ?: stats.lastError,
            recentLogs = checklistTelemetryLogs,
            startWithImportDialogOpen = openImportPortsOnShow,
            onRunAction = ::handleSurvivalAction,
            onRefresh = {
                memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                vm.refreshReadiness()
                vm.refreshTermuxBridgeOnResume()
            },
            onDismiss = {
                showSurvivalChecklist = false
                openImportPortsOnShow = false
            }
        )
    }

    if (showGlobalSearch) {
        val telemetryLogs by vm.telemetryEventLogs.collectAsStateWithLifecycle()
        val auditLogs by vm.auditLogs.collectAsStateWithLifecycle()
        val deviceDownloads by vm.deviceDownloads.collectAsStateWithLifecycle()
        val vfsEntries by vm.vfsEntries.collectAsStateWithLifecycle()
        val termuxHistory by vm.termuxCommandHistory.collectAsStateWithLifecycle()
        val urlCopiedMsg = stringResource(R.string.global_search_url_copied)

        val searchSnapshot = remember(
            stats.isRunning,
            gestureMacros,
            telemetryLogs,
            auditLogs,
            deviceDownloads,
            vfsEntries,
            authorizedClients,
            termuxHistory
        ) {
            GlobalSearchSnapshot(
                isServerRunning = stats.isRunning,
                gestureMacros = gestureMacros,
                telemetryLogs = telemetryLogs,
                auditLogs = auditLogs,
                deviceDownloads = deviceDownloads,
                vfsEntries = vfsEntries,
                authorizedClients = authorizedClients,
                termuxHistory = termuxHistory
            )
        }

        GlobalSearchDialog(
            snapshot = searchSnapshot,
            onSelectTarget = { target ->
                when (target) {
                    is SearchActionTarget.NavigateDestination -> vm.selectDestination(target.destination)
                    SearchActionTarget.OpenTunnelConfig -> vm.openTunnelConfigSection()
                    SearchActionTarget.OpenUpdates -> vm.openUpdatesSection()
                    SearchActionTarget.OpenSecuritySessions -> vm.openSecuritySessionsTab()
                    SearchActionTarget.OpenConnectorDiagnostics -> vm.openConnectorDiagnostics()
                    SearchActionTarget.OpenAccessibilityInspector -> vm.openAccessibilityInspector()
                    SearchActionTarget.OpenGestureRecorder -> vm.openGestureMacroRecorder()
                    SearchActionTarget.OpenThemeSwitcher -> showThemeSwitcherDialog = true
                    is SearchActionTarget.OpenToolPlayground -> vm.openToolInPlayground(target.toolName)
                    is SearchActionTarget.OpenPlaybook -> vm.openPlaybookScreen()
                    is SearchActionTarget.PlayGestureMacro -> {
                        gestureMacros.firstOrNull { it.id == target.macroId }?.let { macro ->
                            vm.playGestureMacro(macro)
                        }
                    }
                    is SearchActionTarget.OpenTelemetryLogs -> vm.openTelemetryLogsScreen(target.category)
                    is SearchActionTarget.PreviewDownload -> {
                        vm.selectDestination(AppDestination.CONTROL)
                        deviceDownloads.firstOrNull { it.id == target.entryId }?.let { entry ->
                            vm.previewDeviceDownload(entry)
                        }
                    }
                    is SearchActionTarget.PreviewVfsFile -> {
                        vm.selectDestination(AppDestination.CONTROL)
                        vm.previewVfsFile(target.virtualPath)
                    }
                    is SearchActionTarget.RunPhoneSearch -> {
                        vm.selectDestination(AppDestination.CONTROL)
                        vm.runQuickPhoneSearch(target.query, searchInsideApks = false)
                    }
                    SearchActionTarget.ToggleServer -> vm.toggleServer()
                    SearchActionTarget.PingTunnel -> vm.pingConfiguredTunnel()
                    SearchActionTarget.ReconnectTunnel -> vm.reconnectBuiltInTunnel()
                    SearchActionTarget.CheckUpdates -> {
                        vm.openUpdatesSection()
                        vm.checkForAppUpdates()
                    }
                    SearchActionTarget.OpenSurvivalChecklist -> {
                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                        showSurvivalChecklist = true
                    }
                    SearchActionTarget.OpenErrorLogs -> vm.openTelemetryLogsScreen(warningsOnly = true)
                    SearchActionTarget.ExtendExpiringToken -> vm.extendNextExpiringOAuthSession()
                    SearchActionTarget.ShareRecoverySummary -> {
                        val summary = LocalPortMonitor.buildShareableRecoverySummary(
                            memory = RuntimeHealthEvaluator.readMemorySnapshot(context),
                            tunnelStatus = stats.tunnelStatus,
                            activeRelayLabel = stats.activeRelayLabel,
                            tunnelError = stats.tunnelError ?: stats.lastError,
                            ports = LocalPortMonitor.loadPorts(context),
                            probeResults = emptyMap(),
                            failureStates = LocalPortMonitor.loadFailureStates(context),
                            recoveryHistory = LocalPortMonitor.loadRecoveryHistory(context),
                            recentLogs = telemetryLogs,
                            checkStatus = LocalPortMonitor.loadRecoveryCheckStatus(context),
                            failoverState = com.example.service.TunnelFailoverController.loadState(context),
                            uptimeStats = LocalPortMonitor.loadUptimeStats(context)
                        )
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Remote MCP Crash & Recovery Summary")
                            putExtra(Intent.EXTRA_TEXT, summary)
                        }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(shareIntent, context.getString(R.string.port_monitor_share_chooser))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.onFailure {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Crash & Recovery Summary", summary))
                            Toast.makeText(context, context.getString(R.string.survival_report_copied), Toast.LENGTH_SHORT).show()
                        }
                    }
                    SearchActionTarget.RunRecoveryCheck -> {
                        McpServerService.runRecoveryCheck(context)
                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                        showSurvivalChecklist = true
                        Toast.makeText(
                            context,
                            context.getString(R.string.port_monitor_run_check_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    SearchActionTarget.SwitchBackupRelay -> {
                        McpServerService.switchToBackupRelay(context)
                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                        showSurvivalChecklist = true
                        Toast.makeText(
                            context,
                            context.getString(R.string.failover_switch_backup_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    SearchActionTarget.ExportPortsJson -> {
                        val json = LocalPortMonitor.exportPortsJsonSafe(LocalPortMonitor.loadPorts(context))
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "remote_mcp_ports_safe.json")
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(shareIntent, context.getString(R.string.port_json_export_chooser))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.onFailure {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Monitored Ports JSON", json))
                            Toast.makeText(context, context.getString(R.string.port_json_export_copied), Toast.LENGTH_SHORT).show()
                        }
                    }
                    SearchActionTarget.ImportPortsJson -> {
                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                        openImportPortsOnShow = true
                        showSurvivalChecklist = true
                    }
                    SearchActionTarget.SnoozeAlertsOneHour -> {
                        com.example.service.TunnelFailoverController.snoozeAlertsFor(context)
                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                        showSurvivalChecklist = true
                        Toast.makeText(
                            context,
                            context.getString(R.string.alerts_snoozed_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    SearchActionTarget.ReturnPrimaryRelay -> {
                        McpServerService.returnToPrimaryRelay(context)
                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                        showSurvivalChecklist = true
                        Toast.makeText(
                            context,
                            context.getString(R.string.failover_return_primary_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    SearchActionTarget.AutoConnectGeminiWeb -> {
                        showGlobalSearch = false
                        Toast.makeText(context, R.string.gemini_auto_connect_starting, Toast.LENGTH_SHORT).show()
                        GeminiWebConnectorAutomator.launchAutoConnect(context, config, stats) { res ->
                            val toastText = if (res.success) {
                                context.getString(R.string.gemini_auto_connect_success_toast)
                            } else {
                                res.message
                            }
                            Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
                        }
                    }
                    SearchActionTarget.AutoConnectClaudeWeb -> {
                        showGlobalSearch = false
                        Toast.makeText(context, R.string.claude_auto_connect_starting, Toast.LENGTH_SHORT).show()
                        ClaudeWebConnectorAutomator.launchAutoConnect(context, config, stats) { res ->
                            val toastText = if (res.success) {
                                context.getString(R.string.claude_auto_connect_success_toast)
                            } else {
                                res.message
                            }
                            Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
                        }
                    }
                    SearchActionTarget.CopyEndpointUrl -> {
                        val endpoint = config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl)
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("MCP Endpoint URL", endpoint))
                        Toast.makeText(context, urlCopiedMsg, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { showGlobalSearch = false }
        )
    }

    if (showGestureMacroRecorder) {
        GestureMacroRecorderDialog(
            latestScreenSnapshot = accessibilitySnapshot ?: latestScreenSnapshot,
            existingLibraryTags = existingLibraryTags,
            onSaveMacro = vm::saveGestureMacro,
            onSaveAndReplayMacro = vm::saveAndReplayGestureMacro,
            onDismiss = vm::closeGestureMacroRecorder
        )
    }

    editingTimelineMacro?.let { macroToEdit ->
        GestureMacroTimelineEditorDialog(
            macro = macroToEdit,
            existingLibraryTags = existingLibraryTags,
            onSaveMacro = vm::updateGestureMacro,
            onDismiss = vm::closeGestureTimelineEditor
        )
    }

    exportingGestureMacros?.let { initialExportSelection ->
        val shareChooserTitle = stringResource(R.string.gesture_export_chooser_title)
        GestureMacroExportDialog(
            allMacros = gestureMacros,
            initialSelection = initialExportSelection,
            onShareJsonFile = { selected ->
                vm.shareGestureMacrosAsJsonFile(selected, shareChooserTitle)
            },
            onSaveJsonFile = { selected ->
                pendingSafSaveMacros = selected
                saveMacroJsonLauncher.launch(GestureMacroJsonExporter.buildSuggestedFileName(selected))
            },
            onCopyJson = { jsonText, count ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText("Gesture Macros JSON", jsonText))
                vm.notifyGestureJsonCopied(count)
            },
            onDismiss = vm::closeGestureMacroExport
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        LiquidGlassBackground(
            modifier = Modifier.fillMaxSize(),
            ambientMesh = { CyberGrid3DBackground(isServerLive = stats.isRunning) },
            content = {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TunnelStatusHeaderBar(
                    config = config,
                    stats = stats,
                    probeState = tunnelProbeState,
                    activeSessionCount = authorizedClients.size + pendingApprovals.size,
                    tokenAlertCount = oauthTokenAlerts.size,
                    hasCriticalTokenAlert = oauthTokenAlerts.any { it.severity == OAuthTokenAlertSeverity.REAUTH_REQUIRED },
                    isSecurityScreenOpen = selectedDest == AppDestination.SECURITY,
                    onPingNow = vm::pingConfiguredTunnel,
                    onRunBurstTest = vm::runTunnelBurstTest,
                    onToggleAutoMonitor = vm::toggleTunnelAutoMonitor,
                    onStartServer = vm::toggleServer,
                    onOpenTunnelConfig = vm::openTunnelConfigSection,
                    onOpenSecurityVault = {
                        if (selectedDest == AppDestination.SECURITY) {
                            vm.closeSecurityScreen()
                        } else if (oauthTokenAlerts.isNotEmpty()) {
                            vm.openSecuritySessionsTab()
                        } else {
                            vm.openSecurityScreen()
                        }
                    },
                    onOpenGlobalSearch = { showGlobalSearch = true },
                    onOpenThemeSwitcher = { showThemeSwitcherDialog = true }
                )
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                if (useRail) {
                    NavigationRail(
                        modifier = Modifier.blenderStudioChromeBar(isTopBar = false),
                        containerColor = glassChromeContainerColor()
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = selectedDest == item.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { vm.selectDestination(item.destination) },
                                modifier = Modifier
                                    .press3D(pressScale = 0.92f)
                                    .testTag("nav_rail_${item.destination.route}"),
                                icon = {
                                    NavIconWithBadge(
                                        item = item,
                                        selected = selected,
                                        pendingCount = when (item.destination) {
                                            AppDestination.CONTROL -> pendingApprovals.size
                                            AppDestination.CONNECT -> if (hasAppUpdate) 1 else 0
                                            else -> 0
                                        }
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) }
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    LiveHealthAlertBanner(
                        alerts = visibleHealthAlerts,
                        onExecuteAction = ::handleHealthAlertAction,
                        onDismissAlert = { id -> dismissedHealthAlertIds = dismissedHealthAlertIds + id },
                        onOpenChecklist = {
                            memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                            showSurvivalChecklist = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    OAuthTokenAlertBannerStack(
                        alerts = oauthTokenAlerts,
                        autoRefreshEnabled = config.oauthSecurity.autoRotateExpiringTokens,
                        onToggleAutoRefresh = vm::toggleOAuthAutoRefresh,
                        onRefreshSession = vm::refreshOAuthSession,
                        onExtendSession = vm::extendOAuthSession,
                        onReauthenticateClient = vm::reauthenticateOAuthClient,
                        onOpenSecuritySessions = vm::openSecuritySessionsTab,
                        onDismissAlert = vm::dismissOAuthTokenAlert,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AnimatedContent3D(
                            targetState = selectedDest,
                            directionOf = { initial, target -> target.ordinal.compareTo(initial.ordinal) },
                            label = "main_nav_3d"
                        ) { dest ->
                            when (dest) {
                                AppDestination.CONTROL -> ControlDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    tunnelProbeState = tunnelProbeState,
                                    pendingApprovals = pendingApprovals,
                                    isSigningIn = isSigningIn,
                                    authError = authError,
                                    onDismissAuthError = { authError = null },
                                    onSignInWithGoogle = ::triggerGoogleSignIn,
                                    onSignOut = {
                                        onSignOutToAuth()
                                        signOutUser(credentialManager, scope)
                                    },
                                    onLaunchSystemSettings = ::launchSystemSettings,
                                    onRequestPostNotifications = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onPickPhoneFiles = { pickPhoneFilesLauncher.launch(arrayOf("*/*")) },
                                    onMountPhoneFolder = ::launchSafeDownloadsFolderPicker,
                                    onOpenSafGuide = { showSafPermissionGuide = true },
                                    onToggleVoiceListening = ::handleToggleVoiceListening,
                                    onImportGestureMacrosJson = {
                                        importMacroJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    },
                                    onOpenSurvivalChecklist = {
                                        memorySnapshot = RuntimeHealthEvaluator.readMemorySnapshot(context)
                                        showSurvivalChecklist = true
                                    }
                                )

                                AppDestination.AGENT -> AgentDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    onSignInWithGoogle = ::triggerGoogleSignIn,
                                    onToggleVoiceListening = ::handleToggleAgentVoiceListening
                                )

                                AppDestination.PLAYGROUND -> PlaygroundDestinationBranch(
                                    vm = vm,
                                    config = config
                                )

                                AppDestination.CONNECT -> ConnectDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    tunnelProbeState = tunnelProbeState,
                                    authorizedClients = authorizedClients,
                                    updateState = updateState
                                )

                                AppDestination.PRIVACY -> PrivacyDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    tunnelProbeState = tunnelProbeState,
                                    authorizedClients = authorizedClients
                                )

                                AppDestination.SECURITY -> SecurityDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    activeSessions = authorizedClients,
                                    pendingApprovals = pendingApprovals
                                )

                                AppDestination.TELEMETRY_LOGS -> TelemetryLogsDestinationBranch(vm = vm)

                                AppDestination.MACRO_RETRY_CONFIG -> MacroRetryDestinationBranch(
                                    vm = vm,
                                    config = config
                                )

                                AppDestination.ACCESSIBILITY_VISUALIZER -> AccessibilityVisualizerDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    onOpenAccessibilitySettings = { launchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
                                )

                                AppDestination.CONNECTOR_DIAGNOSTICS -> ConnectorDiagnosticsBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats
                                )

                                AppDestination.PLAYBOOK_FLOWCHART -> PlaybookFlowchartScreen(
                                    onBack = { vm.selectDestination(AppDestination.CONTROL) },
                                    vm = vm
                                )

                                AppDestination.SPATIAL_3D_DASHBOARD -> Spatial3DDashboardDestinationBranch(
                                    vm = vm,
                                    config = config,
                                    stats = stats,
                                    activeClientCount = authorizedClients.size + pendingApprovals.size,
                                    onOpenAccessibilitySettings = { launchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
                                )
                            }
                        }
                    }
                }
            }
        }
            },
            floatingOverlay = {
                if (!useRail) {
                    val activeNavIndex = NAV_ITEMS.indexOfFirst { it.destination == selectedDest }.coerceAtLeast(0)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        LiquidBottomTabs(
                            selectedTabIndex = { activeNavIndex },
                            onTabSelected = { idx ->
                                NAV_ITEMS.getOrNull(idx)?.let { vm.selectDestination(it.destination) }
                            },
                            tabsCount = NAV_ITEMS.size,
                            accentColor = MaterialTheme.colorScheme.primary,
                            capsuleHeight = 64.dp,
                            modifier = Modifier
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                        ) {
                            NAV_ITEMS.forEach { item ->
                                val selected = selectedDest == item.destination
                                LiquidBottomTab(
                                    selected = selected,
                                    onClick = { vm.selectDestination(item.destination) },
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("nav_${item.destination.route}"),
                                    icon = {
                                        NavIconWithBadge(
                                            item = item,
                                            selected = selected,
                                            pendingCount = when (item.destination) {
                                                AppDestination.CONTROL -> pendingApprovals.size
                                                AppDestination.CONNECT -> if (hasAppUpdate) 1 else 0
                                                else -> 0
                                            }
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(item.labelRes),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun NavIconWithBadge(
    item: NavItemSpec,
    selected: Boolean,
    pendingCount: Int
) {
    BadgedBox(
        badge = {
            if (pendingCount > 0) {
                Badge { Text(pendingCount.toString()) }
            }
        },
        modifier = Modifier.selected3DNavIcon(selected)
    ) {
        if (selected) {
            Icon3DAnimated(
                imageVector = item.selectedIcon,
                contentDescription = stringResource(item.labelRes),
                containerSize = 30.dp,
                iconSize = 18.dp,
                accentColor = MaterialTheme.colorScheme.primary,
                secondaryColor = MaterialTheme.colorScheme.secondary,
                showOrbitRing = true,
                active = true,
                phaseOffset = item.destination.ordinal * 0.8f
            )
        } else {
            Icon3DAnimated(
                imageVector = item.unselectedIcon,
                contentDescription = stringResource(item.labelRes),
                containerSize = 26.dp,
                iconSize = 18.dp,
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                secondaryColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                showOrbitRing = false,
                active = false,
                phaseOffset = item.destination.ordinal * 0.8f
            )
        }
    }
}
