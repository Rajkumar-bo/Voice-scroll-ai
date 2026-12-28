package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-wide reactive state bus bridging Android background services
 * (McpServerService, RemoteControlAccessibilityService, RemoteNotificationListenerService)
 * with the Jetpack Compose UI.
 */
object AppStateRegistry {
    private const val MAX_AUDIT_LOGS = 200
    private const val MAX_TERMUX_PACKETS = 100
    private const val MAX_TERMUX_HISTORY = 50
    private const val MAX_TELEMETRY_EVENT_LOGS = 200
    const val MAX_DROP_INCIDENTS = 10

    private val _config = MutableStateFlow(ServerConfig())
    val config: StateFlow<ServerConfig> = _config.asStateFlow()

    private val _runtimeStats = MutableStateFlow(ServerRuntimeStats())
    val runtimeStats: StateFlow<ServerRuntimeStats> = _runtimeStats.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AuditLogEntry>>(emptyList())
    val auditLogs: StateFlow<List<AuditLogEntry>> = _auditLogs.asStateFlow()

    private val _pendingApprovals = MutableStateFlow<List<OAuthPendingApproval>>(emptyList())
    val pendingApprovals: StateFlow<List<OAuthPendingApproval>> = _pendingApprovals.asStateFlow()

    private val _authorizedClients = MutableStateFlow<List<OAuthAuthorizedClient>>(emptyList())
    val authorizedClients: StateFlow<List<OAuthAuthorizedClient>> = _authorizedClients.asStateFlow()

    private val _registeredOAuthClients = MutableStateFlow<List<OAuthClientCredential>>(emptyList())
    val registeredOAuthClients: StateFlow<List<OAuthClientCredential>> = _registeredOAuthClients.asStateFlow()

    private val _oauthReauthNotices = MutableStateFlow<List<OAuthReauthNotice>>(emptyList())
    val oauthReauthNotices: StateFlow<List<OAuthReauthNotice>> = _oauthReauthNotices.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private val _accessibilityTelemetry = MutableStateFlow(com.example.service.AccessibilityTelemetry())
    val accessibilityTelemetry: StateFlow<com.example.service.AccessibilityTelemetry> = _accessibilityTelemetry.asStateFlow()

    private val _gestureVisualEvents = MutableStateFlow<List<com.example.service.GestureVisualEvent>>(emptyList())
    val gestureVisualEvents: StateFlow<List<com.example.service.GestureVisualEvent>> = _gestureVisualEvents.asStateFlow()

    private val _latestScreenSnapshot = MutableStateFlow<com.example.service.ScreenSnapshot?>(null)
    val latestScreenSnapshot: StateFlow<com.example.service.ScreenSnapshot?> = _latestScreenSnapshot.asStateFlow()

    private val _notificationListenerConnected = MutableStateFlow(false)
    val notificationListenerConnected: StateFlow<Boolean> = _notificationListenerConnected.asStateFlow()

    private val _activeNotifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
    val activeNotifications: StateFlow<List<CapturedNotification>> = _activeNotifications.asStateFlow()

    private val _workflowRuns = MutableStateFlow<List<AutonomousWorkflowRun>>(emptyList())
    val workflowRuns: StateFlow<List<AutonomousWorkflowRun>> = _workflowRuns.asStateFlow()

    private val _vfsState = MutableStateFlow(com.example.vfs.VfsTelemetryState())
    val vfsState: StateFlow<com.example.vfs.VfsTelemetryState> = _vfsState.asStateFlow()

    private val _termuxBridgeStatus = MutableStateFlow(TermuxBridgeStatus())
    val termuxBridgeStatus: StateFlow<TermuxBridgeStatus> = _termuxBridgeStatus.asStateFlow()

    private val _termuxPacketLogs = MutableStateFlow<List<TermuxPacketLog>>(emptyList())
    val termuxPacketLogs: StateFlow<List<TermuxPacketLog>> = _termuxPacketLogs.asStateFlow()

    private val _termuxCommandHistory = MutableStateFlow<List<TermuxCommandHistoryItem>>(emptyList())
    val termuxCommandHistory: StateFlow<List<TermuxCommandHistoryItem>> = _termuxCommandHistory.asStateFlow()

