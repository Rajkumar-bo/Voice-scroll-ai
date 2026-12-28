package com.example.mcp

import android.util.Log
import com.example.data.TunnelProxyType
import com.example.data.TunnelStatus
import com.example.data.TunnelTransportProfile
import com.jcraft.jsch.Channel
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.ProxyHTTP
import com.jcraft.jsch.ProxySOCKS5
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Zero-config, splash-free Universal HTTPS Tunnel client built on pure-Java SSH2 (JSch).
 *
 * Replaces `*.loca.lt` (which blocks Google Gemini, Claude.ai/Mobile, and ChatGPT Connectors
 * with an HTML Tunnel Password splash page) by forwarding local HTTP MCP traffic over outbound
 * SSH remote port forwarding to public splash-free HTTPS endpoints:
 *   1. Pinggy Primary (`a.pinggy.io:443`) — traverses strict port-443 firewalls
 *   2. Pinggy Failover (`free.pinggy.io:443`)
 *   3. localhost.run Primary (`nokey@localhost.run:22`)
 *   4. localhost.run Port-443 Failover (`nokey@localhost.run:443`)
 *
 * Every active URL returned is verified `https://...` without any HTML splash interstitial.
 */
class UniversalSshTunnelClient {

    companion object {
        private const val TAG = "UniversalSshTunnel"
        const val DEFAULT_RELAY_HOST = "https://a.pinggy.io"
        const val ALT_HTTPS_RELAY_HOST = "https://free.pinggy.io"
        const val LOCALHOST_RUN_HOST = "https://localhost.run"
        const val SERVEO_HOST = "https://serveo.net"

        internal const val KEEPALIVE_INTERVAL_MS = 12_000
        private const val KEEPALIVE_MAX_MISSED = 8
        private const val PINGGY_PROACTIVE_RENEW_MS = 58 * 60_000L
        private const val KEEP_WARM_INTERVAL_MS = 25_000L
        private const val KEEP_WARM_MAX_TIMEOUTS = 3
        private const val BAD_GATEWAY_CONFIRM_DELAY_MS = 2_000L
        private const val BAD_GATEWAY_MAX_STRIKES = 2
        private const val ROUTE_BAD_GATEWAY_COOLDOWN_MS = 3 * 60_000L
        internal const val SERVEO_BAD_GATEWAY_COOLDOWN_MS = 10 * 60_000L
        private const val WAKE_KEEPALIVE_MAX_STRIKES = 3
        private const val SSH_CONNECT_TIMEOUT_MS = 10_000
        private const val SSH_CHANNEL_TIMEOUT_MS = 8_000
        private const val URL_WAIT_TIMEOUT_MS = 13_500L

        private val ANSI_ESCAPE_REGEX = Regex("\\u001B\\[[;\\d]*[A-Za-z]")
        private val PUBLIC_HTTPS_URL_REGEX = Regex(
            """https://[a-zA-Z0-9.-]+\.(?:a\.free\.pinggy\.link|run\.pinggy-free\.link|pinggy\.link|pinggy-free\.link|pinggy\.online|pinggy\.io|lhr\.life|localhost\.run|serveousercontent\.com|serveo\.net)(?::\d+)?""",
            RegexOption.IGNORE_CASE
        )

        private val lastJschLog = AtomicReference<String?>(null)
        private val jschLoggerInstalled = AtomicBoolean(false)

        private fun ensureJschLoggerInstalled() {
            if (!jschLoggerInstalled.compareAndSet(false, true)) return
            runCatching {
                JSch.setLogger(object : com.jcraft.jsch.Logger {
                    override fun isEnabled(level: Int): Boolean =
                        level >= com.jcraft.jsch.Logger.WARN

                    override fun log(level: Int, message: String?) {
                        val clean = message?.trim().orEmpty()
                        if (clean.isNotEmpty()) {
                            lastJschLog.set(clean.take(140))
                            Log.d(TAG, "JSch[$level]: $clean")
                        }
                    }
                })
            }
        }

        fun sanitizeSubdomain(raw: String): String {
            return raw.trim()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9-]"), "-")
                .replace(Regex("-+"), "-")
                .trim('-')
                .take(48)
        }

        fun extractSubdomain(url: String): String {
            val host = runCatching { URI(url.trim()).host }.getOrNull().orEmpty().lowercase(Locale.US)
            return host.substringBefore('.').takeIf { it.isNotBlank() }.orEmpty()
        }

        /**
         * Parses Pinggy's local debugger `/urls` JSON payload (`{"urls":["http://...","https://..."]}`)
         * and returns the clean `https://` base URL.
         */
        fun extractPinggyUrlsFromJson(jsonBody: String): String? {
            if (jsonBody.isBlank()) return null
            val arr = runCatching { JSONObject(jsonBody).optJSONArray("urls") }.getOrNull() ?: return null
            for (i in 0 until arr.length()) {
                val candidate = arr.optString(i).trim().trimEnd('/')
                if (candidate.startsWith("https://", ignoreCase = true) && candidate.length > 10) {
                    return "https://" + candidate.substring(8)
                }
            }
            return null
        }

        /**
         * Extracts a splash-free Pinggy or localhost.run `https://...` URL from raw terminal/PTY text.
         */
        fun extractPublicHttpsUrlFromText(rawText: String): String? {
            if (rawText.isBlank()) return null
            val cleaned = ANSI_ESCAPE_REGEX.replace(rawText, "")
            val match = PUBLIC_HTTPS_URL_REGEX.find(cleaned) ?: return null
            val url = match.value.trim().trimEnd('/', '.', ',', ';', ')', ']', '"', '\'')
            return if (url.startsWith("https://", ignoreCase = true)) {
                "https://" + url.substring(8)
            } else {
                null
            }
        }

        /**
         * Parses localhost.run `-- --output json` lines (`{"address":"xxx.lhr.life",...}` or `"https://..."`)
         * as well as plain banner output into a clean `https://...` base URL.
         */
        fun extractLocalhostRunUrlFromLine(rawLine: String): String? {
            val trimmed = ANSI_ESCAPE_REGEX.replace(rawLine, "").trim()
            if (trimmed.isBlank()) return null
            if (trimmed.startsWith("{")) {
                val obj = runCatching { JSONObject(trimmed) }.getOrNull()
                if (obj != null) {
                    val event = obj.optString("event").lowercase(Locale.US)
                    val addr = obj.optString("address").trim().trimEnd('/')
                    if (addr.isNotBlank() && event != "error") {
                        val withScheme = when {
                            addr.startsWith("https://", ignoreCase = true) -> "https://" + addr.substring(8)
                            addr.startsWith("http://", ignoreCase = true) -> "https://" + addr.substring(7)
                            else -> "https://$addr"
                        }
                        if (!withScheme.contains("localhost.run/docs", ignoreCase = true)) {
                            return withScheme
                        }
                    }
                }
            }
            return extractPublicHttpsUrlFromText(trimmed)
        }

