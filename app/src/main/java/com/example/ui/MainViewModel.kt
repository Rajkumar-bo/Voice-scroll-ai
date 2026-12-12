package com.example.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.ai.AgentStepCallbacks
import com.example.ai.AiAgentOrchestrator
import com.example.data.AiProvider
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.AuthMode
import com.example.data.AutomationMacroDoc
import com.example.data.ChatMessage
import com.example.data.CloudAuditLogDoc
import com.example.data.CloudSyncRepository
import com.example.data.CloudUiState
import com.example.data.DeviceReadiness
import com.example.data.PiiCategory
import com.example.data.ServerConfig
import com.example.data.SettingsRepository
import com.example.data.TokenOptimizationLevel
import com.example.data.ToolCallTrace
import com.example.data.TunnelMode
import com.example.mcp.ClientConfigGenerator
import com.example.mcp.LoopbackTestResult
import com.example.mcp.McpToolExecutor
import com.example.security.OAuthManager
import com.example.security.PiiPrivacyEngine
import com.example.service.McpServerService
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteNotificationListenerService
import com.example.update.AppUpdateChecker
import com.example.update.UpdateCheckState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val TAG = "MainViewModel"
private const val STOP_TIMEOUT_MS = 5000L

enum class AppDestination(val route: String) {
    CONTROL("control"),
    AGENT("agent"),
    CONNECT("connect"),
    PRIVACY("privacy")
}

data class PrivacySandboxState(
    val sampleInput: String = "Contact alex.morgan@example.com or +1 (415) 555-0192 with OTP 849201 from 192.168.1.42.",
    val redactedOutput: String = "",
    val restoredOutput: String = "",
    val redactionCount: Int = 0,
    val matchedLabels: Set<String> = emptySet()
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

    val config = AppStateRegistry.config
    val runtimeStats = AppStateRegistry.runtimeStats
    val auditLogs = AppStateRegistry.auditLogs
    val pendingApprovals = AppStateRegistry.pendingApprovals
    val authorizedClients = AppStateRegistry.authorizedClients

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

    private val _selectedConnectSubTab = MutableStateFlow(0)
    val selectedConnectSubTab: StateFlow<Int> = _selectedConnectSubTab.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val _readiness = MutableStateFlow(DeviceReadiness())
    val readiness: StateFlow<DeviceReadiness> = _readiness.asStateFlow()

    private val _loopbackTest = MutableStateFlow<LoopbackTestResult?>(null)
    val loopbackTest: StateFlow<LoopbackTestResult?> = _loopbackTest.asStateFlow()

    private val _isRunningSelfTest = MutableStateFlow(false)
    val isRunningSelfTest: StateFlow<Boolean> = _isRunningSelfTest.asStateFlow()

    private val _toolTestOutput = MutableStateFlow<Pair<String, String>?>(null)
    val toolTestOutput: StateFlow<Pair<String, String>?> = _toolTestOutput.asStateFlow()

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

    init {
        viewModelScope.launch {
            val loaded = settingsRepo.ensureInitialized()
            AppStateRegistry.updateRuntimeStats { it.copy(localIp = McpServerService.discoverLocalIpv4()) }
            runPrivacySandbox(_privacySandbox.value.sampleInput, loaded)
            if (isSignedIn) {
                syncProfileToCloud(loaded)
            }
            if (loaded.autoCheckUpdatesOnLaunch &&
                (loaded.githubUpdateRepo.isNotBlank() || BuildConfig.DEFAULT_GITHUB_REPO.isNotBlank())
            ) {
                checkForAppUpdates(loaded.githubUpdateRepo, loaded.githubUpdateToken)
            }

            settingsRepo.configFlow.collect { latest ->
                AppStateRegistry.updateConfig(latest)
                runPrivacySandbox(_privacySandbox.value.sampleInput, latest)
            }
        }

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
        }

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

    fun selectDestination(dest: AppDestination) {
        _selectedDestination.value = dest
        if (dest == AppDestination.CONTROL) {
            refreshReadiness()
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

    fun checkForAppUpdates(
        repoOverride: String? = null,
        tokenOverride: String? = null
    ) {
        if (_updateState.value is UpdateCheckState.Checking) return
        val cfg = config.value
        val repo = (repoOverride ?: cfg.githubUpdateRepo).ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
        val token = tokenOverride ?: cfg.githubUpdateToken
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Checking
            _updateState.value = AppUpdateChecker.checkForUpdates(repo, token)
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
            _updateState.value = AppUpdateChecker.checkForUpdates(normalized, cleanToken)
        }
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
    }

    fun toggleServer() {
        if (runtimeStats.value.isRunning) {
            McpServerService.stop(appContext)
        } else {
            McpServerService.start(appContext)
        }
    }

    fun runLoopbackSelfTest() {
        viewModelScope.launch {
            _isRunningSelfTest.value = true
            _loopbackTest.value = ClientConfigGenerator.runLoopbackSelfTest(config.value)
            _isRunningSelfTest.value = false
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

    fun approveOAuthRequest(requestId: String) {
        OAuthManager.approveRequest(requestId)
    }

    fun denyOAuthRequest(requestId: String) {
        OAuthManager.denyRequest(requestId)
    }

    fun revokeAuthorizedClient(clientId: String) {
        OAuthManager.revokeClient(clientId)
    }

    fun triggerOAuthApprovalPreview() {
        OAuthManager.simulateDemoApprovalRequest()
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

    fun regenerateBearerToken() {
        viewModelScope.launch {
            settingsRepo.regenerateBearerToken()
        }
    }

    fun startBuiltInTunnel(subdomain: String? = null) {
        viewModelScope.launch {
            settingsRepo.saveConfig { current ->
                current.copy(
                    tunnelMode = TunnelMode.BUILT_IN_HTTPS,
                    tunnelSubdomain = subdomain?.trim()?.lowercase() ?: current.tunnelSubdomain
                )
            }
            McpServerService.startTunnel(appContext)
        }
    }

    fun stopBuiltInTunnel() {
        McpServerService.stopTunnel(appContext)
    }

    fun updateTunnelConfig(mode: TunnelMode, publicUrl: String, subdomain: String = config.value.tunnelSubdomain) {
        viewModelScope.launch {
            val cleanUrl = publicUrl.trim()
            val cleanSub = subdomain.trim().lowercase()
            settingsRepo.saveConfig {
                it.copy(
                    tunnelMode = mode,
                    customPublicUrl = cleanUrl,
                    tunnelSubdomain = cleanSub
                )
            }
            if (runtimeStats.value.isRunning) {
                if (mode == TunnelMode.BUILT_IN_HTTPS) {
                    McpServerService.startTunnel(appContext)
                } else {
                    McpServerService.stopTunnel(appContext)
                }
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
}
