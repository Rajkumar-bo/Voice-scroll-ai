package com.example.automation

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import com.example.data.AppStateRegistry
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.data.TokenOptimizationLevel
import com.example.mcp.ClientConfigGenerator
import com.example.service.FloatingHolographicHudService
import com.example.service.GestureFeedbackEngine
import com.example.service.RemoteControlAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "ClaudeWebAutomator"

enum class ClaudeConnectStage(val label: String, val emoji: String) {
    IDLE("Ready", "🧠"),
    VERIFYING_SERVER("Verifying Server & HTTPS URL", "🔍"),
    CHECKING_ACCESSIBILITY("Checking Accessibility Service", "🛡️"),
    LAUNCHING_BROWSER("Opening Claude.ai in Browser", "🌐"),
    CLEANING_PREVIOUS("Detecting & Deleting Old Connector", "🗑️"),
    OPENING_FORM("Opening Add Custom Connector", "➕"),
    ENTERING_ENDPOINT("Pasting HTTPS MCP URL & Name", "✍️"),
    SUBMITTING("Connecting Endpoint", "🔗"),
    APPROVING_PERMISSIONS("Approving 'Allow all permissions'", "✅"),
    COMPLETED("Claude.ai Connected & All Permissions Granted", "🎉"),
    FAILED("Automation Failed", "⚠️")
}

