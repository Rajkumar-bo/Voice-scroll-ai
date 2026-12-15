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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin HTTPS reverse tunnel client implementing the LocalTunnel wire protocol
 * (`GET https://localtunnel.me/<subdomain>` -> TCP reverse-forwarding worker pool -> `127.0.0.1:<port>`).
 *
 * Supports strict static subdomain pinning so Claude, ChatGPT & Gemini keep connecting to the
 * exact same permanent HTTPS URL across MCP server restarts, network switches, and device reboots.
 */
class BuiltInTunnelClient {

    companion object {
        private const val TAG = "BuiltInTunnelClient"
        const val DEFAULT_RELAY_HOST = "https://localtunnel.me"
        private const val MIN_WORKERS = 2
        private const val MAX_WORKERS = 4
        private val SUBDOMAIN_REGEX = Regex("^[a-z0-9][a-z0-9-]{2,31}$")

        fun extractSubdomain(url: String): String {
            val host = runCatching { URI(url.trim()).host }.getOrNull().orEmpty().lowercase()
            if (host.isBlank()) return ""
            val firstLabel = host.substringBefore('.')
            return if (SUBDOMAIN_REGEX.matches(firstLabel)) firstLabel else ""
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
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
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeConnections: Int, error: String?) -> Unit
    ) {
        stop()
        running.set(true)
        val tunnelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = tunnelScope

        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)

        tunnelScope.launch {
            val baseHost = relayHost.trim().trimEnd('/').ifBlank { DEFAULT_RELAY_HOST }
            val cleanSub = preferredSubdomain.trim().lowercase()
            val hasValidSub = cleanSub.isNotEmpty() && SUBDOMAIN_REGEX.matches(cleanSub)
            val enforceExact = strictSubdomain && hasValidSub
            val retryDelaysMs = longArrayOf(2_000L, 3_000L, 5_000L, 7_000L, 9_000L, 12_000L)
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
                    val remoteHost = runCatching { URI(baseHost).host }.getOrNull().orEmpty().ifBlank { "localtunnel.me" }
                    Log.i(TAG, "Tunnel leased: ${lease.assignedUrl} -> $remoteHost:${lease.remotePort} (workers=${lease.maxConn}, locked=$enforceExact)")
                    onStateChanged(TunnelStatus.CONNECTED, lease.assignedUrl, 0, null)

                    val leaseLost = AtomicBoolean(false)
                    val jobs = (0 until lease.maxConn).map { workerIndex ->
                        launch {
                            runWorkerLoop(
                                workerIndex = workerIndex,
                                remoteHost = remoteHost,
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

                    // Monitor lease health; if all workers fail repeatedly (e.g., Wi-Fi <-> 5G switch),
                    // re-lease the exact same subdomain transparently without changing Claude's URL.
                    while (running.get() && isActive && !leaseLost.get()) {
                        delay(3_000L)
                        if (consecutiveFailures.get() >= lease.maxConn * 3) {
                            Log.w(TAG, "Tunnel lease dropped after repeated failures — re-claiming same URL ($cleanSub)")
                            leaseLost.set(true)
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
                        delay(2_000L)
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
                            "${e.localizedMessage ?: "Tunnel unreachable"} — retrying locked URL in ${waitMs / 1000}s..."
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
        val maxConn = json.optInt("max_conn_count", MIN_WORKERS).coerceIn(MIN_WORKERS, MAX_WORKERS)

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

    fun stop() {
        running.set(false)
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
        remotePort: Int,
        localPort: Int,
        leaseLost: AtomicBoolean,
        onBridgeCountChanged: (Int) -> Unit
    ) {
        var backoffMs = 500L
        val firstBuf = ByteArray(16 * 1024)

        while (running.get() && !leaseLost.get()) {
            var remoteSocket: Socket? = null
            var localSocket: Socket? = null
            try {
                val rSock = Socket()
                remoteSocket = rSock
                openSockets.add(rSock)
                rSock.connect(InetSocketAddress(remoteHost, remotePort), 15_000)
                rSock.keepAlive = true
                rSock.tcpNoDelay = true
                rSock.soTimeout = 0 // Wait indefinitely for incoming public HTTP request

                backoffMs = 500L
                consecutiveFailures.set(0)

                val remoteIn = rSock.getInputStream()
                val firstRead = remoteIn.read(firstBuf)
                if (firstRead <= 0) {
                    closeQuietly(rSock)
                    delay(backoffMs)
                    continue
                }

                // Lazily connect to the local MCP server only once real request bytes arrive
                val lSock = Socket()
                localSocket = lSock
                openSockets.add(lSock)
                lSock.connect(InetSocketAddress("127.0.0.1", localPort), 5_000)
                lSock.tcpNoDelay = true
                lSock.soTimeout = 60_000

                val count = activeBridges.incrementAndGet()
                onBridgeCountChanged(count)

                try {
                    val localOut = lSock.getOutputStream()
                    localOut.write(firstBuf, 0, firstRead)
                    localOut.flush()

                    val remoteOut = rSock.getOutputStream()
                    val localIn = lSock.getInputStream()

                    // Bidirectional relay: pipe local response -> remote while forwarding remaining request bytes
                    val parentScope = scope
                    val upJob = parentScope?.launch(Dispatchers.IO) {
                        pipeStream(remoteIn, localOut)
                        runCatching { lSock.shutdownOutput() }
                    }

                    pipeStream(localIn, remoteOut)
                    runCatching { rSock.shutdownOutput() }
                    upJob?.cancel()
                } finally {
                    val remaining = activeBridges.decrementAndGet().coerceAtLeast(0)
                    onBridgeCountChanged(remaining)
                }
            } catch (e: Exception) {
                if (running.get() && !leaseLost.get()) {
                    consecutiveFailures.incrementAndGet()
                    Log.d(TAG, "Tunnel worker #$workerIndex reconnect: ${e.localizedMessage}")
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(5_000L)
                }
            } finally {
                closeQuietly(localSocket)
                closeQuietly(remoteSocket)
            }
        }
    }

    private fun pipeStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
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
