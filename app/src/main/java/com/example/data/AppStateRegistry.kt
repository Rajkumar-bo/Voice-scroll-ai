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
}