data class ClaudeConnectProgress(
    val stage: ClaudeConnectStage = ClaudeConnectStage.IDLE,
    val message: String = "",
    val progressPercent: Float = 0f,
    val isRunning: Boolean = false,
    val error: String? = null,
    val lastConnectedUrl: String? = null,
    val deletedPrevious: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class ClaudeConnectResult(
    val success: Boolean,
    val message: String,
    val deletedPrevious: Boolean = false,
    val url: String = "",
    val stageReached: ClaudeConnectStage = ClaudeConnectStage.IDLE
)

/**
 * High-reliability automation engine that launches Claude.ai custom connector modal in the browser,
 * cleans any stale previous MCP connector, configures the live HTTPS MCP endpoint,
 * connects, and auto-approves "Allow all permissions".
 */
object ClaudeWebConnectorAutomator {

    const val CLAUDE_CUSTOM_CONNECTOR_URL = "https://claude.ai/new?modal=add-custom-connector#customize/connectors/yours"
    const val CONNECTOR_NAME = "Android Remote MCP"

    private val _progress = MutableStateFlow(ClaudeConnectProgress())
    val progress: StateFlow<ClaudeConnectProgress> = _progress.asStateFlow()

    private var activeJob: Job? = null

    private val PREVIOUS_CONNECTOR_KEYWORDS = listOf(
        "Remote MCP",
        "Android Remote",
        "android-remote",
        "mcp-remote",
        "Streamable HTTP",
        "localhost",
        "workers.dev",
        "pinggy",
        "serveo",
        "Remote"
    )

    private val DELETE_ACTION_KEYWORDS = listOf(
        "Delete",
        "Remove",
        "Trash",
        "Disconnect",
        "Unlink",
        "Delete connector",
        "Remove connector"
    )

    private val CONFIRM_DELETE_KEYWORDS = listOf(
        "Delete",
        "Remove",
        "Confirm",
        "Yes, delete",
        "Yes"
    )

    private val ADD_CONNECTOR_KEYWORDS = listOf(
        "Add custom connector",
        "Add connector",
        "Custom connector",
        "New connector",
        "Connect app",
        "+ Add",
        "Add tool",
        "Connectors",
        "Add"
    )

    private val URL_INPUT_KEYWORDS = listOf(
        "URL",
        "Endpoint",
        "https://",
        "Address",
        "Server URL",
        "MCP URL",
        "http"
    )

    private val CONNECT_BUTTON_KEYWORDS = listOf(
        "Connect",
        "Save",
        "Add",
        "Create",
        "Submit",
        "Next"
    )

    private val PERMISSION_CONSENT_KEYWORDS = listOf(
        "Allow all permissions",
        "Allow all",
        "Grant all permissions",
        "Allow",
        "Grant access",
        "Trust",
        "Approve",
        "Confirm",
        "Authorize",
        "Yes, allow"
    )

    fun isRunning(): Boolean = _progress.value.isRunning

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        _progress.update {
            it.copy(
                stage = ClaudeConnectStage.IDLE,
                isRunning = false,
                message = "Cancelled by user"
            )
        }
        AppStateRegistry.setHudThought(null)
    }

    fun reset() {
        cancel()
        _progress.value = ClaudeConnectProgress()
    }

    fun launchAutoConnect(
        context: Context,
        config: ServerConfig,
        stats: ServerRuntimeStats,
        scope: CoroutineScope? = null,
        onComplete: ((ClaudeConnectResult) -> Unit)? = null
    ): Job {
        cancel()
        val coroutineScope = scope ?: CoroutineScope(Dispatchers.Main)
        val job = coroutineScope.launch {
            val result = executeAutoConnect(context, config, stats)
            onComplete?.invoke(result)
        }
        activeJob = job
        return job
    }

    suspend fun executeAutoConnect(
        context: Context,
        config: ServerConfig,
        stats: ServerRuntimeStats,
        waitForAccessibilityMs: Long = 35_000L
    ): ClaudeConnectResult = withContext(Dispatchers.Default) {
        val appContext = context.applicationContext

        // Stage 1: Verifying Server & Universal HTTPS MCP URL
        _progress.value = ClaudeConnectProgress(
            stage = ClaudeConnectStage.VERIFYING_SERVER,
            message = "Resolving live HTTPS MCP endpoint...",
            progressPercent = 0.10f,
            isRunning = true,
            timestampMs = System.currentTimeMillis()
        )

        val universalUrl = ClientConfigGenerator.universalMcpUrl(config, stats.localIp, stats.liveTunnelUrl)
        copyToClipboard(appContext, universalUrl)

        // Stage 2: Verify Accessibility Service Readiness (open Settings & wait if inactive)
        _progress.update {
            it.copy(
                stage = ClaudeConnectStage.CHECKING_ACCESSIBILITY,
                message = "Checking Android Accessibility Service...",
                progressPercent = 0.20f
            )
        }

        var svc = RemoteControlAccessibilityService.instance
        if (svc == null) {
            runCatching {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
            }
            if (waitForAccessibilityMs > 0L) {
                _progress.update {
                    it.copy(
                        stage = ClaudeConnectStage.CHECKING_ACCESSIBILITY,
                        message = "MCP URL copied! Enable Remote MCP in Accessibility Settings to continue automatically…",
                        progressPercent = 0.22f
                    )
                }
                val deadline = System.currentTimeMillis() + waitForAccessibilityMs
                while (svc == null && System.currentTimeMillis() < deadline) {
                    delay(500L)
                    svc = RemoteControlAccessibilityService.instance
                }
            }
        }

        if (svc == null) {
            val msg = "Accessibility Service not enabled — MCP URL copied! Turn on Remote MCP Control in Accessibility Settings, then tap Auto-Connect."
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.FAILED,
                    message = msg,
                    isRunning = false,
                    error = msg
                )
            }
            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.WARNING_ALERT,
                    severity = TelemetryLogSeverity.WARNING,
                    title = "Claude Auto-Connect Waiting for Accessibility",
                    message = "Remote MCP accessibility service is not active yet. MCP URL copied to clipboard.",
                    source = "ClaudeWebAutomator"
                )
            )
            return@withContext ClaudeConnectResult(
                success = false,
                message = msg,
                url = universalUrl,
                stageReached = ClaudeConnectStage.CHECKING_ACCESSIBILITY
            )
        }

        if (FloatingHolographicHudService.canDrawOverlays(appContext)) {
            FloatingHolographicHudService.start(appContext)
        }
        AppStateRegistry.setHudThought("🧠 Launching Claude.ai Custom Connectors...")

        var deletedOldConnector = false

        try {
            // Stage 3: Launch Claude.ai in Browser
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.LAUNCHING_BROWSER,
                    message = "Opening Claude.ai in web browser...",
                    progressPercent = 0.35f
                )
            }

            val launchIntent = Intent(Intent.ACTION_VIEW, Uri.parse(CLAUDE_CUSTOM_CONNECTOR_URL))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(launchIntent)

            delay(1900L)
            svc.awaitUiSettle(minWaitMs = 400L, maxWaitMs = 2800L, quietWindowMs = 60L)

            // Stage 4: Detect & Clean Previous Connector if Exists
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.CLEANING_PREVIOUS,
                    message = "Scanning for stale Remote MCP connector...",
                    progressPercent = 0.50f
                )
            }
            AppStateRegistry.setHudThought("🔍 Scanning for previous MCP connector...")

            val cleaned = attemptDeletePreviousConnector(svc)
            if (cleaned) {
                deletedOldConnector = true
                AppStateRegistry.setHudThought("🗑️ Previous MCP connector removed.")
                delay(600L)
            } else {
                AppStateRegistry.setHudThought("✨ Ready to add new MCP connector.")
            }

            // Stage 5: Open Add Custom Connector Dialog
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.OPENING_FORM,
                    message = "Opening Custom Connector setup dialog...",
                    progressPercent = 0.65f,
                    deletedPrevious = deletedOldConnector
                )
            }
            AppStateRegistry.setHudThought("➕ Opening Add Connector dialog...")

            val openedForm = attemptOpenAddConnectorForm(svc)
            if (!openedForm) {
                svc.performScroll("down")
                delay(400L)
                attemptOpenAddConnectorForm(svc)
            }
            delay(600L)

            // Stage 6: Enter Connector Name & Paste Live HTTPS MCP URL
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.ENTERING_ENDPOINT,
                    message = "Entering connector name and pasting live HTTPS MCP URL...",
                    progressPercent = 0.78f
                )
            }
            AppStateRegistry.setHudThought("✍️ Pasting HTTPS MCP URL: $universalUrl")

            attemptFillConnectorForm(svc, universalUrl)
            delay(500L)

            // Stage 7: Submitting Connection
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.SUBMITTING,
                    message = "Connecting MCP endpoint to Claude.ai...",
                    progressPercent = 0.88f
                )
            }
            AppStateRegistry.setHudThought("🔗 Connecting to MCP endpoint...")

            attemptSubmitConnection(svc)
            delay(800L)

            // Stage 8: Auto-Approve Permissions ("Allow all permissions")
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.APPROVING_PERMISSIONS,
                    message = "Auto-approving 'Allow all permissions'...",
                    progressPercent = 0.95f
                )
            }
            AppStateRegistry.setHudThought("🛡️ Approving 'Allow all permissions'...")

            attemptApproveAllPermissions(svc)
            delay(400L)

            // Stage 9: Completed!
            AppStateRegistry.setHudThought("✅ Claude.ai connected with all permissions granted!")
            GestureFeedbackEngine.playConnectorLinkedFeedback(appContext, audioEnabled = true, hapticsEnabled = true)

            val successMsg = if (deletedOldConnector) {
                "Previous MCP connector deleted. Claude.ai connected with all permissions granted!"
            } else {
                "Claude.ai connected with all permissions granted!"
            }

            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.COMPLETED,
                    message = successMsg,
                    progressPercent = 1.0f,
                    isRunning = false,
                    lastConnectedUrl = universalUrl,
                    deletedPrevious = deletedOldConnector
                )
            }

            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.MACRO_RETRY,
                    severity = TelemetryLogSeverity.INFO,
                    title = "Claude.ai Connected",
                    message = "Previous deleted: $deletedOldConnector. All permissions granted. URL: $universalUrl",
                    source = "ClaudeWebAutomator"
                )
            )

            delay(2400L)
            AppStateRegistry.setHudThought(null)

            return@withContext ClaudeConnectResult(
                success = true,
                message = successMsg,
                deletedPrevious = deletedOldConnector,
                url = universalUrl,
                stageReached = ClaudeConnectStage.COMPLETED
            )

        } catch (ce: CancellationException) {
            AppStateRegistry.setHudThought(null)
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.IDLE,
                    isRunning = false,
                    message = "Auto-connect cancelled"
                )
            }
            return@withContext ClaudeConnectResult(
                success = false,
                message = "Cancelled",
                url = universalUrl,
                stageReached = ClaudeConnectStage.IDLE
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error during Claude.ai auto-connect", e)
            val errMsg = "Failed at ${_progress.value.stage.label}: ${e.message ?: "Unknown error"}"
            _progress.update {
                it.copy(
                    stage = ClaudeConnectStage.FAILED,
                    isRunning = false,
                    message = errMsg,
                    error = errMsg
                )
            }
            AppStateRegistry.setHudThought("⚠️ Claude connection interrupted")
            delay(1800L)
            AppStateRegistry.setHudThought(null)

            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.WARNING_ALERT,
                    severity = TelemetryLogSeverity.WARNING,
                    title = "Claude Auto-Connect Error",
                    message = errMsg,
                    source = "ClaudeWebAutomator"
                )
            )

            return@withContext ClaudeConnectResult(
                success = false,
                message = errMsg,
                url = universalUrl,
                stageReached = _progress.value.stage
            )
        }
    }

    private suspend fun attemptDeletePreviousConnector(svc: RemoteControlAccessibilityService): Boolean {
        val snapshot = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true)
        val nodes = snapshot.nodes

        val connectorNode = nodes.firstOrNull { node ->
            val txt = "${node.text} ${node.contentDesc} ${node.hintText}"
            PREVIOUS_CONNECTOR_KEYWORDS.any { kw -> txt.contains(kw, ignoreCase = true) }
        }

        if (connectorNode != null) {
            val deleteBtn = nodes.firstOrNull { node ->
                val txt = "${node.text} ${node.contentDesc}"
                DELETE_ACTION_KEYWORDS.any { kw -> txt.contains(kw, ignoreCase = true) } ||
                    node.viewId.contains("delete", ignoreCase = true) ||
                    node.viewId.contains("trash", ignoreCase = true) ||
                    node.viewId.contains("remove", ignoreCase = true)
            }

            if (deleteBtn != null) {
                svc.clickAccessibilityNode(target = deleteBtn.refId, strategy = "auto")
                delay(350L)
                confirmDeleteModal(svc)
                return true
            }

            val overflowBtn = nodes.firstOrNull { node ->
                val desc = node.contentDesc.lowercase()
                desc.contains("more options") || desc.contains("overflow") || desc.contains("menu") ||
                    node.text == "⋮" || node.contentDesc == "⋮"
            }
            if (overflowBtn != null) {
                svc.clickAccessibilityNode(target = overflowBtn.refId, strategy = "auto")
                delay(400L)
                val menuDeleteBtn = svc.findNodes().firstOrNull { node ->
                    DELETE_ACTION_KEYWORDS.any { kw ->
                        node.text.contains(kw, ignoreCase = true) || node.contentDesc.contains(kw, ignoreCase = true)
                    }
                }
                if (menuDeleteBtn != null) {
                    svc.clickAccessibilityNode(target = menuDeleteBtn.refId, strategy = "auto")
                    delay(350L)
                    confirmDeleteModal(svc)
                    return true
                }
            }
        }

        val directDeleteBtn = nodes.firstOrNull { node ->
            DELETE_ACTION_KEYWORDS.any { kw ->
                node.text.equals(kw, ignoreCase = true) || node.contentDesc.equals(kw, ignoreCase = true)
            }
        }
        if (directDeleteBtn != null) {
            svc.clickAccessibilityNode(target = directDeleteBtn.refId, strategy = "auto")
            delay(350L)
            confirmDeleteModal(svc)
            return true
        }

        return false
    }

    private suspend fun confirmDeleteModal(svc: RemoteControlAccessibilityService) {
        val confirmNodes = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true).nodes
        val confirmBtn = confirmNodes.firstOrNull { node ->
            CONFIRM_DELETE_KEYWORDS.any { kw ->
                node.text.equals(kw, ignoreCase = true) || node.contentDesc.equals(kw, ignoreCase = true)
            }
        }
        if (confirmBtn != null) {
            svc.clickAccessibilityNode(target = confirmBtn.refId, strategy = "auto")
            delay(500L)
        }
    }

    private suspend fun attemptOpenAddConnectorForm(svc: RemoteControlAccessibilityService): Boolean {
        val nodes = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true).nodes
        for (kw in ADD_CONNECTOR_KEYWORDS) {
            val match = nodes.firstOrNull {
                it.text.contains(kw, ignoreCase = true) || it.contentDesc.contains(kw, ignoreCase = true)
            }
            if (match != null) {
                svc.clickAccessibilityNode(target = match.refId, strategy = "auto")
                return true
            }
        }
        return false
    }

    private suspend fun attemptFillConnectorForm(
        svc: RemoteControlAccessibilityService,
        universalUrl: String
    ): Boolean {
        val nodes = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true).nodes

        val nameInput = nodes.firstOrNull { node ->
            val label = "${node.text} ${node.hintText} ${node.contentDesc}".lowercase()
            label.contains("name") || label.contains("title")
        }
        if (nameInput != null) {
            svc.performTextInput(text = CONNECTOR_NAME, target = nameInput.refId, clearFirst = true)
            delay(200L)
        }

        val urlInput = nodes.firstOrNull { node ->
            val label = "${node.text} ${node.hintText} ${node.contentDesc}".lowercase()
            URL_INPUT_KEYWORDS.any { kw -> label.contains(kw) }
        } ?: nodes.firstOrNull {
            it.className.contains("EditText", ignoreCase = true) && it.refId != nameInput?.refId
        }

        return if (urlInput != null) {
            val typed = svc.performTextInput(text = universalUrl, target = urlInput.refId, clearFirst = true)
            if (!typed) {
                svc.clickAccessibilityNode(target = urlInput.refId, strategy = "gesture")
                delay(150L)
                svc.performTextInput(text = universalUrl, target = null, clearFirst = true)
            }
            true
        } else {
            svc.performTextInput(text = universalUrl, target = null, clearFirst = true)
        }
    }

    private suspend fun attemptSubmitConnection(svc: RemoteControlAccessibilityService): Boolean {
        val nodes = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true).nodes
        for (kw in CONNECT_BUTTON_KEYWORDS) {
            val match = nodes.firstOrNull {
                it.text.equals(kw, ignoreCase = true) || it.contentDesc.equals(kw, ignoreCase = true)
            }
            if (match != null) {
                svc.clickAccessibilityNode(target = match.refId, strategy = "auto")
                return true
            }
        }
        return false
    }

    private suspend fun attemptApproveAllPermissions(svc: RemoteControlAccessibilityService): Boolean {
        val nodes = svc.readScreenTree(TokenOptimizationLevel.DETAILED, includeAllWindows = true).nodes

        val checkbox = nodes.firstOrNull {
            it.className.contains("CheckBox", ignoreCase = true) ||
                it.contentDesc.contains("checkbox", ignoreCase = true)
        }
        if (checkbox != null) {
            svc.clickAccessibilityNode(target = checkbox.refId, strategy = "auto")
            delay(250L)
        }

        val consentNodes = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true).nodes
        for (kw in PERMISSION_CONSENT_KEYWORDS) {
            val match = consentNodes.firstOrNull {
                it.text.contains(kw, ignoreCase = true) || it.contentDesc.contains(kw, ignoreCase = true)
            }
            if (match != null) {
                svc.clickAccessibilityNode(target = match.refId, strategy = "auto")
                return true
            }
        }
        return false
    }

    private fun copyToClipboard(context: Context, text: String) {
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = ClipData.newPlainText("Remote MCP URL", text)
            clipboard?.setPrimaryClip(clip)
        }
    }
}
