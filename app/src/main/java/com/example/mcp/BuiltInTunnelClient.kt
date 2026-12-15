package com.example.mcp

import android.util.Log
import com.example.data.TunnelStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * High-speed, low-latency pure-Kotlin HTTPS reverse tunnel client implementing the LocalTunnel
 * wire protocol (`GET https://localtunnel.me/<subdomain>` -> TCP reverse-forwarding worker pool ->
 * `127.0.0.1:<port>`).
 *
 * Optimizations:
 * - Full 4..10 concurrent worker pool (matching relay `max_conn_count`) so SSE + parallel tool
 *   calls never queue behind busy workers
 * - Cached DNS resolution + loopback InetAddress per lease
 * - TCP_NODELAY + IPTOS_LOWDELAY + 64KB socket & reused per-worker relay buffers
 * - Instant zero-delay worker re-arming after completed requests
 * - Strict static subdomain pinning so Claude, ChatGPT & Gemini keep the exact same URL forever
 */
class BuiltInTunnelClient {

    companion object {
        private const val TAG = "BuiltInTunnelClient"
        const val DEFAULT_RELAY_HOST = "https://localtunnel.me"
        private const val MIN_WORKERS = 8
        private const val MAX_WORKERS = 10
        private const val RELAY_BUFFER_BYTES = 64 * 1024
        private const val DNS_CACHE_TTL_MS = 120_000L
        private val SUBDOMAIN_REGEX = Regex("^[a-z0-9][a-z0-9-]{2,31}$")
        private val LOOPBACK_ADDR: InetAddress = InetAddress.getLoopbackAddress()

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
            val resolved = Dns.SYSTEM.lookup(hostname)
            if (resolved.isNotEmpty()) {
                dnsCache[hostname] = (now + DNS_CACHE_TTL_MS) to resolved
            }
            return resolved
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .dns(fastDns)
        .retryOnConnectionFailure(true)
        .connectionPool(ConnectionPool(8, 10, TimeUnit.MINUTES))
        .build()

    private val running = AtomicBoolean(false)
    private val activeBridges = AtomicInteger(0)
    private val consecutiveFailures = AtomicInteger(0)
    private val openSockets = ConcurrentHashMap.newKeySet<Socket>()
    private var scope: CoroutineScope? = null
    private var workerJobs: List<Job> = emptyList()

    fun isRunning(): Boolean = running.get()

    fun start(
        localPort: Int,
        preferredSubdomain: String = "",
        strictSubdomain: Boolean = false,
        relayHost: String = DEFAULT_RELAY_HOST,
        preferredRelayIp: String? = null,
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeConnections: Int, error: String?) -> Unit
    ) {
        stop()
        running.set(true)
        val tunnelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = tunnelScope

        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)