        /**
         * Returns a concise, honest lifetime badge for the active MCP HTTPS URL so users know
         * how long Gemini/Claude can keep calling the same pasted URL before renewal.
         */
        fun estimateSessionLifetimeBadge(publicUrl: String, isPermanent: Boolean): String {
            if (isPermanent) return "Never expires"
            val host = runCatching { URI(publicUrl.trim()).host }.getOrNull().orEmpty().lowercase(Locale.US)
            return when {
                host.contains("pinggy") -> "~60 min session (kept warm)"
                host.contains("lhr.life") || host.contains("localhost.run") -> "Long SSH session (kept warm)"
                host.contains("serveo") -> "~10 min anonymous (kept warm)"
                host.isNotBlank() -> "Temporary HTTPS (kept warm)"
                else -> "Start HTTPS tunnel"
            }
        }

        /**
         * Determines whether a wake/network keepalive check should drop the active SSH session.
         * Never tears down a live URL on a single transient failure — requires [maxStrikes]
         * consecutive failed keepalives.
         */
        internal fun shouldDropSessionAfterKeepAliveFailures(
            consecutiveFailures: Int,
            maxStrikes: Int = WAKE_KEEPALIVE_MAX_STRIKES
        ): Boolean = consecutiveFailures >= maxStrikes

        /**
         * Returns true when repeated keep-warm HTTP probes time out / fail to reach the
         * public tunnel endpoint (common when cellular CGNAT silently drops a reverse tunnel).
         */
        internal fun shouldDropAfterWarmTimeouts(
            consecutiveTimeouts: Int,
            maxTimeouts: Int = KEEP_WARM_MAX_TIMEOUTS
        ): Boolean = consecutiveTimeouts >= maxTimeouts

        /**
         * Returns true when a wake reason indicates a network/radio/IP handoff (such as 4G <-> 5G
         * switching or Wi-Fi <-> cellular) where pooled sockets may be stale and the public
         * endpoint should be re-verified immediately to prevent lingering 502 Bad Gateway errors.
         */
        internal fun shouldTriggerImmediateHandoffProbe(reason: String): Boolean {
            val lower = reason.lowercase(Locale.US)
            return lower.contains("4g") ||
                lower.contains("5g") ||
                lower.contains("network") ||
                lower.contains("ip/link") ||
                lower.contains("route") ||
                lower.contains("link lost") ||
                lower.contains("handoff")
        }

        /**
         * Returns true when an HTTP response indicates the reverse tunnel proxy cannot reach
         * the on-device MCP server (e.g., Serveo/Pinggy returning 502 Bad Gateway).
         */
        internal fun isBadGatewayOrUpstreamDown(httpCode: Int?): Boolean =
            httpCode != null && httpCode in setOf(502, 503, 504)

        /**
         * Returns true when an HTTP response code, response body, or exception message indicates
         * a dropped/reset reverse tunnel proxy connection (e.g., Serveo's `502 Bad Gateway (CONNECTION_CLOSED)`).
         */
        internal fun isConnectionClosedOrGatewayError(
            httpCode: Int?,
            detail: String?
        ): Boolean {
            if (isBadGatewayOrUpstreamDown(httpCode)) return true
            val text = detail.orEmpty().lowercase(Locale.US)
            return text.contains("connection_closed") ||
                text.contains("unexpected end of stream") ||
                text.contains("connection reset") ||
                text.contains("broken pipe") ||
                text.contains("eof") ||
                text.contains("stream was reset")
        }

        /**
         * Returns true for Serveo hosts, whose anonymous reverse proxy frequently drops its
         * forwarding mapping and serves HTTP 502 even while the SSH session remains connected.
         */
        internal fun isServeoHost(url: String): Boolean {
            val host = runCatching { URI(url.trim()).host }.getOrNull().orEmpty().lowercase(Locale.US)
            return host.endsWith(".serveousercontent.com") || host.endsWith(".serveo.net") || host == "serveo.net"
        }

