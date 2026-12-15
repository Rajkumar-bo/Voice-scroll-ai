package com.example.mcp

import android.util.Log
import com.example.data.TunnelEventKind
import com.example.data.TunnelStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed class TunnelClientEvent {
    data class Connecting(
        val relayHost: String,
        val lockedSubdomain: String,
        val isUrlLocked: Boolean
    ) : TunnelClientEvent()

    data class Connected(
        val publicUrl: String,
        val relayHost: String,
        val resolvedRelayIp: String?,
        val transportProtocol: String,
        val handshakeLatencyMs: Long,
        val workerCount: Int,
        val wasReconnect: Boolean,
        val isTemporaryFallback: Boolean = false
    ) : TunnelClientEvent()

    data class ResetHealed(
        val reason: String,
        val transportProtocol: String,
        val resolvedRelayIp: String?
    ) : TunnelClientEvent()

    data class Reconnecting(
        val attempt: Int,
        val nextRetryAtMs: Long,
        val reason: String,
        val isErrorState: Boolean
    ) : TunnelClientEvent()

    data class Failed(
        val reason: String,
        val attempt: Int
    ) : TunnelClientEvent()

    data class BridgeCountChanged(val activeBridges: Int) : TunnelClientEvent()
}

/**
 * High-speed, resilient pure-Kotlin HTTPS reverse tunnel client implementing the LocalTunnel
 * wire protocol (`GET https://localtunnel.me/<subdomain>` -> TCP reverse-forwarding worker pool ->
 * `127.0.0.1:<port>`).
 *
 * Connection-Reset & Locked-URL Hardening:
 * - IPv4-first DNS resolution + Cloudflare/Google DoH A-record fallback to bypass IPv6/carrier RSTs
 * - Automatic ConnectionPool eviction + fresh HTTP/1.1 (`Connection: close`) socket retry on
 *   `SocketException("Connection reset")` / `SSLException` / `EOFException` / HTTP 5xx
 * - Automatic bypass of stale pinned Turbo IP or custom relay if that edge IP resets TLS sockets
 * - Multi-IP worker rotation & non-flapping liveness probe (verifies with HTTP/1.1 fallback before
 *   tearing down an active lease)
 */
class BuiltInTunnelClient {

    companion object {
        private const val TAG = "BuiltInTunnelClient"
        const val DEFAULT_RELAY_HOST = "https://localtunnel.me"
        private const val MIN_WORKERS = 8
        private const val MAX_WORKERS = 10
        private const val RELAY_BUFFER_BYTES = 64 * 1024
        private const val DNS_CACHE_TTL_MS = 120_000L
        private const val WORKER_IDLE_REFRESH_BASE_MS = 25_000
        private const val WORKER_IDLE_REFRESH_STAGGER_MS = 2_000
        private const val WORKER_READY_TIMEOUT_MS = 8_000L
        private const val MAX_LOCKED_RECLAIM_ATTEMPTS = 3
        private const val MAX_BG_LOCKED_RECLAIM_CHECKS = 5
        private val SUBDOMAIN_REGEX = Regex("^[a-z0-9][a-z0-9-]{2,61}[a-z0-9]$")
        private val LOOPBACK_IPV4: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        private val LOOPBACK_FALLBACK: InetAddress = InetAddress.getLoopbackAddress()

        fun sanitizeSubdomain(raw: String): String {
            val trimmed = raw.trim().lowercase()
            if (trimmed.isEmpty()) return ""
            val hostOrLabel = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                runCatching { URI(trimmed).host }.getOrNull().orEmpty().lowercase()
            } else {
                trimmed.substringBefore('/').substringBefore(':')
            }
            val firstLabel = if (hostOrLabel.contains('.')) {
                hostOrLabel.substringBefore('.')
            } else {
                hostOrLabel
            }
            val cleaned = firstLabel
                .replace(Regex("[^a-z0-9-]"), "-")
                .replace(Regex("-{2,}"), "-")
                .trim('-')
                .take(63)
                .trim('-')
            return if (SUBDOMAIN_REGEX.matches(cleaned)) cleaned else ""
        }