        tunnelScope.launch {
            val baseHost = relayHost.trim().trimEnd('/').ifBlank { DEFAULT_RELAY_HOST }
            val remoteHostName = runCatching { URI(baseHost).host }.getOrNull().orEmpty().ifBlank { "localtunnel.me" }
            val cleanPreferredIp = preferredRelayIp?.trim().orEmpty()
            pinnedRelayOverride = if (cleanPreferredIp.isNotEmpty()) {
                runCatching {
                    val rawBytes = InetAddress.getByName(cleanPreferredIp).address
                    remoteHostName to InetAddress.getByAddress(remoteHostName, rawBytes)
                }.getOrNull()
            } else {
                null
            }
            val cleanSub = preferredSubdomain.trim().lowercase()
            val hasValidSub = cleanSub.isNotEmpty() && SUBDOMAIN_REGEX.matches(cleanSub)
            val enforceExact = strictSubdomain && hasValidSub
            val retryDelaysMs = longArrayOf(250L, 500L, 1_000L, 1_500L, 2_500L, 4_000L)
            var attempt = 0

            while (running.get() && isActive) {
                try {
                    val lease = requestLease(
                        baseHost = baseHost,
                        cleanSub = cleanSub,
                        hasValidSub = hasValidSub,
                        enforceExact = enforceExact
                    )

                    if (!running.get() || !isActive) return@launch

                    consecutiveFailures.set(0)
                    attempt = 0
                    val remoteHost = remoteHostName
                    // Pre-resolve relay DNS once per lease so worker reconnects avoid repeated DNS stalls
                    val resolvedRemoteAddr = pinnedRelayOverride?.second
                        ?: runCatching { InetAddress.getByName(remoteHost) }.getOrNull()
                    Log.i(
                        TAG,
                        "Tunnel leased: ${lease.assignedUrl} -> $remoteHost(${resolvedRemoteAddr?.hostAddress ?: "auto"}):${lease.remotePort} (workers=${lease.maxConn}, locked=$enforceExact)"
                    )
                    onStateChanged(TunnelStatus.CONNECTED, lease.assignedUrl, 0, null)

                    val leaseLost = AtomicBoolean(false)
                    val jobs = (0 until lease.maxConn).map { workerIndex ->
                        launch {
                            runWorkerLoop(
                                workerIndex = workerIndex,
                                remoteHost = remoteHost,
                                initialRemoteAddr = resolvedRemoteAddr,
                                remotePort = lease.remotePort,
                                localPort = localPort,
                                leaseLost = leaseLost,
                                onBridgeCountChanged = { count ->
                                    if (running.get() && !leaseLost.get()) {
                                        onStateChanged(TunnelStatus.CONNECTED, lease.assignedUrl, count, null)
                                    }
                                }
                            )
                        }
                    }
                    workerJobs = jobs

                    // Monitor lease health with lightweight end-to-end /health probes so silent NAT or
                    // LocalTunnel relay drops auto-heal immediately while keeping TLS sessions warm.
                    var missedHealthProbes = 0
                    var tick = 0
                    while (running.get() && isActive && !leaseLost.get()) {
                        delay(2_000L)
                        tick++
                        if (consecutiveFailures.get() >= lease.maxConn * 3) {
                            Log.w(TAG, "Tunnel lease dropped after repeated socket failures — re-claiming same URL ($cleanSub)")
                            leaseLost.set(true)
                            break
                        }
                        // Probe at 2s to warm the relay pipeline, then every 20s
                        if (tick == 1 || (tick > 1 && tick % 10 == 0)) {
                            val ok = probeTunnelLiveness(lease.assignedUrl)
                            if (ok) {
                                missedHealthProbes = 0
                            } else {
                                missedHealthProbes++
                                Log.w(TAG, "End-to-end tunnel probe failed ($missedHealthProbes/2) for ${lease.assignedUrl}")
                                if (missedHealthProbes >= 2) {
                                    Log.w(TAG, "Public tunnel unreachable — auto-reclaiming ${lease.assignedUrl}")
                                    leaseLost.set(true)
                                }
                            }
                        }
                    }

                    // Clean up current workers before re-leasing
                    jobs.forEach { it.cancel() }
                    workerJobs = emptyList()
                    openSockets.forEach { sock -> runCatching { sock.close() } }
                    openSockets.clear()
                    activeBridges.set(0)

                    if (running.get() && isActive) {
                        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)
                        delay(150L)
                    }
                } catch (e: SubdomainBusyException) {
                    if (!running.get() || !isActive) return@launch
                    val waitMs = retryDelaysMs[attempt.coerceAtMost(retryDelaysMs.lastIndex)]
                    attempt++
                    Log.w(
                        TAG,
                        "Pinned subdomain '$cleanSub' still releasing previous session (got '${e.returnedUrl}'); retrying in ${waitMs}ms to preserve exact URL"
                    )
                    onStateChanged(
                        TunnelStatus.CONNECTING,
                        "",
                        0,
                        "Reclaiming locked URL https://$cleanSub.loca.lt (waiting for old session to clear)..."
                    )
                    delay(waitMs)
                } catch (e: Exception) {
                    if (!running.get() || !isActive) return@launch
                    Log.w(TAG, "Failed to establish built-in HTTPS tunnel (attempt=${attempt + 1})", e)
                    if (enforceExact) {
                        val waitMs = retryDelaysMs[attempt.coerceAtMost(retryDelaysMs.lastIndex)]
                        attempt++
                        onStateChanged(
                            TunnelStatus.ERROR,
                            "",
                            0,
                            "${e.localizedMessage ?: "Tunnel unreachable"} — retrying locked URL in ${(waitMs / 1000.0).let { "%.1f".format(it) }}s..."
                        )
                        delay(waitMs)
                        if (running.get() && isActive) {
                            onStateChanged(TunnelStatus.CONNECTING, "", 0, null)
                        }
                    } else {
                        running.set(false)
                        onStateChanged(
                            TunnelStatus.ERROR,
                            "",
                            0,
                            e.localizedMessage ?: "Unable to connect to tunnel relay"
                        )
                        return@launch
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

    private class SubdomainBusyException(val returnedUrl: String) :
        IllegalStateException("Relay assigned '$returnedUrl' instead of locked subdomain")

    private fun requestLease(
        baseHost: String,
        cleanSub: String,
        hasValidSub: Boolean,
        enforceExact: Boolean
    ): TunnelLease {
        val registrationUrl = if (hasValidSub) {
            "$baseHost/$cleanSub"
        } else {
            "$baseHost/?new"
        }

        val request = Request.Builder()
            .url(registrationUrl)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", "RemoteMCP-Android/1.0")
            .build()

        val responseBody = httpClient.newCall(request).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException(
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

    private fun probeTunnelLiveness(assignedUrl: String): Boolean {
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
        if (headOk) return true

        val req = Request.Builder()
            .url(probeUrl)
            .get()
            .header("Accept", "application/json")
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-Watchdog/1.0")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val text = resp.body?.string().orEmpty()
                text.contains("\"status\"") && text.contains("ok")
            }
        }.getOrDefault(false)
    }

    fun stop() {
        running.set(false)
        pinnedRelayOverride = null
        workerJobs.forEach { it.cancel() }
        workerJobs = emptyList()
        openSockets.forEach { sock -> runCatching { sock.close() } }
        openSockets.clear()
        activeBridges.set(0)
        consecutiveFailures.set(0)
        scope?.cancel()
        scope = null
    }

    private suspend fun runWorkerLoop(
        workerIndex: Int,
        remoteHost: String,
        initialRemoteAddr: InetAddress?,
        remotePort: Int,
        localPort: Int,
        leaseLost: AtomicBoolean,
        onBridgeCountChanged: (Int) -> Unit
    ) {
        var backoffMs = 100L
        var cachedRemoteAddr = initialRemoteAddr
        // Reuse per-worker buffers across connections to avoid 64KB allocations per request
        val upBuf = ByteArray(RELAY_BUFFER_BYTES)
        val downBuf = ByteArray(RELAY_BUFFER_BYTES)
        val localEndpoint = InetSocketAddress(LOOPBACK_ADDR, localPort)

        while (running.get() && !leaseLost.get()) {
            var remoteSocket: Socket? = null
            var localSocket: Socket? = null
            try {
                val remoteAddr = cachedRemoteAddr ?: InetAddress.getByName(remoteHost).also { cachedRemoteAddr = it }
                val rSock = Socket()
                remoteSocket = rSock
                openSockets.add(rSock)
                configureFastSocket(rSock)
                rSock.connect(InetSocketAddress(remoteAddr, remotePort), 10_000)
                rSock.soTimeout = 0 // Wait indefinitely for incoming public HTTP request

                backoffMs = 100L
                consecutiveFailures.set(0)

                val remoteIn = rSock.getInputStream()
                val firstRead = remoteIn.read(upBuf)
                if (firstRead <= 0) {
                    // Clean idle close by relay — immediately re-arm worker without sleeping
                    closeQuietly(rSock)
                    continue
                }

                // Connect instantly to loopback MCP server using pre-cached loopback address
                val lSock = Socket()
                localSocket = lSock
                openSockets.add(lSock)
                configureFastSocket(lSock)
                lSock.connect(localEndpoint, 3_000)
                // Keep unlimited read timeout so long-lived MCP SSE streams never get cut off at 60s
                lSock.soTimeout = 0

                val count = activeBridges.incrementAndGet()
                onBridgeCountChanged(count)

                try {
                    val localOut = lSock.getOutputStream()
                    localOut.write(upBuf, 0, firstRead)
                    localOut.flush()

                    val remoteOut = rSock.getOutputStream()
                    val localIn = lSock.getInputStream()

                    // Bidirectional relay with pre-allocated 64KB buffers
                    val parentScope = scope
                    val upJob = parentScope?.launch(Dispatchers.IO) {
                        pipeStream(remoteIn, localOut, upBuf)
                        runCatching { lSock.shutdownOutput() }
                    }

                    pipeStream(localIn, remoteOut, downBuf)
                    runCatching { rSock.shutdownOutput() }
                    upJob?.cancel()
                } finally {
                    val remaining = activeBridges.decrementAndGet().coerceAtLeast(0)
                    onBridgeCountChanged(remaining)
                }
            } catch (e: Exception) {
                if (running.get() && !leaseLost.get()) {
                    cachedRemoteAddr = null // Refresh DNS in case network interface changed
                    consecutiveFailures.incrementAndGet()
                    Log.d(TAG, "Tunnel worker #$workerIndex reconnect: ${e.localizedMessage}")
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(2_500L)
                }
            } finally {
                closeQuietly(localSocket)
                closeQuietly(remoteSocket)
            }
        }
    }

    private fun configureFastSocket(socket: Socket) {
        runCatching {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.sendBufferSize = RELAY_BUFFER_BYTES
            socket.receiveBufferSize = RELAY_BUFFER_BYTES
            socket.trafficClass = 0x10 // IPTOS_LOWDELAY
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
