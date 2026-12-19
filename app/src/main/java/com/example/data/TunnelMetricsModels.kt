package com.example.data

import java.util.UUID

enum class TunnelEventKind(val label: String) {
    CONNECTED("CONNECTED"),
    RECONNECTING("RECONNECTING"),
    RESET_HEALED("RESET HEALED"),
    FALLBACK_APPLIED("FALLBACK"),
    ERROR("ERROR"),
    STOPPED("STOPPED")
}

data class TunnelReconnectEvent(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val kind: TunnelEventKind,
    val title: String,
    val detail: String,
    val latencyMs: Long? = null
)

data class TunnelConnectionMetrics(
    val status: TunnelStatus = TunnelStatus.IDLE,
    val activeUrl: String = "",
    val lockedSubdomain: String = "",
    val isUrlLocked: Boolean = false,
    val relayHost: String = "https://a.pinggy.io",
    val relayLabel: String = "Universal HTTPS (Pinggy)",
    val resolvedRelayIp: String? = null,
    val transportProtocol: String = "HTTPS",
    val activeWorkers: Int = 0,
    val activeBridges: Int = 0,
    val connectedSinceMs: Long? = null,
    val lastDisconnectedAtMs: Long? = null,
    val lastReconnectAtMs: Long? = null,
    val reconnectCount: Int = 0,
    val connectionResetCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val currentRetryAttempt: Int = 0,
    val nextRetryAtMs: Long? = null,
    val currentBackoffMs: Long? = null,
    val backoffJitterPercent: Int = TunnelReconnectDefaults.DEFAULT_JITTER_PCT,
    val transportProfileLabel: String = TunnelTransportProfile.AUTO_ADAPTIVE.label,
    val proxyEndpoint: String? = null,
    val lastResetReason: String? = null,
    val lastHandshakeLatencyMs: Long? = null,
    val recentEvents: List<TunnelReconnectEvent> = emptyList()
)
