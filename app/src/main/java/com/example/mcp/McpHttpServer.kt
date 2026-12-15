package com.example.mcp

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppStateRegistry
import com.example.data.AuthMode
import com.example.data.AutonomousWorkflowRun
import com.example.data.OAuthScope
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
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
    private val onWorkflowProgress: ((AutonomousWorkflowRun) -> Unit)? = null
) {
    companion object {
        private const val TAG = "McpHttpServer"
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
    }

    private val lifecycleLock = Any()
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null
    @Volatile private var boundHost: String = ""
    @Volatile private var boundPort: Int = -1
    private val sseStreams = ConcurrentHashMap<String, OutputStream>()
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()

    fun isRunningOn(port: Int, bindAllInterfaces: Boolean): Boolean = synchronized(lifecycleLock) {
        val expectedHost = if (bindAllInterfaces) "0.0.0.0" else "127.0.0.1"
        val sock = serverSocket
        sock != null && !sock.isClosed && boundPort == port && boundHost == expectedHost
    }

    fun start(port: Int, bindAllInterfaces: Boolean): Result<BoundServerInfo> = synchronized(lifecycleLock) {
        stopLocked()
        val bindHost = if (bindAllInterfaces) "0.0.0.0" else "127.0.0.1"
        val safeRequestedPort = port.coerceIn(1024, 65535)
        val candidates = buildList {
            add(safeRequestedPort)
            for (offset in 1..25) {
                val next = safeRequestedPort + offset
                if (next <= 65535) add(next)
            }
            add(0) // OS-assigned free ephemeral port as guaranteed last-resort fallback
        }.distinct()

        var boundSocket: ServerSocket? = null
        var lastError: Exception? = null

        for (candidate in candidates) {
            val attempts = if (candidate == safeRequestedPort) 6 else 1
            for (attempt in 1..attempts) {
                var candidateSocket: ServerSocket? = null
                try {
                    candidateSocket = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(bindHost, candidate), 50)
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
        sseStreams.values.forEach { runCatching { it.close() } }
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
        socket.soTimeout = 30_000
        try {
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val requestLine = readLineCrlf(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val rawPath = rawTarget.substringBefore("?")
            val path = if (rawPath.length > 1) rawPath.trimEnd('/') else rawPath
            val queryParams = parseQueryString(rawTarget.substringAfter("?", ""))

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineCrlf(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
            val bodyBytes = if (isChunked) {
                readChunkedBody(input)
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
                    buf
                } else {
                    ByteArray(0)
                }
            }
            val body = bodyBytes.toString(Charsets.UTF_8)

            if (method == "OPTIONS") {
                writeResponse(output, 204, "No Content", "text/plain", "")
                return
            }

            val baseUrl = resolveBaseUrl(headers)

            when {
                path == "/" && method == "GET" -> {
                    val stats = AppStateRegistry.runtimeStats.value
                    val config = AppStateRegistry.config.value
                    val html = """
                        <!doctype html><html><head><meta charset="utf-8"><title>Remote MCP Server</title>
                        <style>body{font-family:system-ui,sans-serif;background:#0b1220;color:#e2e8f0;padding:32px;max-width:680px;margin:auto}
                        code{background:#172238;padding:3px 7px;border-radius:6px;color:#22d3ee}.card{background:#121b2e;border:1px solid #24324d;border-radius:14px;padding:20px;margin-top:16px}</style></head>
                        <body><h2>Android Remote Control MCP</h2>
                        <div class="card">
                        <p>Status: <strong style="color:#34d399">ONLINE</strong></p>
                        <p>Streamable HTTP: <code>$baseUrl/mcp</code></p>
                        <p>Legacy SSE: <code>$baseUrl/sse</code></p>
                        <p>Gemini Agent API: <code>POST $baseUrl/agent/run</code> | <code>GET $baseUrl/agent/workflows</code></p>
                        <p>Sandboxed VFS API: <code>GET $baseUrl/vfs/status</code> | <code>GET $baseUrl/vfs/tree</code> | <code>GET/POST/DELETE $baseUrl/vfs/file</code> | <code>POST $baseUrl/vfs/batch</code></p>
                        <p>Capabilities: <code>Sandboxed VFS</code> • <code>UI Automation</code> • <code>Sandboxed Shell</code> • <code>Gemini AI</code></p>
                        <p>Auth Mode: <code>${config.authMode.label}</code></p>
                        <p>Privacy Shield: <code>${if (config.privacy.enabled) "ACTIVE" else "OFF"}</code></p>
                        <p>Tools Ready: <code>${McpToolRegistry.allTools.size - config.disabledTools.size}</code> | Total Calls: <code>${stats.totalRequests}</code></p>
                        </div></body></html>
                    """.trimIndent()
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", html)
                }

                path == "/health" && method == "GET" -> {
                    val config = AppStateRegistry.config.value
                    val activeWf = AutonomousWorkflowEngine.listWorkflows().count {
                        it.status == WorkflowRunStatus.QUEUED || it.status == WorkflowRunStatus.RUNNING
                    }
                    val vfsState = AppStateRegistry.vfsState.value
                    val aiBackend = AutonomousWorkflowEngine.resolveBackend(appContext)
                    val payload = JSONObject().apply {
                        put("status", "ok")
                        put("server", McpJsonRpcHandler.SERVER_NAME)
                        put("version", McpJsonRpcHandler.SERVER_VERSION)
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
                    }
                    writeResponse(output, 200, "OK", "application/json", payload.toString())
                }

                (path == "/.well-known/oauth-protected-resource" ||
                    path.startsWith("/.well-known/oauth-protected-resource/")) && method == "GET" -> {
                    val policy = AppStateRegistry.config.value.oauthSecurity
                    val scopesArr = JSONArray().apply {
                        policy.defaultScopes.forEach { put(it.id) }
                    }
                    val resourceSuffix = path.removePrefix("/.well-known/oauth-protected-resource")
                    val resourceUrl = if (resourceSuffix.isNotBlank()) "$baseUrl$resourceSuffix" else "$baseUrl/mcp"
                    val payload = JSONObject().apply {
                        put("resource", resourceUrl)
                        put("authorization_servers", JSONArray().put(baseUrl))
                        put("bearer_methods_supported", JSONArray().put("header").put("query"))
                        put("scopes_supported", scopesArr)
                    }
                    writeResponse(output, 200, "OK", "application/json", payload.toString())
                }

                (path == "/.well-known/oauth-authorization-server" ||
                    path == "/.well-known/openid-configuration" ||
                    path == "/.well-known/oauth-authorization-server/mcp") && method == "GET" -> {
                    val policy = AppStateRegistry.config.value.oauthSecurity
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
                    writeResponse(output, 200, "OK", "application/json", payload.toString())
                }

                path == "/oauth/register" && method == "POST" -> {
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

                path == "/mcp" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val rpcResponse = rpcHandler.handleMessage(body, auth.clientLabel, auth.grantedScopes)
                    if (rpcResponse == null) {
                        writeResponse(output, 202, "Accepted", "application/json", "")
                    } else {
                        val sessionId = headers["mcp-session-id"] ?: UUID.randomUUID().toString()
                        writeResponse(
                            output = output,
                            status = 200,
                            reason = "OK",
                            contentType = "application/json",
                            body = rpcResponse,
                            extraHeaders = mapOf("Mcp-Session-Id" to sessionId)
                        )
                    }
                }

                path == "/mcp" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val sessionId = headers["mcp-session-id"] ?: UUID.randomUUID().toString()
                    val accept = headers["accept"].orEmpty()
                    if (accept.contains("text/event-stream", ignoreCase = true)) {
                        socket.soTimeout = 0
                        val headerStr = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: text/event-stream\r\n")
                            append("Cache-Control: no-cache\r\n")
                            append("Connection: keep-alive\r\n")
                            append("Mcp-Session-Id: $sessionId\r\n")
                            append("Access-Control-Allow-Origin: *\r\n\r\n")
                        }
                        output.write(headerStr.toByteArray(Charsets.UTF_8))
                        output.write(": connected\n\n".toByteArray(Charsets.UTF_8))
                        output.flush()
                        sseStreams[sessionId] = output
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                        try {
                            while (!socket.isClosed) {
                                delay(20_000L)
                                output.write(": keepalive\n\n".toByteArray(Charsets.UTF_8))
                                output.flush()
                            }
                        } catch (_: Exception) {
                            // Client disconnected
                        } finally {
                            sseStreams.remove(sessionId)
                            AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                        }
                    } else {
                        val info = JSONObject().apply {
                            put("status", "ok")
                            put("transport", "streamable-http")
                            put("endpoint", "$baseUrl/mcp")
                            put("session_id", sessionId)
                        }
                        writeResponse(
                            output = output,
                            status = 200,
                            reason = "OK",
                            contentType = "application/json",
                            body = info.toString(),
                            extraHeaders = mapOf("Mcp-Session-Id" to sessionId)
                        )
                    }
                }

                path == "/mcp" && method == "DELETE" -> {
                    val sessionId = headers["mcp-session-id"].orEmpty()
                    if (sessionId.isNotEmpty()) {
                        sseStreams.remove(sessionId)?.let { runCatching { it.close() } }
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                    }
                    writeResponse(output, 204, "No Content", "text/plain", "")
                }

                path == "/sse" && method == "GET" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val sessionId = UUID.randomUUID().toString()
                    socket.soTimeout = 0
                    val headerStr = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/event-stream; charset=utf-8\r\n")
                        append("Cache-Control: no-cache, no-transform\r\n")
                        append("Connection: keep-alive\r\n")
                        append("X-Accel-Buffering: no\r\n")
                        append("Access-Control-Allow-Origin: *\r\n")
                        append("Access-Control-Allow-Headers: Content-Type, Authorization, X-API-Key, X-MCP-Token, X-Auth-Token, Mcp-Session-Id, MCP-Protocol-Version, Accept, bypass-tunnel-reminder, User-Agent\r\n")
                        append("Access-Control-Expose-Headers: Mcp-Session-Id\r\n\r\n")
                    }
                    output.write(headerStr.toByteArray(Charsets.UTF_8))

                    // Claude Desktop & standard SSE clients require the absolute URL endpoint.
                    // Preserve token if provided in query so subsequent POST /messages calls do not fail auth.
                    val tokenParam = queryParams["token"] ?: queryParams["access_token"] ?: queryParams["api_key"]
                    val tokenSuffix = if (!tokenParam.isNullOrBlank()) "&token=$tokenParam" else ""
                    val endpointUrl = "$baseUrl/messages?sessionId=$sessionId$tokenSuffix"

                    output.write("event: endpoint\r\ndata: $endpointUrl\r\n\r\n".toByteArray(Charsets.UTF_8))
                    output.flush()
                    sseStreams[sessionId] = output
                    AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }

                    try {
                        while (!socket.isClosed) {
                            delay(15_000L)
                            output.write(": keepalive\r\n\r\n".toByteArray(Charsets.UTF_8))
                            output.flush()
                        }
                    } catch (_: Exception) {
                        // Client disconnected
                    } finally {
                        sseStreams.remove(sessionId)
                        AppStateRegistry.updateRuntimeStats { it.copy(activeSseClients = sseStreams.size) }
                    }
                }

                path == "/messages" && method == "POST" -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val sessionId = queryParams["sessionId"].orEmpty()
                    val rpcResponse = rpcHandler.handleMessage(body, "${auth.clientLabel} (SSE)", auth.grantedScopes)
                    if (rpcResponse != null) {
                        sseStreams[sessionId]?.let { stream ->
                            runCatching {
                                synchronized(stream) {
                                    // SSE specification requires each line of data to be prefixed with 'data: '
                                    val formattedData = rpcResponse.lines().joinToString("\r\n") { "data: $it" }
                                    stream.write("event: message\r\n$formattedData\r\n\r\n".toByteArray(Charsets.UTF_8))
                                    stream.flush()
                                }
                            }
                        }
                    }
                    writeResponse(output, 202, "Accepted", "application/json", rpcResponse ?: "{}")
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
                    val fm = WorkspaceFileManager(appContext)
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
                    val fm = WorkspaceFileManager(appContext)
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
                    val fm = WorkspaceFileManager(appContext)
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
                    val fm = WorkspaceFileManager(appContext)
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
                    val fm = WorkspaceFileManager(appContext)
                    val res = fm.vfsBatchWrite(req, "${auth.clientLabel} (/vfs/batch)")
                    writeResponse(output, if (res.success) 200 else 400, if (res.success) "OK" else "Bad Request", "application/json", if (res.success) res.text else JSONObject().put("error", res.text).toString())
                }

                path == "/vfs/snapshots" && (method == "GET" || method == "POST") -> {
                    val auth = authorizeRequest(headers, queryParams)
                    if (auth == null) {
                        writeUnauthorized(output, baseUrl)
                        return
                    }
                    val fm = WorkspaceFileManager(appContext)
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
        } catch (e: Exception) {
            Log.d(TAG, "Connection closed: ${e.localizedMessage}")
        } finally {
            activeClientSockets.remove(socket)
            runCatching { socket.close() }
        }
    }

    private data class RequestAuthContext(
        val clientLabel: String,
        val grantedScopes: Set<OAuthScope>?
    )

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

    private fun resolveBaseUrl(headers: Map<String, String>): String {
        val config = AppStateRegistry.config.value
        val stats = AppStateRegistry.runtimeStats.value
        if (config.tunnelMode == TunnelMode.BUILT_IN_HTTPS && stats.liveTunnelUrl.startsWith("http")) {
            return stats.liveTunnelUrl.trimEnd('/')
        }
        val configured = config.customPublicUrl.trim().trimEnd('/')
        if (config.tunnelMode != TunnelMode.LOCAL_LAN && config.tunnelMode != TunnelMode.BUILT_IN_HTTPS && configured.startsWith("http")) {
            return configured
        }
        val proto = headers["x-forwarded-proto"] ?: "http"
        val host = headers["x-forwarded-host"] ?: headers["host"]
        return if (!host.isNullOrBlank()) "$proto://$host" else config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl)
    }

    private fun writeUnauthorized(output: OutputStream, baseUrl: String) {
        val authMode = AppStateRegistry.config.value.authMode.name
        val payload = JSONObject().apply {
            put("error", "unauthorized")
            put("message", "Provide a valid OAuth 2.1 or Bearer token.")
            put("auth_mode", authMode)
            put(
                "hint",
                "Send 'Authorization: Bearer <token>' or 'X-API-Key: <token>', append '?token=<token>' to the /mcp URL, complete OAuth 2.1 discovery, or switch Auth Mode to Open in Remote MCP."
            )
        }.toString()
        writeResponse(
            output = output,
            status = 401,
            reason = "Unauthorized",
            contentType = "application/json",
            body = payload,
            extraHeaders = mapOf(
                "WWW-Authenticate" to """Bearer resource_metadata="$baseUrl/.well-known/oauth-protected-resource/mcp""""
            )
        )
    }

    private fun writeResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headersText = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Authorization, X-API-Key, X-MCP-Token, X-Auth-Token, Mcp-Session-Id, MCP-Protocol-Version, Accept, bypass-tunnel-reminder, User-Agent\r\n")
            append("Access-Control-Expose-Headers: Mcp-Session-Id, WWW-Authenticate\r\n")
            append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS, HEAD\r\n")
            append("Access-Control-Max-Age: 86400\r\n")
            extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
            append("Connection: close\r\n\r\n")
        }
        output.write(headersText.toByteArray(Charsets.UTF_8))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun readChunkedBody(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (out.size() < MAX_BODY_BYTES) {
            val sizeLine = readLineCrlf(input) ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize <= 0) {
                // Consume trailing CRLF / optional trailers
                readLineCrlf(input)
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
            readLineCrlf(input) // consume CRLF after chunk
        }
        return out.toByteArray()
    }

    private fun readLineCrlf(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            out.write(b)
            prev = b
        }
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

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
