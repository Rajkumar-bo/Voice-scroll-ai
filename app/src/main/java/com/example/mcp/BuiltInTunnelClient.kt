package com.example.mcp

import android.util.Log
import com.example.data.TunnelStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
 * (`GET https://localtunnel.me/?new` -> TCP reverse-forwarding worker pool -> `127.0.0.1:<port>`).
 *
 * Runs directly on Android inside McpServerService with zero external binaries, zero accounts,
 * and zero desktop requirements to obtain a live public HTTPS URL for Claude, ChatGPT & Gemini.
 */
class BuiltInTunnelClient {

    companion object {
        private const val TAG = "BuiltInTunnelClient"
        const val DEFAULT_RELAY_HOST = "https://localtunnel.me"
        private const val MIN_WORKERS = 2
        private const val MAX_WORKERS = 4
        private val SUBDOMAIN_REGEX = Regex("^[a-z0-9][a-z0-9-]{2,31}$")
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private val running = AtomicBoolean(false)
    private val activeBridges = AtomicInteger(0)
    private val openSockets = ConcurrentHashMap.newKeySet<Socket>()
    private var scope: CoroutineScope? = null

    fun isRunning(): Boolean = running.get()

    fun start(
        localPort: Int,
        preferredSubdomain: String = "",
        relayHost: String = DEFAULT_RELAY_HOST,
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeConnections: Int, error: String?) -> Unit
    ) {
        stop()
        running.set(true)
        val tunnelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = tunnelScope

        onStateChanged(TunnelStatus.CONNECTING, "", 0, null)

        tunnelScope.launch {
            try {
                val baseHost = relayHost.trim().trimEnd('/').ifBlank { DEFAULT_RELAY_HOST }
                val cleanSub = preferredSubdomain.trim().lowercase()
                val registrationUrl = if (cleanSub.isNotEmpty() && SUBDOMAIN_REGEX.matches(cleanSub)) {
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

                val remoteHost = runCatching { URI(baseHost).host }.getOrNull().orEmpty().ifBlank { "localtunnel.me" }
                Log.i(TAG, "Tunnel leased: $assignedUrl -> $remoteHost:$remotePort (workers=$maxConn)")

                if (!running.get() || !isActive) return@launch
                onStateChanged(TunnelStatus.CONNECTED, assignedUrl, 0, null)

                repeat(maxConn) { workerIndex ->
                    launch {
                        runWorkerLoop(
                            workerIndex = workerIndex,
                            remoteHost = remoteHost,
                            remotePort = remotePort,
                            localPort = localPort,
                            onBridgeCountChanged = { count ->
                                if (running.get()) {
                                    onStateChanged(TunnelStatus.CONNECTED, assignedUrl, count, null)
                                }
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    Log.w(TAG, "Failed to establish built-in HTTPS tunnel", e)
                    running.set(false)
                    onStateChanged(
                        TunnelStatus.ERROR,
                        "",
                        0,
                        e.localizedMessage ?: "Unable to connect to tunnel relay"
                    )
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        openSockets.forEach { sock -> runCatching { sock.close() } }
        openSockets.clear()
        activeBridges.set(0)
        scope?.cancel()
        scope = null
    }

    private suspend fun runWorkerLoop(
        workerIndex: Int,
        remoteHost: String,
        remotePort: Int,
        localPort: Int,
        onBridgeCountChanged: (Int) -> Unit
    ) {
        var backoffMs = 500L
        val firstBuf = ByteArray(16 * 1024)

        while (running.get()) {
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
                if (running.get()) {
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