    private val _gestureMacros = MutableStateFlow<List<GestureMacro>>(emptyList())
    val gestureMacros: StateFlow<List<GestureMacro>> = _gestureMacros.asStateFlow()

    private val _gestureMacroPlayback = MutableStateFlow(GestureMacroPlaybackState())
    val gestureMacroPlayback: StateFlow<GestureMacroPlaybackState> = _gestureMacroPlayback.asStateFlow()

    private val _gestureMacroRunHistory = MutableStateFlow<List<GestureMacroRunRecord>>(emptyList())
    val gestureMacroRunHistory: StateFlow<List<GestureMacroRunRecord>> = _gestureMacroRunHistory.asStateFlow()

    private val _networkLatency = MutableStateFlow(NetworkLatencyTelemetry())
    val networkLatency: StateFlow<NetworkLatencyTelemetry> = _networkLatency.asStateFlow()

    private val _telemetryEventLogs = MutableStateFlow<List<TelemetryEventLog>>(emptyList())
    val telemetryEventLogs: StateFlow<List<TelemetryEventLog>> = _telemetryEventLogs.asStateFlow()

    private val _tunnelMetrics = MutableStateFlow(TunnelConnectionMetrics())
    val tunnelMetrics: StateFlow<TunnelConnectionMetrics> = _tunnelMetrics.asStateFlow()

    private val _dropIncidents = MutableStateFlow<List<DropIncidentRecord>>(emptyList())
    val dropIncidents: StateFlow<List<DropIncidentRecord>> = _dropIncidents.asStateFlow()

    private val _selfTestReport = MutableStateFlow<ReliabilitySelfTestReport?>(null)
    val selfTestReport: StateFlow<ReliabilitySelfTestReport?> = _selfTestReport.asStateFlow()

    fun updateConfig(newConfig: ServerConfig) {
        _config.value = newConfig
    }

    fun updateRuntimeStats(transform: (ServerRuntimeStats) -> ServerRuntimeStats) {
        _runtimeStats.update(transform)
    }

    fun recordAuditLog(entry: AuditLogEntry) {
        _auditLogs.update { current ->
            (listOf(entry) + current).take(MAX_AUDIT_LOGS)
        }
        _runtimeStats.update { stats ->
            stats.copy(
                totalRequests = stats.totalRequests + 1,
                totalToolCalls = stats.totalToolCalls + if (entry.toolName != null) 1 else 0,
                totalPiiRedactions = stats.totalPiiRedactions + entry.piiRedactions,
                totalTokensSaved = stats.totalTokensSaved + entry.estimatedTokensSaved
            )
        }
    }

    fun clearAuditLogs() {
        _auditLogs.value = emptyList()
    }

    fun setPendingApprovals(list: List<OAuthPendingApproval>) {
        _pendingApprovals.value = list
    }

    fun setAuthorizedClients(list: List<OAuthAuthorizedClient>) {
        _authorizedClients.value = list
    }

    fun setRegisteredOAuthClients(list: List<OAuthClientCredential>) {
        _registeredOAuthClients.value = list
    }

    fun setOAuthReauthNotices(list: List<OAuthReauthNotice>) {
        _oauthReauthNotices.value = list
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _accessibilityConnected.value = connected
        _accessibilityTelemetry.update { it.copy(connected = connected) }
    }

    fun updateAccessibilityTelemetry(
        transform: (com.example.service.AccessibilityTelemetry) -> com.example.service.AccessibilityTelemetry
    ) {
        _accessibilityTelemetry.update(transform)
    }

    fun emitGestureVisualEvent(event: com.example.service.GestureVisualEvent) {
        _gestureVisualEvents.update { current ->
            (listOf(event) + current.filterNot { it.id == event.id }).take(20)
        }
    }

