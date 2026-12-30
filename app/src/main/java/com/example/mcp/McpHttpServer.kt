package com.example.mcp

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppStateRegistry
import com.example.data.AuthMode
import com.example.data.AutonomousWorkflowRun
import com.example.data.OAuthScope
import com.example.data.SettingsRepository
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.data.TokenOptimizationLevel
import com.example.data.TunnelMode
import com.example.data.WorkflowRunStatus
import com.example.security.OAuthManager
import com.example.vfs.SandboxedVfsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class BoundServerInfo(
    val host: String,
    val port: Int,
    val requestedPort: Int
) {
    val address: String get() = "$host:$port"
    val usedFallbackPort: Boolean get() = port != requestedPort
}

/**
 * Lightweight, zero-dependency embedded Kotlin HTTP/1.1 server implementing:
 * - MCP Streamable HTTP (POST /mcp)
 * - Legacy MCP SSE transport (GET /sse + POST /messages)
 * - OAuth 2.1 Discovery (RFC 9728 + RFC 8414), Dynamic Client Registration, PKCE S256,
 *   and interactive 2-digit on-device approval flow
 * - Health & status dashboard (GET /health, GET /)
 */
class McpHttpServer(
    private val rpcHandler: McpJsonRpcHandler,
    private val appContext: Context,
    private val workflowScope: CoroutineScope? = null,
    private val onWorkflowProgress: ((AutonomousWorkflowRun) -> Unit)? = null,
    private val onExternalClientLinked: ((clientLabel: String) -> Unit)? = null
) {
    companion object {
        private const val TAG = "McpHttpServer"
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
        private const val KEEP_ALIVE_TIMEOUT_MS = 15_000
        private const val KEEP_ALIVE_MAX_REQUESTS = 100
        private const val GZIP_MIN_BYTES = 1024
        private const val SOCKET_BUFFER_BYTES = 64 * 1024
        private const val MAX_SSE_CLIENTS = 4
        internal const val MAX_HEADER_LINE_BYTES = 16 * 1024
        private const val MAX_HEADERS_COUNT = 128

        /** TLS Handshake record header (`0x16 0x03 ...`), sent when a browser upgrades HTTP to HTTPS. */
        internal fun isTlsClientHello(firstByte: Int, secondByte: Int): Boolean =
            firstByte == 0x16 && secondByte == 0x03

        /** Normalizes Host/authority strings including IPv6 brackets (`[::1]:3080`) and trailing DNS dots. */
        internal fun extractNormalizedHost(hostRaw: String): String {
            val trimmed = hostRaw.trim().lowercase()
            if (trimmed.isEmpty()) return ""
            val withoutPort = when {
                trimmed.startsWith("[") -> {
                    val endBracket = trimmed.indexOf(']')
                    if (endBracket > 1) trimmed.substring(1, endBracket) else trimmed.trim('[', ']')
                }
                trimmed.count { it == ':' } == 1 -> trimmed.substringBefore(':')
                else -> trimmed
            }
            return withoutPort.trim().trimEnd('.')
        }

        /** Recognizes loopback (IPv4 127.0.0.0/8, IPv6 ::1, localhost, *.localhost) and private LAN hosts. */
        internal fun isLocalOrLanHost(hostRaw: String): Boolean {
            val host = extractNormalizedHost(hostRaw)
            if (host.isEmpty()) return false
            return host == "localhost" ||
                host.endsWith(".localhost") ||
                host.endsWith(".local") ||
                host == "127.0.0.1" ||
                Regex("^127\\.(\\d{1,3}\\.){2}\\d{1,3}$").containsMatchIn(host) ||
                host == "0.0.0.0" ||
                host == "::1" ||
                host.startsWith("::ffff:127.") ||
                host.startsWith("192.168.") ||
                host.startsWith("10.") ||
                Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
        }
    }

    private data class SseClientStream(
        val sessionId: String,
        val output: OutputStream,
        val socket: Socket,
        val connectedAtMs: Long = System.currentTimeMillis()
    )

    private val lifecycleLock = Any()
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    @Volatile private var boundHost: String = ""
    @Volatile private var boundPort: Int = -1
    private val sseStreams = ConcurrentHashMap<String, SseClientStream>()
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val sharedWorkspaceFiles by lazy { WorkspaceFileManager(appContext) }
    @Volatile private var cachedAiBackend: AutonomousWorkflowEngine.WorkflowBackend? = null
    @Volatile private var cachedAiBackendAtMs: Long = 0L

    fun currentBoundPort(): Int = boundPort

    private fun registerSseStream(sessionId: String, output: OutputStream, socket: Socket): SseClientStream {
        // Cap concurrent SSE streams so lingering clients can never exhaust the LocalTunnel worker pool
        // and cause POST /mcp requests from Claude to return 502 Bad Gateway.
        if (sseStreams.size >= MAX_SSE_CLIENTS && !sseStreams.containsKey(sessionId)) {
            val oldest = sseStreams.values.minByOrNull { it.connectedAtMs }
            if (oldest != null) {
                sseStreams.remove(oldest.sessionId)
                runCatching { oldest.socket.close() }
                Log.i(TAG, "Evicted oldest SSE stream (${oldest.sessionId}) to preserve tunnel capacity")
            }
        }
        val handle = SseClientStream(sessionId = sessionId, output = output, socket = socket)
        sseStreams.put(sessionId, handle)?.let { previous ->
            if (previous.socket !== socket) {
                runCatching { previous.socket.close() }
            }
        }
        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
        return handle
    }

    private fun fastAiBackend(): AutonomousWorkflowEngine.WorkflowBackend {
        val now = System.currentTimeMillis()
        val existing = cachedAiBackend
        if (existing != null && now - cachedAiBackendAtMs < 15_000L) {
            return existing
        }
        return AutonomousWorkflowEngine.resolveBackend(appContext).also {
            cachedAiBackend = it
            cachedAiBackendAtMs = now
        }
    }

    fun isRunningOn(port: Int, bindAllInterfaces: Boolean): Boolean = synchronized(lifecycleLock) {
        val expectedHost = if (bindAllInterfaces) "0.0.0.0" else "127.0.0.1"
        val sock = serverSocket
        sock != null && !sock.isClosed && boundPort == port && boundHost == expectedHost
    }

    fun start(
        port: Int,
        bindAllInterfaces: Boolean,
        strictPort: Boolean = false
    ): Result<BoundServerInfo> = synchronized(lifecycleLock) {
        stopLocked()
        val bindHost = if (bindAllInterfaces) "0.0.0.0" else "127.0.0.1"
        val safeRequestedPort = port.coerceIn(1024, 65535)
        val candidates = if (strictPort) {
            listOf(safeRequestedPort)
        } else {
            buildList {
                add(safeRequestedPort)
                for (offset in 1..25) {
                    val next = safeRequestedPort + offset
                    if (next <= 65535) add(next)
                }
                add(0) // OS-assigned free ephemeral port as guaranteed last-resort fallback
            }.distinct()
        }

        var boundSocket: ServerSocket? = null
        var lastError: Exception? = null

        for (candidate in candidates) {
            val attempts = if (candidate == safeRequestedPort) (if (strictPort) 3 else 6) else 1
            for (attempt in 1..attempts) {
                var candidateSocket: ServerSocket? = null
                try {
                    candidateSocket = ServerSocket().apply {
                        reuseAddress = true
                        receiveBufferSize = SOCKET_BUFFER_BYTES
                        bind(InetSocketAddress(bindHost, candidate), 128)
                    }
                    boundSocket = candidateSocket
                    break
                } catch (e: BindException) {
                    runCatching { candidateSocket?.close() }
                    lastError = e
                    Log.w(TAG, "Port $candidate unavailable on attempt $attempt: ${e.localizedMessage}")
                    if (attempt < attempts) {
                        runCatching { Thread.sleep(120) }
                    }
                } catch (e: Exception) {
                    runCatching { candidateSocket?.close() }
                    lastError = e
                    Log.e(TAG, "Failed to bind MCP server on $bindHost:$candidate", e)
                    break
                }
            }
            if (boundSocket != null) break
        }

        val socket = boundSocket ?: return@synchronized Result.failure(
            lastError ?: IllegalStateException("Unable to bind MCP server port starting from $safeRequestedPort")
        )

        val actualPort = socket.localPort
        serverSocket = socket
        boundHost = bindHost
        boundPort = actualPort
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = serverScope

        acceptJob = serverScope.launch {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    runCatching {
                        client.tcpNoDelay = true
                        client.keepAlive = true
                        client.sendBufferSize = SOCKET_BUFFER_BYTES
                        client.receiveBufferSize = SOCKET_BUFFER_BYTES
                        client.trafficClass = 0x10 // IPTOS_LOWDELAY
                    }
                    activeClientSockets.add(client)
                    launch { handleConnection(client) }
                } catch (e: Exception) {
                    if (!socket.isClosed) {
                        Log.w(TAG, "Accept error: ${e.localizedMessage}")
                    }
                }
            }
        }
        Log.i(TAG, "MCP HTTP server bound on $bindHost:$actualPort (requested $safeRequestedPort)")
        Result.success(BoundServerInfo(host = bindHost, port = actualPort, requestedPort = safeRequestedPort))
    }

    fun stop() = synchronized(lifecycleLock) {
        stopLocked()
    }

    private fun stopLocked() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundHost = ""
        boundPort = -1
        sseStreams.values.forEach {
            runCatching { it.output.close() }
            runCatching { it.socket.close() }
        }
        sseStreams.clear()
        activeClientSockets.forEach { runCatching { it.close() } }
        activeClientSockets.clear()
        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = 0) }
        acceptJob?.cancel()
        acceptJob = null
        scope?.cancel()
        scope = null
    }

    private suspend fun handleConnection(socket: Socket) {
        try {
            val input = BufferedInputStream(socket.getInputStream(), 32 * 1024)
            val output = socket.getOutputStream()
            val lineScratch = ByteArrayOutputStream(256)
            var requestsHandled = 0

            while (!socket.isClosed && requestsHandled < KEEP_ALIVE_MAX_REQUESTS) {
                socket.soTimeout = if (requestsHandled == 0) 30_000 else KEEP_ALIVE_TIMEOUT_MS
                if (requestsHandled == 0) {
                    input.mark(4)
                    val b0 = try {
                        input.read()
                    } catch (_: java.net.SocketTimeoutException) {
                        break
                    }
                    if (b0 == -1) break
                    val b1 = input.read()
                    if (isTlsClientHello(b0, b1)) {
                        Log.w(
                            TAG,
                            "TLS ClientHello received on plaintext HTTP port $boundPort from ${socket.inetAddress?.hostAddress}. " +
                                "Client/browser likely upgraded http:// to https:// (e.g., Chrome HTTPS-First mode)."
                        )
                        AppStateRegistry.recordTelemetryEvent(
                            TelemetryEventLog(
                                category = TelemetryLogCategory.WARNING_ALERT,
                                severity = TelemetryLogSeverity.WARNING,
                                title = "HTTPS sent to plain HTTP port",
                                message = "Browser/client tried TLS/HTTPS on http://127.0.0.1:$boundPort. Disable HTTPS-First upgrade for localhost/127.0.0.1 or use the public HTTPS tunnel URL.",
                                source = "McpHttpServer",
                                detail = "TLS ClientHello (0x16 0x03) on plaintext socket"
                            )
                        )
                        // Send a TLS fatal protocol_version alert so Chrome fails fast instead of hanging on CONNECTION_CLOSED.
                        runCatching {
                            output.write(byteArrayOf(0x15, 0x03, 0x03, 0x00, 0x02, 0x02, 0x46))
                            output.flush()
                        }
                        break
                    }
                    input.reset()
                }
                val requestLine = try {
                    readLineCrlf(input, lineScratch)
                } catch (_: java.net.SocketTimeoutException) {
                    break
                } ?: break

                if (requestLine.isEmpty()) continue
                val parts = requestLine.split(" ")
                if (parts.size < 2) break
                val method = parts[0].uppercase()
                val rawTarget = parts[1]
                val httpVersion = parts.getOrNull(2).orEmpty().uppercase()
                val normalizedTarget = if (
                    rawTarget.startsWith("http://", ignoreCase = true) ||
                    rawTarget.startsWith("https://", ignoreCase = true)
                ) {
                    val uri = runCatching { URI(rawTarget) }.getOrNull()
                    val p = uri?.rawPath?.ifBlank { "/" } ?: "/"
                    val q = uri?.rawQuery
                    if (!q.isNullOrEmpty()) "$p?$q" else p
                } else {
                    rawTarget
                }
                val rawPath = normalizedTarget.substringBefore("?")
                val path = if (rawPath.length > 1) rawPath.trimEnd('/') else rawPath
                val queryParams = parseQueryString(normalizedTarget.substringAfter("?", ""))

                val headers = HashMap<String, String>(16)
                var headerCount = 0
                while (headerCount < MAX_HEADERS_COUNT) {
                    val line = readLineCrlf(input, lineScratch) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                        headerCount++
                    }
                }

                if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                    output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                }

                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                val rawBodyBytes = if (isChunked) {
                    readChunkedBody(input, lineScratch)
                } else {
                    val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                    if (contentLength > 0) {
                        val buf = ByteArray(contentLength)
                        var offset = 0
                        while (offset < contentLength) {
                            val read = input.read(buf, offset, contentLength - offset)
                            if (read <= 0) break
                            offset += read
                        }
                        if (offset < contentLength) buf.copyOf(offset) else buf
                    } else {
                        ByteArray(0)
                    }
                }
                val bodyBytes = if (
                    rawBodyBytes.isNotEmpty() &&
                    headers["content-encoding"]?.contains("gzip", ignoreCase = true) == true
                ) {
                    runCatching {
                        GZIPInputStream(ByteArrayInputStream(rawBodyBytes)).use { gz ->
                            val out = ByteArrayOutputStream(rawBodyBytes.size * 2)
                            val chunk = ByteArray(8192)
                            while (true) {
                                val r = gz.read(chunk)
                                if (r <= 0) break
                                if (out.size() + r > MAX_BODY_BYTES) {
                                    out.write(chunk, 0, (MAX_BODY_BYTES - out.size()).coerceAtLeast(0))
                                    break
                                }
                                out.write(chunk, 0, r)
                            }
                            out.toByteArray()
                        }
                    }.getOrDefault(rawBodyBytes)
                } else {
                    rawBodyBytes
                }
                val body = if (bodyBytes.isEmpty()) "" else String(bodyBytes, Charsets.UTF_8)
                val connHeader = headers["connection"].orEmpty().lowercase()
                val clientWantsKeepAlive = when {
                    connHeader.contains("close") -> false
                    connHeader.contains("keep-alive") -> true
                    httpVersion == "HTTP/1.1" -> true
                    else -> false
                }
                val acceptGzip = headers["accept-encoding"]?.contains("gzip", ignoreCase = true) == true
                val hostHeader = headers["host"].orEmpty().lowercase()
                val isReverseProxied = headers.containsKey("x-forwarded-for") ||
                    headers.containsKey("x-forwarded-host") ||
                    headers.containsKey("cf-ray") ||
                    headers.containsKey("cf-connecting-ip") ||
                    headers.containsKey("ngrok-trace-id") ||
                    headers.containsKey("forwarded") ||
                    headers.containsKey("via") ||
                    headers.containsKey("x-pinggy-no-screen") ||
                    headers.containsKey("x-real-ip") ||
                    hostHeader.contains(".loca.lt") ||
                    hostHeader.contains(".trycloudflare.com") ||
                    hostHeader.contains(".pinggy.link") ||
                    hostHeader.contains(".pinggy-free.link") ||
                    hostHeader.contains(".pinggy.online") ||
                    hostHeader.contains(".pinggy.io") ||
                    hostHeader.contains(".lhr.life") ||
                    hostHeader.contains(".localhost.run") ||
                    hostHeader.contains(".serveousercontent.com") ||
                    hostHeader.contains(".serveo.net") ||
                    hostHeader.contains(".ngrok") ||
                    hostHeader.contains(".ts.net") ||
                    hostHeader.contains(".workers.dev")
                // Release reverse-tunnel worker sockets immediately after each HTTP response so
                // tunnel / proxy pools never stall waiting on idle keep-alive sockets.
                val keepAlive = clientWantsKeepAlive && !isReverseProxied &&
                    (requestsHandled + 1 < KEEP_ALIVE_MAX_REQUESTS)

                requestsHandled++
                var keepOpen = keepAlive
                var responseStarted = false
                try {
                    dispatchHttpRequest(
                        socket = socket,
                        input = input,
                        output = output,
                        method = method,
                        path = path,
                        queryParams = queryParams,
                        headers = headers,
                        body = body,
                        keepAlive = keepAlive,
                        acceptGzip = acceptGzip,
                        onResponseStarted = { responseStarted = true },
                        onForceClose = { keepOpen = false }
                    )
                } catch (e: Throwable) {
                    val isOom = e is OutOfMemoryError
                    Log.e(TAG, "Unhandled ${if (isOom) "OOM" else "error"} serving $method $path", e)
                    keepOpen = false
                    if (!responseStarted && !socket.isClosed) {
                        runCatching {
                            val errPayload = JSONObject().apply {
                                put("error", if (isOom) "server_low_memory" else "internal_server_error")
                                put(
                                    "message",
                                    if (isOom) {
                                        "Device is critically low on RAM (HyperOS/OOM pressure). Close background apps and retry."
                                    } else {
                                        e.localizedMessage ?: "Unexpected MCP server error"
                                    }
                                )
                            }.toString()
                            writeResponseInternal(
                                output = output,
                                status = if (isOom) 503 else 500,
                                reason = if (isOom) "Service Unavailable" else "Internal Server Error",
                                contentType = "application/json; charset=utf-8",
                                body = errPayload,
                                keepAlive = false,
                                acceptGzip = false,
                                corsOrigin = resolveAllowedCorsOrigin(headers)
                            )
                        }
                    }
                }
                if (!keepOpen) {
                    runCatching { output.flush() }
                    runCatching {
                        if (!socket.isClosed && !socket.isOutputShutdown) {
                            socket.shutdownOutput()
                        }
                    }
                    break
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Connection closed: ${e.localizedMessage}")
        } finally {
            activeClientSockets.remove(socket)
            runCatching {
                if (!socket.isClosed && !socket.isOutputShutdown) {
                    socket.shutdownOutput()
                }
            }
            runCatching { socket.close() }
        }
    }

    /**
     * Dispatches a single HTTP/1.1 request using persistent Keep-Alive and optional Gzip compression.
     */
    private suspend fun dispatchHttpRequest(
        socket: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        method: String,
        path: String,
        queryParams: Map<String, String>,
        headers: Map<String, String>,
        body: String,
        keepAlive: Boolean,
        acceptGzip: Boolean,
        onResponseStarted: () -> Unit,
        onForceClose: () -> Unit
    ) {
        val corsOrigin = resolveAllowedCorsOrigin(headers)

        fun writeResponse(
            output: OutputStream,
            status: Int,
            reason: String,
            contentType: String,
            respBody: String,
            extraHeaders: Map<String, String> = emptyMap(),
            headOnly: Boolean = false
        ) {
            onResponseStarted()
            writeResponseInternal(
                output = output,
                status = status,
                reason = reason,
                contentType = contentType,
                body = respBody,
                extraHeaders = extraHeaders,
                keepAlive = keepAlive,
                acceptGzip = acceptGzip && !headOnly,
                corsOrigin = corsOrigin,
                headOnly = headOnly
            )
        }

        fun writeUnauthorized(out: OutputStream, baseUrl: String) {
            onResponseStarted()
            writeUnauthorizedInternal(
                output = out,
                baseUrl = baseUrl,
                keepAlive = keepAlive,
                acceptGzip = acceptGzip,
                corsOrigin = corsOrigin
            )
        }

        if (method == "OPTIONS") {
            writeResponse(output, 204, "No Content", "", "")
            return
        }

        if (method == "HEAD" && path in setOf("/", "/mcp", "/sse", "/health")) {
            val ct = if (path == "/sse") "text/event-stream; charset=utf-8" else "application/json; charset=utf-8"
            writeResponse(
                output = output,
                status = 200,
                reason = "OK",
                contentType = ct,
                respBody = "",
                extraHeaders = mapOf("MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION),
                headOnly = true
            )
            return
        }

        val baseUrl = resolveBaseUrl(headers)

        val acceptHeader = headers["accept"].orEmpty().lowercase()
        // Streamable HTTP clients (including Google Gemini) send `Accept: application/json, text/event-stream`
        // on GET /mcp probes. Only hold open a long-lived SSE stream when the client explicitly asks for
        // `text/event-stream` alone; otherwise return the immediate 200 OK JSON descriptor below.
        val wantsSseOnly = acceptHeader.contains("text/event-stream") &&
            !acceptHeader.contains("application/json") &&
            !acceptHeader.contains("*/*")

        when {
                (path == "/" || path == "/mcp") && method == "GET" && wantsSseOnly -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    onResponseStarted()
                    onForceClose()
                    val incomingSession = headers["mcp-session-id"]?.takeIf { it.isNotBlank() }
                    val sessionId = incomingSession ?: UUID.randomUUID().toString()
                    socket.soTimeout = 0
                    val tokenParam = queryParams["token"] ?: queryParams["access_token"] ?: queryParams["api_key"] ?: queryParams["key"]
                    val tokenSuffix = if (!tokenParam.isNullOrBlank()) "&token=$tokenParam" else ""
                    // Only emit legacy `event: endpoint` on `/` (not Streamable HTTP `/mcp`).
                    val emitLegacyEndpoint = path != "/mcp" && incomingSession == null && headers["last-event-id"].isNullOrBlank()
                    val endpointPath = "/messages?sessionId=$sessionId$tokenSuffix"
                    val headerStr = buildString {
                        append(buildSseHeaders(sessionId = sessionId, corsOrigin = corsOrigin, includeConnectedComment = !emitLegacyEndpoint))
                        if (emitLegacyEndpoint) {
                            append("event: endpoint\ndata: $endpointPath\n\n")
                        }
                    }
                    val handle = registerSseStream(sessionId, output, socket)
                    synchronized(handle.output) {
                        handle.output.write(headerStr.toByteArray(Charsets.UTF_8))
                        handle.output.flush()
                    }
                    if (emitLegacyEndpoint && !isInternalProbeUserAgent(headers)) {
                        val label = resolveConnectorDisplayLabel(auth.clientLabel, headers)
                        onExternalClientLinked?.invoke(label)
                    }
                    try {
                        while (!socket.isClosed && sseStreams[sessionId] === handle) {
                            delay(10_000L)
                            synchronized(handle.output) {
                                handle.output.write(": keepalive\n\n".toByteArray(Charsets.UTF_8))
                                handle.output.flush()
                            }
                        }
                    } catch (_: Exception) {
                        // Client disconnected
                    } finally {
                        sseStreams.remove(sessionId, handle)
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                    }
                }

                path == "/" && method == "GET" -> {
                    val stats = AppStateRegistry.runtimeStats.value
                    val config = AppStateRegistry.config.value
                    val accept = headers["accept"].orEmpty().lowercase()
                    if (accept.contains("application/json") && !accept.contains("text/html")) {
                        val info = JSONObject().apply {
                            put("status", "ok")
                            put("server", McpJsonRpcHandler.SERVER_NAME)
                            put("version", McpJsonRpcHandler.SERVER_VERSION)
                            put("protocolVersion", McpJsonRpcHandler.PROTOCOL_VERSION)
                            put("transport", "streamable-http+sse")
                            put("transports", JSONArray().put("streamable-http").put("sse"))
                            put("endpoint", "$baseUrl/mcp")
                            put("sse_endpoint", "$baseUrl/sse")
                            put("auth_required", config.authMode != AuthMode.OPEN_LAN)
                            put("tools_count", McpToolRegistry.allTools.size - config.disabledTools.size)
                        }
                        writeResponse(
                            output = output,
                            status = 200,
                            reason = "OK",
                            contentType = "application/json; charset=utf-8",
                            respBody = info.toString(),
                            extraHeaders = mapOf("MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION)
                        )
                        return
                    }
                    val safeBase = escapeHtml(baseUrl)
                    val html = """
                        <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Remote MCP Server</title>
                        <style>body{font-family:system-ui,sans-serif;background:#0b1220;color:#e2e8f0;padding:32px;max-width:680px;margin:auto}
                        code{background:#172238;padding:3px 7px;border-radius:6px;color:#22d3ee}.card{background:#121b2e;border:1px solid #24324d;border-radius:14px;padding:20px;margin-top:16px}</style></head>
                        <body><h2>Android Remote Control MCP</h2>
                        <div class="card">
                        <p>Status: <strong style="color:#34d399">ONLINE</strong></p>
                        <p>Universal MCP URL (Streamable HTTP &amp; SSE): <code>$safeBase/mcp</code></p>
                        <p>Legacy SSE Alias: <code>$safeBase/sse</code></p>
                        <p>Live Accessibility Visualizer: <a href="/visualizer" style="color:#22d3ee;font-weight:600">$safeBase/visualizer</a> (<code>GET /api/accessibility/tree</code> | <code>POST /api/accessibility/action</code>)</p>
                        <p>Gemini Agent API: <code>POST $safeBase/agent/run</code> | <code>GET $safeBase/agent/workflows</code></p>
                        <p>Sandboxed VFS API: <code>GET $safeBase/vfs/status</code> | <code>GET $safeBase/vfs/tree</code> | <code>GET/POST/DELETE $safeBase/vfs/file</code> | <code>POST $safeBase/vfs/batch</code></p>
                        <p>Capabilities: <code>Live UI Visualizer</code> • <code>Sandboxed VFS</code> • <code>UI Automation</code> • <code>Sandboxed Shell</code> • <code>Gemini AI</code></p>
                        <p>Auth Mode: <code>${escapeHtml(config.authMode.label)}</code></p>
                        <p>Privacy Shield: <code>${if (config.privacy.enabled) "ACTIVE" else "OFF"}</code></p>
                        <p>Tools Ready: <code>${McpToolRegistry.allTools.size - config.disabledTools.size}</code> | Total Calls: <code>${stats.totalRequests}</code></p>
                        </div></body></html>
                    """.trimIndent()
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", html)
                }

                (path == "/favicon.ico" || path == "/apple-touch-icon.png" || path == "/apple-touch-icon-precomposed.png") &&
                    (method == "GET" || method == "HEAD") -> {
                    writeResponse(output, 204, "No Content", "", "", extraHeaders = mapOf("Cache-Control" to "public, max-age=86400"))
                }

                path == "/robots.txt" && (method == "GET" || method == "HEAD") -> {
                    writeResponse(output, 200, "OK", "text/plain; charset=utf-8", "User-agent: *\nDisallow:\n", headOnly = method == "HEAD")
                }

                path == "/visualizer" && method == "GET" -> {
                    val html = AccessibilityVisualizerExporter.buildLiveVisualizerHtml(baseUrl)
                    writeResponse(
                        output = output,
                        status = 200,
                        reason = "OK",
                        contentType = "text/html; charset=utf-8",
                        respBody = html,
                        extraHeaders = mapOf("Cache-Control" to "no-cache")
                    )
                }

                path == "/api/accessibility/tree" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}""")
                        return
                    }
                    val modeParam = queryParams["mode"]?.uppercase().orEmpty()
                    val level = TokenOptimizationLevel.entries.firstOrNull { it.name == modeParam }
                        ?: TokenOptimizationLevel.DETAILED
                    val allWindows = queryParams["all_windows"]?.equals("false", ignoreCase = true) != true
                    val maxNodes = queryParams["max_nodes"]?.toIntOrNull()?.coerceIn(100, 800) ?: 480
                    val payload = AccessibilityVisualizerExporter.captureLiveHierarchyJson(
                        baseUrl = baseUrl,
                        level = level,
                        includeAllWindows = allWindows,
                        maxNodes = maxNodes
                    )
                    writeResponse(
                        output = output,
                        status = 200,
                        reason = "OK",
                        contentType = "application/json; charset=utf-8",
                        respBody = payload.toString(),
                        extraHeaders = mapOf("Cache-Control" to "no-cache")
                    )
                }

                path == "/api/accessibility/stream" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}""")
                        return
                    }
                    onResponseStarted()
                    onForceClose()
                    socket.soTimeout = 0
                    val sessionId = "vis-" + UUID.randomUUID().toString()
                    val modeParam = queryParams["mode"]?.uppercase().orEmpty()
                    val level = TokenOptimizationLevel.entries.firstOrNull { it.name == modeParam }
                        ?: TokenOptimizationLevel.DETAILED
                    val allWindows = queryParams["all_windows"]?.equals("false", ignoreCase = true) != true
                    val headerStr = buildSseHeaders(
                        sessionId = sessionId,
                        corsOrigin = corsOrigin,
                        includeConnectedComment = true
                    )
                    val handle = registerSseStream(sessionId, output, socket)
                    synchronized(handle.output) {
                        handle.output.write(headerStr.toByteArray(Charsets.UTF_8))
                        handle.output.flush()
                    }
                    try {
                        var lastEventStamp = -1L
                        while (!socket.isClosed && sseStreams[sessionId] === handle) {
                            val currentStamp = AppStateRegistry.accessibilityTelemetry.value.lastEventAtMs ?: 0L
                            if (lastEventStamp == -1L || currentStamp != lastEventStamp) {
                                lastEventStamp = currentStamp
                                val snapshotJson = AccessibilityVisualizerExporter.captureLiveHierarchyJson(
                                    baseUrl = baseUrl,
                                    level = level,
                                    includeAllWindows = allWindows
                                ).toString()
                                synchronized(handle.output) {
                                    handle.output.write("event: tree\ndata: $snapshotJson\n\n".toByteArray(Charsets.UTF_8))
                                    handle.output.flush()
                                }
                            } else {
                                synchronized(handle.output) {
                                    handle.output.write(": keepalive\n\n".toByteArray(Charsets.UTF_8))
                                    handle.output.flush()
                                }
                            }
                            delay(1_200L)
                        }
                    } catch (_: Exception) {
                        // Client disconnected
                    } finally {
                        sseStreams.remove(sessionId, handle)
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                    }
                }

                path == "/api/accessibility/action" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_WRITE !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_WRITE.id}"}""")
                        return
                    }
                    if (AppStateRegistry.config.value.readOnlyMode) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"success":false,"error":"read_only_mode","message":"Read-Only Safety Lock is active. Disable Read-Only Mode in Remote MCP to interact with UI elements."}""")
                        return
                    }
                    val req = runCatching { JSONObject(body) }.getOrNull()
                    if (req == null) {
                        writeResponse(output, 400, "Bad Request", "application/json", """{"success":false,"error":"invalid_json","message":"Request body must be a JSON object."}""")
                        return
                    }
                    val action = req.optString("action", "").trim().lowercase()
                    val ref = req.optString("ref", req.optString("target", "")).trim()
                    val source = "${auth.clientLabel} (Visualizer)"
                    val execResult = when (action) {
                        "click", "tap" -> rpcHandler.executeToolDirect(
                            "accessibility_node_click",
                            JSONObject().apply {
                                if (ref.isNotEmpty()) put("target", ref)
                                if (req.has("x")) put("x", req.optDouble("x"))
                                if (req.has("y")) put("y", req.optDouble("y"))
                                put("click_type", "click")
                                put("strategy", req.optString("strategy", "auto"))
                            },
                            source
                        )
                        "long_click", "long_press" -> rpcHandler.executeToolDirect(
                            "accessibility_node_click",
                            JSONObject().apply {
                                if (ref.isNotEmpty()) put("target", ref)
                                if (req.has("x")) put("x", req.optDouble("x"))
                                if (req.has("y")) put("y", req.optDouble("y"))
                                put("click_type", "long_click")
                                put("strategy", req.optString("strategy", "auto"))
                            },
                            source
                        )
                        "double_tap" -> rpcHandler.executeToolDirect(
                            "accessibility_node_click",
                            JSONObject().apply {
                                if (ref.isNotEmpty()) put("target", ref)
                                if (req.has("x")) put("x", req.optDouble("x"))
                                if (req.has("y")) put("y", req.optDouble("y"))
                                put("click_type", "double_tap")
                                put("strategy", req.optString("strategy", "auto"))
                            },
                            source
                        )
                        "focus", "scroll_forward", "scroll_backward", "expand", "collapse", "dismiss" -> rpcHandler.executeToolDirect(
                            "perform_node_action",
                            JSONObject().apply {
                                put("target", ref)
                                put("action", action)
                            },
                            source
                        )
                        "type_text", "type" -> rpcHandler.executeToolDirect(
                            "type_text",
                            JSONObject().apply {
                                if (ref.isNotEmpty()) put("target", ref)
                                put("text", req.optString("text", ""))
                                put("clear_first", req.optBoolean("clear_first", false))
                                put("submit", req.optBoolean("submit", false))
                            },
                            source
                        )
                        "clear_text" -> rpcHandler.executeToolDirect(
                            "clear_text",
                            JSONObject().apply {
                                if (ref.isNotEmpty()) put("target", ref)
                            },
                            source
                        )
                        "back" -> rpcHandler.executeToolDirect("press_back", JSONObject(), source)
                        "home" -> rpcHandler.executeToolDirect("press_home", JSONObject(), source)
                        "recents" -> rpcHandler.executeToolDirect("press_recents", JSONObject(), source)
                        else -> ToolExecutionResult(false, "Unsupported visualizer action '$action'.")
                    }
                    val respObj = JSONObject().apply {
                        put("success", execResult.success)
                        put("action", action)
                        if (ref.isNotEmpty()) put("ref", ref)
                        put("message", execResult.text)
                    }
                    writeResponse(
                        output = output,
                        status = if (execResult.success) 200 else 400,
                        reason = if (execResult.success) "OK" else "Bad Request",
                        contentType = "application/json; charset=utf-8",
                        respBody = respObj.toString()
                    )
                }

                (path == "/ws/ping" || path == "/ws") && method == "GET" &&
                    headers["upgrade"]?.equals("websocket", ignoreCase = true) == true &&
                    !headers["sec-websocket-key"].isNullOrBlank() -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    onResponseStarted()
                    onForceClose()
                    val wsKey = headers["sec-websocket-key"].orEmpty().trim()
                    serveWebSocketPingSession(
                        socket = socket,
                        input = input,
                        output = output,
                        wsKey = wsKey
                    )
                }

                path == "/health" && method == "GET" -> {
                    val config = AppStateRegistry.config.value
                    val stats = AppStateRegistry.runtimeStats.value
                    val watchdog = stats.watchdog
                    val activeWf = AutonomousWorkflowEngine.listWorkflows().count {
                        it.status == WorkflowRunStatus.QUEUED || it.status == WorkflowRunStatus.RUNNING
                    }
                    val vfsState = AppStateRegistry.vfsState.value
                    val aiBackend = fastAiBackend()
                    val memInfo = runCatching {
                        val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                        android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
                    }.getOrNull()
                    val payload = JSONObject().apply {
                        put("status", "ok")
                        put("server", McpJsonRpcHandler.SERVER_NAME)
                        put("version", McpJsonRpcHandler.SERVER_VERSION)
                        put("port", boundPort.takeIf { it in 1..65535 } ?: config.port)
                        put("foreground_service_active", watchdog.foregroundActive)
                        put("partial_wake_lock_held", watchdog.wakeLockHeld)
                        put("wifi_lock_held", watchdog.wifiLockHeld)
                        put("self_watchdog", JSONObject().apply {
                            put("healthy", watchdog.healthy || boundPort in 1..65535)
                            put("watched_port", watchdog.watchedPort)
                            put("total_checks", watchdog.totalChecks)
                            put("heal_restarts", watchdog.healRestartCount)
                            put("consecutive_failures", watchdog.consecutiveFailures)
                            watchdog.lastLatencyMs?.let { put("last_latency_ms", it) }
                            watchdog.lastCheckAtMs?.let { put("last_check_at_ms", it) }
                        })
                        put("accessibility_connected", AppStateRegistry.accessibilityConnected.value)
                        put("privacy_mode", config.privacy.enabled)
                        put("auth_mode", config.authMode.name)
                        put("autonomous_ai_enabled", aiBackend != AutonomousWorkflowEngine.WorkflowBackend.UNAVAILABLE)
                        put("firebase_ai_ready", aiBackend == AutonomousWorkflowEngine.WorkflowBackend.FIREBASE_GEMINI)
                        put("autonomous_ai_engine", aiBackend.id)
                        put("workspace_files_and_shell", true)
                        put("vfs_mounts", vfsState.mounts.size)
                        put("vfs_used_bytes", vfsState.usedBytes)
                        put("tools_count", McpToolRegistry.allTools.size - config.disabledTools.size)
                        put("active_workflows", activeWf)
                        put("low_latency_mode", true)
                        put("keep_alive", true)
                        put("gzip_supported", true)
                        if (memInfo != null) {
                            put("available_ram_mb", memInfo.availMem / (1024L * 1024L))
                            put("low_memory", memInfo.lowMemory)
                        }
                    }
                    writeResponse(output, 200, "OK", "application/json", payload.toString())
                }

                (path == "/.well-known/oauth-protected-resource" ||
                    path.startsWith("/.well-known/oauth-protected-resource/") ||
                    path == "/mcp/.well-known/oauth-protected-resource" ||
                    path == "/sse/.well-known/oauth-protected-resource") && (method == "GET" || method == "HEAD") -> {
                    val config = AppStateRegistry.config.value
                    if (config.authMode != AuthMode.OAUTH_2_1) {
                        // In No API Key (Direct) or Bearer mode, return 404 so Claude skips OAuth 2.1 prompts
                        // and connects directly without asking for OAuth credentials or an API key.
                        writeResponse(
                            output = output,
                            status = 404,
                            reason = "Not Found",
                            contentType = "application/json",
                            respBody = """{"error":"oauth_not_required","auth_mode":"${config.authMode.name}"}""",
                            headOnly = method == "HEAD"
                        )
                        return
                    }
                    val policy = config.oauthSecurity
                    val scopesArr = JSONArray().apply {
                        policy.defaultScopes.forEach { put(it.id) }
                    }
                    val resourceSuffix = when {
                        path.startsWith("/.well-known/oauth-protected-resource/") ->
                            path.removePrefix("/.well-known/oauth-protected-resource")
                        path == "/mcp/.well-known/oauth-protected-resource" -> "/mcp"
                        path == "/sse/.well-known/oauth-protected-resource" -> "/sse"
                        else -> ""
                    }
                    val resourceUrl = if (resourceSuffix.isNotBlank()) "$baseUrl$resourceSuffix" else "$baseUrl/mcp"
                    val payload = JSONObject().apply {
                        put("resource", resourceUrl)
                        put("authorization_servers", JSONArray().put(baseUrl))
                        put("bearer_methods_supported", JSONArray().put("header").put("query"))
                        put("scopes_supported", scopesArr)
                    }
                    writeResponse(output, 200, "OK", "application/json", payload.toString(), headOnly = method == "HEAD")
                }

                (path == "/.well-known/oauth-authorization-server" ||
                    path.startsWith("/.well-known/oauth-authorization-server/") ||
                    path == "/mcp/.well-known/oauth-authorization-server" ||
                    path == "/sse/.well-known/oauth-authorization-server" ||
                    path == "/.well-known/openid-configuration" ||
                    path.startsWith("/.well-known/openid-configuration/")) && (method == "GET" || method == "HEAD") -> {
                    val config = AppStateRegistry.config.value
                    if (config.authMode != AuthMode.OAUTH_2_1) {
                        writeResponse(
                            output = output,
                            status = 404,
                            reason = "Not Found",
                            contentType = "application/json",
                            respBody = """{"error":"oauth_not_required","auth_mode":"${config.authMode.name}"}""",
                            headOnly = method == "HEAD"
                        )
                        return
                    }
                    val policy = config.oauthSecurity
                    val grantTypes = JSONArray().apply {
                        put("authorization_code")
                        put("refresh_token")
                        if (policy.allowClientCredentialsGrant) put("client_credentials")
                    }
                    val authMethods = JSONArray().apply {
                        put("none")
                        put("client_secret_basic")
                        put("client_secret_post")
                    }
                    val scopesArr = JSONArray().apply {
                        policy.defaultScopes.forEach { put(it.id) }
                    }
                    val payload = JSONObject().apply {
                        put("issuer", baseUrl)
                        put("authorization_endpoint", "$baseUrl/oauth/authorize")
                        put("token_endpoint", "$baseUrl/oauth/token")
                        put("revocation_endpoint", "$baseUrl/oauth/revoke")
                        if (policy.allowDynamicRegistration) {
                            put("registration_endpoint", "$baseUrl/oauth/register")
                        }
                        put("response_types_supported", JSONArray().put("code"))
                        put("grant_types_supported", grantTypes)
                        put("code_challenge_methods_supported", JSONArray().put("S256"))
                        put("token_endpoint_auth_methods_supported", authMethods)
                        put("scopes_supported", scopesArr)
                    }
                    writeResponse(output, 200, "OK", "application/json", payload.toString(), headOnly = method == "HEAD")
                }

                (path == "/.well-known/mcp" ||
                    path == "/.well-known/mcp.json" ||
                    path == "/mcp/.well-known/mcp.json") && (method == "GET" || method == "HEAD") -> {
                    val config = AppStateRegistry.config.value
                    val discovery = JSONObject().apply {
                        put("mcp_version", McpJsonRpcHandler.PROTOCOL_VERSION)
                        put("name", McpJsonRpcHandler.SERVER_NAME)
                        put("version", McpJsonRpcHandler.SERVER_VERSION)
                        put("endpoint", "$baseUrl/mcp")
                        put("transports", JSONArray().put("streamable-http").put("sse"))
                        put("auth_mode", config.authMode.name)
                        put("auth_required", config.authMode != AuthMode.OPEN_LAN)
                        put("tools_count", McpToolRegistry.allTools.size - config.disabledTools.size)
                    }
                    writeResponse(
                        output = output,
                        status = 200,
                        reason = "OK",
                        contentType = "application/json; charset=utf-8",
                        respBody = discovery.toString(),
                        extraHeaders = mapOf("MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION),
                        headOnly = method == "HEAD"
                    )
                }

                path == "/oauth/register" && method == "POST" -> {
                    val config = AppStateRegistry.config.value
                    if (config.authMode == AuthMode.OPEN_LAN) {
                        writeResponse(
                            output,
                            404,
                            "Not Found",
                            "application/json",
                            """{"error":"oauth_not_required","message":"Server is in No API Key (Direct) mode. Connect directly to /mcp or /sse without OAuth or API key."}"""
                        )
                        return
                    }
                    val req = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
                    val name = req.optString("client_name", "External AI Client")
                    val urisArr = req.optJSONArray("redirect_uris")
                    val uris = buildList {
                        if (urisArr != null) {
                            for (i in 0 until urisArr.length()) add(urisArr.optString(i))
                        }
                    }
                    OAuthManager.registerClient(name, uris).fold(
                        onSuccess = { created ->
                            // Persist dynamically registered clients so Claude keeps its client_id across restarts
                            runCatching {
                                SettingsRepository(appContext).saveOAuthClients(OAuthManager.getRegisteredClients())
                            }
                            val resp = JSONObject().apply {
                                put("client_id", created.credential.clientId)
                                put("client_name", created.credential.clientName)
                                put("redirect_uris", JSONArray(created.credential.redirectUris))
                                put("token_endpoint_auth_method", created.credential.clientType.authMethod)
                                put("scope", created.credential.allowedScopes.joinToString(" ") { it.id })
                                put("grant_types", JSONArray().put("authorization_code").put("refresh_token"))
                                put("response_types", JSONArray().put("code"))
                            }
                            writeResponse(output, 201, "Created", "application/json", resp.toString())
                        },
                        onFailure = { err ->
                            val status = if (err is SecurityException) 403 else 400
                            val reason = if (status == 403) "Forbidden" else "Bad Request"
                            val resp = JSONObject().apply {
                                put("error", if (status == 403) "access_denied" else "invalid_client_metadata")
                                put("error_description", err.localizedMessage ?: "Client registration rejected")
                            }
                            writeResponse(output, status, reason, "application/json", resp.toString())
                        }
                    )
                }

                path == "/oauth/authorize" && method == "GET" -> {
                    val clientId = queryParams["client_id"].orEmpty().ifBlank { "external_client" }
                    val redirectUri = queryParams["redirect_uri"].orEmpty()
                    val state = queryParams["state"]
                    val challenge = queryParams["code_challenge"]
                    val challengeMethod = queryParams["code_challenge_method"]
                    val requestedScope = queryParams["scope"]

                    val pendingResult = OAuthManager.createAuthorizationRequest(
                        clientId = clientId,
                        redirectUri = redirectUri,
                        state = state,
                        codeChallenge = challenge,
                        codeChallengeMethod = challengeMethod,
                        requestedScopeRaw = requestedScope
                    )
                    pendingResult.fold(
                        onSuccess = { pending ->
                            val safeState = state.orEmpty()
                            val scopeListHtml = pending.requestedScopes.joinToString(", ") { escapeHtml(it.id) }
                            val html = """
                                <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                                <title>Approve Remote MCP Connection</title>
                                <style>body{font-family:system-ui,sans-serif;background:#0b1220;color:#e2e8f0;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0}
                                .box{background:#121b2e;border:1px solid #24324d;border-radius:20px;padding:32px;max-width:420px;text-align:center}
                                .code{font-size:64px;font-weight:800;letter-spacing:10px;color:#22d3ee;margin:18px 0;font-family:monospace}
                                .scopes{font-size:12px;color:#94a3b8;background:#0b1220;border:1px solid #24324d;border-radius:10px;padding:8px 12px;margin-top:10px;font-family:monospace}</style></head>
                                <body><div class="box">
                                <h3>Verify on Your Android Phone</h3>
                                <p>Open <strong>Remote MCP</strong> and confirm this 2-digit code matches for <strong>${escapeHtml(pending.clientName)}</strong>:</p>
                                <div class="code">${pending.verificationCode}</div>
                                <div class="scopes">Scopes: $scopeListHtml</div>
                                <p id="status" style="color:#94a3b8">Waiting for on-device approval...</p>
                                </div>
                                <script>
                                const reqId = "${pending.requestId}";
                                const stateParam = ${JSONObject.quote(safeState)};
                                setInterval(async () => {
                                  try {
                                    const r = await fetch('/oauth/status?request_id=' + encodeURIComponent(reqId));
                                    const j = await r.json();
                                    if (j.status === 'approved' && j.redirect) {
                                      let url = j.redirect;
                                      if (stateParam) url += '&state=' + encodeURIComponent(stateParam);
                                      window.location.href = url;
                                    } else if (j.status === 'denied') {
                                      document.getElementById('status').innerText = 'Connection denied on device.';
                                    }
                                  } catch (e) {}
                                }, 1500);
                                </script></body></html>
                            """.trimIndent()
                            writeResponse(output, 200, "OK", "text/html; charset=utf-8", html)
                        },
                        onFailure = { err ->
                            val resp = JSONObject().apply {
                                put("error", "invalid_request")
                                put("error_description", err.localizedMessage ?: "Authorization request rejected")
                            }
                            writeResponse(output, 400, "Bad Request", "application/json", resp.toString())
                        }
                    )
                }

                path == "/oauth/status" && method == "GET" -> {
                    val reqId = queryParams["request_id"].orEmpty()
                    val (status, redirect) = OAuthManager.pollDecisionRedirect(reqId)
                    val json = JSONObject().apply {
                        put("status", status)
                        if (redirect != null) put("redirect", redirect)
                    }
                    writeResponse(output, 200, "OK", "application/json", json.toString())
                }

                path == "/oauth/token" && method == "POST" -> {
                    val params = parseRequestParams(headers, body)
                    val basicCreds = parseBasicAuth(headers["authorization"])
                    val effectiveClientId = basicCreds?.first ?: params["client_id"]
                    val effectiveClientSecret = basicCreds?.second ?: params["client_secret"]
                    val grantType = params["grant_type"].orEmpty()

                    val tokenResult = when (grantType) {
                        "authorization_code" -> OAuthManager.exchangeCodeForToken(
                            code = params["code"].orEmpty(),
                            clientId = effectiveClientId,
                            clientSecret = effectiveClientSecret,
                            codeVerifier = params["code_verifier"]
                        )
                        "client_credentials" -> OAuthManager.exchangeClientCredentials(
                            clientId = effectiveClientId,
                            clientSecret = effectiveClientSecret,
                            requestedScopeRaw = params["scope"]
                        )
                        "refresh_token" -> OAuthManager.exchangeRefreshToken(
                            refreshToken = params["refresh_token"].orEmpty(),
                            clientId = effectiveClientId,
                            clientSecret = effectiveClientSecret
                        )
                        else -> Result.failure(IllegalArgumentException("Unsupported grant_type: $grantType"))
                    }
                    tokenResult.fold(
                        onSuccess = { auth ->
                            val expiresInSec = ((auth.expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(60L)
                            val resp = JSONObject().apply {
                                put("access_token", auth.accessToken)
                                put("token_type", "Bearer")
                                put("expires_in", expiresInSec)
                                if (!auth.refreshToken.isNullOrBlank()) {
                                    put("refresh_token", auth.refreshToken)
                                }
                                put("scope", auth.grantedScopes.joinToString(" ") { it.id })
                            }
                            writeResponse(output, 200, "OK", "application/json", resp.toString())
                        },
                        onFailure = { err ->
                            val status = if (err is SecurityException) 401 else 400
                            val reason = if (status == 401) "Unauthorized" else "Bad Request"
                            val resp = JSONObject().apply {
                                put("error", if (status == 401) "invalid_client" else "invalid_grant")
                                put("error_description", err.localizedMessage ?: "Token exchange failed")
                            }
                            writeResponse(output, status, reason, "application/json", resp.toString())
                        }
                    )
                }

                path == "/oauth/revoke" && method == "POST" -> {
                    val params = parseRequestParams(headers, body)
                    val token = params["token"].orEmpty().trim()
                    val revoked = OAuthManager.revokeToken(token)
                    val resp = JSONObject().apply {
                        put("revoked", revoked)
                    }
                    writeResponse(output, 200, "OK", "application/json", resp.toString())
                }

                (path == "/mcp" || path == "/" || path == "/sse") && method == "POST" -> {
                    val reqStartMs = System.currentTimeMillis()
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val sessionId = headers["mcp-session-id"]?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    val rpcResponse = rpcHandler.handleMessage(body, auth.clientLabel, auth.grantedScopes)
                    val elapsedMs = (System.currentTimeMillis() - reqStartMs).coerceAtLeast(1L)
                    if (rpcResponse == null) {
                        // MCP Streamable HTTP spec: 202 Accepted for notifications MUST NOT send
                        // Content-Type: application/json with an empty body (causes JSON parse errors in Claude).
                        writeResponse(
                            output = output,
                            status = 202,
                            reason = "Accepted",
                            contentType = "",
                            respBody = "",
                            extraHeaders = mapOf(
                                "Mcp-Session-Id" to sessionId,
                                "MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION,
                                "X-MCP-Server-Ms" to elapsedMs.toString()
                            )
                        )
                    } else {
                        val accept = headers["accept"].orEmpty().lowercase()
                        val sseOnlyAccept = accept.contains("text/event-stream") &&
                            !accept.contains("application/json") &&
                            !accept.contains("*/*")
                        if (sseOnlyAccept) {
                            val ssePayload = "event: message\ndata: $rpcResponse\n\n"
                            writeResponse(
                                output = output,
                                status = 200,
                                reason = "OK",
                                contentType = "text/event-stream; charset=utf-8",
                                respBody = ssePayload,
                                extraHeaders = mapOf(
                                    "Cache-Control" to "no-cache, no-transform",
                                    "Mcp-Session-Id" to sessionId,
                                    "MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION,
                                    "X-MCP-Server-Ms" to elapsedMs.toString()
                                )
                            )
                        } else {
                            writeResponse(
                                output = output,
                                status = 200,
                                reason = "OK",
                                contentType = "application/json; charset=utf-8",
                                respBody = rpcResponse,
                                extraHeaders = mapOf(
                                    "Mcp-Session-Id" to sessionId,
                                    "MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION,
                                    "X-MCP-Server-Ms" to elapsedMs.toString()
                                )
                            )
                        }
                    }
                }

                path == "/mcp" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val config = AppStateRegistry.config.value
                    val sessionId = headers["mcp-session-id"]?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    val info = JSONObject().apply {
                        put("status", "ok")
                        put("server", McpJsonRpcHandler.SERVER_NAME)
                        put("version", McpJsonRpcHandler.SERVER_VERSION)
                        put("protocolVersion", McpJsonRpcHandler.PROTOCOL_VERSION)
                        put("transport", "streamable-http+sse")
                        put("transports", JSONArray().put("streamable-http").put("sse"))
                        put("endpoint", "$baseUrl/mcp")
                        put("sse_endpoint", "$baseUrl/sse")
                        put("auth_required", config.authMode != AuthMode.OPEN_LAN)
                        put("tools_count", McpToolRegistry.allTools.size - config.disabledTools.size)
                        put("session_id", sessionId)
                    }
                    writeResponse(
                        output = output,
                        status = 200,
                        reason = "OK",
                        contentType = "application/json; charset=utf-8",
                        respBody = info.toString(),
                        extraHeaders = mapOf(
                            "Mcp-Session-Id" to sessionId,
                            "MCP-Protocol-Version" to McpJsonRpcHandler.PROTOCOL_VERSION
                        )
                    )
                }

                (path == "/mcp" || path == "/" || path == "/sse") && method == "DELETE" -> {
                    val sessionId = headers["mcp-session-id"].orEmpty()
                    if (sessionId.isNotEmpty()) {
                        sseStreams.remove(sessionId)?.let { handle ->
                            runCatching { handle.socket.close() }
                        }
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                    }
                    writeResponse(output, 204, "No Content", "", "")
                }

                path == "/sse" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    onResponseStarted()
                    onForceClose()
                    val sessionId = UUID.randomUUID().toString()
                    socket.soTimeout = 0
                    val tokenParam = queryParams["token"] ?: queryParams["access_token"] ?: queryParams["api_key"] ?: queryParams["key"]
                    val tokenSuffix = if (!tokenParam.isNullOrBlank()) "&token=$tokenParam" else ""
                    // Use relative path per MCP SSE spec so localhost, LAN IP, ADB reverse, and HTTPS tunnels
                    // always POST /messages back to the exact origin Claude connected to.
                    val endpointPath = "/messages?sessionId=$sessionId$tokenSuffix"
                    val headerAndEndpoint = buildString {
                        append(buildSseHeaders(sessionId = sessionId, corsOrigin = corsOrigin, includeConnectedComment = false))
                        append("event: endpoint\ndata: $endpointPath\n\n")
                    }
                    val handle = registerSseStream(sessionId, output, socket)
                    synchronized(handle.output) {
                        handle.output.write(headerAndEndpoint.toByteArray(Charsets.UTF_8))
                        handle.output.flush()
                    }
                    if (!isInternalProbeUserAgent(headers)) {
                        val label = resolveConnectorDisplayLabel(auth.clientLabel, headers)
                        onExternalClientLinked?.invoke(label)
                    }

                    try {
                        while (!socket.isClosed && sseStreams[sessionId] === handle) {
                            delay(10_000L)
                            synchronized(handle.output) {
                                handle.output.write(": keepalive\n\n".toByteArray(Charsets.UTF_8))
                                handle.output.flush()
                            }
                        }
                    } catch (_: Exception) {
                        // Client disconnected
                    } finally {
                        sseStreams.remove(sessionId, handle)
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                    }
                }

                (path == "/messages" || path == "/mcp/messages" || path == "/sse/messages") && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val sessionId = queryParams["sessionId"].orEmpty()
                    val rpcResponse = rpcHandler.handleMessage(body, "${auth.clientLabel} (SSE)", auth.grantedScopes)
                    if (rpcResponse != null) {
                        sseStreams[sessionId]?.let { handle ->
                            runCatching {
                                synchronized(handle.output) {
                                    // SSE specification requires each line of data to be prefixed with 'data: '
                                    val formattedData = rpcResponse.lines().joinToString("\n") { "data: $it" }
                                    handle.output.write("event: message\n$formattedData\n\n".toByteArray(Charsets.UTF_8))
                                    handle.output.flush()
                                }
                            }
                        }
                    }
                    writeResponse(output, 202, "Accepted", "text/plain; charset=utf-8", "Accepted")
                }

                path == "/agent/run" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val req = runCatching { JSONObject(body) }.getOrNull()
                    if (req == null) {
                        writeResponse(output, 400, "Bad Request", "application/json", """{"error":"invalid_json","message":"Request body must be a JSON object with a 'goal' string."}""")
                        return
                    }
                    val goal = req.optString("goal", "").trim()
                    if (goal.isEmpty()) {
                        writeResponse(output, 400, "Bad Request", "application/json", """{"error":"missing_goal","message":"Provide a non-empty 'goal' string."}""")
                        return
                    }
                    val async = req.optBoolean("async", true)
                    val maxSteps = req.optInt("max_steps", 8).coerceIn(1, 12)
                    val dryRun = req.optBoolean("dry_run", false)

                    val requiredScope = if (dryRun) OAuthScope.TOOLS_READ else OAuthScope.TOOLS_WRITE
                    if (auth.grantedScopes != null && requiredScope !in auth.grantedScopes) {
                        writeResponse(
                            output,
                            403,
                            "Forbidden",
                            "application/json",
                            """{"error":"insufficient_scope","message":"Requires OAuth scope ${requiredScope.id}"}"""
                        )
                        return
                    }
                    if (!dryRun && AppStateRegistry.config.value.readOnlyMode) {
                        writeResponse(
                            output,
                            403,
                            "Forbidden",
                            "application/json",
                            """{"error":"read_only_mode","message":"Read-Only Safety Lock is active. Disable Read-Only Mode or pass dry_run=true."}"""
                        )
                        return
                    }

                    if (async) {
                        val run = AutonomousWorkflowEngine.startBackgroundWorkflow(
                            context = appContext.applicationContext,
                            goal = goal,
                            source = "${auth.clientLabel} (/agent/run)",
                            maxSteps = maxSteps,
                            dryRun = dryRun,
                            scope = workflowScope ?: (scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)),
                            onProgress = onWorkflowProgress
                        )
                        writeResponse(
                            output,
                            202,
                            "Accepted",
                            "application/json",
                            AutonomousWorkflowEngine.formatRunAsJson(run).toString(2)
                        )
                    } else {
                        socket.soTimeout = 180_000
                        val run = AutonomousWorkflowEngine.executeWorkflowSync(
                            context = appContext.applicationContext,
                            goal = goal,
                            source = "${auth.clientLabel} (/agent/run)",
                            maxSteps = maxSteps,
                            dryRun = dryRun,
                            onProgress = onWorkflowProgress
                        )
                        writeResponse(
                            output,
                            200,
                            "OK",
                            "application/json",
                            AutonomousWorkflowEngine.formatRunAsJson(run).toString(2)
                        )
                    }
                }

                path == "/agent/workflows" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                        writeResponse(
                            output,
                            403,
                            "Forbidden",
                            "application/json",
                            """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}"""
                        )
                        return
                    }
                    val runId = queryParams["run_id"].orEmpty().trim()
                    if (runId.isNotEmpty()) {
                        val run = AutonomousWorkflowEngine.getWorkflow(runId)
                        if (run == null) {
                            writeResponse(output, 404, "Not Found", "application/json", """{"error":"not_found","run_id":${JSONObject.quote(runId)}}""")
                        } else {
                            writeResponse(output, 200, "OK", "application/json", AutonomousWorkflowEngine.formatRunAsJson(run).toString(2))
                        }
                    } else {
                        val runs = AutonomousWorkflowEngine.listWorkflows()
                        val payload = JSONObject().apply {
                            put("count", runs.size)
                            put("workflows", JSONArray().apply {
                                runs.forEach { put(AutonomousWorkflowEngine.formatRunAsJson(it)) }
                            })
                        }
                        writeResponse(output, 200, "OK", "application/json", payload.toString(2))
                    }
                }

                path == "/agent/cancel" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_WRITE !in auth.grantedScopes) {
                        writeResponse(
                            output,
                            403,
                            "Forbidden",
                            "application/json",
                            """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_WRITE.id}"}"""
                        )
                        return
                    }
                    val req = runCatching { JSONObject(body) }.getOrNull()
                    val runId = (req?.optString("run_id", "")?.ifBlank { null }) ?: queryParams["run_id"]?.ifBlank { null }
                    val cancelled = AutonomousWorkflowEngine.cancelWorkflow(runId)
                    val payload = JSONObject().apply {
                        put("cancelled", cancelled)
                        if (runId != null) put("run_id", runId)
                    }
                    writeResponse(output, 200, "OK", "application/json", payload.toString(2))
                }

                path == "/vfs/status" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}""")
                        return
                    }
                    val vfs = SandboxedVfsService.getInstance(appContext)
                    vfs.refreshTelemetry()
                    writeResponse(output, 200, "OK", "application/json", vfs.formatStatusJson().toString(2))
                }

                path == "/vfs/tree" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}""")
                        return
                    }
                    val fm = sharedWorkspaceFiles
                    val args = JSONObject().apply {
                        put("path", queryParams["path"].orEmpty())
                        put("recursive", queryParams["recursive"]?.equals("true", ignoreCase = true) ?: false)
                        queryParams["max_depth"]?.toIntOrNull()?.let { put("max_depth", it) }
                    }
                    val res = fm.listFiles(args)
                    writeResponse(output, if (res.success) 200 else 400, if (res.success) "OK" else "Bad Request", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                }

                path == "/vfs/file" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}""")
                        return
                    }
                    val fm = sharedWorkspaceFiles
                    val args = JSONObject().apply {
                        put("path", queryParams["path"].orEmpty())
                        queryParams["encoding"]?.let { put("encoding", it) }
                        queryParams["start_line"]?.toIntOrNull()?.let { put("start_line", it) }
                        queryParams["end_line"]?.toIntOrNull()?.let { put("end_line", it) }
                    }
                    val res = fm.readFile(args)
                    writeResponse(output, if (res.success) 200 else 404, if (res.success) "OK" else "Not Found", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                }

                path == "/vfs/file" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_WRITE !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_WRITE.id}"}""")
                        return
                    }
                    if (AppStateRegistry.config.value.readOnlyMode) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"read_only_mode","message":"Read-Only Safety Lock is active."}""")
                        return
                    }
                    val req = runCatching { JSONObject(body) }.getOrNull()
                    if (req == null) {
                        writeResponse(output, 400, "Bad Request", "application/json", """{"error":"invalid_json"}""")
                        return
                    }
                    val fm = sharedWorkspaceFiles
                    val res = fm.writeFile(req, "${auth.clientLabel} (/vfs/file)")
                    writeResponse(output, if (res.success) 200 else 400, if (res.success) "OK" else "Bad Request", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                }

                path == "/vfs/file" && method == "DELETE" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_WRITE !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_WRITE.id}"}""")
                        return
                    }
                    if (AppStateRegistry.config.value.readOnlyMode) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"read_only_mode","message":"Read-Only Safety Lock is active."}""")
                        return
                    }
                    val fm = sharedWorkspaceFiles
                    val args = JSONObject().apply {
                        put("path", queryParams["path"].orEmpty())
                        put("recursive", queryParams["recursive"]?.equals("true", ignoreCase = true) ?: false)
                    }
                    val res = fm.deletePath(args, "${auth.clientLabel} (/vfs/file)")
                    writeResponse(output, if (res.success) 200 else 400, if (res.success) "OK" else "Bad Request", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                }

                path == "/vfs/batch" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    if (auth.grantedScopes != null && OAuthScope.TOOLS_WRITE !in auth.grantedScopes) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_WRITE.id}"}""")
                        return
                    }
                    if (AppStateRegistry.config.value.readOnlyMode) {
                        writeResponse(output, 403, "Forbidden", "application/json", """{"error":"read_only_mode","message":"Read-Only Safety Lock is active."}""")
                        return
                    }
                    val req = runCatching { JSONObject(body) }.getOrNull()
                    if (req == null) {
                        writeResponse(output, 400, "Bad Request", "application/json", """{"error":"invalid_json"}""")
                        return
                    }
                    val fm = sharedWorkspaceFiles
                    val res = fm.vfsBatchWrite(req, "${auth.clientLabel} (/vfs/batch)")
                    writeResponse(output, if (res.success) 200 else 400, if (res.success) "OK" else "Bad Request", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                }

                path == "/vfs/snapshots" && (method == "GET" || method == "POST") -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val fm = sharedWorkspaceFiles
                    if (method == "GET") {
                        if (auth.grantedScopes != null && OAuthScope.TOOLS_READ !in auth.grantedScopes) {
                            writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_READ.id}"}""")
                            return
                        }
                        val res = fm.vfsSnapshot(JSONObject().put("action", "list"), "${auth.clientLabel} (/vfs/snapshots)")
                        writeResponse(output, 200, "OK", "application/json", res.text)
                    } else {
                        if (auth.grantedScopes != null && OAuthScope.TOOLS_WRITE !in auth.grantedScopes) {
                            writeResponse(output, 403, "Forbidden", "application/json", """{"error":"insufficient_scope","message":"Requires OAuth scope ${OAuthScope.TOOLS_WRITE.id}"}""")
                            return
                        }
                        if (AppStateRegistry.config.value.readOnlyMode) {
                            writeResponse(output, 403, "Forbidden", "application/json", """{"error":"read_only_mode","message":"Read-Only Safety Lock is active."}""")
                            return
                        }
                        val req = runCatching { JSONObject(body) }.getOrNull() ?: JSONObject()
                        val res = fm.vfsSnapshot(req, "${auth.clientLabel} (/vfs/snapshots)")
                        writeResponse(output, if (res.success) 200 else 400, if (res.success) "OK" else "Bad Request", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                    }
                }

                else -> {
                    writeResponse(output, 404, "Not Found", "application/json", """{"error":"Not found","path":"$path"}""")
                }
            }
    }

    private data class RequestAuthContext(
        val clientLabel: String,
        val grantedScopes: Set<OAuthScope>?
    )

    private fun isInternalProbeUserAgent(headers: Map<String, String>): Boolean {
        val ua = headers["user-agent"].orEmpty().lowercase()
        return ua.contains("remotemcp-") ||
            ua.contains("loopback") ||
            ua.contains("latencytester") ||
            ua.contains("self-test")
    }

    private fun resolveConnectorDisplayLabel(authLabel: String, headers: Map<String, String>): String {
        val genericAuthLabels = setOf("Bearer Client", "LAN Client")
        if (authLabel.isNotBlank() && authLabel !in genericAuthLabels) {
            return authLabel.take(48)
        }
        val ua = headers["user-agent"]?.trim().orEmpty()
        return ua.ifBlank { authLabel }.ifBlank { "External AI Client" }.take(48)
    }

    private fun authorizeRequest(headers: Map<String, String>, query: Map<String, String>): RequestAuthContext? {
        val config = AppStateRegistry.config.value
        val bearer = extractBearerToken(headers, query)

        // Configured static bearer token (constant-time check; works in all auth modes)
        if (bearer.isNotEmpty() && OAuthManager.constantTimeEquals(bearer, config.bearerToken)) {
            return RequestAuthContext("Bearer Client", null)
        }

        // Valid OAuth 2.1 access token (constant-time / session lookup)
        if (bearer.isNotEmpty()) {
            OAuthManager.validateAccessToken(bearer)?.let { session ->
                return RequestAuthContext(session.clientName, session.grantedScopes)
            }
        }

        return when (config.authMode) {
            AuthMode.OPEN_LAN -> {
                val ua = headers["user-agent"]?.take(22)?.ifBlank { "LAN Client" } ?: "LAN Client"
                RequestAuthContext(ua, null)
            }
            AuthMode.BEARER_TOKEN, AuthMode.OAUTH_2_1 -> null
        }
    }

    private fun extractBearerToken(headers: Map<String, String>, query: Map<String, String>): String {
        val authHeader = headers["authorization"].orEmpty().trim()
        val raw = when {
            authHeader.startsWith("Bearer ", ignoreCase = true) -> authHeader.substring(7)
            authHeader.startsWith("Token ", ignoreCase = true) -> authHeader.substring(6)
            authHeader.isNotEmpty() && !authHeader.startsWith("Basic ", ignoreCase = true) -> authHeader
            !headers["x-api-key"].isNullOrBlank() -> headers["x-api-key"].orEmpty()
            !headers["x-mcp-token"].isNullOrBlank() -> headers["x-mcp-token"].orEmpty()
            !headers["x-auth-token"].isNullOrBlank() -> headers["x-auth-token"].orEmpty()
            !query["token"].isNullOrBlank() -> query["token"].orEmpty()
            !query["access_token"].isNullOrBlank() -> query["access_token"].orEmpty()
            !query["api_key"].isNullOrBlank() -> query["api_key"].orEmpty()
            !query["key"].isNullOrBlank() -> query["key"].orEmpty()
            else -> ""
        }
        return raw.trim().trim('"', '\'')
    }

    private fun parseRequestParams(headers: Map<String, String>, body: String): Map<String, String> {
        return if (headers["content-type"]?.contains("application/json", ignoreCase = true) == true) {
            val obj = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
            obj.keys().asSequence().associateWith { obj.optString(it) }
        } else {
            parseQueryString(body)
        }
    }

    private fun parseBasicAuth(authHeader: String?): Pair<String, String>? {
        if (authHeader.isNullOrBlank() || !authHeader.startsWith("Basic ", ignoreCase = true)) return null
        val encoded = authHeader.substring(6).trim()
        val decoded = runCatching {
            String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val idx = decoded.indexOf(':')
        if (idx <= 0) return null
        return decoded.substring(0, idx) to decoded.substring(idx + 1)
    }

    private fun resolveAllowedCorsOrigin(headers: Map<String, String>): String? {
        val raw = headers["origin"]?.trim().orEmpty()
        if (raw.isEmpty() || raw.contains('\r') || raw.contains('\n')) return null
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank()) return null
        val allowed = when (scheme) {
            "https", "tauri", "vscode-webview", "app", "capacitor" -> true
            "http" -> isLocalOrLanHost(host)
            else -> false
        }
        return if (allowed) raw else null
    }

    private fun isLocalOrLanHost(hostRaw: String): Boolean = Companion.isLocalOrLanHost(hostRaw)

    private fun buildSseHeaders(
        sessionId: String,
        corsOrigin: String?,
        includeConnectedComment: Boolean
    ): String = buildString {
        append("HTTP/1.1 200 OK\r\n")
        append("Content-Type: text/event-stream; charset=utf-8\r\n")
        append("Cache-Control: no-cache, no-transform\r\n")
        append("Connection: close\r\n")
        append("X-Accel-Buffering: no\r\n")
        append("Mcp-Session-Id: ").append(sessionId).append("\r\n")
        append("MCP-Protocol-Version: ").append(McpJsonRpcHandler.PROTOCOL_VERSION).append("\r\n")
        if (!corsOrigin.isNullOrBlank()) {
            append("Access-Control-Allow-Origin: ").append(corsOrigin).append("\r\n")
            append("Access-Control-Allow-Credentials: true\r\n")
            append("Vary: Origin\r\n")
        }
        append("Access-Control-Allow-Headers: Content-Type, Authorization, X-API-Key, X-MCP-Token, X-Auth-Token, Mcp-Session-Id, MCP-Protocol-Version, Last-Event-ID, Accept, Accept-Encoding, bypass-tunnel-reminder, X-Pinggy-No-Screen, User-Agent\r\n")
        append("Access-Control-Expose-Headers: Mcp-Session-Id, MCP-Protocol-Version, WWW-Authenticate\r\n\r\n")
        if (includeConnectedComment) {
            append(": connected\n\n")
        }
    }

    private fun resolveBaseUrl(headers: Map<String, String>): String {
        val config = AppStateRegistry.config.value
        val stats = AppStateRegistry.runtimeStats.value
        val fwdHost = headers["x-forwarded-host"]?.trim().orEmpty()
        val rawHost = headers["host"]?.trim().orEmpty()
        val hasProxyHeaders = headers.containsKey("x-forwarded-for") ||
            headers.containsKey("forwarded") ||
            headers.containsKey("x-real-ip") ||
            headers.containsKey("x-pinggy-no-screen")
        // If the client connected directly over ADB localhost or local Wi-Fi LAN without a proxy,
        // keep the local origin so OAuth/SSE callbacks stay on LAN/localhost.
        if (!hasProxyHeaders && fwdHost.isEmpty() && rawHost.isNotEmpty() && isLocalOrLanHost(rawHost)) {
            val proto = headers["x-forwarded-proto"]?.trim().orEmpty().ifBlank { "http" }
            return "$proto://$rawHost"
        }
        if (config.tunnelMode == TunnelMode.PERSISTENT_RELAY) {
            val activeRelay = stats.liveTunnelUrl.trim().trimEnd('/')
            if (activeRelay.startsWith("http")) return activeRelay
            val configuredRelay = config.normalizedPersistentRelayBase()
            if (configuredRelay.startsWith("http")) return configuredRelay
        }
        if (config.tunnelMode == TunnelMode.BUILT_IN_HTTPS && stats.liveTunnelUrl.startsWith("http")) {
            return stats.liveTunnelUrl.trimEnd('/')
        }
        val configured = config.customPublicUrl.trim().trimEnd('/')
        if (config.tunnelMode != TunnelMode.LOCAL_LAN && !config.isManagedOnDeviceTunnel() && configured.startsWith("http")) {
            return configured
        }
        val host = fwdHost.ifBlank { rawHost }
        val cfHttps = headers["cf-visitor"]?.contains("https", ignoreCase = true) == true
        val proto = headers["x-forwarded-proto"]?.trim()?.takeIf { it.isNotBlank() }
            ?: when {
                cfHttps -> "https"
                host.isNotBlank() && !isLocalOrLanHost(host) -> "https"
                else -> "http"
            }
        return if (host.isNotBlank()) "$proto://$host" else config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl)
    }

    private fun writeUnauthorizedInternal(
        output: OutputStream,
        baseUrl: String,
        keepAlive: Boolean,
        acceptGzip: Boolean,
        corsOrigin: String?
    ) {
        val currentAuthMode = AppStateRegistry.config.value.authMode
        val payload = JSONObject().apply {
            put("error", "unauthorized")
            put("message", "Server Auth Mode is ${currentAuthMode.label}. Provide a token or switch to No API Key (Direct) mode.")
            put("auth_mode", currentAuthMode.name)
            put(
                "hint",
                "To connect Claude without an API key, switch Auth Mode to 'No API Key (Direct)' in Remote MCP -> Connect."
            )
        }.toString()
        val wwwAuth = if (currentAuthMode == AuthMode.OAUTH_2_1) {
            """Bearer resource_metadata="$baseUrl/.well-known/oauth-protected-resource/mcp""""
        } else {
            """Bearer realm="android-remote-mcp""""
        }
        writeResponseInternal(
            output = output,
            status = 401,
            reason = "Unauthorized",
            contentType = "application/json",
            body = payload,
            extraHeaders = mapOf("WWW-Authenticate" to wwwAuth),
            keepAlive = keepAlive,
            acceptGzip = acceptGzip,
            corsOrigin = corsOrigin
        )
    }

    private fun writeResponseInternal(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
        keepAlive: Boolean = false,
        acceptGzip: Boolean = false,
        corsOrigin: String? = null,
        headOnly: Boolean = false
    ) {
        val rawBytes = if (body.isEmpty()) ByteArray(0) else body.toByteArray(Charsets.UTF_8)
        val useGzip = !headOnly && acceptGzip && rawBytes.size >= GZIP_MIN_BYTES
        val wireBytes = when {
            headOnly -> ByteArray(0)
            useGzip -> {
                val gzOut = ByteArrayOutputStream((rawBytes.size / 3).coerceAtLeast(256))
                GZIPOutputStream(gzOut).use { it.write(rawBytes) }
                gzOut.toByteArray()
            }
            else -> rawBytes
        }

        val varyParts = buildList {
            if (useGzip) add("Accept-Encoding")
            if (!corsOrigin.isNullOrBlank()) add("Origin")
        }

        val omitContentLength = status == 204 || status == 304 || status in 100..199
        val headersText = buildString(420) {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            if (contentType.isNotBlank() && !omitContentLength) {
                append("Content-Type: ").append(contentType).append("\r\n")
            }
            if (!omitContentLength) {
                append("Content-Length: ").append(wireBytes.size).append("\r\n")
            }
            if (useGzip && !omitContentLength) {
                append("Content-Encoding: gzip\r\n")
            }
            if (varyParts.isNotEmpty()) {
                append("Vary: ").append(varyParts.joinToString(", ")).append("\r\n")
            }
            if (!corsOrigin.isNullOrBlank()) {
                append("Access-Control-Allow-Origin: ").append(corsOrigin).append("\r\n")
                append("Access-Control-Allow-Credentials: true\r\n")
            }
            append("Access-Control-Allow-Headers: Content-Type, Authorization, X-API-Key, X-MCP-Token, X-Auth-Token, Mcp-Session-Id, MCP-Protocol-Version, Last-Event-ID, Accept, Accept-Encoding, bypass-tunnel-reminder, X-Pinggy-No-Screen, User-Agent\r\n")
            append("Access-Control-Expose-Headers: Mcp-Session-Id, MCP-Protocol-Version, WWW-Authenticate, X-MCP-Server-Ms\r\n")
            append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS, HEAD\r\n")
            append("Access-Control-Max-Age: 86400\r\n")
            extraHeaders.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
            if (keepAlive) {
                append("Connection: keep-alive\r\n")
                append("Keep-Alive: timeout=").append(KEEP_ALIVE_TIMEOUT_MS / 1000)
                    .append(", max=").append(KEEP_ALIVE_MAX_REQUESTS).append("\r\n\r\n")
            } else {
                append("Connection: close\r\n\r\n")
            }
        }
        val headerBytes = headersText.toByteArray(Charsets.UTF_8)
        // Ship headers + body in a single write syscall to eliminate TCP packet fragmentation
        val packet = ByteArray(headerBytes.size + wireBytes.size)
        System.arraycopy(headerBytes, 0, packet, 0, headerBytes.size)
        if (wireBytes.isNotEmpty()) {
            System.arraycopy(wireBytes, 0, packet, headerBytes.size, wireBytes.size)
        }
        output.write(packet)
        output.flush()
    }

    private fun readChunkedBody(input: BufferedInputStream, lineScratch: ByteArrayOutputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (out.size() < MAX_BODY_BYTES) {
            val sizeLine = readLineCrlf(input, lineScratch) ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize <= 0) {
                // Consume trailing CRLF / optional trailers
                readLineCrlf(input, lineScratch)
                break
            }
            val toRead = chunkSize.coerceAtMost(MAX_BODY_BYTES - out.size())
            val buf = ByteArray(toRead)
            var offset = 0
            while (offset < toRead) {
                val r = input.read(buf, offset, toRead - offset)
                if (r <= 0) break
                offset += r
            }
            out.write(buf, 0, offset)
            readLineCrlf(input, lineScratch) // consume CRLF after chunk
        }
        return out.toByteArray()
    }

    private fun readLineCrlf(input: BufferedInputStream, scratch: ByteArrayOutputStream): String? {
        scratch.reset()
        var prev = -1
        while (scratch.size() < MAX_HEADER_LINE_BYTES) {
            val b = input.read()
            if (b == -1) {
                return if (scratch.size() == 0) null else scratch.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = scratch.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            scratch.write(b)
            prev = b
        }
        return scratch.toString("UTF-8")
    }

    private fun parseQueryString(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
                    val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                    k to v
                }
            }
            .toMap()
    }

    private fun serveWebSocketPingSession(
        socket: Socket,
        input: BufferedInputStream,
        output: OutputStream,
        wsKey: String
    ) {
        val magic = "${wsKey}258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val acceptHash = MessageDigest.getInstance("SHA-1").digest(magic.toByteArray(Charsets.US_ASCII))
        val acceptKey = Base64.encodeToString(acceptHash, Base64.NO_WRAP)

        val handshake = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: ").append(acceptKey).append("\r\n\r\n")
        }
        output.write(handshake.toByteArray(Charsets.US_ASCII))
        output.flush()

        runCatching {
            socket.soTimeout = 0
            socket.tcpNoDelay = true
            socket.keepAlive = true
        }

        val initialHello = JSONObject().apply {
            put("type", "ready")
            put("serverTs", System.currentTimeMillis())
            put("protocol", "mcp-ws-ping-v1")
        }.toString().toByteArray(Charsets.UTF_8)
        writeWebSocketFrame(output, opcode = 0x1, payload = initialHello)

        while (!socket.isClosed) {
            val b0 = input.read()
            if (b0 < 0) break
            val b1 = input.read()
            if (b1 < 0) break

            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            var payloadLen = (b1 and 0x7F).toLong()

            if (payloadLen == 126L) {
                val hi = input.read()
                val lo = input.read()
                if (hi < 0 || lo < 0) break
                payloadLen = ((hi shl 8) or lo).toLong()
            } else if (payloadLen == 127L) {
                var len = 0L
                var eof = false
                for (i in 0 until 8) {
                    val b = input.read()
                    if (b < 0) {
                        eof = true
                        break
                    }
                    len = (len shl 8) or b.toLong()
                }
                if (eof) break
                payloadLen = len
            }

            if (payloadLen < 0 || payloadLen > 1024L * 1024L) break

            val maskKey = ByteArray(4)
            if (masked) {
                var readMask = 0
                while (readMask < 4) {
                    val r = input.read(maskKey, readMask, 4 - readMask)
                    if (r <= 0) break
                    readMask += r
                }
                if (readMask < 4) break
            }

            val sizeInt = payloadLen.toInt()
            val payload = ByteArray(sizeInt)
            var offset = 0
            while (offset < sizeInt) {
                val r = input.read(payload, offset, sizeInt - offset)
                if (r <= 0) break
                offset += r
            }
            if (offset < sizeInt) break

            if (masked) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                }
            }

            when (opcode) {
                0x8 -> { // Close
                    writeWebSocketFrame(output, opcode = 0x8, payload = ByteArray(0))
                    break
                }
                0x9 -> { // Ping -> Pong
                    writeWebSocketFrame(output, opcode = 0xA, payload = payload)
                }
                0x1 -> { // Text ping payload
                    val text = String(payload, Charsets.UTF_8).trim()
                    val serverNow = System.currentTimeMillis()
                    val parsedJson = runCatching { JSONObject(text) }.getOrNull()
                    val seq = when {
                        parsedJson != null -> parsedJson.optLong("seq", -1L)
                        text.startsWith("ping:", ignoreCase = true) ->
                            text.split(":").getOrNull(1)?.toLongOrNull() ?: -1L
                        else -> -1L
                    }
                    val clientTs = when {
                        parsedJson != null -> parsedJson.optLong("clientTs", 0L)
                        text.startsWith("ping:", ignoreCase = true) ->
                            text.split(":").getOrNull(2)?.toLongOrNull() ?: 0L
                        else -> 0L
                    }
                    val stats = AppStateRegistry.runtimeStats.value
                    val pongJson = JSONObject().apply {
                        put("type", "pong")
                        if (seq >= 0) put("seq", seq)
                        if (clientTs > 0) put("clientTs", clientTs)
                        put("serverTs", serverNow)
                        put("tunnelLive", stats.liveTunnelUrl.startsWith("http"))
                        put("activeConnections", stats.tunnelActiveConnections)
                    }.toString().toByteArray(Charsets.UTF_8)
                    writeWebSocketFrame(output, opcode = 0x1, payload = pongJson)
                }
                0xA -> Unit // Pong acknowledged
                else -> Unit
            }
        }
    }

    private fun writeWebSocketFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
        val len = payload.size
        val header = when {
            len <= 125 -> byteArrayOf(
                (0x80 or (opcode and 0x0F)).toByte(),
                len.toByte()
            )
            len <= 65535 -> byteArrayOf(
                (0x80 or (opcode and 0x0F)).toByte(),
                126.toByte(),
                ((len ushr 8) and 0xFF).toByte(),
                (len and 0xFF).toByte()
            )
            else -> byteArrayOf(
                (0x80 or (opcode and 0x0F)).toByte(),
                127.toByte(),
                0, 0, 0, 0,
                ((len ushr 24) and 0xFF).toByte(),
                ((len ushr 16) and 0xFF).toByte(),
                ((len ushr 8) and 0xFF).toByte(),
                (len and 0xFF).toByte()
            )
        }
        val frame = ByteArray(header.size + len)
        System.arraycopy(header, 0, frame, 0, header.size)
        if (len > 0) {
            System.arraycopy(payload, 0, frame, header.size, len)
        }
        synchronized(output) {
            output.write(frame)
            output.flush()
        }
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
