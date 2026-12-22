package com.example.mcp

import android.util.Base64
import android.util.Log
import com.example.data.ServerConfig
import com.example.data.TunnelStatus
import com.example.data.TunnelTransportProfile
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
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin Persistent Reverse WebSocket Tunnel Client (`TunnelMode.PERSISTENT_RELAY`).
 *
 * Replaces ephemeral `*.loca.lt` tunnels with a permanent HTTPS URL hosted on your own
 * always-on cloud edge (Cloudflare Worker + Durable Object, Fly.io, Render, or VPS).
 *
 * Protocol:
 * - Phone maintains a single persistent outbound WSS connection to:
 *   `wss://<permanent-domain>/_relay/connect?token=<relaySecret>`
 * - Cloud edge forwards incoming MCP HTTP/SSE requests as JSON frames (`type: "http_request"`).
 * - Phone executes each request against local `http://127.0.0.1:<localPort>` and returns
 *   `http_response` (standard HTTP/JSON) or `http_stream_start` / `http_stream_chunk` /
 *   `http_stream_end` (SSE / Streamable HTTP).
 * - Uses jittered exponential backoff + 20s WebSocket ping keepalive + Doze/network wake recovery.
 */
class PersistentRelayTunnelClient {

    companion object {
        private const val TAG = "PersistentRelayClient"
        private const val HEALTHY_SESSION_RESET_MS = 20_000L
        private const val STREAM_CHUNK_BYTES = 16 * 1024
        private val HOP_BY_HOP_HEADERS = setOf(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
            "host",
            "content-length"
        )

        internal data class RelayFailureDiagnosis(
            val userMessage: String,
            val isFatalConfigError: Boolean
        )

        internal fun diagnoseConnectionFailure(
            httpCode: Int?,
            httpMessage: String?,
            responseBody: String?,
            errorMessage: String?,
            publicBaseUrl: String
        ): RelayFailureDiagnosis {
            val host = runCatching { URI(publicBaseUrl.trim()).host }.getOrNull().orEmpty()
                .ifBlank { publicBaseUrl.trim() }
            val bodySnippet = responseBody.orEmpty()
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(120)
                .takeIf { it.isNotBlank() && !it.startsWith("<!", ignoreCase = true) && !it.startsWith("<html", ignoreCase = true) }
            val rawErr = errorMessage.orEmpty().trim()
            val lowerErr = rawErr.lowercase(Locale.US)

            if (ServerConfig.isTemporaryTunnelDomain(publicBaseUrl)) {
                return RelayFailureDiagnosis(
                    userMessage = "$host is a temporary tunnel URL, not a Permanent WSS Relay. Switch to Universal HTTPS or deploy the Worker/Node relay script.",
                    isFatalConfigError = true
                )
            }

            return when (httpCode) {
                401 -> RelayFailureDiagnosis(
                    userMessage = "HTTP 401 Unauthorized — Relay Auth Secret doesn't match RELAY_SECRET on $host.${bodySnippet?.let { " ($it)" }.orEmpty()}",
                    isFatalConfigError = true
                )
                403 -> RelayFailureDiagnosis(
                    userMessage = "HTTP 403 Forbidden — $host blocked the /_relay/connect WebSocket request.${bodySnippet?.let { " ($it)" }.orEmpty()}",
                    isFatalConfigError = true
                )
                404 -> RelayFailureDiagnosis(
                    userMessage = "HTTP 404 Not Found — $host has no /_relay/connect WebSocket relay. Deploy the Worker/Node script below or switch to Universal HTTPS.",
                    isFatalConfigError = true
                )
                400, 405, 426 -> RelayFailureDiagnosis(
                    userMessage = "HTTP $httpCode — $host rejected WebSocket upgrade at /_relay/connect.${bodySnippet?.let { " ($it)" }.orEmpty()} Deploy the relay script below or switch to Universal HTTPS.",
                    isFatalConfigError = true
                )
                502, 503, 504 -> RelayFailureDiagnosis(
                    userMessage = "HTTP $httpCode Bad Gateway — relay server $host is down or unreachable.${bodySnippet?.let { " ($it)" }.orEmpty()}",
                    isFatalConfigError = false
                )
                else -> when {
                    lowerErr.contains("unknownhost") || lowerErr.contains("unable to resolve host") || lowerErr.contains("no address associated") ->
                        RelayFailureDiagnosis(
                            userMessage = "DNS failed — cannot resolve $host. Check the Permanent Relay URL spelling or internet connection.",
                            isFatalConfigError = false
                        )
                    lowerErr.contains("ssl") || lowerErr.contains("certificate") || lowerErr.contains("trust anchor") || lowerErr.contains("handshake") ->
                        RelayFailureDiagnosis(
                            userMessage = "TLS/SSL error connecting to $host: ${rawErr.ifBlank { "certificate check failed" }}",
                            isFatalConfigError = true
                        )
                    else -> {
                        val httpPart = httpCode?.let { "HTTP $it ${httpMessage.orEmpty()}".trim() }
                        val combined = listOfNotNull(httpPart, rawErr.takeIf { it.isNotBlank() }, bodySnippet)
                            .distinct()
                            .joinToString(": ")
                            .ifBlank { "Connection lost" }
                        RelayFailureDiagnosis(
                            userMessage = combined,
                            isFatalConfigError = false
                        )
                    }
                }
            }
        }
    }