        fun extractSubdomain(url: String): String {
            val host = runCatching { URI(url.trim()).host }.getOrNull().orEmpty().lowercase()
            if (host.isBlank()) return ""
            val firstLabel = host.substringBefore('.')
            return if (SUBDOMAIN_REGEX.matches(firstLabel)) firstLabel else ""
        }
    }

    private val dnsCache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    @Volatile
    private var pinnedRelayOverride: Pair<String, InetAddress>? = null

    private val fastDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val pinned = pinnedRelayOverride
            if (pinned != null && pinned.first.equals(hostname, ignoreCase = true)) {
                return listOf(pinned.second)
            }
            val now = System.currentTimeMillis()
            val cached = dnsCache[hostname]
            if (cached != null && cached.first > now && cached.second.isNotEmpty()) {
                return cached.second
            }
            val rawResolved = Dns.SYSTEM.lookup(hostname)
            val ipv4Only = rawResolved.filterIsInstance<Inet4Address>()
            val resolved = ipv4Only.ifEmpty { rawResolved }
            if (resolved.isNotEmpty()) {
                dnsCache[hostname] = (now + DNS_CACHE_TTL_MS) to resolved
            }
            return resolved
        }
    }

    private val fallbackIpv4Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val sysResolved = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
            val ipv4Only = sysResolved.filterIsInstance<Inet4Address>()
            if (ipv4Only.isNotEmpty()) {
                return ipv4Only
            }
            val dohResolved = resolveIpv4ViaDoh(hostname)
            if (dohResolved.isNotEmpty()) {
                dnsCache[hostname] = (System.currentTimeMillis() + DNS_CACHE_TTL_MS) to dohResolved
                return dohResolved
            }
            return sysResolved.ifEmpty { Dns.SYSTEM.lookup(hostname) }
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(11, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .dns(fastDns)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(8, 10, TimeUnit.MINUTES))
        .build()

    // Dedicated HTTP/1.1 non-pooled fallback client used whenever a TLS/HTTP2 socket hits Connection reset
    private val leaseFallbackClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .dns(fallbackIpv4Dns)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
        .build()

    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    private val running = AtomicBoolean(false)
    private val activeBridges = AtomicInteger(0)
    private val consecutiveFailures = AtomicInteger(0)
    private val openSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val wakeSignals = Channel<String>(Channel.CONFLATED)
    @Volatile
    private var lastWakeSignalAtMs: Long = 0L
    @Volatile
    private var temporaryFallbackActive: Boolean = false
    private var scope: CoroutineScope? = null
    private var workerJobs: List<Job> = emptyList()

    fun isRunning(): Boolean = running.get()

    fun isOnTemporaryFallback(): Boolean = temporaryFallbackActive

    /**
     * Called by [com.example.service.McpServerService] when the device wakes from sleep/Doze,
     * switches networks (Wi-Fi <-> cellular), or fires a periodic Doze-safe heartbeat.
     * Immediately wakes the tunnel watchdog to verify end-to-end reachability and reclaim the
     * locked `loca.lt` URL if Android froze or broke the underlying sockets during sleep.
     */
    fun notifyNetworkOrWakeEvent(reason: String) {
        if (!running.get()) return
        val now = System.currentTimeMillis()
        if (now - lastWakeSignalAtMs < 1_500L) return
        lastWakeSignalAtMs = now
        Log.i(TAG, "Wake/network event received: $reason — verifying tunnel lease")
        wakeSignals.trySend(reason)
    }

    private fun forceCloseAllSockets() {
        openSockets.forEach { sock ->
            runCatching {
                // Immediate TCP RST on teardown tells localtunnel-server to free the locked subdomain
                // in milliseconds instead of waiting 15-30s for FIN/idle timeout.
                sock.setSoLinger(true, 0)
            }
            runCatching { sock.close() }
        }
        openSockets.clear()
    }

    fun stop() {
        running.set(false)
        temporaryFallbackActive = false
        pinnedRelayOverride = null
        workerJobs.forEach { it.cancel() }
        workerJobs = emptyList()
        forceCloseAllSockets()
        activeBridges.set(0)
        consecutiveFailures.set(0)
        runCatching { httpClient.connectionPool.evictAll() }
        runCatching { leaseFallbackClient.connectionPool.evictAll() }
        scope?.cancel()
        scope = null
    }

    fun start(
        localPort: Int,
        preferredSubdomain: String = "",
        strictSubdomain: Boolean = false,
        relayHost: String = DEFAULT_RELAY_HOST,
        preferredRelayIp: String? = null,
        onMetricsEvent: (TunnelClientEvent) -> Unit = {},
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeConnections: Int, error: String?) -> Unit
    ) {
        val hadPriorSession = running.get() || openSockets.isNotEmpty()
        stop()
        running.set(true)
        val tunnelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = tunnelScope

        val baseHost = relayHost.trim().trimEnd('/').ifBlank { DEFAULT_RELAY_HOST }
        val initialCleanSub = sanitizeSubdomain(preferredSubdomain)
        val initialEnforce = strictSubdomain && initialCleanSub.isNotEmpty()

        onMetricsEvent(
            TunnelClientEvent.Connecting(
                relayHost = baseHost,
                lockedSubdomain = initialCleanSub,
                isUrlLocked = initialEnforce
            )
        )
        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)

        tunnelScope.launch {
            var activeRelayBase = baseHost
            var remoteHostName = runCatching { URI(activeRelayBase).host }.getOrNull().orEmpty().ifBlank { "localtunnel.me" }
            val cleanPreferredIp = preferredRelayIp?.trim().orEmpty()
            pinnedRelayOverride = if (cleanPreferredIp.isNotEmpty()) {
                runCatching {
                    val rawBytes = InetAddress.getByName(cleanPreferredIp).address
                    remoteHostName to InetAddress.getByAddress(remoteHostName, rawBytes)
                }.getOrNull()
            } else {
                null
            }

            val desiredLockedSub = if (strictSubdomain) initialCleanSub else ""
            var activeSub = initialCleanSub
            var hasValidSub = activeSub.isNotEmpty()
            var enforceExact = strictSubdomain && hasValidSub

            // Drain any stale wake signals from a previous run
            while (wakeSignals.tryReceive().isSuccess) { /* discard */ }

            // If we just closed an active session on this device, give localtunnel-server a brief window
            // to process our immediate RST teardown and release the locked subdomain before re-leasing.
            if (hadPriorSession && enforceExact) {
                delay(350L)
            }

            val transportRetryDelaysMs = longArrayOf(800L, 1_500L, 2_500L, 4_000L, 5_500L, 7_000L)
            val lockedReclaimDelaysMs = longArrayOf(450L, 850L, 1_300L)
            var attempt = 0
            var lockedReclaimAttempts = 0
            var everConnected = false
            var preferCleanHttp1 = false
            var preAcquiredOutcome: LeaseAttemptOutcome? = null

            while (running.get() && isActive) {
                try {
                    val enforceThisAttempt = enforceExact && lockedReclaimAttempts < MAX_LOCKED_RECLAIM_ATTEMPTS
                    val previousLockedSub = activeSub
                    val hotSwappedOutcome = preAcquiredOutcome
                    preAcquiredOutcome = null

                    val outcome = hotSwappedOutcome ?: requestLeaseWithRecovery(
                        baseHost = activeRelayBase,
                        remoteHostName = remoteHostName,
                        cleanSub = activeSub,
                        hasValidSub = hasValidSub,
                        enforceExact = enforceThisAttempt,
                        preferFallbackFirst = preferCleanHttp1,
                        attemptIndex = attempt,
                        onResetHealed = { reason, proto, resolvedIp ->
                            onMetricsEvent(TunnelClientEvent.ResetHealed(reason, proto, resolvedIp))
                        }
                    )

                    if (!running.get() || !isActive) return@launch

                    val lease = outcome.lease
                    consecutiveFailures.set(0)
                    attempt = 0
                    preferCleanHttp1 = outcome.usedFallbackClient

                    val assignedSub = extractSubdomain(lease.assignedUrl)
                    val onTemporaryFallback = desiredLockedSub.isNotBlank() &&
                        assignedSub.isNotBlank() &&
                        !assignedSub.equals(desiredLockedSub, ignoreCase = true)
                    temporaryFallbackActive = onTemporaryFallback

                    if (hotSwappedOutcome != null && assignedSub.equals(desiredLockedSub, ignoreCase = true)) {
                        activeSub = desiredLockedSub
                        hasValidSub = true
                        enforceExact = strictSubdomain
                        Log.i(TAG, "Hot-swapped back onto permanent locked URL ${lease.assignedUrl}")
                        onMetricsEvent(
                            TunnelClientEvent.ResetHealed(
                                reason = "Restored permanent locked URL ${lease.assignedUrl}",
                                transportProtocol = outcome.transportProtocol,
                                resolvedRelayIp = outcome.resolvedAddress?.hostAddress
                            )
                        )
                    } else if (onTemporaryFallback) {
                        // Keep desiredLockedSub intact so background hot-swap can reclaim it once the ghost session expires.
                        Log.w(
                            TAG,
                            "Permanent subdomain '$previousLockedSub' still expiring on relay — connected immediately on ${lease.assignedUrl} while awaiting reclaim"
                        )
                        onMetricsEvent(
                            TunnelClientEvent.ResetHealed(
                                reason = "Connected on ${lease.assignedUrl} while waiting for relay to release '$desiredLockedSub'",
                                transportProtocol = outcome.transportProtocol,
                                resolvedRelayIp = outcome.resolvedAddress?.hostAddress
                            )
                        )
                    } else if (strictSubdomain && activeSub.isBlank() && assignedSub.isNotBlank()) {
                        activeSub = assignedSub
                        hasValidSub = true
                        enforceExact = true
                    }
                    lockedReclaimAttempts = 0

                    val resolvedRemoteAddr = outcome.resolvedAddress
                        ?: pinnedRelayOverride?.second
                        ?: runCatching { fallbackIpv4Dns.lookup(remoteHostName).firstOrNull() }.getOrNull()
                    val resolvedIp = resolvedRemoteAddr?.hostAddress
                    val wasReconnect = everConnected
                    everConnected = true

                    Log.i(
                        TAG,
                        "Tunnel leased: ${lease.assignedUrl} -> $remoteHostName(${resolvedIp ?: "auto"}):${lease.remotePort} " +
                            "(workers=${lease.maxConn}, locked=$enforceExact, tempFallback=$onTemporaryFallback, proto=${outcome.transportProtocol}, rtt=${outcome.handshakeMs}ms)"
                    )

                    val leaseLost = AtomicBoolean(false)
                    val connectedWorkerCount = AtomicInteger(0)
                    val firstWorkerReady = CompletableDeferred<Boolean>()
                    val jobs = (0 until lease.maxConn).map { workerIndex ->
                        launch {
                            runWorkerLoop(
                                workerIndex = workerIndex,
                                remoteHost = remoteHostName,
                                initialRemoteAddr = resolvedRemoteAddr,
                                remotePort = lease.remotePort,
                                localPort = localPort,
                                leaseLost = leaseLost,
                                connectedWorkerCount = connectedWorkerCount,
                                onWorkerConnected = {
                                    firstWorkerReady.complete(true)
                                },
                                onBridgeCountChanged = { count ->
                                    if (running.get() && !leaseLost.get()) {
                                        onMetricsEvent(TunnelClientEvent.BridgeCountChanged(count))
                                        onStateChanged(TunnelStatus.CONNECTED, lease.assignedUrl, count, null)
                                    }
                                }
                            )
                        }
                    }
                    workerJobs = jobs

                    // Wait until at least one reverse TCP worker is registered with the relay
                    // before broadcasting CONNECTED so Claude / probes never hit an empty pool (502/503).
                    val workersReady = withTimeoutOrNull(WORKER_READY_TIMEOUT_MS) {
                        firstWorkerReady.await()
                    } == true
                    if (!workersReady) {
                        Log.w(TAG, "No tunnel worker connected to $remoteHostName:${lease.remotePort} within ${WORKER_READY_TIMEOUT_MS}ms — reclaiming lease")
                        leaseLost.set(true)
                    } else if (running.get() && isActive && !leaseLost.get()) {
                        onMetricsEvent(
                            TunnelClientEvent.Connected(
                                publicUrl = lease.assignedUrl,
                                relayHost = activeRelayBase,
                                resolvedRelayIp = resolvedIp,
                                transportProtocol = outcome.transportProtocol,
                                handshakeLatencyMs = outcome.handshakeMs,
                                workerCount = lease.maxConn,
                                wasReconnect = wasReconnect,
                                isTemporaryFallback = onTemporaryFallback
                            )
                        )
                        onStateChanged(TunnelStatus.CONNECTED, lease.assignedUrl, 0, null)
                    }

                    // Monitor lease health with sleep/wake awareness, active keepalive heartbeats,
                    // and background hot-swap back to desiredLockedSub if we temporarily used a fallback.
                    var missedHealthProbes = 0
                    var bgLockedReclaimChecks = 0
                    var tick = 0
                    var skipTeardownNotice = false
                    while (running.get() && isActive && !leaseLost.get()) {
                        val wakeReason = withTimeoutOrNull(2_000L) {
                            wakeSignals.receive()
                        }
                        tick++

                        if (consecutiveFailures.get() >= lease.maxConn * 3) {
                            Log.w(TAG, "Tunnel lease dropped after repeated socket failures — reclaiming ($activeSub)")
                            leaseLost.set(true)
                            break
                        }

                        // Immediate sleep/wake or network-change verification
                        if (wakeReason != null) {
                            resetTransportPools(remoteHostName, dropPinnedIp = false)
                            val wakeProbe = probeTunnelLiveness(lease.assignedUrl, localPort)
                            if (wakeProbe == LivenessProbeResult.HEALTHY) {
                                missedHealthProbes = 0
                                Log.i(TAG, "Tunnel verified healthy after $wakeReason (${lease.assignedUrl})")
                            } else {
                                Log.w(TAG, "Tunnel unhealthy ($wakeProbe) after $wakeReason — confirming recovery...")
                                delay(1_200L)
                                resetTransportPools(remoteHostName, dropPinnedIp = true)
                                val confirmProbe = probeTunnelLiveness(lease.assignedUrl, localPort)
                                if (confirmProbe != LivenessProbeResult.HEALTHY) {
                                    Log.w(TAG, "Tunnel dead after $wakeReason — immediately reclaiming ${lease.assignedUrl}")
                                    onMetricsEvent(
                                        TunnelClientEvent.ResetHealed(
                                            reason = "Auto-recovered tunnel after $wakeReason",
                                            transportProtocol = outcome.transportProtocol,
                                            resolvedRelayIp = resolvedIp
                                        )
                                    )
                                    leaseLost.set(true)
                                    break
                                } else {
                                    missedHealthProbes = 0
                                }
                            }
                            continue
                        }

                        // If we temporarily connected on a fallback lease after a dirty crash/sleep,
                        // quietly reclaim the exact permanent locked subdomain once localtunnel.me releases it.
                        if (onTemporaryFallback &&
                            desiredLockedSub.isNotBlank() &&
                            bgLockedReclaimChecks < MAX_BG_LOCKED_RECLAIM_CHECKS &&
                            tick % 7 == 0 &&
                            activeBridges.get() == 0
                        ) {
                            bgLockedReclaimChecks++
                            val reclaimed = runCatching {
                                val t0 = System.nanoTime()
                                val freshLease = executeLeaseRequest(
                                    client = leaseFallbackClient,
                                    baseHost = activeRelayBase,
                                    cleanSub = desiredLockedSub,
                                    hasValidSub = true,
                                    enforceExact = true,
                                    forceConnectionClose = true
                                )
                                val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                                val resolved = runCatching { fallbackIpv4Dns.lookup(remoteHostName).firstOrNull() }.getOrNull()
                                LeaseAttemptOutcome(
                                    lease = freshLease,
                                    handshakeMs = ms,
                                    resolvedAddress = resolved,
                                    transportProtocol = "HTTP/1.1 IPv4",
                                    usedFallbackClient = true
                                )
                            }.getOrNull()

                            if (reclaimed != null) {
                                Log.i(TAG, "Permanent locked subdomain '$desiredLockedSub' is free again — hot-swapping!")
                                preAcquiredOutcome = reclaimed
                                skipTeardownNotice = true
                                leaseLost.set(true)
                                break
                            } else if (bgLockedReclaimChecks >= MAX_BG_LOCKED_RECLAIM_CHECKS) {
                                // After ~70s, desiredLockedSub is genuinely owned externally; promote current working URL.
                                temporaryFallbackActive = false
                                activeSub = assignedSub
                                hasValidSub = activeSub.isNotEmpty()
                                onStateChanged(TunnelStatus.CONNECTED, lease.assignedUrl, activeBridges.get(), null)
                            }
                        }

                        // Active 24s sleep-safe keepalive heartbeat keeps localtunnel.me proxy warm & detects silent drops
                        if (tick == 10 || (tick > 10 && tick % 12 == 0)) {
                            when (probeTunnelLiveness(lease.assignedUrl, localPort)) {
                                LivenessProbeResult.HEALTHY -> {
                                    missedHealthProbes = 0
                                }
                                LivenessProbeResult.BAD_GATEWAY -> {
                                    if (activeBridges.get() > 0) {
                                        missedHealthProbes = 0
                                    } else {
                                        Log.w(TAG, "502/503/504 detected on ${lease.assignedUrl} — verifying (1/3)...")
                                        delay(3_000L)
                                        val recheck1 = probeTunnelLiveness(lease.assignedUrl, localPort)
                                        if (recheck1 == LivenessProbeResult.HEALTHY) {
                                            missedHealthProbes = 0
                                        } else {
                                            Log.w(TAG, "502/503/504 persists on ${lease.assignedUrl} — verifying (2/3)...")
                                            delay(3_000L)
                                            val recheck2 = probeTunnelLiveness(lease.assignedUrl, localPort)
                                            if (recheck2 == LivenessProbeResult.BAD_GATEWAY && activeBridges.get() == 0) {
                                                Log.w(TAG, "Confirmed 502/503 on ${lease.assignedUrl} — auto-reclaiming tunnel")
                                                onMetricsEvent(
                                                    TunnelClientEvent.ResetHealed(
                                                        reason = "502/503 gateway error confirmed — auto-reclaiming tunnel",
                                                        transportProtocol = outcome.transportProtocol,
                                                        resolvedRelayIp = resolvedIp
                                                    )
                                                )
                                                leaseLost.set(true)
                                            } else {
                                                missedHealthProbes = 0
                                            }
                                        }
                                    }
                                }
                                LivenessProbeResult.UNREACHABLE -> {
                                    if (connectedWorkerCount.get() > 0 && consecutiveFailures.get() == 0) {
                                        missedHealthProbes = 0
                                        Log.d(TAG, "Hairpin probe skipped teardown — ${connectedWorkerCount.get()} worker sockets healthy")
                                    } else {
                                        missedHealthProbes++
                                        Log.w(TAG, "End-to-end tunnel probe failed ($missedHealthProbes/3) for ${lease.assignedUrl}")
                                        if (missedHealthProbes >= 3) {
                                            Log.w(TAG, "Public tunnel unreachable with no healthy workers — reclaiming ${lease.assignedUrl}")
                                            leaseLost.set(true)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Clean up workers with immediate TCP RST so localtunnel-server frees activeSub right away
                    jobs.forEach { it.cancel() }
                    workerJobs = emptyList()
                    forceCloseAllSockets()
                    activeBridges.set(0)
                    resetTransportPools(remoteHostName, dropPinnedIp = false)

                    if (running.get() && isActive && !skipTeardownNotice) {
                        val settleMs = if (enforceExact) 900L else 400L
                        val nextAt = System.currentTimeMillis() + settleMs
                        onMetricsEvent(
                            TunnelClientEvent.Reconnecting(
                                attempt = 1,
                                nextRetryAtMs = nextAt,
                                reason = "Lease reset — reclaiming ${lease.assignedUrl}",
                                isErrorState = false
                            )
                        )
                        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)
                        delay(settleMs)
                    }
                } catch (e: SubdomainBusyException) {
                    if (!running.get() || !isActive) return@launch
                    val waitMs = lockedReclaimDelaysMs[lockedReclaimAttempts.coerceAtMost(lockedReclaimDelaysMs.lastIndex)]
                    lockedReclaimAttempts++
                    attempt++
                    val nextAt = System.currentTimeMillis() + waitMs
                    val msg = if (lockedReclaimAttempts < MAX_LOCKED_RECLAIM_ATTEMPTS) {
                        "Reclaiming locked URL https://$activeSub.loca.lt ($lockedReclaimAttempts/$MAX_LOCKED_RECLAIM_ATTEMPTS)..."
                    } else {
                        "Connecting via temporary URL while relay releases https://$activeSub.loca.lt..."
                    }
                    Log.w(
                        TAG,
                        "Pinned subdomain '$activeSub' held by prior session (got '${e.returnedUrl}'); " +
                            "reclaim #$lockedReclaimAttempts/$MAX_LOCKED_RECLAIM_ATTEMPTS in ${waitMs}ms"
                    )
                    onMetricsEvent(
                        TunnelClientEvent.Reconnecting(
                            attempt = attempt,
                            nextRetryAtMs = nextAt,
                            reason = msg,
                            isErrorState = false
                        )
                    )
                    onStateChanged(TunnelStatus.CONNECTING, "", 0, msg)
                    delay(waitMs)
                } catch (e: Exception) {
                    if (!running.get() || !isActive) return@launch
                    val rawReason = simplifyResetMessage(e)
                    Log.w(TAG, "Built-in HTTPS tunnel lease attempt=${attempt + 1} failed: $rawReason", e)

                    // Evict pooled sockets & stale DNS immediately; drop pinned Turbo IP immediately and
                    // fall back to default localtunnel.me if a custom relay is returning 503/errors.
                    preferCleanHttp1 = true
                    resetTransportPools(remoteHostName, dropPinnedIp = true)
                    if (attempt >= 1 && !activeRelayBase.equals(DEFAULT_RELAY_HOST, ignoreCase = true)) {
                        Log.w(TAG, "Switching from unresponsive relay $activeRelayBase back to $DEFAULT_RELAY_HOST")
                        activeRelayBase = DEFAULT_RELAY_HOST
                        remoteHostName = "localtunnel.me"
                        pinnedRelayOverride = null
                    }

                    val waitMs = transportRetryDelaysMs[attempt.coerceAtMost(transportRetryDelaysMs.lastIndex)]
                    attempt++
                    val nextAt = System.currentTimeMillis() + waitMs
                    val surfaceError = attempt >= 3
                    val statusLabel = if (enforceExact && activeSub.isNotBlank()) {
                        "$rawReason — recovering https://$activeSub.loca.lt in ${(waitMs / 1000.0).let { "%.1f".format(it) }}s (attempt #$attempt)"
                    } else {
                        "$rawReason — retrying in ${(waitMs / 1000.0).let { "%.1f".format(it) }}s (attempt #$attempt)"
                    }
                    onMetricsEvent(
                        TunnelClientEvent.Reconnecting(
                            attempt = attempt,
                            nextRetryAtMs = nextAt,
                            reason = statusLabel,
                            isErrorState = surfaceError
                        )
                    )
                    onStateChanged(
                        if (surfaceError) TunnelStatus.ERROR else TunnelStatus.CONNECTING,
                        "",
                        0,
                        statusLabel
                    )
                    delay(waitMs)
                    if (running.get() && isActive) {
                        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)
                    }
                }
            }
        }
    }

    private data class TunnelLease(
        val assignedUrl: String,
        val remotePort: Int,
        val maxConn: Int
    )

    private data class LeaseAttemptOutcome(
        val lease: TunnelLease,
        val handshakeMs: Long,
        val resolvedAddress: InetAddress?,
        val transportProtocol: String,
        val usedFallbackClient: Boolean
    )

    private class SubdomainBusyException(val returnedUrl: String) :
        IllegalStateException("Relay assigned '$returnedUrl' instead of locked subdomain")

    private suspend fun requestLeaseWithRecovery(
        baseHost: String,
        remoteHostName: String,
        cleanSub: String,
        hasValidSub: Boolean,
        enforceExact: Boolean,
        preferFallbackFirst: Boolean,
        attemptIndex: Int,
        onResetHealed: (reason: String, protocol: String, resolvedIp: String?) -> Unit
    ): LeaseAttemptOutcome {
        if (!preferFallbackFirst && attemptIndex == 0) {
            val t0 = System.nanoTime()
            try {
                val lease = executeLeaseRequest(
                    client = httpClient,
                    baseHost = baseHost,
                    cleanSub = cleanSub,
                    hasValidSub = hasValidSub,
                    enforceExact = enforceExact,
                    forceConnectionClose = false
                )
                val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                val resolved = pinnedRelayOverride?.second
                    ?: dnsCache[remoteHostName]?.second?.firstOrNull()
                    ?: runCatching { fastDns.lookup(remoteHostName).firstOrNull() }.getOrNull()
                return LeaseAttemptOutcome(
                    lease = lease,
                    handshakeMs = ms,
                    resolvedAddress = resolved,
                    transportProtocol = if (pinnedRelayOverride != null) "HTTPS Pinned Edge" else "HTTPS HTTP/2",
                    usedFallbackClient = false
                )
            } catch (e: IOException) {
                // Immediate in-attempt recovery for Connection reset / EOF / SSL / HTTP 503 on pinned or pooled socket
                val reason = simplifyResetMessage(e)
                Log.w(TAG, "Primary lease request hit '$reason' — evicting pool & recovering over HTTP/1.1 IPv4", e)
                resetTransportPools(remoteHostName, dropPinnedIp = true)
                if (e.message?.contains("Relay HTTP 5", ignoreCase = true) == true ||
                    e.message?.contains("Relay HTTP 429", ignoreCase = true) == true
                ) {
                    delay(450L)
                }

                val t1 = System.nanoTime()
                val lease = executeLeaseRequest(
                    client = leaseFallbackClient,
                    baseHost = baseHost,
                    cleanSub = cleanSub,
                    hasValidSub = hasValidSub,
                    enforceExact = enforceExact,
                    forceConnectionClose = true
                )
                val ms = ((System.nanoTime() - t1) / 1_000_000L).coerceAtLeast(1L)
                val resolved = runCatching { fallbackIpv4Dns.lookup(remoteHostName).firstOrNull() }.getOrNull()
                onResetHealed(reason, "HTTP/1.1 IPv4", resolved?.hostAddress)
                return LeaseAttemptOutcome(
                    lease = lease,
                    handshakeMs = ms,
                    resolvedAddress = resolved,
                    transportProtocol = "HTTP/1.1 IPv4",
                    usedFallbackClient = true
                )
            }
        }

        // Subsequent attempts or recovery pass: force clean HTTP/1.1 + IPv4/DoH DNS
        resetTransportPools(remoteHostName, dropPinnedIp = true)
        val t0 = System.nanoTime()
        val lease = executeLeaseRequest(
            client = leaseFallbackClient,
            baseHost = baseHost,
            cleanSub = cleanSub,
            hasValidSub = hasValidSub,
            enforceExact = enforceExact,
            forceConnectionClose = true
        )
        val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
        val resolved = runCatching { fallbackIpv4Dns.lookup(remoteHostName).firstOrNull() }.getOrNull()
        return LeaseAttemptOutcome(
            lease = lease,
            handshakeMs = ms,
            resolvedAddress = resolved,
            transportProtocol = "HTTP/1.1 IPv4",
            usedFallbackClient = true
        )
    }

    private fun executeLeaseRequest(
        client: OkHttpClient,
        baseHost: String,
        cleanSub: String,
        hasValidSub: Boolean,
        enforceExact: Boolean,
        forceConnectionClose: Boolean
    ): TunnelLease {
        val registrationUrl = if (hasValidSub) {
            "$baseHost/$cleanSub"
        } else {
            "$baseHost/?new"
        }

        val reqBuilder = Request.Builder()
            .url(registrationUrl)
            .get()
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-cache")
            .header("User-Agent", "RemoteMCP-Android/1.0")
        if (forceConnectionClose) {
            reqBuilder.header("Connection", "close")
        }

        val responseBody = client.newCall(reqBuilder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException(
                    "Relay HTTP ${resp.code}: ${bodyStr.take(120).ifBlank { resp.message }}"
                )
            }
            bodyStr
        }

        val json = JSONObject(responseBody)
        val assignedUrl = json.optString("url").trim().trimEnd('/')
        val remotePort = json.optInt("port", -1)
        val maxConn = json.optInt("max_conn_count", MAX_WORKERS).coerceIn(MIN_WORKERS, MAX_WORKERS)

        if (!assignedUrl.startsWith("http") || remotePort !in 1..65535) {
            throw IllegalStateException("Unexpected tunnel relay response: ${responseBody.take(120)}")
        }

        if (enforceExact) {
            val assignedSub = extractSubdomain(assignedUrl)
            if (!assignedSub.equals(cleanSub, ignoreCase = true)) {
                throw SubdomainBusyException(assignedUrl)
            }
        }

        return TunnelLease(
            assignedUrl = assignedUrl,
            remotePort = remotePort,
            maxConn = maxConn
        )
    }

    private fun resetTransportPools(remoteHostName: String, dropPinnedIp: Boolean) {
        if (dropPinnedIp) {
            pinnedRelayOverride = null
        }
        dnsCache.remove(remoteHostName)
        runCatching { httpClient.connectionPool.evictAll() }
        runCatching { leaseFallbackClient.connectionPool.evictAll() }
    }

    private fun resolveIpv4ViaDoh(hostname: String): List<InetAddress> {
        val endpoints = listOf(
            "https://1.1.1.1/dns-query?name=$hostname&type=A",
            "https://dns.google/resolve?name=$hostname&type=A"
        )
        for (url in endpoints) {
            val ips = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "application/dns-json")
                    .build()
                dohClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val json = JSONObject(resp.body?.string().orEmpty())
                    val answers = json.optJSONArray("Answer") ?: return@use emptyList()
                    val list = mutableListOf<InetAddress>()
                    for (i in 0 until answers.length()) {
                        val ans = answers.optJSONObject(i) ?: continue
                        if (ans.optInt("type", -1) == 1) {
                            val ip = ans.optString("data").trim()
                            if (ip.isNotEmpty()) {
                                val bytes = InetAddress.getByName(ip).address
                                list.add(InetAddress.getByAddress(hostname, bytes))
                            }
                        }
                    }
                    list
                }
            }.getOrDefault(emptyList())
            if (ips.isNotEmpty()) return ips
        }
        return emptyList()
    }

    private fun simplifyResetMessage(error: Throwable): String {
        val msg = error.localizedMessage.orEmpty()
        return when {
            msg.contains("Relay HTTP 503", ignoreCase = true) ->
                "Tunnel relay temporarily unavailable (HTTP 503)"
            msg.contains("Relay HTTP 502", ignoreCase = true) || msg.contains("Relay HTTP 504", ignoreCase = true) ->
                "Tunnel relay gateway timeout (${msg.substringAfter("Relay ").substringBefore(':')})"
            msg.contains("Relay HTTP 429", ignoreCase = true) ->
                "Tunnel relay rate limited (HTTP 429)"
            msg.contains("Connection reset", ignoreCase = true) ->
                "Relay reset socket (switching to IPv4 HTTP/1.1)"
            msg.contains("ECONNRESET", ignoreCase = true) ->
                "Peer reset connection (switching edge route)"
            msg.contains("timed out", ignoreCase = true) ->
                "Relay handshake timed out"
            msg.isNotBlank() -> msg
            else -> error.javaClass.simpleName
        }
    }

    private enum class LivenessProbeResult {
        HEALTHY,
        BAD_GATEWAY,
        UNREACHABLE
    }

    private fun isLocalServerReachable(localPort: Int): Boolean {
        return runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(LOOPBACK_IPV4, localPort), 1_500)
                true
            }
        }.getOrElse {
            runCatching {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(LOOPBACK_FALLBACK, localPort), 1_500)
                    true
                }
            }.getOrDefault(false)
        }
    }

    private fun probeTunnelLiveness(assignedUrl: String, localPort: Int): LivenessProbeResult {
        if (!isLocalServerReachable(localPort)) {
            Log.w(TAG, "Local MCP server on port $localPort is momentarily busy — skipping remote tunnel teardown")
            return LivenessProbeResult.HEALTHY
        }

        val probeUrl = "${assignedUrl.trimEnd('/')}/health"
        val headReq = Request.Builder()
            .url(probeUrl)
            .head()
            .header("Cache-Control", "no-cache")
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-Watchdog/1.0")
            .build()
        val headOk = runCatching {
            httpClient.newCall(headReq).execute().use { resp ->
                resp.isSuccessful && !resp.header("MCP-Protocol-Version").isNullOrBlank()
            }
        }.getOrDefault(false)
        if (headOk) return LivenessProbeResult.HEALTHY

        val req = Request.Builder()
            .url(probeUrl)
            .get()
            .header("Accept", "application/json")
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-Watchdog/1.0")
            .build()
        val primaryGetOk = runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val text = resp.body?.string().orEmpty()
                text.contains("\"status\"") && text.contains("ok")
            }
        }.getOrDefault(false)
        if (primaryGetOk) return LivenessProbeResult.HEALTHY

        // Verify once with clean HTTP/1.1 IPv4 before declaring lease lost or 502/503 gateway error
        runCatching { httpClient.connectionPool.evictAll() }
        var fallbackGatewayError = false
        val fallbackReq = req.newBuilder().header("Connection", "close").build()
        val fallbackOk = runCatching {
            leaseFallbackClient.newCall(fallbackReq).execute().use { resp ->
                if (resp.code in setOf(502, 503, 504)) fallbackGatewayError = true
                if (!resp.isSuccessful) return@use false
                val text = resp.body?.string().orEmpty()
                text.contains("\"status\"") && text.contains("ok")
            }
        }.getOrDefault(false)
        if (fallbackOk) return LivenessProbeResult.HEALTHY
        return if (fallbackGatewayError) LivenessProbeResult.BAD_GATEWAY else LivenessProbeResult.UNREACHABLE
    }

    private suspend fun runWorkerLoop(
        workerIndex: Int,
        remoteHost: String,
        initialRemoteAddr: InetAddress?,
        remotePort: Int,
        localPort: Int,
        leaseLost: AtomicBoolean,
        connectedWorkerCount: AtomicInteger,
        onWorkerConnected: () -> Unit,
        onBridgeCountChanged: (Int) -> Unit
    ) {
        var backoffMs = 100L
        var cachedRemoteAddr = initialRemoteAddr
        val upBuf = ByteArray(RELAY_BUFFER_BYTES)
        val downBuf = ByteArray(RELAY_BUFFER_BYTES)
        // Stagger per-worker idle refresh so mobile NATs never drop half-open sockets into 502s
        // and workers never recycle simultaneously.
        val idleRefreshTimeoutMs = WORKER_IDLE_REFRESH_BASE_MS + (workerIndex * WORKER_IDLE_REFRESH_STAGGER_MS)

        while (running.get() && !leaseLost.get()) {
            var remoteSocket: Socket? = null
            var localSocket: Socket? = null
            var countedConnected = false
            try {
                val remoteAddr = cachedRemoteAddr ?: fallbackIpv4Dns.lookup(remoteHost).firstOrNull()
                    ?.also { cachedRemoteAddr = it }
                    ?: InetAddress.getByName(remoteHost).also { cachedRemoteAddr = it }
                val rSock = Socket()
                remoteSocket = rSock
                openSockets.add(rSock)
                configureFastSocket(rSock, isRemote = true)
                rSock.connect(InetSocketAddress(remoteAddr, remotePort), 8_000)
                rSock.soTimeout = idleRefreshTimeoutMs

                backoffMs = 100L
                consecutiveFailures.set(0)
                connectedWorkerCount.incrementAndGet()
                countedConnected = true
                onWorkerConnected()

                val remoteIn = rSock.getInputStream()
                val firstRead = try {
                    remoteIn.read(upBuf)
                } catch (_: SocketTimeoutException) {
                    // Healthy periodic NAT keep-fresh recycle — do not count as an error
                    closeQuietly(rSock)
                    continue
                }
                if (firstRead <= 0) {
                    closeQuietly(rSock)
                    continue
                }

                // Clear idle timeout once an actual HTTP/SSE request arrives so long MCP tools never drop
                rSock.soTimeout = 0

                val lSock = connectLocalWithRetry(localPort)
                if (lSock == null) {
                    writeLocalUnavailableResponse(rSock, localPort)
                    closeQuietly(rSock)
                    continue
                }
                localSocket = lSock
                openSockets.add(lSock)

                val count = activeBridges.incrementAndGet()
                onBridgeCountChanged(count)

                try {
                    val localOut = lSock.getOutputStream()
                    localOut.write(upBuf, 0, firstRead)
                    localOut.flush()

                    val remoteOut = rSock.getOutputStream()
                    val localIn = lSock.getInputStream()

                    val parentScope = scope
                    val upJob = parentScope?.launch(Dispatchers.IO) {
                        pipeStream(remoteIn, localOut, upBuf)
                        runCatching { lSock.shutdownOutput() }
                    }

                    pipeStream(localIn, remoteOut, downBuf)
                    runCatching { remoteOut.flush() }
                    runCatching { rSock.shutdownOutput() }
                    // Allow remote proxy to finish its FIN cleanly so closing rSock does not emit TCP RST (502)
                    withTimeoutOrNull(300L) { upJob?.join() }
                    upJob?.cancel()
                } finally {
                    val remaining = activeBridges.decrementAndGet().coerceAtLeast(0)
                    onBridgeCountChanged(remaining)
                }
            } catch (e: Exception) {
                if (running.get() && !leaseLost.get()) {
                    cachedRemoteAddr = null
                    consecutiveFailures.incrementAndGet()
                    Log.d(TAG, "Tunnel worker #$workerIndex reconnect: ${e.localizedMessage}")
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(2_500L)
                }
            } finally {
                if (countedConnected) {
                    connectedWorkerCount.decrementAndGet().coerceAtLeast(0)
                }
                closeQuietly(localSocket)
                closeQuietly(remoteSocket)
            }
        }
    }

    private suspend fun connectLocalWithRetry(localPort: Int): Socket? {
        val candidates = listOf(
            InetSocketAddress(LOOPBACK_IPV4, localPort),
            InetSocketAddress(LOOPBACK_IPV4, localPort),
            InetSocketAddress(LOOPBACK_FALLBACK, localPort)
        )
        for ((index, endpoint) in candidates.withIndex()) {
            val sock = Socket()
            try {
                configureFastSocket(sock, isRemote = false)
                sock.connect(endpoint, 3_000)
                sock.soTimeout = 0
                return sock
            } catch (e: IOException) {
                runCatching { sock.close() }
                if (index < candidates.lastIndex) {
                    delay(120L)
                } else {
                    Log.w(TAG, "Local MCP server unreachable on 127.0.0.1:$localPort: ${e.localizedMessage}")
                }
            }
        }
        return null
    }

    private fun writeLocalUnavailableResponse(remoteSocket: Socket, localPort: Int) {
        runCatching {
            val body = """{"error":"local_mcp_unavailable","message":"Local MCP HTTP server on port $localPort is starting or busy. Please retry."}"""
            val bodyBytes = body.toByteArray(Charsets.UTF_8)
            val response = buildString {
                append("HTTP/1.1 503 Service Unavailable\r\n")
                append("Content-Type: application/json; charset=utf-8\r\n")
                append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                append("Retry-After: 1\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.UTF_8) + bodyBytes
            val out = remoteSocket.getOutputStream()
            out.write(response)
            out.flush()
            remoteSocket.shutdownOutput()
        }
    }

    private fun configureFastSocket(socket: Socket, isRemote: Boolean = false) {
        runCatching {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.sendBufferSize = RELAY_BUFFER_BYTES
            socket.receiveBufferSize = RELAY_BUFFER_BYTES
            socket.trafficClass = 0x10
            if (isRemote) {
                // Ensure buffered HTTP response bytes flush via clean FIN instead of RST on close
                socket.setSoLinger(true, 2)
            }
        }
    }

    private fun pipeStream(input: InputStream, output: OutputStream, buffer: ByteArray) {
        try {
            while (running.get()) {
                val n = input.read(buffer)
                if (n <= 0) break
                output.write(buffer, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
            // Stream closed by peer
        }
    }

    private fun closeQuietly(socket: Socket?) {
        if (socket != null) {
            openSockets.remove(socket)
            runCatching { socket.close() }
        }
    }
}