    fun completeGestureVisualEvent(id: String, success: Boolean) {
        val nextStatus = if (success) {
            com.example.service.GestureVisualStatus.COMPLETED
        } else {
            com.example.service.GestureVisualStatus.FAILED
        }
        _gestureVisualEvents.update { current ->
            current.map { evt ->
                if (evt.id == id) evt.copy(status = nextStatus) else evt
            }
        }
        com.example.service.SystemGestureOverlayManager.completeGesture(id, success)
    }

    fun clearGestureVisualEvents() {
        _gestureVisualEvents.value = emptyList()
    }

    fun updateLatestScreenSnapshot(snapshot: com.example.service.ScreenSnapshot) {
        _latestScreenSnapshot.value = snapshot
    }

    fun setNotificationListenerConnected(connected: Boolean) {
        _notificationListenerConnected.value = connected
    }

    fun setActiveNotifications(notifications: List<CapturedNotification>) {
        _activeNotifications.value = notifications
    }

    fun upsertWorkflowRun(run: AutonomousWorkflowRun) {
        _workflowRuns.update { current ->
            val filtered = current.filterNot { it.runId == run.runId }
            (listOf(run) + filtered).take(25)
        }
    }

    fun clearFinishedWorkflowRuns() {
        _workflowRuns.update { current ->
            current.filter { it.status == WorkflowRunStatus.RUNNING || it.status == WorkflowRunStatus.QUEUED }
        }
    }

    fun updateVfsState(state: com.example.vfs.VfsTelemetryState) {
        _vfsState.value = state
    }

    fun updateTermuxBridgeStatus(transform: (TermuxBridgeStatus) -> TermuxBridgeStatus) {
        _termuxBridgeStatus.update(transform)
    }

    fun recordTermuxHealthProbe(
        installed: Boolean,
        connected: Boolean,
        linkState: TermuxLinkState,
        latencyMs: Long?,
        httpCode: Int?,
        home: String,
        cwd: String,
        storageReady: Boolean,
        statusMessage: String
    ): TermuxBridgeStatus {
        val now = System.currentTimeMillis()
        val sample = TermuxProbeSample(
            timestampMs = now,
            latencyMs = latencyMs,
            reachable = connected,
            httpCode = httpCode
        )
        _termuxBridgeStatus.update { current ->
            val updatedHistory = (current.latencyHistory + sample).takeLast(18)
            val validLatencies = updatedHistory.mapNotNull { if (it.reachable) it.latencyMs else null }
            val nextTotal = current.totalChecks + 1
            val nextSuccess = current.successfulChecks + if (connected) 1 else 0
            val nextFail = current.failedChecks + if (connected) 0 else 1
            val uptime = ((nextSuccess * 100f) / nextTotal.coerceAtLeast(1)).toInt().coerceIn(0, 100)
            current.copy(
                isTermuxInstalled = installed,
                isChecking = false,
                isConnected = connected,
                linkState = linkState,
                latencyMs = latencyMs ?: if (connected) current.latencyMs else null,
                avgLatencyMs = if (validLatencies.isNotEmpty()) validLatencies.sum() / validLatencies.size else current.avgLatencyMs,
                minLatencyMs = validLatencies.minOrNull() ?: current.minLatencyMs,
                maxLatencyMs = validLatencies.maxOrNull() ?: current.maxLatencyMs,
                lastCheckedAtMs = now,
                latencyHistory = updatedHistory,
                totalChecks = nextTotal,
                successfulChecks = nextSuccess,
                failedChecks = nextFail,
                uptimePercent = uptime,
                termuxHome = home.ifBlank { current.termuxHome },
                bridgeCwd = cwd.ifBlank { current.bridgeCwd },
                storageReady = if (connected) storageReady else current.storageReady,
                statusMessage = statusMessage
            )
        }
        return _termuxBridgeStatus.value
    }

