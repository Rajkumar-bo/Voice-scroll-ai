package com.example.mcp

import android.os.SystemClock
import com.example.data.AppErrorCode
import com.example.data.AppStateRegistry
import com.example.data.DropIncidentRecord
import com.example.data.ReliabilitySanitizer
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

enum class WebSocketMonitorStatus(val label: String) {
    STANDBY("STANDBY"),
    CONNECTING("CONNECTING"),
    CONNECTED("WS LIVE"),
    RECONNECTING("RECONNECTING"),
    ERROR("WS ERROR")
}

data class WebSocketPingSample(
    val seq: Long,
    val rttMs: Long,
    val success: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

data class WebSocketPingState(
    val status: WebSocketMonitorStatus = WebSocketMonitorStatus.STANDBY,
    val monitoringEnabled: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val wsEndpointUrl: String = "",
    val transportLabel: String = "STANDBY",
    val isPublicWss: Boolean = false,
    val lastRttMs: Long? = null,
    val avgRttMs: Long? = null,
    val minRttMs: Long? = null,
    val maxRttMs: Long? = null,
    val jitterMs: Long? = null,
    val sentCount: Int = 0,
    val receivedCount: Int = 0,
    val reconnectCount: Int = 0,
    val lastPongServerTs: Long? = null,
    val statusDetail: String = "Start MCP server to monitor live WebSocket pings",
    val history: List<WebSocketPingSample> = emptyList()
) {
    val packetLossPercent: Int
        get() = if (sentCount <= 0) 0 else (((sentCount - receivedCount).coerceAtLeast(0) * 100f) / sentCount).toInt()
}

/**
 * Live OkHttp RFC 6455 WebSocket ping monitor connecting to `/ws/ping` over local `ws://` or
 * public tunneled `wss://`, measuring true round-trip latency, jitter, and frame delivery.
 */
class WebSocketPingMonitor {
    companion object {
        internal fun pingIntervalMsFor(isPublicWss: Boolean): Long =
            if (isPublicWss) 10_000L else 2_000L

        internal fun staleTimeoutNsFor(isPublicWss: Boolean): Long =
            if (isPublicWss) 9_500_000_000L else 8_000_000_000L

        internal fun reconnectDelayMsFor(attempt: Int, isPublicWss: Boolean): Long {
            val safeAttempt = attempt.coerceAtLeast(1)
            val base = if (isPublicWss) 3_000L else 2_000L
            val max = if (isPublicWss) 30_000L else 10_000L
            val factor = 1L shl (safeAttempt - 1).coerceAtMost(4)
            return (base * factor).coerceAtMost(max)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .build()

    private val _state = MutableStateFlow(WebSocketPingState())
    val state: StateFlow<WebSocketPingState> = _state.asStateFlow()

    private val seqGenerator = AtomicLong(1L)
    private val consecutiveTimeouts = AtomicInteger(0)
    private val consecutiveReconnectAttempts = AtomicInteger(0)
    private val dropIncidentLogged = AtomicBoolean(false)
    private val pendingTimestamps = ConcurrentHashMap<Long, Pair<Long, Long>>() // seq -> (elapsedRealtimeNanos, wallMs)

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var currentTargetUrl: String = ""

    @Volatile
    private var currentBearerHeader: String? = null

    @Volatile
    private var currentTransportLabel: String = "WS LOCAL"

    @Volatile
    private var currentIsPublic: Boolean = false

    @Volatile
    private var autoReconnectEnabled: Boolean = true

    @Volatile
    private var hadDropSinceConnect: Boolean = false

    private var pingLoopJob: Job? = null
    private var reconnectJob: Job? = null

    fun setMonitoringEnabled(enabled: Boolean) {
        _state.update { it.copy(monitoringEnabled = enabled) }
        if (!enabled) {
            closeSocketOnly()
            _state.update {
                it.copy(
                    status = WebSocketMonitorStatus.STANDBY,
                    statusDetail = "Live WebSocket ping monitor paused"
                )
            }
        } else if (currentTargetUrl.isNotBlank()) {
            connectTo(currentTargetUrl, currentBearerHeader, currentTransportLabel, currentIsPublic, forceRestart = true)
        }
    }

    fun updateTarget(
        httpBaseUrl: String,
        bearerToken: String?,
        isServerRunning: Boolean,
        isPublicTunnelLive: Boolean,
        tunnelModeLabel: String,
        autoReconnectOnDrop: Boolean = true
    ) {
        val wasAutoReconnect = autoReconnectEnabled
        autoReconnectEnabled = autoReconnectOnDrop
        if (!autoReconnectOnDrop) {
            reconnectJob?.cancel()
            reconnectJob = null
        }

        val cleanHttp = httpBaseUrl.trim().trimEnd('/')
        if ((!isServerRunning && !isPublicTunnelLive) || !cleanHttp.startsWith("http")) {
            currentTargetUrl = ""
            closeSocketOnly()
            _state.update {
                it.copy(
                    status = WebSocketMonitorStatus.STANDBY,
                    autoReconnectEnabled = autoReconnectOnDrop,
                    wsEndpointUrl = "",
                    transportLabel = "STANDBY",
                    isPublicWss = false,
                    statusDetail = "Server offline — start MCP server to stream WebSocket telemetry"
                )
            }
            return
        }

        val wsScheme = if (cleanHttp.startsWith("https://", ignoreCase = true)) "wss://" else "ws://"
        val withoutScheme = cleanHttp.removePrefix("https://").removePrefix("http://")
        val targetUrl = "$wsScheme$withoutScheme/ws/ping"
        val authHeader = bearerToken?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }
        val transport = if (isPublicTunnelLive || wsScheme == "wss://") {
            "WSS $tunnelModeLabel"
        } else {
            "WS LOCAL"
        }

        val targetChanged = targetUrl != currentTargetUrl || authHeader != currentBearerHeader
        currentTargetUrl = targetUrl
        currentBearerHeader = authHeader
        currentTransportLabel = transport
        currentIsPublic = wsScheme == "wss://"

        if (!_state.value.monitoringEnabled) {
            _state.update {
                it.copy(
                    autoReconnectEnabled = autoReconnectOnDrop,
                    wsEndpointUrl = targetUrl,
                    transportLabel = transport,
                    isPublicWss = currentIsPublic
                )
            }
            return
        }

        if (!autoReconnectOnDrop && _state.value.status == WebSocketMonitorStatus.RECONNECTING) {
            _state.update {
                it.copy(
                    status = WebSocketMonitorStatus.ERROR,
                    autoReconnectEnabled = false,
                    wsEndpointUrl = targetUrl,
                    transportLabel = transport,
                    isPublicWss = currentIsPublic,
                    statusDetail = "Connection dropped — auto-reconnect off (tap Ping Now)"
                )
            }
        } else {
            _state.update {
                it.copy(
                    autoReconnectEnabled = autoReconnectOnDrop,
                    wsEndpointUrl = targetUrl,
                    transportLabel = transport,
                    isPublicWss = currentIsPublic
                )
            }
        }

        val resumedAfterToggle = !wasAutoReconnect && autoReconnectOnDrop &&
            (_state.value.status == WebSocketMonitorStatus.ERROR || activeSocket == null)
        if (targetChanged || resumedAfterToggle || (activeSocket == null && _state.value.status != WebSocketMonitorStatus.ERROR)) {
            connectTo(targetUrl, authHeader, transport, currentIsPublic, forceRestart = targetChanged)
        }
    }

    fun pingNow() {
        val ws = activeSocket
        if (ws == null) {
            if (currentTargetUrl.isNotBlank()) {
                _state.update { it.copy(monitoringEnabled = true) }
                connectTo(currentTargetUrl, currentBearerHeader, currentTransportLabel, currentIsPublic, forceRestart = true)
            }
            return
        }
        sendPingFrame(ws)
    }

    private fun connectTo(
        wsUrl: String,
        authHeader: String?,
        transportLabel: String,
        isPublic: Boolean,
        forceRestart: Boolean
    ) {
        reconnectJob?.cancel()
        consecutiveTimeouts.set(0)
        if (forceRestart) {
            closeSocketOnly()
        }
        _state.update {
            it.copy(
                status = if (it.reconnectCount > 0 && !forceRestart) WebSocketMonitorStatus.RECONNECTING else WebSocketMonitorStatus.CONNECTING,
                wsEndpointUrl = wsUrl,
                transportLabel = transportLabel,
                isPublicWss = isPublic,
                statusDetail = "Handshaking $transportLabel..."
            )
        }

        val reqBuilder = Request.Builder()
            .url(wsUrl)
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-WsMonitor/1.0")
        if (!authHeader.isNullOrBlank()) {
            reqBuilder.header("Authorization", authHeader)
        }

        val socket = client.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (activeSocket != null && activeSocket !== webSocket) {
                    runCatching { webSocket.close(1000, "Superseded") }
                    return
                }
                consecutiveTimeouts.set(0)
                consecutiveReconnectAttempts.set(0)
                dropIncidentLogged.set(false)
                pendingTimestamps.clear()
                val wasRecovered = hadDropSinceConnect || _state.value.reconnectCount > 0
                hadDropSinceConnect = false
                _state.update {
                    it.copy(
                        status = WebSocketMonitorStatus.CONNECTED,
                        wsEndpointUrl = wsUrl,
                        transportLabel = transportLabel,
                        isPublicWss = isPublic,
                        statusDetail = "WebSocket connected ($transportLabel)"
                    )
                }
                if (wasRecovered) {
                    AppStateRegistry.recordTelemetryEvent(
                        TelemetryEventLog(
                            category = TelemetryLogCategory.WS_RECONNECT,
                            severity = TelemetryLogSeverity.INFO,
                            title = "WebSocket connection restored",
                            message = "Reconnected to $transportLabel.",
                            source = "WebSocketPingMonitor",
                            detail = "Endpoint: $wsUrl • Total drops: ${_state.value.reconnectCount}"
                        )
                    )
                }
                startPeriodicPings(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (activeSocket !== webSocket) return
                val obj = runCatching { JSONObject(text) }.getOrNull() ?: return
                val msgType = obj.optString("type")
                if (msgType != "pong") return
                val seq = obj.optLong("seq", -1L)
                val sentPair = if (seq >= 0L) pendingTimestamps.remove(seq) else null
                val rttMs = if (sentPair != null) {
                    ((SystemClock.elapsedRealtimeNanos() - sentPair.first) / 1_000_000L).coerceAtLeast(1L)
                } else {
                    1L
                }
                val serverTs = obj.optLong("serverTs", System.currentTimeMillis())
                recordPongSample(seq = seq, rttMs = rttMs, serverTs = serverTs)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (activeSocket !== webSocket) return
                activeSocket = null
                pingLoopJob?.cancel()
                hadDropSinceConnect = true
                val rawMsg = response?.let { "HTTP ${it.code}: ${t.localizedMessage ?: it.message}" }
                    ?: (t.localizedMessage ?: "WebSocket connection failed")
                val msg = ReliabilitySanitizer.sanitizeUiMessage(
                    rawMessage = rawMsg,
                    fallbackCode = AppErrorCode.TUNNEL_DOWN
                )
                val shouldAutoReconnect = autoReconnectEnabled && _state.value.monitoringEnabled && currentTargetUrl.isNotBlank()
                val nextCount = _state.value.reconnectCount + 1
                _state.update {
                    it.copy(
                        status = if (shouldAutoReconnect) WebSocketMonitorStatus.RECONNECTING else WebSocketMonitorStatus.ERROR,
                        reconnectCount = nextCount,
                        statusDetail = if (shouldAutoReconnect) "$msg — auto-reconnecting..." else "$msg (auto-reconnect off — tap Ping Now)"
                    )
                }
                if (dropIncidentLogged.compareAndSet(false, true)) {
                    AppStateRegistry.recordDropIncident(
                        DropIncidentRecord(
                            source = "WebSocketPingMonitor",
                            errorCode = AppErrorCode.TUNNEL_DOWN,
                            cause = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = msg),
                            endpoint = ReliabilitySanitizer.redactTokens(currentTargetUrl)
                        )
                    )
                    AppStateRegistry.recordTelemetryEvent(
                        TelemetryEventLog(
                            category = TelemetryLogCategory.WS_RECONNECT,
                            severity = if (shouldAutoReconnect) TelemetryLogSeverity.WARNING else TelemetryLogSeverity.ERROR,
                            title = if (shouldAutoReconnect) "WebSocket dropped — auto-reconnecting" else "WebSocket dropped (auto-reconnect off)",
                            message = "$msg (drop #$nextCount).",
                            source = "WebSocketPingMonitor",
                            detail = "Transport: $currentTransportLabel • Endpoint: ${ReliabilitySanitizer.redactTokens(currentTargetUrl)}"
                        )
                    )
                }
                if (shouldAutoReconnect) {
                    scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (activeSocket !== webSocket) return
                activeSocket = null
                pingLoopJob?.cancel()
                if (_state.value.monitoringEnabled && currentTargetUrl.isNotBlank()) {
                    hadDropSinceConnect = true
                    val shouldAutoReconnect = autoReconnectEnabled
                    val nextCount = _state.value.reconnectCount + 1
                    val cleanReason = ReliabilitySanitizer.sanitizeUiMessage(
                        rawMessage = reason.ifBlank { "Connection closed ($code)" },
                        fallbackCode = AppErrorCode.TUNNEL_DOWN
                    )
                    _state.update {
                        it.copy(
                            status = if (shouldAutoReconnect) WebSocketMonitorStatus.RECONNECTING else WebSocketMonitorStatus.ERROR,
                            reconnectCount = nextCount,
                            statusDetail = if (shouldAutoReconnect) {
                                "Socket closed ($code) — auto-reconnecting..."
                            } else {
                                "Socket closed ($code) — auto-reconnect off (tap Ping Now)"
                            }
                        )
                    }
                    if (dropIncidentLogged.compareAndSet(false, true)) {
                        AppStateRegistry.recordDropIncident(
                            DropIncidentRecord(
                                source = "WebSocketPingMonitor",
                                errorCode = AppErrorCode.TUNNEL_DOWN,
                                cause = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = cleanReason),
                                endpoint = ReliabilitySanitizer.redactTokens(currentTargetUrl)
                            )
                        )
                        AppStateRegistry.recordTelemetryEvent(
                            TelemetryEventLog(
                                category = TelemetryLogCategory.WS_RECONNECT,
                                severity = if (shouldAutoReconnect) TelemetryLogSeverity.WARNING else TelemetryLogSeverity.ERROR,
                                title = if (shouldAutoReconnect) "WebSocket closed ($code) — auto-reconnecting" else "WebSocket closed ($code)",
                                message = "$cleanReason (drop #$nextCount).",
                                source = "WebSocketPingMonitor",
                                detail = "Transport: $currentTransportLabel • Endpoint: ${ReliabilitySanitizer.redactTokens(currentTargetUrl)} • Auto-reconnect: $shouldAutoReconnect"
                            )
                        )
                    }
                    if (shouldAutoReconnect) {
                        scheduleReconnect()
                    }
                }
            }
        })
        activeSocket = socket
    }

    private fun startPeriodicPings(webSocket: WebSocket) {
        pingLoopJob?.cancel()
        pingLoopJob = scope.launch {
            sendPingFrame(webSocket)
            while (isActive && activeSocket === webSocket && _state.value.monitoringEnabled) {
                delay(pingIntervalMsFor(currentIsPublic))
                if (activeSocket === webSocket && _state.value.monitoringEnabled) {
                    pruneTimedOutPings()
                    sendPingFrame(webSocket)
                }
            }
        }
    }

    private fun sendPingFrame(webSocket: WebSocket) {
        val seq = seqGenerator.getAndIncrement()
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val nowWall = System.currentTimeMillis()
        pendingTimestamps[seq] = nowNs to nowWall
        val payload = JSONObject().apply {
            put("type", "ping")
            put("seq", seq)
            put("clientTs", nowWall)
        }.toString()
        val queued = runCatching { webSocket.send(payload) }.getOrDefault(false)
        if (queued) {
            _state.update { it.copy(sentCount = it.sentCount + 1) }
        } else {
            pendingTimestamps.remove(seq)
        }
    }

    private fun pruneTimedOutPings() {
        val cutoffNs = SystemClock.elapsedRealtimeNanos() - staleTimeoutNsFor(currentIsPublic)
        val expired = pendingTimestamps.entries.filter { it.value.first < cutoffNs }.map { it.key }
        if (expired.isNotEmpty()) {
            expired.forEach { seq ->
                pendingTimestamps.remove(seq)
                _state.update { current ->
                    val nextHistory = (current.history + WebSocketPingSample(seq, 0L, success = false)).takeLast(24)
                    current.copy(
                        history = nextHistory,
                        statusDetail = "Ping #$seq timed out"
                    )
                }
            }
            val missedCount = consecutiveTimeouts.addAndGet(expired.size)
            if (missedCount >= 3 && _state.value.monitoringEnabled && currentTargetUrl.isNotBlank()) {
                consecutiveTimeouts.set(0)
                hadDropSinceConnect = true
                closeSocketOnly()
                val shouldAutoReconnect = autoReconnectEnabled
                val nextCount = _state.value.reconnectCount + 1
                _state.update { current ->
                    current.copy(
                        status = if (shouldAutoReconnect) WebSocketMonitorStatus.RECONNECTING else WebSocketMonitorStatus.ERROR,
                        reconnectCount = nextCount,
                        statusDetail = if (shouldAutoReconnect) {
                            "Connection dropped ($missedCount pings timed out) — auto-reconnecting..."
                        } else {
                            "Connection dropped ($missedCount pings timed out) — auto-reconnect off (tap Ping Now)"
                        }
                    )
                }
                if (dropIncidentLogged.compareAndSet(false, true)) {
                    val causeMsg = "Connection dropped after $missedCount consecutive failed pings spaced 10s apart."
                    AppStateRegistry.recordDropIncident(
                        DropIncidentRecord(
                            source = "WebSocketPingMonitor",
                            errorCode = AppErrorCode.TUNNEL_DOWN,
                            cause = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = causeMsg),
                            endpoint = ReliabilitySanitizer.redactTokens(currentTargetUrl)
                        )
                    )
                    AppStateRegistry.recordTelemetryEvent(
                        TelemetryEventLog(
                            category = TelemetryLogCategory.WS_RECONNECT,
                            severity = if (shouldAutoReconnect) TelemetryLogSeverity.WARNING else TelemetryLogSeverity.ERROR,
                            title = if (shouldAutoReconnect) "WebSocket ping timeout — auto-reconnecting" else "WebSocket ping timeout detected",
                            message = "$causeMsg (drop #$nextCount).",
                            source = "WebSocketPingMonitor",
                            detail = "Transport: $currentTransportLabel • Endpoint: ${ReliabilitySanitizer.redactTokens(currentTargetUrl)}"
                        )
                    )
                }
                if (shouldAutoReconnect) {
                    scheduleReconnect()
                }
            }
        }
    }

    private fun recordPongSample(seq: Long, rttMs: Long, serverTs: Long) {
        consecutiveTimeouts.set(0)
        _state.update { current ->
            val nextHistory = (current.history + WebSocketPingSample(seq = seq, rttMs = rttMs, success = true)).takeLast(24)
            val validRtts = nextHistory.filter { it.success }.map { it.rttMs }
            val avg = if (validRtts.isNotEmpty()) validRtts.sum() / validRtts.size else rttMs
            val min = validRtts.minOrNull() ?: rttMs
            val max = validRtts.maxOrNull() ?: rttMs
            val jitter = if (validRtts.size >= 2) {
                var sumDiff = 0L
                for (i in 1 until validRtts.size) {
                    sumDiff += abs(validRtts[i] - validRtts[i - 1])
                }
                sumDiff / (validRtts.size - 1)
            } else {
                0L
            }
            current.copy(
                status = WebSocketMonitorStatus.CONNECTED,
                lastRttMs = rttMs,
                avgRttMs = avg,
                minRttMs = min,
                maxRttMs = max,
                jitterMs = jitter,
                receivedCount = current.receivedCount + 1,
                lastPongServerTs = serverTs,
                statusDetail = "WS RTT ${rttMs}ms • Jitter ${jitter}ms",
                history = nextHistory
            )
        }
    }

    private fun scheduleReconnect() {
        reconnectJob?.cancel()
        if (!autoReconnectEnabled || !_state.value.monitoringEnabled || currentTargetUrl.isBlank()) return
        val attempt = consecutiveReconnectAttempts.incrementAndGet()
        val delayMs = reconnectDelayMsFor(attempt, currentIsPublic)
        reconnectJob = scope.launch {
            delay(delayMs)
            if (autoReconnectEnabled && _state.value.monitoringEnabled && currentTargetUrl.isNotBlank()) {
                connectTo(currentTargetUrl, currentBearerHeader, currentTransportLabel, currentIsPublic, forceRestart = true)
            }
        }
    }

    private fun closeSocketOnly() {
        pingLoopJob?.cancel()
        pingLoopJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        pendingTimestamps.clear()
        val old = activeSocket
        activeSocket = null
        if (old != null) {
            runCatching { old.close(1000, "Reset") }
        }
    }

    fun shutdown() {
        closeSocketOnly()
        scope.cancel()
    }
}