    private val localHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Support long-lived SSE & streaming MCP calls
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val running = AtomicBoolean(false)
    private val activeBridges = AtomicInteger(0)
    private val inFlightCalls = ConcurrentHashMap<String, Pair<Call, Job>>()
    private val wakeSignals = Channel<String>(Channel.CONFLATED)

    @Volatile
    private var currentSocket: WebSocket? = null
    @Volatile
    private var activeLocalPort: Int = -1
    @Volatile
    private var lastWakeSignalAtMs: Long = 0L
    @Volatile
    private var localUnreachableCallback: ((Int) -> Unit)? = null
    private var scope: CoroutineScope? = null

    fun isRunning(): Boolean = running.get()

    fun currentLocalPort(): Int = activeLocalPort

    /** Releases idle pooled HTTP connections under Android/HyperOS low-RAM trim events. */
    fun trimMemory() {
        runCatching { localHttpClient.connectionPool.evictAll() }
    }

    fun notifyNetworkOrWakeEvent(reason: String) {
        if (!running.get()) return
        val now = System.currentTimeMillis()
        if (now - lastWakeSignalAtMs < 1_500L) return
        lastWakeSignalAtMs = now
        if (UniversalSshTunnelClient.shouldTriggerImmediateHandoffProbe(reason)) {
            trimMemory()
        }
        Log.i(TAG, "Wake/network event received: $reason — checking persistent relay socket")
        wakeSignals.trySend(reason)
    }

    fun stop() {
        running.set(false)
        activeLocalPort = -1
        inFlightCalls.values.forEach { (call, job) ->
            runCatching { call.cancel() }
            runCatching { job.cancel() }
        }
        inFlightCalls.clear()
        runCatching { currentSocket?.close(1000, "Client stopped") }
        currentSocket = null
        activeBridges.set(0)
        localUnreachableCallback = null
        scope?.cancel()
        scope = null
    }

