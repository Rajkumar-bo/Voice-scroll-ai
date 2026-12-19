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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.data.AuditLogEntry
import com.example.data.CloudSyncRepository
import com.example.data.CloudUiState
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.data.OAuthTokenAlertSeverity
import com.example.service.GestureMacroJsonExporter
import com.example.ui.AppDestination
import com.example.ui.MainViewModel
import androidx.compose.ui.graphics.Color
import com.example.ui.components.AccessibilityInspectorSheet
import com.example.ui.components.AnimatedContent3D
import com.example.ui.components.CyberGrid3DBackground
import com.example.ui.components.GestureMacroExportDialog
import com.example.ui.components.GestureMacroRecorderDialog
import com.example.ui.components.GestureMacroTimelineEditorDialog
import com.example.ui.components.Icon3DAnimated
import com.example.ui.components.OAuthTokenAlertBannerStack
import com.example.ui.components.ProvideTilt3DSensor
import com.example.ui.components.SafPermissionGuideSheet
import com.example.ui.components.TunnelStatusHeaderBar
import com.example.ui.components.UpdatePromptDialog
import com.example.ui.components.press3D
import com.example.ui.components.selected3DNavIcon
import com.example.ui.screens.AccessibilityVisualizerScreen
import com.example.ui.screens.AiAgentScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ConnectAndToolsScreen
import com.example.ui.screens.ConnectorDiagnosticsScreen
import com.example.ui.screens.ControlDashboardScreen
import com.example.ui.screens.MacroRetryConfigScreen
import com.example.ui.screens.McpPlaygroundScreen
import com.example.ui.screens.PrivacyAndLogsScreen
import com.example.ui.screens.PlaybookFlowchartScreen
import com.example.ui.screens.SecurityAndTokensScreen
import com.example.ui.screens.Spatial3DDashboardScreen
import com.example.ui.screens.TelemetryLogsScreen
import com.example.ui.theme.RemoteMcpTheme
import com.example.mcp.DownloadsBridgeHelper
import com.example.mcp.OpenDownloadsFilesContract
import com.example.mcp.OpenSafeDownloadsFolderContract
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)
        captureSharedIntent(intent)

        enableEdgeToEdge()

        setContent {
            RemoteMcpTheme(darkTheme = true) {
                ProvideTilt3DSensor {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        AppNavigationRoot(
                            incomingSharedUris = incomingSharedUris,
                            onConsumeSharedUris = { _incomingSharedUris.value = emptyList() }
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
    onConsumeSharedUris: () -> Unit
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
    onSignOutToAuth: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var showSafPermissionGuide by rememberSaveable { mutableStateOf(false) }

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
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val pendingApprovals by vm.pendingApprovals.collectAsStateWithLifecycle()
    val authorizedClients by vm.authorizedClients.collectAsStateWithLifecycle()
    val localAuditLogs by vm.auditLogs.collectAsStateWithLifecycle()
    val cloudAuditLogsState by vm.cloudAuditLogsState.collectAsStateWithLifecycle()
    val savedMacrosState by vm.savedMacrosState.collectAsStateWithLifecycle()
    val cloudSyncError by vm.cloudSyncError.collectAsStateWithLifecycle()
    val loopbackTest by vm.loopbackTest.collectAsStateWithLifecycle()
    val isRunningSelfTest by vm.isRunningSelfTest.collectAsStateWithLifecycle()
    val connectorDiagnostics by vm.connectorDiagnostics.collectAsStateWithLifecycle()
    val toolTestOutput by vm.toolTestOutput.collectAsStateWithLifecycle()
    val privacySandbox by vm.privacySandbox.collectAsStateWithLifecycle()
    val chatMessages by vm.chatMessages.collectAsStateWithLifecycle()
    val isAgentBusy by vm.isAgentBusy.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val otaDownloadState by vm.otaDownloadState.collectAsStateWithLifecycle()
    val hotSyncSnapshot by vm.hotSyncSnapshot.collectAsStateWithLifecycle()
    val showUpdatePrompt by vm.showUpdatePromptDialog.collectAsStateWithLifecycle()
    val selectedConnectSubTab by vm.selectedConnectSubTab.collectAsStateWithLifecycle()
    val hasAppUpdate = updateState is UpdateCheckState.UpdateAvailable
    val selectedPlaygroundTool by vm.selectedPlaygroundToolName.collectAsStateWithLifecycle()
    val playgroundLogs by vm.playgroundLogs.collectAsStateWithLifecycle()
    val isPlaygroundRunning by vm.isPlaygroundRunning.collectAsStateWithLifecycle()
    val tunnelProbeState by vm.tunnelProbeState.collectAsStateWithLifecycle()
    val tunnelMetrics by vm.tunnelMetrics.collectAsStateWithLifecycle()
    val wsPingState by vm.wsPingState.collectAsStateWithLifecycle()
    val turboTunnelState by vm.turboTunnelState.collectAsStateWithLifecycle()
    val registeredOAuthClients by vm.registeredOAuthClients.collectAsStateWithLifecycle()
    val oauthTokenAlerts by vm.oauthTokenAlerts.collectAsStateWithLifecycle()
    val selectedSecuritySubTab by vm.selectedSecuritySubTab.collectAsStateWithLifecycle()
    val oneTimeClientSecret by vm.oneTimeClientSecret.collectAsStateWithLifecycle()
    val securityFeedback by vm.securityFeedback.collectAsStateWithLifecycle()
    val tokenVaultStatus by vm.tokenVaultStatus.collectAsStateWithLifecycle()

    LaunchedEffect(vm) {
        vm.uiToastEvents.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
    val accessibilityTelemetry by vm.accessibilityTelemetry.collectAsStateWithLifecycle()
    val gestureVisualEvents by vm.gestureVisualEvents.collectAsStateWithLifecycle()
    val latestScreenSnapshot by vm.latestScreenSnapshot.collectAsStateWithLifecycle()
    val showAccessibilityInspector by vm.showAccessibilityInspector.collectAsStateWithLifecycle()
    val accessibilitySnapshot by vm.accessibilitySnapshot.collectAsStateWithLifecycle()
    val selectedNodeInspectionJson by vm.selectedNodeInspectionJson.collectAsStateWithLifecycle()
    val accessibilityTestStatus by vm.accessibilityTestStatus.collectAsStateWithLifecycle()
    val workflowRuns by vm.workflowRuns.collectAsStateWithLifecycle()
    val workflowBackend by vm.workflowBackend.collectAsStateWithLifecycle()
    val firebaseImportFeedback by vm.firebaseImportFeedback.collectAsStateWithLifecycle()
    val vfsState by vm.vfsState.collectAsStateWithLifecycle()
    val vfsCurrentPath by vm.vfsCurrentPath.collectAsStateWithLifecycle()
    val vfsEntries by vm.vfsEntries.collectAsStateWithLifecycle()
    val vfsPreviewFile by vm.vfsPreviewFile.collectAsStateWithLifecycle()
    val vfsFeedback by vm.vfsFeedback.collectAsStateWithLifecycle()
    val isPhoneSearching by vm.isPhoneSearching.collectAsStateWithLifecycle()
    val phoneSearchResult by vm.phoneSearchResult.collectAsStateWithLifecycle()
    val phoneFilePreviewTitle by vm.phoneFilePreviewTitle.collectAsStateWithLifecycle()
    val phoneFilePreviewContent by vm.phoneFilePreviewContent.collectAsStateWithLifecycle()
    val isLoadingPhoneFilePreview by vm.isLoadingPhoneFilePreview.collectAsStateWithLifecycle()
    val deviceDownloads by vm.deviceDownloads.collectAsStateWithLifecycle()
    val isScanningDownloads by vm.isScanningDownloads.collectAsStateWithLifecycle()
    val downloadsLastSyncedMs by vm.downloadsLastSyncedMs.collectAsStateWithLifecycle()
    val termuxBridgeStatus by vm.termuxBridgeStatus.collectAsStateWithLifecycle()
    val termuxPacketLogs by vm.termuxPacketLogs.collectAsStateWithLifecycle()
    val termuxCommandHistory by vm.termuxCommandHistory.collectAsStateWithLifecycle()
    val shizukuState by vm.shizukuState.collectAsStateWithLifecycle()
    val gestureMacros by vm.gestureMacros.collectAsStateWithLifecycle()
    val gestureMacroPlayback by vm.gestureMacroPlayback.collectAsStateWithLifecycle()
    val gestureMacroRunHistory by vm.gestureMacroRunHistory.collectAsStateWithLifecycle()
    val voiceMacroState by vm.voiceMacroState.collectAsStateWithLifecycle()
    val showGestureMacroRecorder by vm.showGestureMacroRecorder.collectAsStateWithLifecycle()
    val editingTimelineMacro by vm.editingTimelineMacro.collectAsStateWithLifecycle()
    val exportingGestureMacros by vm.exportingGestureMacros.collectAsStateWithLifecycle()
    val macroTransferFeedback by vm.macroTransferFeedback.collectAsStateWithLifecycle()
    val telemetryEventLogs by vm.telemetryEventLogs.collectAsStateWithLifecycle()
    val selectedTelemetryLogCategory by vm.selectedTelemetryLogCategory.collectAsStateWithLifecycle()
    val existingLibraryTags = remember(gestureMacros) {
        GestureMacroCodec.collectLibraryTags(gestureMacros).map { it.first }
    }
    var pendingSafSaveMacros by remember { mutableStateOf<List<GestureMacro>>(emptyList()) }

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
        vm.onRecordAudioPermissionResult(granted)
    }

    fun handleToggleVoiceListening() {
        if (voiceMacroState.isActivelyListening) {
            vm.stopVoiceMacroListening()
        } else if (!vm.hasMicrophonePermission()) {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            vm.startVoiceMacroListening()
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
            onInstallApk = { apkFile -> vm.installDownloadedApk(context, apkFile) }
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

    if (showGestureMacroRecorder) {
        GestureMacroRecorderDialog(
            latestScreenSnapshot = accessibilitySnapshot ?: latestScreenSnapshot,
            existingLibraryTags = existingLibraryTags,
            onSaveMacro = vm::saveGestureMacro,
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

        CyberGrid3DBackground(isServerLive = stats.isRunning)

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
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                    ) {
                        NAV_ITEMS.forEach { item ->
                            val selected = selectedDest == item.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { vm.selectDestination(item.destination) },
                                modifier = Modifier
                                    .press3D(pressScale = 0.92f)
                                    .testTag("nav_${item.destination.route}"),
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
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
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
                    OAuthTokenAlertBannerStack(
                        alerts = oauthTokenAlerts,
                        onRefreshSession = vm::refreshOAuthSession,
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
                        AppDestination.CONTROL -> ControlDashboardScreen(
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
                            onDismissAuthError = { authError = null },
                            onSignInWithGoogle = ::triggerGoogleSignIn,
                            onSignOut = {
                                onSignOutToAuth()
                                signOutUser(credentialManager, scope)
                            },
                            onToggleServer = vm::toggleServer,
                            onToggleContinuousServer = vm::updateContinuousServer,
                            onToggleStartOnBoot = vm::updateStartOnBoot,
                            onToggleContinuousAccessibility = vm::updateContinuousAccessibility,
                            onToggleLockServerUrl = vm::updateLockServerUrl,
                            onStartTunnel = { vm.startBuiltInTunnel() },
                            onOpenAccessibilitySettings = { launchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                            onOpenNotificationSettings = { launchSystemSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
                            onOpenBatterySettings = { launchSystemSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) },
                            onRequestPostNotifications = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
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
                            onToggleScreenOverlay = vm::toggleScreenGestureOverlay,
                            onScrollLive = vm::dispatchLiveScroll,
                            onTriggerBack = vm::dispatchLiveBack,
                            onTapLiveNode = vm::dispatchLiveNodeClick,
                            onClearGestureTrails = vm::clearGestureVisualEvents,
                            onOpenAccessibilityInspector = vm::openAccessibilityInspector,
                            onOpenAccessibilityVisualizer = vm::openAccessibilityVisualizer,
                            updateState = updateState,
                            onCheckForUpdates = { vm.checkForAppUpdates() },
                            onOpenUpdatesSection = vm::openUpdatesSection,
                            onOpenUpdatePrompt = vm::openUpdatePromptNow,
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
                            onPickPhoneFiles = { pickPhoneFilesLauncher.launch(arrayOf("*/*")) },
                            onPreviewDeviceDownload = vm::previewDeviceDownload,
                            onClosePhoneFilePreview = vm::closePhoneFilePreview,
                            onRemoveDeviceDownload = { entry -> vm.removePhoneFile(entry.uri) },
                            onMountPhoneFolder = ::launchSafeDownloadsFolderPicker,
                            onRemovePhoneFolder = vm::removePhoneFolder,
                            onOpenSafGuide = { showSafPermissionGuide = true },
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
                            onToggleVoiceListening = ::handleToggleVoiceListening,
                            onToggleVoiceContinuous = vm::setVoiceContinuousHandsFree,
                            onToggleVoiceConfirmation = vm::setVoiceConfirmationEnabled,
                            onClearVoiceCommands = vm::clearVoiceCommandHistory,
                            onEditGestureTimeline = vm::openGestureTimelineEditor,
                            onExportGestureMacros = vm::openGestureMacroExport,
                            onImportGestureMacrosJson = {
                                importMacroJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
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
                            onOpenSpatial3DDashboard = vm::openSpatial3DDashboard
                        )

                        AppDestination.AGENT -> AiAgentScreen(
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
                            onSignInWithGoogle = ::triggerGoogleSignIn,
                            onClearChat = vm::clearChat,
                            onOpenApiKeys = { vm.selectDestination(AppDestination.CONNECT) },
                            onConnectClaudeNoKey = vm::enableKeylessClaudeAccess,
                            gestureMacros = gestureMacros,
                            onOpenGestureRecorder = vm::openGestureMacroRecorder,
                            onRunGestureMacro = vm::runGestureMacroWithAgent
                        )

                        AppDestination.PLAYGROUND -> McpPlaygroundScreen(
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

                        AppDestination.CONNECT -> ConnectDestinationBranch(
                            vm = vm,
                            config = config,
                            stats = stats,
                            authorizedClients = authorizedClients,
                            loopbackTest = loopbackTest,
                            isRunningSelfTest = isRunningSelfTest,
                            toolTestOutput = toolTestOutput,
                            selectedSubTab = selectedConnectSubTab,
                            updateState = updateState
                        )

                        AppDestination.PRIVACY -> PrivacyAndLogsScreen(
                            config = config,
                            stats = stats,
                            sandbox = privacySandbox,
                            auditLogs = mergedAuditLogs,
                            telemetryLogs = telemetryEventLogs,
                            activeSessionCount = authorizedClients.size,
                            onOpenSecurityVault = vm::openSecurityScreen,
                            onOpenTelemetryLogs = vm::openTelemetryLogsScreen,
                            onTogglePrivacy = vm::togglePrivacyEnabled,
                            onToggleRestoreOnType = vm::togglePrivacyRestoreOnType,
                            onToggleCategory = vm::togglePiiCategory,
                            onAddKeyword = vm::addCustomKeyword,
                            onRemoveKeyword = vm::removeCustomKeyword,
                            onSandboxInputChange = vm::updatePrivacySandboxInput,
                            onClearVault = vm::clearPrivacyVault,
                            onClearLogs = vm::clearAuditLogs
                        )

                        AppDestination.SECURITY -> SecurityDestinationBranch(
                            vm = vm,
                            config = config,
                            stats = stats,
                            registeredClients = registeredOAuthClients,
                            activeSessions = authorizedClients,
                            pendingApprovals = pendingApprovals,
                            oneTimeSecret = oneTimeClientSecret,
                            feedbackMessage = securityFeedback,
                            vaultStatus = tokenVaultStatus,
                            selectedSubTab = selectedSecuritySubTab
                        )

                        AppDestination.TELEMETRY_LOGS -> TelemetryLogsScreen(
                            logs = telemetryEventLogs,
                            selectedCategory = selectedTelemetryLogCategory,
                            onSelectCategory = vm::selectTelemetryLogCategory,
                            onClearLogs = vm::clearTelemetryEventLogs,
                            onBack = vm::closeTelemetryLogsScreen
                        )

                        AppDestination.MACRO_RETRY_CONFIG -> MacroRetryConfigScreen(
                            policy = config.toMacroRetryPolicy(),
                            wsPingThresholdMs = config.wsPingWarningThresholdMs,
                            macroLatencyWarnMs = config.macroLatencyWarningMs,
                            onSavePolicy = vm::updateMacroRetryPolicy,
                            onResetPolicy = vm::resetMacroRetryPolicy,
                            onBack = vm::closeMacroRetryConfigScreen
                        )

                        AppDestination.ACCESSIBILITY_VISUALIZER -> AccessibilityVisualizerScreen(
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
                            onOpenAccessibilitySettings = { launchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                            onBack = vm::closeAccessibilityVisualizer
                        )

                        AppDestination.CONNECTOR_DIAGNOSTICS -> ConnectorDiagnosticsBranch(
                            vm = vm,
                            state = connectorDiagnostics,
                            config = config,
                            stats = stats
                        )

                        AppDestination.PLAYBOOK_FLOWCHART -> PlaybookFlowchartScreen(
                            onBack = { vm.selectDestination(AppDestination.CONTROL) }
                        )

                        AppDestination.SPATIAL_3D_DASHBOARD -> Spatial3DDashboardScreen(
                            config = config,
                            stats = stats,
                            tunnelMetrics = tunnelMetrics,
                            accessibilityTelemetry = accessibilityTelemetry,
                            activeClientCount = authorizedClients.size + pendingApprovals.size,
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
                            onOpenAccessibilitySettings = { launchSystemSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
                            onOpenPlaybookFlowchart = vm::openPlaybookScreen,
                            onOpenUpdatesSection = vm::openUpdatesSection,
                            onBack = vm::closeSpatial3DDashboard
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
private fun ConnectDestinationBranch(
    vm: MainViewModel,
    config: com.example.data.ServerConfig,
    stats: com.example.data.ServerRuntimeStats,
    authorizedClients: List<com.example.data.OAuthAuthorizedClient>,
    loopbackTest: com.example.mcp.LoopbackTestResult?,
    isRunningSelfTest: Boolean,
    toolTestOutput: Pair<String, String>?,
    selectedSubTab: Int,
    updateState: com.example.update.UpdateCheckState
) {
    ConnectAndToolsScreen(
        config = config,
        stats = stats,
        authorizedClients = authorizedClients,
        loopbackTest = loopbackTest,
        isRunningSelfTest = isRunningSelfTest,
        toolTestOutput = toolTestOutput,
        selectedSubTab = selectedSubTab,
        updateState = updateState,
        onSelectSubTab = vm::selectConnectSubTab,
        onCheckForUpdates = { vm.checkForAppUpdates() },
        onSaveUpdateSettings = vm::saveUpdateSettings,
        onOpenUpdatePrompt = vm::openUpdatePromptNow,
        onClearSkippedVersion = vm::clearSkippedUpdateVersion,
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
        onDismissToolOutput = vm::dismissToolTestOutput
    )
}

@Composable
private fun ConnectorDiagnosticsBranch(
    vm: MainViewModel,
    state: com.example.ui.ConnectorDiagnosticsUiState,
    config: com.example.data.ServerConfig,
    stats: com.example.data.ServerRuntimeStats
) {
    ConnectorDiagnosticsScreen(
        state = state,
        config = config,
        stats = stats,
        onSelectProfile = vm::selectDiagnosticsProfile,
        onTargetUrlChange = vm::updateDiagnosticsTargetUrl,
        onRunSimulation = vm::runConnectorHandshakeSimulation,
        onSelectReport = vm::selectDiagnosticsReport,
        onClearReports = vm::clearDiagnosticsReports,
        onBack = vm::closeConnectorDiagnostics
    )
}

@Composable
private fun SecurityDestinationBranch(
    vm: MainViewModel,
    config: com.example.data.ServerConfig,
    stats: com.example.data.ServerRuntimeStats,
    registeredClients: List<com.example.data.OAuthClientCredential>,
    activeSessions: List<com.example.data.OAuthAuthorizedClient>,
    pendingApprovals: List<com.example.data.OAuthPendingApproval>,
    oneTimeSecret: Triple<String, String, String>?,
    feedbackMessage: String?,
    vaultStatus: com.example.security.TokenVaultStatus,
    selectedSubTab: Int
) {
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
        onRotateVaultKey = vm::rotateVaultMasterKey,
        onRotateAllTokens = vm::rotateAllOAuthTokens,
        onDismissOneTimeSecret = vm::dismissOneTimeClientSecret,
        onDismissFeedback = vm::dismissSecurityFeedback,
        onOpenConnectorDiagnostics = { vm.openConnectorDiagnostics() }
    )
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