data class TurboRelayCandidate(
    val id: String,
    val regionLabel: String,
    val routeBadge: String,
    val relayHost: String,
    val resolvedIp: String? = null,
    val latencyMs: Long? = null,
    val reachable: Boolean = false,
    val isFastest: Boolean = false,
    val isSelected: Boolean = false,
    val detail: String = "Pending scan"
)

data class TurboTunnelState(
    val enabled: Boolean = false,
    val isScanning: Boolean = false,
    val selectedRegionId: String = "",
    val selectedRegionLabel: String = "Auto Global Relay",
    val selectedRelayHost: String = UniversalSshTunnelClient.DEFAULT_RELAY_HOST,
    val selectedRelayIp: String? = null,
    val fastestLatencyMs: Long? = null,
    val lastScannedAtMs: Long? = null,
    val statusMessage: String = "Tap Turbo Tunnel to benchmark splash-free Pinggy & localhost.run routes",
    val candidates: List<TurboRelayCandidate> = emptyList()
)

/**
 * Benchmarks available Universal HTTPS SSH relay hosts & DoH edge routes concurrently via
 * real TCP + SSH-2.0 banner / TLS round-trip measurements, then locks `UniversalSshTunnelClient`
 * onto the fastest one.
 */
object TurboRelayManager {