    fun recordTermuxPacket(packet: TermuxPacketLog) {
        _termuxPacketLogs.update { current ->
            (listOf(packet) + current).take(MAX_TERMUX_PACKETS)
        }
        _termuxBridgeStatus.update { current ->
            val rxIncrement = if (packet.responseBytes > 0 || packet.statusCode != null) 1 else 0
            val updatedState = when {
                packet.channel == TermuxPacketChannel.TERMUX_EXEC && packet.statusCode == 401 ->
                    current.copy(isConnected = false, linkState = TermuxLinkState.AUTH_ERROR)
                packet.channel == TermuxPacketChannel.TERMUX_EXEC && packet.success ->
                    current.copy(
                        isConnected = true,
                        linkState = if (packet.durationMs >= 250L) TermuxLinkState.DEGRADED else TermuxLinkState.ONLINE,
                        latencyMs = packet.durationMs
                    )
                else -> current
            }
            updatedState.copy(
                packetTxCount = updatedState.packetTxCount + 1,
                packetRxCount = updatedState.packetRxCount + rxIncrement
            )
        }
    }

    fun clearTermuxPackets() {
        _termuxPacketLogs.value = emptyList()
        _termuxBridgeStatus.update { current ->
            current.copy(packetTxCount = 0, packetRxCount = 0)
        }
    }

    fun setTermuxCommandHistory(items: List<TermuxCommandHistoryItem>) {
        _termuxCommandHistory.value = items.take(MAX_TERMUX_HISTORY)
    }

    fun recordTermuxCommandHistory(item: TermuxCommandHistoryItem): List<TermuxCommandHistoryItem> {
        _termuxCommandHistory.update { current ->
            val withoutExactLatest = current.filterNot {
                it.command == item.command && it.target == item.target
            }
            (listOf(item) + withoutExactLatest).take(MAX_TERMUX_HISTORY)
        }
        return _termuxCommandHistory.value
    }

    fun removeTermuxCommandHistoryItem(id: String): List<TermuxCommandHistoryItem> {
        _termuxCommandHistory.update { current -> current.filterNot { it.id == id } }
        return _termuxCommandHistory.value
    }

    fun clearTermuxCommandHistory() {
        _termuxCommandHistory.value = emptyList()
    }

    fun setGestureMacros(macros: List<GestureMacro>) {
        _gestureMacros.value = macros
            .sortedByDescending { it.updatedAtMs }
            .take(GestureMacroCodec.MAX_MACROS)
    }

    fun upsertGestureMacro(macro: GestureMacro): List<GestureMacro> {
        _gestureMacros.update { current ->
            val filtered = current.filterNot { it.id == macro.id }
            (listOf(macro) + filtered)
                .sortedByDescending { it.updatedAtMs }
                .take(GestureMacroCodec.MAX_MACROS)
        }
        return _gestureMacros.value
    }

    fun removeGestureMacro(id: String): List<GestureMacro> {
        _gestureMacros.update { current -> current.filterNot { it.id == id } }
        return _gestureMacros.value
    }

    fun updateGestureMacroPlayback(transform: (GestureMacroPlaybackState) -> GestureMacroPlaybackState) {
        _gestureMacroPlayback.update(transform)
    }

    fun setGestureMacroRunHistory(records: List<GestureMacroRunRecord>) {
        _gestureMacroRunHistory.value = records
            .sortedByDescending { it.timestampMs }
            .take(GestureMacroCodec.MAX_RUN_HISTORY)
    }

    fun recordGestureMacroRun(record: GestureMacroRunRecord): List<GestureMacroRunRecord> {
        _gestureMacroRunHistory.update { current ->
            (listOf(record) + current).take(GestureMacroCodec.MAX_RUN_HISTORY)
        }
        return _gestureMacroRunHistory.value
    }

    fun clearGestureMacroRunHistory() {
        _gestureMacroRunHistory.value = emptyList()
    }

    fun updateNetworkLatency(telemetry: NetworkLatencyTelemetry) {
        _networkLatency.value = telemetry
    }

    fun setTelemetryEventLogs(logs: List<TelemetryEventLog>) {
        _telemetryEventLogs.update { current ->
            val combined = (current + logs)
                .distinctBy { it.id }
                .sortedByDescending { it.timestampMs }
                .take(MAX_TELEMETRY_EVENT_LOGS)
            combined
        }
    }