    fun start(
        localPort: Int,
        publicBaseUrl: String,
        wsConnectUrl: String,
        relaySecret: String,
        proxyConfig: TunnelProxyConfig = TunnelProxyConfig(),
        backoffPolicy: TunnelBackoffPolicy = TunnelBackoffPolicy(),
        onLocalServerUnreachable: ((Int) -> Unit)? = null,
        onMetricsEvent: (TunnelClientEvent) -> Unit = {},
        onStateChanged: (status: TunnelStatus, publicUrl: String, activeConnections: Int, error: String?) -> Unit
    ) {
        stop()
        val cleanPublicBase = publicBaseUrl.trim().trimEnd('/')
        val cleanWsUrl = wsConnectUrl.trim()
        if (!cleanPublicBase.startsWith("http") || !cleanWsUrl.startsWith("ws")) {
            val msg = "Configure your Permanent Cloud Relay URL first (e.g. https://mcp-relay.your-account.workers.dev)"
            onMetricsEvent(TunnelClientEvent.Failed(msg, attempt = 1))
            onStateChanged(TunnelStatus.ERROR, "", 0, msg)
            return
        }
        if (ServerConfig.isTemporaryTunnelDomain(cleanPublicBase)) {
            val diagnosis = diagnoseConnectionFailure(
                httpCode = null,
                httpMessage = null,
                responseBody = null,
                errorMessage = null,
                publicBaseUrl = cleanPublicBase
            )
            onMetricsEvent(TunnelClientEvent.Failed(diagnosis.userMessage, attempt = 1))
            onStateChanged(TunnelStatus.ERROR, "", 0, diagnosis.userMessage)
            return
        }

        running.set(true)
        activeLocalPort = localPort
        localUnreachableCallback = onLocalServerUnreachable
        val tunnelScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = tunnelScope

        val relayHostLabel = runCatching { URI(cleanPublicBase).host }.getOrNull().orEmpty()
            .ifBlank { cleanPublicBase }
        val proxyLabel = proxyConfig.endpointLabel

        onMetricsEvent(
            TunnelClientEvent.Connecting(
                relayHost = cleanPublicBase,
                lockedSubdomain = relayHostLabel,
                isUrlLocked = true,
                transportProfileLabel = "Permanent WSS Relay",
                proxyEndpoint = proxyLabel,
                backoffJitterPercent = backoffPolicy.jitterPercent
            )
        )
        // Do NOT publish cleanPublicBase as liveTunnelUrl until onOpen() succeeds.
        onStateChanged(TunnelStatus.CONNECTING, "", 0, "Connecting to permanent relay $relayHostLabel…")

        tunnelScope.launch {
            if (!UniversalSshTunnelClient.isLocalPortReachable(localPort)) {
                Log.w(TAG, "Local MCP server port $localPort unreachable while connecting permanent relay")
                onLocalServerUnreachable?.invoke(localPort)
            }
            val wsClientBuilder = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
            if (proxyConfig.isConfigured) {
                wsClientBuilder.proxy(proxyConfig.toJavaProxy())
            }
            val wsClient = wsClientBuilder.build()

            while (wakeSignals.tryReceive().isSuccess) { /* drain */ }

            var attempt = 0
            var everConnected = false

            while (running.get() && isActive) {
                val t0 = System.nanoTime()
                val sessionClosed = CompletableDeferred<RelayFailureDiagnosis>()
                var connectedAtMs = 0L

                val reqBuilder = Request.Builder()
                    .url(cleanWsUrl)
                    .header("User-Agent", "RemoteMCP-Android-PersistentRelay/2.0")
                if (relaySecret.isNotBlank()) {
                    reqBuilder.header("X-Relay-Token", relaySecret.trim())
                    reqBuilder.header("Authorization", "Bearer ${relaySecret.trim()}")
                }

                val listener = object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        currentSocket = webSocket
                        connectedAtMs = System.currentTimeMillis()
                        val handshakeMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                        val wasReconnect = everConnected
                        everConnected = true

                        val proto = if (proxyConfig.isConfigured) {
                            "${proxyConfig.type.label} WSS Relay"
                        } else {
                            "WSS Persistent Relay"
                        }
                        Log.i(TAG, "Permanent relay connected: $cleanPublicBase (${handshakeMs}ms, reconnect=$wasReconnect)")

                        val hello = JSONObject().apply {
                            put("type", "hello")
                            put("version", "2.0")
                            put("localPort", localPort)
                            put("permanent", true)
                        }
                        webSocket.send(hello.toString())

                        onMetricsEvent(
                            TunnelClientEvent.Connected(
                                publicUrl = cleanPublicBase,
                                relayHost = cleanPublicBase,
                                resolvedRelayIp = relayHostLabel,
                                transportProtocol = proto,
                                handshakeLatencyMs = handshakeMs,
                                workerCount = 1,
                                wasReconnect = wasReconnect,
                                isTemporaryFallback = false,
                                transportProfileLabel = TunnelTransportProfile.AUTO_ADAPTIVE.label,
                                proxyEndpoint = proxyLabel
                            )
                        )
                        onStateChanged(TunnelStatus.CONNECTED, cleanPublicBase, activeBridges.get(), null)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        handleRelayMessage(
                            scope = tunnelScope,
                            webSocket = webSocket,
                            rawMessage = text,
                            localPort = localPort,
                            publicBaseUrl = cleanPublicBase,
                            onMetricsEvent = onMetricsEvent,
                            onStateChanged = onStateChanged
                        )
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        runCatching { webSocket.close(1000, null) }
                        sessionClosed.complete(
                            RelayFailureDiagnosis(
                                userMessage = "Relay closed ($code ${reason.ifBlank { "normal" }})",
                                isFatalConfigError = false
                            )
                        )
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        sessionClosed.complete(
                            RelayFailureDiagnosis(
                                userMessage = "Relay disconnected ($code ${reason.ifBlank { "closed" }})",
                                isFatalConfigError = false
                            )
                        )
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        val bodyText = runCatching {
                            response?.body?.string()?.take(240)
                        }.getOrNull()
                        val diagnosis = diagnoseConnectionFailure(
                            httpCode = response?.code,
                            httpMessage = response?.message,
                            responseBody = bodyText,
                            errorMessage = t.localizedMessage ?: t.javaClass.simpleName,
                            publicBaseUrl = cleanPublicBase
                        )
                        runCatching { response?.close() }
                        sessionClosed.complete(diagnosis)
                    }
                }

                val ws = wsClient.newWebSocket(reqBuilder.build(), listener)
                currentSocket = ws

                // Wait for socket drop or wake/network-change health verification
                var closeDiagnosis: RelayFailureDiagnosis? = null
                while (running.get() && isActive && closeDiagnosis == null) {
                    closeDiagnosis = withTimeoutOrNull(2_000L) { sessionClosed.await() }
                    if (closeDiagnosis != null) break

                    val wake = wakeSignals.tryReceive().getOrNull()
                    if (wake != null && connectedAtMs > 0L) {
                        val sent = runCatching {
                            ws.send(JSONObject().put("type", "ping").put("ts", System.currentTimeMillis()).toString())
                        }.getOrDefault(false)
                        if (!sent) {
                            closeDiagnosis = RelayFailureDiagnosis(
                                userMessage = "Socket unresponsive after $wake",
                                isFatalConfigError = false
                            )
                            break
                        }
                    }
                }

                runCatching { ws.cancel() }
                currentSocket = null
                inFlightCalls.values.forEach { (call, job) ->
                    runCatching { call.cancel() }
                    runCatching { job.cancel() }
                }
                inFlightCalls.clear()
                activeBridges.set(0)

                if (!running.get() || !isActive) break

                val diagnosis = closeDiagnosis ?: RelayFailureDiagnosis("Connection lost", false)
                val uptimeMs = if (connectedAtMs > 0L) System.currentTimeMillis() - connectedAtMs else 0L
                if (uptimeMs >= HEALTHY_SESSION_RESET_MS) {
                    attempt = 0
                }
                attempt++

                // Stop hammering every few seconds on fatal configuration errors (401/403/404/426/TLS/temp URL).
                if (diagnosis.isFatalConfigError) {
                    Log.e(TAG, "Permanent relay fatal config error (stopping auto-retry): ${diagnosis.userMessage}")
                    running.set(false)
                    activeLocalPort = -1
                    onMetricsEvent(TunnelClientEvent.Failed(diagnosis.userMessage, attempt = attempt))
                    onStateChanged(TunnelStatus.ERROR, "", 0, diagnosis.userMessage)
                    break
                }

                val waitMs = backoffPolicy.nextLeaseDelayMs(attempt - 1)
                val nextAt = System.currentTimeMillis() + waitMs
                val formattedSec = "%.1f".format(Locale.US, waitMs / 1000.0)
                val reason = "${diagnosis.userMessage} — retrying in ${formattedSec}s (attempt #$attempt)"

                Log.w(TAG, reason)
                onMetricsEvent(
                    TunnelClientEvent.Reconnecting(
                        attempt = attempt,
                        nextRetryAtMs = nextAt,
                        delayMs = waitMs,
                        reason = reason,
                        isErrorState = true
                    )
                )
                // Always surface TunnelStatus.ERROR immediately so the user can see & copy the exact failure
                // and never sees a fake connected URL when nothing is actually connected.
                onStateChanged(
                    TunnelStatus.ERROR,
                    "",
                    0,
                    reason
                )
                delay(waitMs)
            }
        }
    }

    private fun handleRelayMessage(
        scope: CoroutineScope,
        webSocket: WebSocket,
        rawMessage: String,
        localPort: Int,
        publicBaseUrl: String,
        onMetricsEvent: (TunnelClientEvent) -> Unit,
        onStateChanged: (TunnelStatus, String, Int, String?) -> Unit
    ) {
        val json = runCatching { JSONObject(rawMessage) }.getOrNull() ?: return
        when (json.optString("type")) {
            "ping" -> {
                val pong = JSONObject().put("type", "pong").put("ts", System.currentTimeMillis())
                webSocket.send(pong.toString())
            }
            "cancel_request" -> {
                val reqId = json.optString("id")
                inFlightCalls.remove(reqId)?.let { (call, job) ->
                    runCatching { call.cancel() }
                    runCatching { job.cancel() }
                }
            }
            "http_request" -> {
                val reqId = json.optString("id").ifBlank { return }
                val method = json.optString("method", "GET").uppercase(Locale.US)
                val path = json.optString("path", "/").let { if (it.startsWith("/")) it else "/$it" }
                val headersObj = json.optJSONObject("headers")
                val bodyBase64 = json.optString("bodyBase64", "")

                val job = scope.launch(Dispatchers.IO) {
                    val count = activeBridges.incrementAndGet()
                    onMetricsEvent(TunnelClientEvent.BridgeCountChanged(count))
                    onStateChanged(TunnelStatus.CONNECTED, publicBaseUrl, count, null)
                    try {
                        forwardToLocalMcp(
                            webSocket = webSocket,
                            reqId = reqId,
                            method = method,
                            path = path,
                            headersObj = headersObj,
                            bodyBase64 = bodyBase64,
                            localPort = localPort
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed forwarding $method $path: ${e.localizedMessage}")
                        sendErrorFrame(webSocket, reqId, 502, e.localizedMessage ?: "Local MCP forward failed")
                    } finally {
                        inFlightCalls.remove(reqId)
                        val remaining = activeBridges.decrementAndGet().coerceAtLeast(0)
                        onMetricsEvent(TunnelClientEvent.BridgeCountChanged(remaining))
                        if (running.get()) {
                            onStateChanged(TunnelStatus.CONNECTED, publicBaseUrl, remaining, null)
                        }
                    }
                }
                // Registered inside forwardToLocalMcp once Call is created
                job.invokeOnCompletion { inFlightCalls.remove(reqId) }
            }
        }
    }

    private fun forwardToLocalMcp(
        webSocket: WebSocket,
        reqId: String,
        method: String,
        path: String,
        headersObj: JSONObject?,
        bodyBase64: String,
        localPort: Int
    ) {
        val localUrl = "http://127.0.0.1:$localPort$path"
        val reqBuilder = Request.Builder().url(localUrl)

        var contentType: String? = null
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val lower = k.lowercase(Locale.US)
                if (lower in HOP_BY_HOP_HEADERS) continue
                val v = headersObj.optString(k, "")
                if (lower == "content-type") contentType = v
                reqBuilder.addHeader(k, v)
            }
        }

        val decodedBody = if (bodyBase64.isNotEmpty()) {
            Base64.decode(bodyBase64, Base64.DEFAULT)
        } else {
            ByteArray(0)
        }

        val allowsBody = method in setOf("POST", "PUT", "PATCH", "DELETE")
        if (allowsBody) {
            val mediaType = (contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull()
            reqBuilder.method(method, decodedBody.toRequestBody(mediaType))
        } else {
            reqBuilder.method(method, null)
        }

        val canRetrySafeMethod = method in setOf("GET", "HEAD", "OPTIONS")
        val maxAttempts = if (canRetrySafeMethod) 2 else 1
        var lastIoError: IOException? = null
        var executedResponse: Response? = null
        for (attempt in 1..maxAttempts) {
            val call = localHttpClient.newCall(reqBuilder.build())
            val currentJob = scope?.coroutineContext?.get(Job)
            if (currentJob != null) {
                inFlightCalls[reqId] = call to currentJob
            }
            try {
                executedResponse = call.execute()
                break
            } catch (io: IOException) {
                lastIoError = io
                val isClosedOrConnErr = UniversalSshTunnelClient.isConnectionClosedOrGatewayError(null, io.localizedMessage) ||
                    io is java.net.ConnectException
                if (attempt < maxAttempts && isClosedOrConnErr) {
                    Log.w(TAG, "Transient loopback failure ($method $path: ${io.localizedMessage}) — evicting pool and retrying once")
                    trimMemory()
                    Thread.sleep(150L)
                    continue
                }
                if (io is java.net.ConnectException) {
                    localUnreachableCallback?.invoke(localPort)
                }
                throw IOException(
                    "Local server unreachable on http://127.0.0.1:$localPort (${io.localizedMessage ?: io.javaClass.simpleName}). " +
                        "Check if Android/HyperOS stopped the process under low RAM or if HTTPS was sent to an HTTP port.",
                    io
                )
            }
        }
        val responseToUse = executedResponse ?: throw (lastIoError ?: IOException("Local loopback request failed"))
        responseToUse.use { resp ->
            val respHeaders = JSONObject()
            for (i in 0 until resp.headers.size) {
                val name = resp.headers.name(i)
                if (name.lowercase(Locale.US) !in HOP_BY_HOP_HEADERS) {
                    respHeaders.put(name, resp.headers.value(i))
                }
            }

            val respContentType = resp.header("Content-Type").orEmpty()
            val isSseStream = respContentType.contains("text/event-stream", ignoreCase = true)

            if (isSseStream) {
                val startFrame = JSONObject().apply {
                    put("type", "http_stream_start")
                    put("id", reqId)
                    put("status", resp.code)
                    put("headers", respHeaders)
                }
                webSocket.send(startFrame.toString())

                val input = resp.body?.byteStream()
                val buf = ByteArray(STREAM_CHUNK_BYTES)
                try {
                    while (running.get() && input != null) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        val chunkB64 = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                        val chunkFrame = JSONObject().apply {
                            put("type", "http_stream_chunk")
                            put("id", reqId)
                            put("chunkBase64", chunkB64)
                        }
                        if (!webSocket.send(chunkFrame.toString())) break
                    }
                } catch (_: IOException) {
                    // Client disconnected or stream ended
                } finally {
                    val endFrame = JSONObject().apply {
                        put("type", "http_stream_end")
                        put("id", reqId)
                    }
                    webSocket.send(endFrame.toString())
                }
            } else {
                val bodyBytes = resp.body?.bytes() ?: ByteArray(0)
                val frame = JSONObject().apply {
                    put("type", "http_response")
                    put("id", reqId)
                    put("status", resp.code)
                    put("headers", respHeaders)
                    put("bodyBase64", Base64.encodeToString(bodyBytes, Base64.NO_WRAP))
                }
                webSocket.send(frame.toString())
            }
        }
    }

    private fun sendErrorFrame(webSocket: WebSocket, reqId: String, status: Int, message: String) {
        val body = JSONObject().put("error", "relay_bridge_error").put("message", message).toString()
        val frame = JSONObject().apply {
            put("type", "http_response")
            put("id", reqId)
            put("status", status)
            put("headers", JSONObject().put("Content-Type", "application/json"))
            put("bodyBase64", Base64.encodeToString(body.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
        }
        webSocket.send(frame.toString())
    }
}

/**
 * Production-ready, zero-dependency edge relay templates that give the user a 24/7 permanent
 * HTTPS URL (never expiring like temporary `loca.lt` tunnels) speaking the exact
 * [PersistentRelayTunnelClient] WSS reverse-bridge protocol.
 */
object PersistentRelayTemplates {

    fun cloudflareWorkerScript(relaySecret: String): String {
        val safeSecret = relaySecret.trim().ifBlank { "CHANGE_ME_RELAY_SECRET" }
        return """
// Cloudflare Worker + Durable Object Permanent MCP Relay (Free Tier 24/7)
// Deploy with: wrangler deploy  (bind Durable Object class McpRelayHub -> RELAY_HUB)
const RELAY_SECRET = "$safeSecret";

export default {
  async fetch(request, env) {
    const id = env.RELAY_HUB.idFromName("primary-phone-mcp");
    return env.RELAY_HUB.get(id).fetch(request);
  }
};

export class McpRelayHub {
  constructor(state) {
    this.state = state;
    this.phoneWs = null;
    this.pending = new Map();
    this.streams = new Map();
  }

  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/_relay/status") {
      return new Response(JSON.stringify({
        status: "ok",
        phone_connected: Boolean(this.phoneWs)
      }), { status: 200, headers: { "Content-Type": "application/json" } });
    }
    if (url.pathname === "/_relay/connect") {
      const authHeader = request.headers.get("Authorization") || "";
      const bearer = authHeader.toLowerCase().startsWith("bearer ") ? authHeader.slice(7).trim() : "";
      const token = url.searchParams.get("token") || request.headers.get("X-Relay-Token") || bearer;
      if (token !== RELAY_SECRET) return new Response("Unauthorized: relay secret mismatch", { status: 401 });
      const pair = new WebSocketPair();
      const [client, server] = Object.values(pair);
      server.accept();
      if (this.phoneWs) { try { this.phoneWs.close(1012, "Replaced"); } catch {} }
      this.phoneWs = server;
      server.addEventListener("message", (ev) => this.onPhoneFrame(ev.data));
      server.addEventListener("close", () => { if (this.phoneWs === server) this.phoneWs = null; });
      return new Response(null, { status: 101, webSocket: client });
    }
    if (!this.phoneWs) {
      return new Response(JSON.stringify({
        error: "phone_reconnecting",
        message: "Permanent MCP relay is online; waiting for Android host to reconnect."
      }), { status: 503, headers: { "Content-Type": "application/json", "Retry-After": "3" } });
    }
    const id = crypto.randomUUID();
    const headers = {};
    request.headers.forEach((v, k) => { headers[k] = v; });
    const buf = new Uint8Array(await request.arrayBuffer());
    let bin = "";
    for (let i = 0; i < buf.length; i += 8192) {
      bin += String.fromCharCode(...buf.subarray(i, i + 8192));
    }
    const bodyBase64 = buf.length ? btoa(bin) : "";
    const respPromise = new Promise((resolve, reject) => {
      const timer = setTimeout(() => { this.pending.delete(id); reject(new Error("Gateway timeout")); }, 45000);
      this.pending.set(id, { resolve, reject, timer });
    });
    this.phoneWs.send(JSON.stringify({
      type: "http_request", id, method: request.method,
      path: url.pathname + url.search, headers, bodyBase64
    }));
    try { return await respPromise; } catch {
      return new Response("Relay timeout", { status: 504 });
    }
  }

  onPhoneFrame(raw) {
    let msg;
    try { msg = JSON.parse(raw); } catch { return; }
    if (msg.type === "ping") { this.phoneWs?.send(JSON.stringify({ type: "pong" })); return; }
    if (msg.type === "http_response") {
      const slot = this.pending.get(msg.id);
      if (!slot) return;
      clearTimeout(slot.timer); this.pending.delete(msg.id);
      const bytes = msg.bodyBase64 ? Uint8Array.from(atob(msg.bodyBase64), c => c.charCodeAt(0)) : new Uint8Array();
      slot.resolve(new Response(bytes, { status: msg.status || 200, headers: msg.headers || {} }));
    } else if (msg.type === "http_stream_start") {
      const slot = this.pending.get(msg.id);
      if (!slot) return;
      clearTimeout(slot.timer); this.pending.delete(msg.id);
      const { readable, writable } = new TransformStream();
      this.streams.set(msg.id, writable.getWriter());
      slot.resolve(new Response(readable, { status: msg.status || 200, headers: msg.headers || {} }));
    } else if (msg.type === "http_stream_chunk") {
      const writer = this.streams.get(msg.id);
      if (writer && msg.chunkBase64) {
        writer.write(Uint8Array.from(atob(msg.chunkBase64), c => c.charCodeAt(0)));
      }
    } else if (msg.type === "http_stream_end") {
      const writer = this.streams.get(msg.id);
      if (writer) { writer.close(); this.streams.delete(msg.id); }
    }
  }
}
        """.trimIndent()
    }

    fun cloudflareWranglerToml(projectName: String = "remote-mcp-relay"): String {
        return """
# Cloudflare Worker configuration for 24/7 Permanent Remote MCP Relay
name = "$projectName"
main = "worker.js"
compatibility_date = "2024-04-01"

[durable_objects]
bindings = [
  { name = "RELAY_HUB", class_name = "McpRelayHub" }
]

[[migrations]]
tag = "v1"
new_classes = ["McpRelayHub"]
""".trimIndent()
    }

    fun cloudflareDeployCli(projectName: String = "remote-mcp-relay"): String {
        return """
# 1-Tap Terminal Command to deploy your 24/7 Permanent Cloudflare MCP Relay:
# 1) Save worker.js and wrangler.toml in a new folder
# 2) Run:
npx wrangler deploy
""".trimIndent()
    }

    fun nodeRelayScript(relaySecret: String): String {
        val safeSecret = relaySecret.trim().ifBlank { "CHANGE_ME_RELAY_SECRET" }
        return """
// Standalone 24/7 Permanent Node.js MCP Relay (Fly.io / Render / Railway / VPS)
// Run: npm i ws && RELAY_SECRET="$safeSecret" node relay-server.mjs
import http from "node:http";
import crypto from "node:crypto";
import { WebSocketServer } from "ws";

const PORT = Number(process.env.PORT || 8787);
const RELAY_SECRET = process.env.RELAY_SECRET || "$safeSecret";
let phoneWs = null;
const pending = new Map();
const streams = new Map();

const server = http.createServer((req, res) => {
  if (req.url === "/favicon.ico") {
    res.writeHead(204, { "Connection": "close" });
    res.end();
    return;
  }
  if (!phoneWs || phoneWs.readyState !== 1) {
    res.writeHead(503, { "Content-Type": "application/json", "Retry-After": "3" });
    res.end(JSON.stringify({ error: "phone_reconnecting", message: "Waiting for Android MCP host" }));
    return;
  }
  const chunks = [];
  req.on("data", (c) => chunks.push(c));
  req.on("error", () => { if (!res.headersSent) res.writeHead(400); res.end(); });
  req.on("end", () => {
    const id = crypto.randomUUID();
    const timer = setTimeout(() => {
      if (pending.delete(id) && !res.headersSent) { res.writeHead(504); res.end("Relay timeout"); }
    }, 45000);
    pending.set(id, { res, timer });
    try {
      phoneWs.send(JSON.stringify({
        type: "http_request", id, method: req.method, path: req.url,
        headers: req.headers, bodyBase64: Buffer.concat(chunks).toString("base64")
      }));
    } catch (err) {
      if (pending.delete(id)) { clearTimeout(timer); }
      if (!res.headersSent) {
        res.writeHead(502, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ error: "relay_send_failed", message: String(err?.message || err) }));
      }
    }
  });
});

server.on("clientError", (err, socket) => {
  if (socket.writable && !socket.destroyed) {
    // Handle accidental TLS ClientHello on plaintext HTTP without crashing
    socket.end("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n");
  }
});

process.on("uncaughtException", (err) => {
  console.error("Relay uncaughtException (kept alive):", err?.message || err);
});

const wss = new WebSocketServer({ noServer: true });
server.on("upgrade", (req, socket, head) => {
  const url = new URL(req.url, "http://localhost");
  const token = url.searchParams.get("token") || req.headers["x-relay-token"];
  if (url.pathname !== "/_relay/connect" || token !== RELAY_SECRET) {
    socket.write("HTTP/1.1 401 Unauthorized\r\n\r\n"); socket.destroy(); return;
  }
  wss.handleUpgrade(req, socket, head, (ws) => {
    if (phoneWs) phoneWs.close(1012, "Replaced");
    phoneWs = ws;
    ws.on("message", (raw) => {
      let msg;
      try { msg = JSON.parse(raw.toString()); } catch { return; }
      if (msg.type === "ping") { ws.send(JSON.stringify({ type: "pong" })); return; }
      if (msg.type === "http_response") {
        const slot = pending.get(msg.id); if (!slot) return;
        clearTimeout(slot.timer); pending.delete(msg.id);
        slot.res.writeHead(msg.status || 200, msg.headers || {});
        slot.res.end(msg.bodyBase64 ? Buffer.from(msg.bodyBase64, "base64") : undefined);
      } else if (msg.type === "http_stream_start") {
        const slot = pending.get(msg.id); if (!slot) return;
        clearTimeout(slot.timer); pending.delete(msg.id);
        slot.res.writeHead(msg.status || 200, msg.headers || {});
        streams.set(msg.id, slot.res);
      } else if (msg.type === "http_stream_chunk") {
        const out = streams.get(msg.id);
        if (out && msg.chunkBase64) out.write(Buffer.from(msg.chunkBase64, "base64"));
      } else if (msg.type === "http_stream_end") {
        const out = streams.get(msg.id);
        if (out) { out.end(); streams.delete(msg.id); }
      }
    });
    ws.on("close", () => {
      if (phoneWs === ws) {
        phoneWs = null;
        for (const [id, slot] of pending.entries()) {
          clearTimeout(slot.timer);
          pending.delete(id);
          if (!slot.res.headersSent) {
            slot.res.writeHead(502, { "Content-Type": "application/json" });
            slot.res.end(JSON.stringify({ error: "connection_closed", message: "Android MCP host disconnected" }));
          }
        }
        for (const [id, out] of streams.entries()) {
          streams.delete(id);
          try { out.end(); } catch {}
        }
      }
    });
  });
});

server.listen(PORT, "0.0.0.0", () => console.log("Permanent MCP Relay listening on http://0.0.0.0:" + PORT));
        """.trimIndent()
    }
}