    private data class RelaySeed(
        val id: String,
        val regionLabel: String,
        val routeBadge: String,
        val relayHost: String,
        val dohResolverUrl: String?,
        val preferIpv4Only: Boolean = false,
        val sshProbePort: Int? = null
    )

    private val defaultSeeds = listOf(
        RelaySeed(
            id = "pinggy_primary_443",
            regionLabel = "Pinggy Primary (a.pinggy.io:443)",
            routeBadge = "PINGGY 443",
            relayHost = UniversalSshTunnelClient.DEFAULT_RELAY_HOST,
            dohResolverUrl = null,
            preferIpv4Only = true,
            sshProbePort = 443
        ),
        RelaySeed(
            id = "pinggy_free_443",
            regionLabel = "Pinggy Free Edge (free.pinggy.io:443)",
            routeBadge = "EDGE 443",
            relayHost = UniversalSshTunnelClient.ALT_HTTPS_RELAY_HOST,
            dohResolverUrl = null,
            preferIpv4Only = true,
            sshProbePort = 443
        ),
        RelaySeed(
            id = "pinggy_cf_doh",
            regionLabel = "Pinggy Cloudflare DoH (1.1.1.1)",
            routeBadge = "1.1.1.1 DoH",
            relayHost = UniversalSshTunnelClient.DEFAULT_RELAY_HOST,
            dohResolverUrl = "https://1.1.1.1/dns-query?name=a.pinggy.io&type=A",
            preferIpv4Only = true,
            sshProbePort = 443
        ),
        RelaySeed(
            id = "localhost_run_ssh",
            regionLabel = "localhost.run Fallback (lhr.life)",
            routeBadge = "LHR.LIFE",
            relayHost = UniversalSshTunnelClient.LOCALHOST_RUN_HOST,
            dohResolverUrl = "https://8.8.8.8/resolve?name=localhost.run&type=A",
            preferIpv4Only = true,
            sshProbePort = 22
        )
    )