    fun recordTelemetryEvent(entry: TelemetryEventLog): List<TelemetryEventLog> {
        _telemetryEventLogs.update { current ->
            (listOf(entry) + current.filterNot { it.id == entry.id })
                .sortedByDescending { it.timestampMs }
                .take(MAX_TELEMETRY_EVENT_LOGS)
        }
        return _telemetryEventLogs.value
    }

    fun clearTelemetryEventLogs(category: TelemetryLogCategory? = null): List<TelemetryEventLog> {
        if (category == null) {
            _telemetryEventLogs.value = emptyList()
        } else {
            _telemetryEventLogs.update { current -> current.filterNot { it.category == category } }
        }
        return _telemetryEventLogs.value
    }

    fun updateTunnelMetrics(transform: (TunnelConnectionMetrics) -> TunnelConnectionMetrics) {
        _tunnelMetrics.update(transform)
    }

    fun recordTunnelEvent(event: TunnelReconnectEvent) {
        _tunnelMetrics.update { current ->
            current.copy(
                recentEvents = (listOf(event) + current.recentEvents.filterNot { it.id == event.id }).take(16)
            )
        }
    }

    fun recordDropIncident(record: DropIncidentRecord): List<DropIncidentRecord> {
        val knownSecrets = listOf(
            _config.value.bearerToken,
            _config.value.persistentRelaySecret,
            _config.value.tunnelAuthToken,
            _config.value.claudeApiKey,
            _config.value.openAiApiKey
        )
        val sanitized = record.copy(
            cause = ReliabilitySanitizer.sanitizeUiMessage(
                rawMessage = record.cause,
                fallbackCode = record.errorCode,
                port = _config.value.port,
                knownSecrets = knownSecrets
            ),
            endpoint = ReliabilitySanitizer.redactTokens(record.endpoint, knownSecrets)
        )
        _dropIncidents.update { current ->
            (listOf(sanitized) + current.filterNot { it.id == sanitized.id })
                .sortedByDescending { it.timestampMs }
                .take(MAX_DROP_INCIDENTS)
        }
        return _dropIncidents.value
    }

    fun clearDropIncidents() {
        _dropIncidents.value = emptyList()
    }

    fun updateSelfTestReport(report: ReliabilitySelfTestReport?) {
        _selfTestReport.value = report
    }

    private val _isAutomationPaused = MutableStateFlow(false)
    val isAutomationPaused: StateFlow<Boolean> = _isAutomationPaused.asStateFlow()

    fun toggleAutomationPaused(): Boolean {
        _isAutomationPaused.update { !it }
        return _isAutomationPaused.value
    }

    fun setAutomationPaused(paused: Boolean) {
        _isAutomationPaused.value = paused
    }

    private val _activeHudThought = MutableStateFlow<String?>(null)
    val activeHudThought: StateFlow<String?> = _activeHudThought.asStateFlow()

    fun setHudThought(thought: String?) {
        _activeHudThought.value = thought
    }

    private val _isFloatingHudActive = MutableStateFlow(false)
    val isFloatingHudActive: StateFlow<Boolean> = _isFloatingHudActive.asStateFlow()

    fun setFloatingHudActive(active: Boolean) {
        _isFloatingHudActive.value = active
    }

    private val _monitoredPortsSummary = MutableStateFlow(MonitoredPortsLiveSummary())
    val monitoredPortsSummary: StateFlow<MonitoredPortsLiveSummary> = _monitoredPortsSummary.asStateFlow()

    private val _monitoredPortsRevision = MutableStateFlow(0)
    val monitoredPortsRevision: StateFlow<Int> = _monitoredPortsRevision.asStateFlow()

    fun updateMonitoredPortsSummary(summary: MonitoredPortsLiveSummary) {
        _monitoredPortsSummary.value = summary
    }

    fun bumpMonitoredPortsRevision() {
        _monitoredPortsRevision.value = _monitoredPortsRevision.value + 1
    }
}

data class MonitoredPortsLiveSummary(
    val totalPorts: Int = 0,
    val onlinePorts: Int = 0,
    val offlinePorts: Int = 0,
    val pausedPorts: Int = 0,
    val intervalMs: Long = 45_000L,
    val lastCheckedAtMs: Long? = null
)