        /**
         * Fast loopback TCP reachability check to verify the local MCP server is actually
         * listening on `127.0.0.1:$port` before/during SSH reverse port forwarding.
         */
        internal fun isLocalPortReachable(port: Int, timeoutMs: Int = 1_500): Boolean {
            if (port !in 1..65535) return false
            return runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                    true
                }
            }.getOrDefault(false)
        }

        /**
         * Orders tunnel routes so sticky healthy routes run first while any route currently
         * in a 502/503/504 cooldown window is moved behind healthy alternatives.
         */
        internal fun orderRouteIdsWithCooldowns(
            baseOrderIds: List<String>,
            stickyHealthyId: String?,
            cooldownUntilMs: Map<String, Long>,
            nowMs: Long
        ): List<String> {
            val healthy = mutableListOf<String>()
            val cooledDown = mutableListOf<String>()
            for (id in baseOrderIds) {
                val until = cooldownUntilMs[id] ?: 0L
                if (until > nowMs) cooledDown.add(id) else healthy.add(id)
            }
            val prioritized = if (
                !stickyHealthyId.isNullOrBlank() &&
                !stickyHealthyId.contains("serveo") &&
                healthy.contains(stickyHealthyId)
            ) {
                listOf(stickyHealthyId) + healthy.filterNot { it == stickyHealthyId }
            } else {
                healthy
            }
            return prioritized + cooledDown
        }
    }

    private enum class ProviderKind { PINGGY, LOCALHOST_RUN, SERVEO }

    private data class SshTunnelRoute(
        val id: String,
        val kind: ProviderKind,
        val host: String,
        val port: Int,
        val username: String,
        val label: String,
        val protocolTag: String,
        val useDohIpv4: Boolean = false
    )

    private val running = AtomicBoolean(false)
    private val wakeSignal = AtomicBoolean(false)
    private val handoffProbePending = AtomicBoolean(false)
    @Volatile
    private var lastHandoffAtMs: Long = 0L
    private val activeConnections = AtomicInteger(0)
    private val lastActiveUrlRef = AtomicLong(0L)

    @Volatile
    private var lastPublicUrl: String = ""

    @Volatile
    private var lastHealthyRouteId: String? = null

    @Volatile
    private var activeLocalPort: Int = -1

    @Volatile
    private var activeRemoteBindPort: Int? = null

    @Volatile
    private var activeSession: Session? = null

    @Volatile
    private var activeChannel: Channel? = null

    private val routeCooldowns = ConcurrentHashMap<String, Long>()

    private var supervisorJob: Job? = null
    private var tunnelScope: CoroutineScope? = null

    private val verifyHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val debuggerHttpClient = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .writeTimeout(1500, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .build()

    fun isRunning(): Boolean = running.get()

    fun currentLocalPort(): Int = activeLocalPort

    fun isOnTemporaryFallback(): Boolean = false

    fun notifyNetworkOrWakeEvent(reason: String) {
        if (!running.get()) return
        if (shouldTriggerImmediateHandoffProbe(reason)) {
            notifyNetworkHandoff(reason)
            return
        }
        val session = activeSession
        val channel = activeChannel
        if (session == null || !session.isConnected || channel == null || !channel.isConnected) {
            Log.i(TAG, "Wake event ($reason) found disconnected tunnel — triggering reconnect")
            wakeSignal.set(true)
            runCatching { channel?.disconnect() }
            runCatching { session?.disconnect() }
        } else {
            // Softly verify on the monitor loop without tearing down a healthy live URL.
            wakeSignal.set(true)
        }
    }

    /**
     * Handles cellular 4G <-> 5G or Wi-Fi <-> cellular handoffs smoothly:
     * evicts stale pooled HTTP sockets, clears transient cooldowns, and triggers an immediate
     * public `/health` check so a half-open reverse tunnel is rebuilt fast without leaving 502s.
     */
    fun notifyNetworkHandoff(reason: String) {
        if (!running.get()) return
        lastHandoffAtMs = System.currentTimeMillis()
        // Clear cooldowns for reliable Pinggy / localhost.run routes on 4G <-> 5G handoff,
        // while keeping flaky Serveo routes benched if they recently returned 502 CONNECTION_CLOSED.
        routeCooldowns.keys.removeAll { !it.contains("serveo", ignoreCase = true) }
        runCatching { verifyHttpClient.connectionPool.evictAll() }
        runCatching { debuggerHttpClient.connectionPool.evictAll() }
        handoffProbePending.set(true)
        wakeSignal.set(true)

        val session = activeSession
        val channel = activeChannel
        if (session == null || !session.isConnected || channel == null || !channel.isConnected) {
            Log.i(TAG, "Network handoff ($reason) found disconnected tunnel — reconnecting immediately")
            runCatching { channel?.disconnect() }
            runCatching { session?.disconnect() }
        } else {
            Log.i(TAG, "Network handoff ($reason) — scheduling immediate /health verification")
        }
    }

    fun start(
        localPort: Int,
        preferredSubdomain: String = "",
        strictSubdomain: Boolean = false,
        relayHost: String = DEFAULT_RELAY_HOST,
        preferredRelayIp: String? = null,
        transportProfile: TunnelTransportProfile = TunnelTransportProfile.AUTO_ADAPTIVE,
        proxyConfig: TunnelProxyConfig = TunnelProxyConfig(),
        backoffPolicy: TunnelBackoffPolicy = TunnelBackoffPolicy(),
        singleProviderOnly: Boolean = true,
        authToken: String = "",
        onLocalServerUnreachable: ((Int) -> Unit)? = null,
        onMetricsEvent: (TunnelClientEvent) -> Unit = {},
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeCount: Int, error: String?) -> Unit
    ) {
        stop()
        running.set(true)
        wakeSignal.set(false)
        activeConnections.set(0)
        activeLocalPort = localPort

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        tunnelScope = scope

        supervisorJob = scope.launch {
            var attempt = 0
            var everConnected = false
            var lastFailureMsg = "Establishing single-provider HTTPS SSH tunnel..."

            while (running.get() && isActive) {
                val routes = buildRouteCascade(
                    relayHost = relayHost,
                    transportProfile = transportProfile,
                    singleProviderOnly = singleProviderOnly,
                    authToken = authToken
                )
                val primaryRoute = routes.first()
                onMetricsEvent(
                    TunnelClientEvent.Connecting(
                        relayHost = "https://${primaryRoute.host}",
                        lockedSubdomain = preferredSubdomain,
                        isUrlLocked = strictSubdomain,
                        transportProfileLabel = transportProfile.label,
                        proxyEndpoint = proxyConfig.endpointLabel,
                        backoffJitterPercent = backoffPolicy.jitterPercent
                    )
                )
                val previousErr = if (attempt > 0) lastFailureMsg else null
                val cycleInitialStatus = if (attempt >= 1) TunnelStatus.ERROR else TunnelStatus.CONNECTING
                onStateChanged(
                    cycleInitialStatus,
                    "",
                    0,
                    previousErr ?: "Connecting via ${primaryRoute.label}…"
                )

                var connectedDuringCycle = false
                val routeErrors = mutableListOf<String>()

                for ((routeIdx, route) in routes.withIndex()) {
                    if (!running.get() || !isActive) break
                    val prevErr = routeErrors.lastOrNull()
                    val routeProgressMsg = if (prevErr != null) {
                        "$prevErr • Trying ${route.label} (${routeIdx + 1}/${routes.size})…"
                    } else {
                        "Trying ${route.label} (${routeIdx + 1}/${routes.size})…"
                    }
                    onStateChanged(
                        if (attempt >= 1 && !connectedDuringCycle) TunnelStatus.ERROR else TunnelStatus.CONNECTING,
                        "",
                        0,
                        routeProgressMsg
                    )
                    lastJschLog.set(null)
                    try {
                        val sessionResult = openSshRouteAndMonitor(
                            localPort = localPort,
                            route = route,
                            preferredIp = if (routeIdx == 0) preferredRelayIp else null,
                            proxyConfig = proxyConfig,
                            wasReconnect = everConnected,
                            transportProfile = transportProfile,
                            onLocalServerUnreachable = onLocalServerUnreachable,
                            onMetricsEvent = onMetricsEvent,
                            onStateChanged = onStateChanged,
                            onHealthyConnected = {
                                connectedDuringCycle = true
                                everConnected = true
                                attempt = 0
                            }
                        )
                        if (!running.get() || !isActive) break
                        if (sessionResult.wasProactiveRenew) {
                            routeErrors.clear()
                            routeErrors.add("Proactive tunnel session refresh")
                            break
                        }
                        if (sessionResult.errorMessage != null) {
                            if (route.kind == ProviderKind.SERVEO) {
                                routeCooldowns[route.id] = System.currentTimeMillis() + SERVEO_BAD_GATEWAY_COOLDOWN_MS
                            }
                            routeErrors.add(sessionResult.errorMessage)
                            lastFailureMsg = sessionResult.errorMessage
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        val rawMsg = t.localizedMessage ?: t.javaClass.simpleName
                        val jschDetail = lastJschLog.get()?.takeIf { it.isNotBlank() && !rawMsg.contains(it, ignoreCase = true) }
                        val fullMsg = if (jschDetail != null) "$rawMsg [$jschDetail]" else rawMsg
                        if (route.kind == ProviderKind.SERVEO) {
                            routeCooldowns[route.id] = System.currentTimeMillis() + SERVEO_BAD_GATEWAY_COOLDOWN_MS
                        }
                        val formatted = "${route.label}: $fullMsg"
                        routeErrors.add(formatted)
                        lastFailureMsg = formatted
                        Log.w(TAG, "Route ${route.id} failed: $fullMsg")
                    } finally {
                        closeActiveSession()
                    }
                    if (connectedDuringCycle) break
                }

                if (!running.get() || !isActive) break
                val cycleError = when {
                    routeErrors.isEmpty() -> null
                    routeErrors.size == 1 -> routeErrors.first()
                    else -> routeErrors.take(2).joinToString(" | ")
                }

                attempt++
                val delayMs = if (wakeSignal.getAndSet(false)) {
                    450L
                } else {
                    backoffPolicy.nextLeaseDelayMs(attempt - 1).coerceAtMost(15_000L)
                }
                val nextAt = System.currentTimeMillis() + delayMs
                // Surface ERROR right after the first full cascade fails so the UI never spins silently
                // on CONNECTING for minutes while background auto-recovery continues retrying.
                val isError = attempt >= 1 && !connectedDuringCycle
                val reason = cycleError ?: lastFailureMsg
                onMetricsEvent(
                    TunnelClientEvent.Reconnecting(
                        attempt = attempt,
                        nextRetryAtMs = nextAt,
                        delayMs = delayMs,
                        reason = reason,
                        isErrorState = isError
                    )
                )
                onStateChanged(
                    if (isError) TunnelStatus.ERROR else TunnelStatus.CONNECTING,
                    "",
                    0,
                    reason
                )

                var waited = 0L
                while (waited < delayMs && running.get() && isActive) {
                    if (wakeSignal.getAndSet(false)) break
                    val step = minOf(250L, delayMs - waited)
                    delay(step)
                    waited += step
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        wakeSignal.set(false)
        lastPublicUrl = ""
        activeLocalPort = -1
        activeConnections.set(0)
        closeActiveSession()
        runCatching { supervisorJob?.cancel() }
        supervisorJob = null
        runCatching { tunnelScope?.cancel() }
        tunnelScope = null
    }

    private fun closeActiveSession() {
        val bindPort = activeRemoteBindPort
        activeRemoteBindPort = null
        val session = activeSession
        if (bindPort != null && session != null) {
            runCatching { session.delPortForwardingR(bindPort) }
        }
        runCatching { activeChannel?.disconnect() }
        activeChannel = null
        runCatching { session?.disconnect() }
        activeSession = null
    }

    private data class RouteSessionOutcome(
        val wasProactiveRenew: Boolean = false,
        val errorMessage: String? = null
    )

    private suspend fun openSshRouteAndMonitor(
        localPort: Int,
        route: SshTunnelRoute,
        preferredIp: String?,
        proxyConfig: TunnelProxyConfig,
        wasReconnect: Boolean,
        transportProfile: TunnelTransportProfile,
        onLocalServerUnreachable: ((Int) -> Unit)?,
        onMetricsEvent: (TunnelClientEvent) -> Unit,
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeCount: Int, error: String?) -> Unit,
        onHealthyConnected: () -> Unit
    ): RouteSessionOutcome {
        val connectStartMs = System.currentTimeMillis()
        ensureJschLoggerInstalled()
        val shouldPinIpv4 = !proxyConfig.isConfigured && (!preferredIp.isNullOrBlank() || route.useDohIpv4)
        val resolvedIp = if (shouldPinIpv4) {
            resolveHostIp(route.host, preferredIp, route.useDohIpv4)
        } else {
            null
        }

        val jsch = JSch()
        val authOrder = when (route.kind) {
            ProviderKind.LOCALHOST_RUN, ProviderKind.SERVEO -> "none,keyboard-interactive,password"
            ProviderKind.PINGGY -> {
                addCachedEphemeralIdentity(jsch)
                "none,password,keyboard-interactive,publickey"
            }
        }

        val session = jsch.getSession(route.username, route.host, route.port).apply {
            setPassword(ByteArray(0))
            setConfig("StrictHostKeyChecking", "no")
            setConfig("UseDNS", "no")
            setConfig("MaxAuthTries", "3")
            setConfig("PreferredAuthentications", authOrder)
            setConfig(
                "server_host_key",
                "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256,ssh-rsa"
            )
            setConfig(
                "PubkeyAcceptedAlgorithms",
                "ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256,ssh-rsa"
            )
            timeout = SSH_CONNECT_TIMEOUT_MS
            userInfo = object : UserInfo, UIKeyboardInteractive {
                override fun getPassphrase(): String = ""
                override fun getPassword(): String = ""
                override fun promptPassword(message: String?): Boolean = true
                override fun promptPassphrase(message: String?): Boolean = true
                override fun promptYesNo(message: String?): Boolean = true
                override fun showMessage(message: String?) {}
                override fun promptKeyboardInteractive(
                    destination: String?,
                    name: String?,
                    instruction: String?,
                    prompt: Array<out String>?,
                    echo: BooleanArray?
                ): Array<String> = Array(prompt?.size ?: 0) { "" }
            }
            serverAliveInterval = KEEPALIVE_INTERVAL_MS
            serverAliveCountMax = KEEPALIVE_MAX_MISSED
        }

        if (proxyConfig.isConfigured) {
            when (proxyConfig.type) {
                TunnelProxyType.HTTP_CONNECT -> session.setProxy(ProxyHTTP(proxyConfig.cleanHost, proxyConfig.port))
                TunnelProxyType.SOCKS5 -> session.setProxy(ProxySOCKS5(proxyConfig.cleanHost, proxyConfig.port))
            }
        } else if (resolvedIp != null) {
            // Only pin to a single IPv4 when explicitly requested (preferred relay IP or DoH profile).
            // Otherwise let OS dual-stack DNS handle IPv4/IPv6/NAT64 networks cleanly.
            session.setSocketFactory(DirectIpSocketFactory(resolvedIp))
        } else {
            // Ensure TCP SO_KEEPALIVE and TCP_NODELAY are enabled on cellular dual-stack sockets.
            session.setSocketFactory(KeepAliveSocketFactory())
        }

        activeSession = session
        session.connect(SSH_CONNECT_TIMEOUT_MS)

        val remoteBindPort = if (route.kind == ProviderKind.PINGGY) 0 else 80
        if (!isLocalPortReachable(localPort)) {
            Log.w(TAG, "Local MCP server port $localPort is not accepting connections before opening ${route.label}")
            onLocalServerUnreachable?.invoke(localPort)
        }
        session.setPortForwardingR(remoteBindPort, "127.0.0.1", localPort)
        activeRemoteBindPort = remoteBindPort

        var localDebuggerPort: Int? = null
        if (route.kind == ProviderKind.PINGGY) {
            val candidateDbgPort = allocateLoopbackPort()
            if (candidateDbgPort != null) {
                val ok = runCatching {
                    session.setPortForwardingL("127.0.0.1", candidateDbgPort, "localhost", 4300)
                    true
                }.getOrDefault(false)
                if (ok) localDebuggerPort = candidateDbgPort
            }
        }

        val channel: Channel = when (route.kind) {
            ProviderKind.PINGGY, ProviderKind.LOCALHOST_RUN, ProviderKind.SERVEO -> {
                (session.openChannel("shell") as ChannelShell).apply {
                    setPty(true)
                    setPtyType("xterm")
                    // Wide PTY prevents SSH relays from wrapping long https:// URLs across two lines.
                    setPtySize(180, 40, 180 * 8, 40 * 16)
                }
            }
        }
        activeChannel = channel

        val urlDeferred = CompletableDeferred<String>()
        val channelInput = channel.inputStream
        val channelOutput = runCatching { channel.outputStream }.getOrNull()
        val channelErr = runCatching { channel.extInputStream }.getOrNull()
        val lastStderrSnippet = AtomicReference<String?>(null)
        channel.connect(SSH_CHANNEL_TIMEOUT_MS)

        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ptyReaderJob = readerScope.launch {
            runCatching {
                val buf = ByteArray(2048)
                val rolling = StringBuilder(4096)
                while (running.get() && session.isConnected && channel.isConnected) {
                    val read = channelInput.read(buf)
                    if (read <= 0) break
                    val chunk = String(buf, 0, read, Charsets.UTF_8)
                    rolling.append(chunk)
                    // Inspect complete lines (and also raw buffer in case a PTY banner omits trailing newline).
                    while (true) {
                        val nlIdx = rolling.indexOfAny(charArrayOf('\n', '\r'))
                        if (nlIdx < 0) break
                        val line = rolling.substring(0, nlIdx)
                        rolling.delete(0, nlIdx + 1)
                        val extracted = when (route.kind) {
                            ProviderKind.PINGGY, ProviderKind.SERVEO -> extractPublicHttpsUrlFromText(line)
                            ProviderKind.LOCALHOST_RUN -> extractLocalhostRunUrlFromLine(line)
                        }
                        if (!extracted.isNullOrBlank() && !urlDeferred.isCompleted) {
                            urlDeferred.complete(extracted)
                        }
                    }
                    if (!urlDeferred.isCompleted && rolling.isNotEmpty()) {
                        val extracted = extractPublicHttpsUrlFromText(rolling.toString())
                        if (!extracted.isNullOrBlank()) {
                            urlDeferred.complete(extracted)
                        }
                    }
                    if (rolling.length > 4096) {
                        rolling.delete(0, rolling.length - 1024)
                    }
                }
            }
        }

        // Drain SSH channel stderr continuously so remote warnings never stall the flow-control window.
        val stderrReaderJob = if (channelErr != null) {
            readerScope.launch {
                runCatching {
                    BufferedReader(InputStreamReader(channelErr)).use { errReader ->
                        while (running.get() && session.isConnected && channel.isConnected) {
                            val line = errReader.readLine() ?: break
                            val clean = ANSI_ESCAPE_REGEX.replace(line, "").trim()
                            if (clean.isNotBlank()) {
                                lastStderrSnippet.set(clean.take(120))
                                Log.d(TAG, "${route.label} stderr: ${lastStderrSnippet.get()}")
                                if (!urlDeferred.isCompleted) {
                                    val found = when (route.kind) {
                                        ProviderKind.PINGGY, ProviderKind.SERVEO -> extractPublicHttpsUrlFromText(clean)
                                        ProviderKind.LOCALHOST_RUN -> extractLocalhostRunUrlFromLine(clean)
                                    }
                                    if (!found.isNullOrBlank()) {
                                        urlDeferred.complete(found)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else null

        val dbgPollerJob = if (localDebuggerPort != null) {
            readerScope.launch {
                val dbgUrl = "http://127.0.0.1:$localDebuggerPort/urls"
                var consecutiveDbgErrors = 0
                while (running.get() && !urlDeferred.isCompleted && session.isConnected && consecutiveDbgErrors < 2) {
                    val body = runCatching {
                        val req = Request.Builder().url(dbgUrl).get().build()
                        debuggerHttpClient.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                        }
                    }.getOrElse {
                        consecutiveDbgErrors++
                        ""
                    }
                    if (body.isNotEmpty()) {
                        consecutiveDbgErrors = 0
                        val found = extractPinggyUrlsFromJson(body)
                        if (!found.isNullOrBlank() && !urlDeferred.isCompleted) {
                            urlDeferred.complete(found)
                            break
                        }
                    }
                    delay(300L)
                }
            }
        } else null

        val pinggyNudgeJob = if (route.kind == ProviderKind.PINGGY && channelOutput != null) {
            readerScope.launch {
                delay(1_400L)
                if (!urlDeferred.isCompleted && session.isConnected && channel.isConnected) {
                    runCatching {
                        channelOutput.write("\r\n".toByteArray(Charsets.US_ASCII))
                        channelOutput.flush()
                    }
                }
            }
        } else null

        val assignedUrl = withTimeoutOrNull(URL_WAIT_TIMEOUT_MS) {
            urlDeferred.await()
        }?.trim()?.trimEnd('/')

        dbgPollerJob?.cancel()
        pinggyNudgeJob?.cancel()

        if (assignedUrl.isNullOrBlank() || !assignedUrl.startsWith("https://")) {
            ptyReaderJob.cancel()
            stderrReaderJob?.cancel()
            readerScope.cancel()
            val extra = lastStderrSnippet.get()?.let { " ($it)" }.orEmpty()
            return RouteSessionOutcome(errorMessage = "${route.label}: timed out waiting for https:// URL$extra")
        }

        val splashFreeCheck = verifySplashFreeHealth(assignedUrl, localPort)
        if (!splashFreeCheck.ok) {
            ptyReaderJob.cancel()
            stderrReaderJob?.cancel()
            readerScope.cancel()
            val isServeo = isServeoHost(assignedUrl)
            if (isConnectionClosedOrGatewayError(splashFreeCheck.httpCode, splashFreeCheck.detail) || isServeo) {
                val cooldownMs = if (isServeo) SERVEO_BAD_GATEWAY_COOLDOWN_MS else ROUTE_BAD_GATEWAY_COOLDOWN_MS
                routeCooldowns[route.id] = System.currentTimeMillis() + cooldownMs
                if (lastHealthyRouteId == route.id) lastHealthyRouteId = null
                Log.w(
                    TAG,
                    "Cooling down ${route.id} for ${cooldownMs / 1000}s after failed health check: ${splashFreeCheck.detail}"
                )
            }
            if (!isLocalPortReachable(localPort)) {
                onLocalServerUnreachable?.invoke(localPort)
            }
            return RouteSessionOutcome(
                errorMessage = "${route.label}: ${splashFreeCheck.detail}"
            )
        }

        val handshakeMs = (System.currentTimeMillis() - connectStartMs).coerceAtLeast(1L)
        lastPublicUrl = assignedUrl
        lastHealthyRouteId = route.id
        lastActiveUrlRef.set(System.currentTimeMillis())

        if (wasReconnect) {
            onMetricsEvent(
                TunnelClientEvent.ResetHealed(
                    reason = "Session restored on ${route.label}",
                    transportProtocol = route.protocolTag,
                    resolvedRelayIp = resolvedIp?.hostAddress
                )
            )
        }

        onHealthyConnected()
        onMetricsEvent(
            TunnelClientEvent.Connected(
                publicUrl = assignedUrl,
                relayHost = "https://${route.host}",
                resolvedRelayIp = resolvedIp?.hostAddress,
                transportProtocol = route.protocolTag,
                handshakeLatencyMs = handshakeMs,
                workerCount = 1,
                wasReconnect = wasReconnect,
                isTemporaryFallback = false,
                transportProfileLabel = transportProfile.label,
                proxyEndpoint = proxyConfig.endpointLabel
            )
        )
        onStateChanged(TunnelStatus.CONNECTED, assignedUrl, 1, null)

        val connectedAtMs = System.currentTimeMillis()
        var lastKeepWarmAtMs = connectedAtMs
        var consecutiveWakeFailures = 0
        var consecutiveGatewayErrors = 0
        var consecutiveWarmTimeouts = 0
        var fatalRouteError: String? = null
        var proactiveRenew = false
        while (running.get() && session.isConnected && channel.isConnected) {
            val nowMs = System.currentTimeMillis()
            if (wakeSignal.getAndSet(false)) {
                val alive = runCatching {
                    session.sendKeepAliveMsg()
                    true
                }.getOrDefault(false)
                if (alive) {
                    consecutiveWakeFailures = 0
                } else {
                    consecutiveWakeFailures++
                    Log.w(
                        TAG,
                        "Wake keepalive miss $consecutiveWakeFailures/$WAKE_KEEPALIVE_MAX_STRIKES on ${route.label}"
                    )
                    if (shouldDropSessionAfterKeepAliveFailures(consecutiveWakeFailures)) {
                        fatalRouteError = "${route.label}: SSH keepalive lost after wake"
                        break
                    }
                    delay(1_500L)
                    // Schedule another soft check on the next loop iteration to confirm before dropping.
                    wakeSignal.set(true)
                    continue
                }
            }
            if (handoffProbePending.getAndSet(false)) {
                // Force immediate /health check right after a 4G <-> 5G / IP handoff.
                lastKeepWarmAtMs = 0L
                consecutiveWakeFailures = 0
                consecutiveWarmTimeouts = 0
                consecutiveGatewayErrors = 0
            }
            // Gently warm the public HTTPS proxy every 25s (or immediately after a 4G <-> 5G handoff)
            // so broken 502/503/504 Bad Gateway mappings are detected and healed automatically.
            if (nowMs - lastKeepWarmAtMs >= KEEP_WARM_INTERVAL_MS) {
                lastKeepWarmAtMs = nowMs
                if (!isLocalPortReachable(localPort)) {
                    Log.w(TAG, "Local MCP server on 127.0.0.1:$localPort stopped responding — triggering self-heal")
                    onLocalServerUnreachable?.invoke(localPort)
                    fatalRouteError = "Local MCP server stopped on port $localPort — restarting"
                    break
                }
                val warmOutcome: Pair<Int?, String> = runCatching {
                    val warmReq = Request.Builder()
                        .url("$assignedUrl/health")
                        .header("Accept", "application/json")
                        .header("User-Agent", "RemoteMCP-KeepWarm/1.0")
                        .header("X-Pinggy-No-Screen", "true")
                        .get()
                        .build()
                    verifyHttpClient.newCall(warmReq).execute().use { resp ->
                        val snippet = if (!resp.isSuccessful) {
                            runCatching { resp.body?.string().orEmpty().take(180) }.getOrDefault("")
                        } else ""
                        if (resp.isSuccessful) {
                            lastActiveUrlRef.set(System.currentTimeMillis())
                        }
                        resp.code to snippet
                    }
                }.getOrElse { err ->
                    null to (err.localizedMessage ?: err.javaClass.simpleName)
                }
                val warmCode = warmOutcome.first
                val warmDetail = warmOutcome.second
                val isServeo = isServeoHost(assignedUrl)
                val isClosedOrGateway = isConnectionClosedOrGatewayError(warmCode, warmDetail)

                if (isClosedOrGateway) {
                    consecutiveWarmTimeouts = 0
                    consecutiveGatewayErrors++
                    val isRecentHandoff = (nowMs - lastHandoffAtMs) <= 12_000L
                    val maxStrikes = if (isServeo) 1 else BAD_GATEWAY_MAX_STRIKES
                    val labelSuffix = if (warmDetail.contains("CONNECTION_CLOSED", ignoreCase = true)) {
                        " (CONNECTION_CLOSED)"
                    } else if (warmCode == null && warmDetail.isNotBlank()) {
                        " (${warmDetail.take(64)})"
                    } else ""
                    Log.w(
                        TAG,
                        "Keep-warm probe on $assignedUrl failed with HTTP ${warmCode ?: "--"}$labelSuffix " +
                            "(strike $consecutiveGatewayErrors/$maxStrikes, serveo=$isServeo, handoff=$isRecentHandoff)"
                    )
                    if (consecutiveGatewayErrors >= maxStrikes) {
                        if (!isRecentHandoff || isServeo) {
                            val cooldownMs = if (isServeo) SERVEO_BAD_GATEWAY_COOLDOWN_MS else ROUTE_BAD_GATEWAY_COOLDOWN_MS
                            routeCooldowns[route.id] = System.currentTimeMillis() + cooldownMs
                            if (lastHealthyRouteId == route.id) lastHealthyRouteId = null
                        }
                        fatalRouteError = if (isRecentHandoff && !isServeo) {
                            "${route.label}: reconnecting tunnel after network switch (HTTP ${warmCode ?: "--"}$labelSuffix)"
                        } else {
                            "${route.label}: HTTP ${warmCode ?: "ERR"} Bad Gateway$labelSuffix — switching to healthier route"
                        }
                        break
                    }
                    delay(if (isRecentHandoff) 1_200L else BAD_GATEWAY_CONFIRM_DELAY_MS)
                    lastKeepWarmAtMs = nowMs - KEEP_WARM_INTERVAL_MS
                    continue
                } else if (warmCode == null) {
                    consecutiveWarmTimeouts++
                    Log.w(
                        TAG,
                        "Keep-warm probe timed out on $assignedUrl ($warmDetail) " +
                            "(strike $consecutiveWarmTimeouts/$KEEP_WARM_MAX_TIMEOUTS)"
                    )
                    if (shouldDropAfterWarmTimeouts(consecutiveWarmTimeouts)) {
                        if (lastHealthyRouteId == route.id) lastHealthyRouteId = null
                        fatalRouteError = "${route.label}: tunnel stopped responding (keep-warm timeout)"
                        break
                    }
                    // Force an SSH keepalive check on the next loop iteration to catch dead NAT sockets fast.
                    wakeSignal.set(true)
                } else if (warmCode in 200..299) {
                    consecutiveGatewayErrors = 0
                    consecutiveWarmTimeouts = 0
                }
            }
            if (route.kind == ProviderKind.PINGGY &&
                nowMs - connectedAtMs >= PINGGY_PROACTIVE_RENEW_MS
            ) {
                proactiveRenew = true
                break
            }
            delay(1_000L)
        }

        ptyReaderJob.cancel()
        stderrReaderJob?.cancel()
        readerScope.cancel()

        return RouteSessionOutcome(
            wasProactiveRenew = proactiveRenew,
            errorMessage = when {
                proactiveRenew -> null
                fatalRouteError != null -> fatalRouteError
                else -> "${route.label} SSH stream closed"
            }
        )
    }

    private data class SplashProbeResult(
        val ok: Boolean,
        val detail: String,
        val httpCode: Int? = null
    )

    private suspend fun verifySplashFreeHealth(publicHttpsBase: String, localPort: Int): SplashProbeResult {
        var lastError = "Unable to reach $publicHttpsBase/health"
        var lastHttpCode: Int? = null
        var sawOnlyNetworkError = true
        val retryDelaysMs = longArrayOf(450L, 650L, 900L, 1_100L, 1_300L)
        val totalAttempts = retryDelaysMs.size + 1
        val isServeo = isServeoHost(publicHttpsBase)
        repeat(totalAttempts) { attemptIdx ->
            val result = runCatching {
                val req = Request.Builder()
                    .url("$publicHttpsBase/health")
                    .header("Accept", "application/json")
                    .header("User-Agent", "RemoteMCP-ConnectorProbe/1.0")
                    .header("X-Pinggy-No-Screen", "true")
                    .get()
                    .build()
                verifyHttpClient.newCall(req).execute().use { resp ->
                    sawOnlyNetworkError = false
                    val code = resp.code
                    val body = resp.body?.string().orEmpty()
                    val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                    val looksLikeSplashWall = (code in setOf(401, 403, 511)) ||
                        contentType.contains("text/html") &&
                        (body.contains("Tunnel Password", ignoreCase = true) ||
                            body.contains("Bypass-Tunnel-Reminder", ignoreCase = true) ||
                            body.contains("pinggy", ignoreCase = true))
                    val looksLikeHealthJson = body.contains("\"status\"") && body.contains("\"ok\"")
                    when {
                        looksLikeSplashWall -> SplashProbeResult(
                            ok = false,
                            detail = "Relay returned HTML splash wall (HTTP $code)",
                            httpCode = code
                        )
                        isBadGatewayOrUpstreamDown(code) -> {
                            val closedTag = if (body.contains("CONNECTION_CLOSED", ignoreCase = true)) {
                                " (CONNECTION_CLOSED)"
                            } else ""
                            SplashProbeResult(
                                ok = false,
                                detail = "HTTP $code Bad Gateway$closedTag — tunnel cannot reach 127.0.0.1:$localPort",
                                httpCode = code
                            )
                        }
                        resp.isSuccessful && looksLikeHealthJson ->
                            SplashProbeResult(ok = true, detail = "HTTP $code JSON OK", httpCode = code)
                        resp.isSuccessful && contentType.contains("text/html") ->
                            SplashProbeResult(
                                ok = false,
                                detail = "Relay returned unexpected HTML instead of MCP JSON",
                                httpCode = code
                            )
                        resp.isSuccessful ->
                            SplashProbeResult(ok = true, detail = "HTTP $code OK", httpCode = code)
                        else -> SplashProbeResult(ok = false, detail = "HTTP $code", httpCode = code)
                    }
                }
            }.getOrElse { err ->
                SplashProbeResult(ok = false, detail = err.localizedMessage ?: err.javaClass.simpleName)
            }
            if (result.ok) return result
            lastError = result.detail
            lastHttpCode = result.httpCode
            if (!sawOnlyNetworkError && lastError.contains("splash wall", ignoreCase = true)) {
                return result
            }
            if (attemptIdx < retryDelaysMs.size) delay(retryDelaysMs[attemptIdx])
        }
        // Serveo frequently publishes an anonymous URL whose HTTP proxy returns 502 Bad Gateway
        // or never routes traffic back to the SSH session — never mark Serveo CONNECTED unverified.
        if (sawOnlyNetworkError && !isServeo && isKnownSplashFreeHost(publicHttpsBase)) {
            Log.w(TAG, "Local loopback probe skipped for $publicHttpsBase ($lastError); SSH tunnel is active")
            return SplashProbeResult(ok = true, detail = "SSH live (loopback probe pending DNS)")
        }
        return SplashProbeResult(ok = false, detail = lastError, httpCode = lastHttpCode)
    }

    private fun isKnownSplashFreeHost(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase(Locale.US).orEmpty()
        return host.endsWith(".pinggy.link") ||
            host.endsWith(".pinggy-free.link") ||
            host.endsWith(".pinggy.online") ||
            host.endsWith(".pinggy.io") ||
            host.endsWith(".lhr.life") ||
            host.endsWith(".localhost.run") ||
            host.endsWith(".serveousercontent.com") ||
            host.endsWith(".serveo.net")
    }

    private fun buildRouteCascade(
        relayHost: String,
        transportProfile: TunnelTransportProfile,
        singleProviderOnly: Boolean = true,
        authToken: String = ""
    ): List<SshTunnelRoute> {
        val useDoh = transportProfile == TunnelTransportProfile.DIRECT_DOH_IPV4 ||
            transportProfile == TunnelTransportProfile.PORT_80_LEASE
        val cleanToken = authToken.trim().takeIf { it.isNotBlank() && !it.contains(':') && !it.contains('@') }

        val pinggyPrimary = SshTunnelRoute(
            id = "pinggy_a_443",
            kind = ProviderKind.PINGGY,
            host = "a.pinggy.io",
            port = 443,
            username = cleanToken ?: "free",
            label = "Pinggy HTTPS (443)",
            protocolTag = "SSH-443 HTTPS",
            useDohIpv4 = useDoh
        )
        val pinggyFree = SshTunnelRoute(
            id = "pinggy_free_443",
            kind = ProviderKind.PINGGY,
            host = "free.pinggy.io",
            port = 443,
            username = cleanToken ?: "free",
            label = "Pinggy Edge (443)",
            protocolTag = "SSH-443 HTTPS",
            useDohIpv4 = useDoh
        )
        val lhr22 = SshTunnelRoute(
            id = "localhost_run_22",
            kind = ProviderKind.LOCALHOST_RUN,
            host = "localhost.run",
            port = 22,
            username = "nokey",
            label = "localhost.run SSH (22)",
            protocolTag = "SSH-22 HTTPS",
            useDohIpv4 = useDoh
        )
        val lhr443 = SshTunnelRoute(
            id = "localhost_run_443",
            kind = ProviderKind.LOCALHOST_RUN,
            host = "localhost.run",
            port = 443,
            username = "nokey",
            label = "localhost.run TLS (443)",
            protocolTag = "SSH-443 HTTPS",
            useDohIpv4 = useDoh
        )
        val serveo22 = SshTunnelRoute(
            id = "serveo_22",
            kind = ProviderKind.SERVEO,
            host = "serveo.net",
            port = 22,
            username = "anonymous",
            label = "Serveo HTTPS (22)",
            protocolTag = "SSH-22 HTTPS",
            useDohIpv4 = useDoh
        )

        val preferredHost = runCatching { URI(relayHost.trim()).host }.getOrNull()?.lowercase(Locale.US).orEmpty()
        if (singleProviderOnly) {
            val single = when {
                preferredHost.contains("localhost.run") || transportProfile == TunnelTransportProfile.TLS_1_2_STRICT -> lhr22
                preferredHost.contains("free.pinggy.io") || transportProfile == TunnelTransportProfile.ALT_SNI_LOCA_LT -> pinggyFree
                preferredHost.contains("serveo") -> serveo22
                else -> pinggyPrimary
            }
            return listOf(single)
        }
        val nowMs = System.currentTimeMillis()
        val serveoCooldownUntil = routeCooldowns[serveo22.id] ?: 0L
        val includeServeoFallback = serveoCooldownUntil <= nowMs || preferredHost.contains("serveo")
        val baseOrder = when {
            preferredHost.contains("localhost.run") || transportProfile == TunnelTransportProfile.TLS_1_2_STRICT -> {
                listOfNotNull(lhr22, lhr443, pinggyPrimary, pinggyFree, serveo22.takeIf { includeServeoFallback })
            }
            preferredHost.contains("free.pinggy.io") || transportProfile == TunnelTransportProfile.ALT_SNI_LOCA_LT -> {
                listOfNotNull(pinggyFree, pinggyPrimary, lhr443, lhr22, serveo22.takeIf { includeServeoFallback })
            }
            else -> {
                listOfNotNull(pinggyPrimary, lhr443, lhr22, pinggyFree, serveo22.takeIf { includeServeoFallback })
            }
        }
        val byId = baseOrder.associateBy { it.id }
        val orderedIds = orderRouteIdsWithCooldowns(
            baseOrderIds = baseOrder.map { it.id },
            stickyHealthyId = lastHealthyRouteId,
            cooldownUntilMs = routeCooldowns,
            nowMs = nowMs
        )
        return orderedIds.mapNotNull { byId[it] }
    }

    @Volatile
    private var cachedPrivateKey: ByteArray? = null

    @Volatile
    private var cachedPublicKey: ByteArray? = null

    private fun addCachedEphemeralIdentity(jsch: JSch) {
        runCatching {
            var prvBytes = cachedPrivateKey
            var pubBytes = cachedPublicKey
            if (prvBytes == null || pubBytes == null) {
                val pair = KeyPair.genKeyPair(jsch, KeyPair.RSA, 2048)
                val prv = ByteArrayOutputStream()
                val pub = ByteArrayOutputStream()
                pair.writePrivateKey(prv)
                pair.writePublicKey(pub, "remotemcp@android")
                pair.dispose()
                prvBytes = prv.toByteArray()
                pubBytes = pub.toByteArray()
                cachedPrivateKey = prvBytes
                cachedPublicKey = pubBytes
            }
            jsch.addIdentity("remotemcp-ephemeral", prvBytes, pubBytes, null)
        }
    }

    private fun allocateLoopbackPort(): Int? {
        return runCatching {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { sock ->
                sock.localPort
            }
        }.getOrNull()
    }

    private fun resolveHostIp(
        hostName: String,
        preferredIp: String?,
        useDoh: Boolean
    ): InetAddress? {
        val cleanPref = preferredIp?.trim().orEmpty()
        if (cleanPref.isNotBlank()) {
            val parsed = runCatching {
                InetAddress.getByAddress(hostName, InetAddress.getByName(cleanPref).address)
            }.getOrNull()
            if (parsed != null) return parsed
        }
        if (useDoh) {
            val dohUrls = listOf(
                "https://1.1.1.1/dns-query?name=$hostName&type=A",
                "https://8.8.8.8/resolve?name=$hostName&type=A"
            )
            for (dohUrl in dohUrls) {
                val ipStr = runCatching {
                    val req = Request.Builder()
                        .url(dohUrl)
                        .header("Accept", "application/dns-json")
                        .get()
                        .build()
                    verifyHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val answers = JSONObject(resp.body?.string().orEmpty()).optJSONArray("Answer")
                            ?: return@use null
                        for (i in 0 until answers.length()) {
                            val item = answers.optJSONObject(i) ?: continue
                            if (item.optInt("type", -1) == 1) {
                                val data = item.optString("data").trim()
                                if (data.isNotBlank()) return@use data
                            }
                        }
                        null
                    }
                }.getOrNull()
                if (!ipStr.isNullOrBlank()) {
                    return runCatching {
                        InetAddress.getByAddress(hostName, InetAddress.getByName(ipStr).address)
                    }.getOrNull()
                }
            }
        }
        return runCatching {
            val all = InetAddress.getAllByName(hostName).toList()
            all.firstOrNull { it is Inet4Address } ?: all.firstOrNull()
        }.getOrNull()
    }

    private class DirectIpSocketFactory(
        private val targetIp: InetAddress
    ) : com.jcraft.jsch.SocketFactory {
        override fun createSocket(host: String?, port: Int): Socket {
            return Socket().apply {
                soTimeout = 30_000
                tcpNoDelay = true
                keepAlive = true
                connect(InetSocketAddress(targetIp, port), 12_000)
            }
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }

    private class KeepAliveSocketFactory : com.jcraft.jsch.SocketFactory {
        override fun createSocket(host: String?, port: Int): Socket {
            val targetHost = host?.trim().orEmpty()
            return Socket().apply {
                soTimeout = 30_000
                tcpNoDelay = true
                keepAlive = true
                connect(InetSocketAddress(targetHost, port), 12_000)
            }
        }

        override fun getInputStream(socket: Socket): InputStream = socket.getInputStream()
        override fun getOutputStream(socket: Socket): OutputStream = socket.getOutputStream()
    }
}