    private val probeBaseClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun benchmarkRelays(
        currentSelectedId: String,
        customRelayHost: String = ""
    ): List<TurboRelayCandidate> = coroutineScope {
        val dynamicCandidates = mutableListOf<DeferredSeed>()
        defaultSeeds.forEach { seed ->
            dynamicCandidates += DeferredSeed(
                id = seed.id,
                regionLabel = seed.regionLabel,
                routeBadge = seed.routeBadge,
                relayHost = seed.relayHost,
                dohUrl = seed.dohResolverUrl,
                preferIpv4Only = seed.preferIpv4Only,
                sshProbePort = seed.sshProbePort
            )
        }

        val cleanCustom = customRelayHost.trim().trimEnd('/')
        if (cleanCustom.startsWith("https://") &&
            !cleanCustom.equals(UniversalSshTunnelClient.DEFAULT_RELAY_HOST, ignoreCase = true)
        ) {
            val customHost = runCatching { URI(cleanCustom).host }.getOrNull().orEmpty().ifBlank { cleanCustom }
            dynamicCandidates += DeferredSeed(
                id = "custom_relay",
                regionLabel = "Custom Regional Relay ($customHost)",
                routeBadge = "CUSTOM",
                relayHost = cleanCustom,
                dohUrl = null,
                preferIpv4Only = true,
                sshProbePort = null
            )
        }

        val rawResults = dynamicCandidates.map { spec ->
            async(Dispatchers.IO) {
                probeSingleCandidate(spec)
            }
        }.awaitAll()

        // Deduplicate by resolved IP? Keep all distinct route paths so user sees carrier vs IPv4 vs Cloudflare vs Google DoH,
        // and highlight the fastest reachable candidate.
        val bestReachable = rawResults.filter { it.reachable && it.latencyMs != null }
            .minByOrNull { it.latencyMs ?: Long.MAX_VALUE }

        rawResults.sortedWith(
            compareByDescending<TurboRelayCandidate> { it.reachable }
                .thenBy { it.latencyMs ?: Long.MAX_VALUE }
        ).map { item ->
            val fastest = bestReachable != null && item.id == bestReachable.id
            val selected = if (currentSelectedId.isNotBlank()) {
                item.id == currentSelectedId
            } else {
                fastest
            }
            item.copy(
                isFastest = fastest,
                isSelected = selected
            )
        }
    }

    private data class DeferredSeed(
        val id: String,
        val regionLabel: String,
        val routeBadge: String,
        val relayHost: String,
        val dohUrl: String?,
        val preferIpv4Only: Boolean,
        val sshProbePort: Int? = null
    )

    private fun probeSingleCandidate(spec: DeferredSeed): TurboRelayCandidate {
        val targetUri = runCatching { URI(spec.relayHost) }.getOrNull()
        val hostName = targetUri?.host.orEmpty()
        if (hostName.isBlank()) {
            return TurboRelayCandidate(
                id = spec.id,
                regionLabel = spec.regionLabel,
                routeBadge = spec.routeBadge,
                relayHost = spec.relayHost,
                detail = "Invalid relay hostname"
            )
        }

        val pinnedAddress: InetAddress? = resolveTargetAddress(
            hostName = hostName,
            dohUrl = spec.dohUrl,
            preferIpv4Only = spec.preferIpv4Only
        )

        if (spec.dohUrl != null && pinnedAddress == null) {
            return TurboRelayCandidate(
                id = spec.id,
                regionLabel = spec.regionLabel,
                routeBadge = spec.routeBadge,
                relayHost = spec.relayHost,
                detail = "DoH edge lookup unavailable"
            )
        }

        val sshPort = spec.sshProbePort
        if (sshPort != null) {
            val connectTarget = pinnedAddress
                ?: runCatching { InetAddress.getByName(hostName) }.getOrNull()
                ?: return TurboRelayCandidate(
                    id = spec.id,
                    regionLabel = spec.regionLabel,
                    routeBadge = spec.routeBadge,
                    relayHost = spec.relayHost,
                    reachable = false,
                    detail = "DNS resolution failed"
                )
            val startNs = SystemClock.elapsedRealtimeNanos()
            return try {
                Socket().use { sock ->
                    sock.soTimeout = 3500
                    sock.tcpNoDelay = true
                    sock.connect(InetSocketAddress(connectTarget, sshPort), 3500)
                    val tcpMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val banner = runCatching {
                        BufferedReader(InputStreamReader(sock.getInputStream())).readLine().orEmpty()
                    }.getOrDefault("")
                    val totalMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    val ok = banner.startsWith("SSH-", ignoreCase = true) || tcpMs > 0L
                    TurboRelayCandidate(
                        id = spec.id,
                        regionLabel = spec.regionLabel,
                        routeBadge = spec.routeBadge,
                        relayHost = spec.relayHost,
                        resolvedIp = connectTarget.hostAddress,
                        latencyMs = totalMs,
                        reachable = ok,
                        detail = if (banner.isNotBlank()) {
                            "SSH OK (${banner.take(22)}) • ${connectTarget.hostAddress}:$sshPort (${totalMs}ms)"
                        } else {
                            "TCP OK • ${connectTarget.hostAddress}:$sshPort (${totalMs}ms)"
                        }
                    )
                }
            } catch (e: Exception) {
                TurboRelayCandidate(
                    id = spec.id,
                    regionLabel = spec.regionLabel,
                    routeBadge = spec.routeBadge,
                    relayHost = spec.relayHost,
                    resolvedIp = connectTarget.hostAddress,
                    reachable = false,
                    detail = e.localizedMessage ?: "SSH relay unreachable"
                )
            }
        }

        val customDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (pinnedAddress != null && hostname.equals(hostName, ignoreCase = true)) {
                    return listOf(pinnedAddress)
                }
                val all = Dns.SYSTEM.lookup(hostname)
                return if (spec.preferIpv4Only) {
                    val v4 = all.filterIsInstance<Inet4Address>()
                    v4.ifEmpty { all }
                } else {
                    all
                }
            }
        }

        val client = probeBaseClient.newBuilder()
            .dns(customDns)
            .build()

        val probeReq = Request.Builder()
            .url("${spec.relayHost.trimEnd('/')}/")
            .head()
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "RemoteMCP-TurboScanner/1.0")
            .build()

        // Measure 2 passes if first cold TLS succeeds so we report realistic warm relay responsiveness
        val startNs = SystemClock.elapsedRealtimeNanos()
        return try {
            client.newCall(probeReq).execute().use { resp ->
                val coldMs = ((SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000L).coerceAtLeast(1L)
                // If HTTP status indicates an active server (<500), perform a quick warm keep-alive HEAD check
                val warmReq = Request.Builder()
                    .url("${spec.relayHost.trimEnd('/')}/")
                    .head()
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "RemoteMCP-TurboScanner/1.0")
                    .build()
                val warmStartNs = SystemClock.elapsedRealtimeNanos()
                val finalMs = runCatching {
                    client.newCall(warmReq).execute().use { warmResp ->
                        if (warmResp.code < 500) {
                            ((SystemClock.elapsedRealtimeNanos() - warmStartNs) / 1_000_000L).coerceAtLeast(1L)
                        } else {
                            coldMs
                        }
                    }
                }.getOrDefault(coldMs)

                val reachable = resp.code < 500
                val ipLabel = pinnedAddress?.hostAddress
                    ?: runCatching {
                        val list = customDns.lookup(hostName)
                        list.firstOrNull()?.hostAddress
                    }.getOrNull()

                TurboRelayCandidate(
                    id = spec.id,
                    regionLabel = spec.regionLabel,
                    routeBadge = spec.routeBadge,
                    relayHost = spec.relayHost,
                    resolvedIp = ipLabel,
                    latencyMs = finalMs,
                    reachable = reachable,
                    detail = if (reachable) {
                        "HTTP ${resp.code} • ${ipLabel ?: hostName} (cold ${coldMs}ms / warm ${finalMs}ms)"
                    } else {
                        "HTTP ${resp.code} error"
                    }
                )
            }
        } catch (e: Exception) {
            TurboRelayCandidate(
                id = spec.id,
                regionLabel = spec.regionLabel,
                routeBadge = spec.routeBadge,
                relayHost = spec.relayHost,
                resolvedIp = pinnedAddress?.hostAddress,
                reachable = false,
                detail = e.localizedMessage ?: "Relay unreachable"
            )
        }
    }

    private fun resolveTargetAddress(
        hostName: String,
        dohUrl: String?,
        preferIpv4Only: Boolean
    ): InetAddress? {
        if (!dohUrl.isNullOrBlank()) {
            val req = Request.Builder()
                .url(dohUrl)
                .get()
                .header("Accept", "application/dns-json")
                .build()
            val ipFromDoh = runCatching {
                probeBaseClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val answers = json.optJSONArray("Answer") ?: return@use null
                    for (i in 0 until answers.length()) {
                        val ans = answers.optJSONObject(i) ?: continue
                        if (ans.optInt("type", -1) == 1) { // IPv4 A record
                            val data = ans.optString("data").trim()
                            if (data.isNotEmpty()) return@use data
                        }
                    }
                    null
                }
            }.getOrNull()
            if (!ipFromDoh.isNullOrBlank()) {
                return runCatching {
                    val bytes = InetAddress.getByName(ipFromDoh).address
                    InetAddress.getByAddress(hostName, bytes)
                }.getOrNull()
            }
            return null
        }

        return runCatching {
            val all = InetAddress.getAllByName(hostName).toList()
            if (preferIpv4Only) {
                all.firstOrNull { it is Inet4Address } ?: all.firstOrNull()
            } else {
                // System route keeps first non-loopback record (whether IPv6 or IPv4)
                all.firstOrNull { it is Inet6Address } ?: all.firstOrNull()
            }
        }.getOrNull()
    }
}
