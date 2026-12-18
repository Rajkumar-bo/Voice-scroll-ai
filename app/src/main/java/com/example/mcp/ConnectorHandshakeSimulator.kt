package com.example.mcp

import android.util.Base64
import com.example.data.AuthMode
import com.example.data.OAuthClientType
import com.example.data.OAuthScope
import com.example.data.ServerConfig
import com.example.security.OAuthManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class ConnectorClientProfile(
    val id: String,
    val displayName: String,
    val requiresPublicHttps: Boolean,
    val strictGeminiSchema: Boolean,
    val defaultUserAgent: String,
    val redirectUri: String,
    val subtitle: String
) {
    GEMINI_CUSTOM(
        id = "gemini_custom",
        displayName = "Gemini Custom",
        requiresPublicHttps = true,
        strictGeminiSchema = true,
        defaultUserAgent = "Gemini-MCP-Connector/1.0",
        redirectUri = "https://gemini.google.com/oauth/callback",
        subtitle = "Requires public HTTPS, rejects *.loca.lt splash walls, enforces strict JSON Schema (no additionalProperties/\$schema) & id:null notifications"
    ),
    CLAUDE_WEB(
        id = "claude_web",
        displayName = "Claude.ai / Mobile",
        requiresPublicHttps = true,
        strictGeminiSchema = false,
        defaultUserAgent = "Claude-User/1.0",
        redirectUri = "https://claude.ai/api/mcp/auth_callback",
        subtitle = "Requires public HTTPS /mcp, checks RFC 9728 OAuth bypass in No-Key mode & HTTP 202 notifications"
    ),
    CHATGPT_CONNECTOR(
        id = "chatgpt_connector",
        displayName = "ChatGPT Connector",
        requiresPublicHttps = true,
        strictGeminiSchema = false,
        defaultUserAgent = "OpenAI-MCP-Connector/1.0",
        redirectUri = "https://chatgpt.com/connector_platform_oauth_redirect",
        subtitle = "Requires public HTTPS Streamable HTTP & OAuth 2.1 PKCE S256 or No-Auth compatibility"
    ),
    CURSOR_IDE(
        id = "cursor_ide",
        displayName = "Cursor / Windsurf",
        requiresPublicHttps = false,
        strictGeminiSchema = false,
        defaultUserAgent = "Cursor-MCP/1.0",
        redirectUri = "http://localhost:8080/callback",
        subtitle = "Accepts localhost/LAN HTTP or HTTPS with Streamable HTTP and SSE fallback"
    ),
    CLAUDE_DESKTOP(
        id = "claude_desktop",
        displayName = "Claude Desktop",
        requiresPublicHttps = false,
        strictGeminiSchema = false,
        defaultUserAgent = "mcp-remote/0.1.0",
        redirectUri = "http://127.0.0.1:8080/callback",
        subtitle = "Supports localhost ADB bridge, LAN HTTP, or HTTPS via mcp-remote"
    )
}

enum class DiagnosticPhase(val title: String) {
    URL_PARSING("1. URL Parsing & Transport"),
    OAUTH_EXCHANGE("2. OAuth 2.1 Discovery & Token Exchange"),
    JSON_RPC_WIRE("3. MCP JSON-RPC 2.0 Wire Format")
}

enum class CheckSeverity(val badge: String) {
    PASS("PASS"),
    WARN("WARN"),
    FAIL("FAIL"),
    SKIPPED("SKIP")
}

data class ParsedUrlSnapshot(
    val rawUrl: String,
    val validSyntax: Boolean,
    val scheme: String = "",
    val host: String = "",
    val port: Int = -1,
    val path: String = "",
    val queryParamKeys: List<String> = emptyList(),
    val hasQueryToken: Boolean = false,
    val tokenParamName: String? = null,
    val isLocalOrLan: Boolean = false,
    val isTemporaryTunnel: Boolean = false,
    val errorDetail: String? = null
)

data class DiagnosticStepResult(
    val id: String,
    val phase: DiagnosticPhase,
    val title: String,
    val severity: CheckSeverity,
    val durationMs: Long,
    val summary: String,
    val requestTrace: String = "",
    val responseTrace: String = "",
    val remediationHint: String? = null
)

data class ConnectorSimulationReport(
    val id: String = UUID.randomUUID().toString(),
    val startedAtMs: Long = System.currentTimeMillis(),
    val totalDurationMs: Long = 0L,
    val profile: ConnectorClientProfile,
    val targetUrl: String,
    val parsedUrl: ParsedUrlSnapshot,
    val serverAuthMode: AuthMode,
    val serverRunning: Boolean,
    val serverPort: Int,
    val toolCount: Int = 0,
    val protocolVersion: String = "",
    val steps: List<DiagnosticStepResult> = emptyList()
) {
    val passCount: Int get() = steps.count { it.severity == CheckSeverity.PASS }
    val warnCount: Int get() = steps.count { it.severity == CheckSeverity.WARN }
    val failCount: Int get() = steps.count { it.severity == CheckSeverity.FAIL }

    val overallSeverity: CheckSeverity
        get() = when {
            failCount > 0 -> CheckSeverity.FAIL
            warnCount > 0 -> CheckSeverity.WARN
            else -> CheckSeverity.PASS
        }

    fun toCopyableReport(): String = buildString {
        appendLine("=== External AI Connector Handshake Diagnostics ===")
        appendLine("Profile: ${profile.displayName} (${profile.id})")
        appendLine("Target URL: $targetUrl")
        appendLine("Server: ${if (serverRunning) "RUNNING on :$serverPort" else "STOPPED"} | AuthMode: ${serverAuthMode.label}")
        appendLine("Result: ${overallSeverity.badge} ($passCount pass, $warnCount warn, $failCount fail) in ${totalDurationMs}ms")
        if (protocolVersion.isNotBlank()) appendLine("MCP Protocol: $protocolVersion | Tools: $toolCount")
        appendLine()
        DiagnosticPhase.entries.forEach { phase ->
            val phaseSteps = steps.filter { it.phase == phase }
            if (phaseSteps.isNotEmpty()) {
                appendLine("[${phase.title}]")
                phaseSteps.forEach { s ->
                    appendLine("- [${s.severity.badge}] ${s.title} (${s.durationMs}ms): ${s.summary}")
                    if (!s.remediationHint.isNullOrBlank()) {
                        appendLine("  Fix: ${s.remediationHint}")
                    }
                }
                appendLine()
            }
        }
    }
}

/**
 * Simulates real external AI connector handshakes end-to-end:
 * 1) Strict URI parsing, cloud HTTPS policy, query-token extraction, and live public proxy probing
 *    without Bypass-Tunnel-Reminder (catching *.loca.lt interstitial walls).
 * 2) RFC 9728 / RFC 8414 OAuth discovery + ephemeral sandboxed PKCE S256 authorization code exchange,
 *    refresh token rotation, MCP Bearer usage, and RFC 7009 revocation against the live server.
 * 3) Complete MCP Streamable HTTP JSON-RPC 2.0 wire verification (initialize, notifications/initialized
 *    with id:null, tools/list + Gemini schema validation, resources/list, prompts/list, tools/call,
 *    and -32601 JSON-RPC error formatting).
 */
object ConnectorHandshakeSimulator {

    private val secureRandom = SecureRandom()
    private val toolNameRegex = Regex("^[a-zA-Z0-9_-]{1,64}$")
    private val privateHostRegex = Regex(
        "^(localhost|127\\..+|10\\..+|192\\.168\\..+|172\\.(1[6-9]|2\\d|3[0-1])\\..+|\\[::1\\]|::1|.+\\.local)$",
        RegexOption.IGNORE_CASE
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    fun parseUrl(rawInput: String): ParsedUrlSnapshot {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParsedUrlSnapshot(
                rawUrl = rawInput,
                validSyntax = false,
                errorDetail = "URL is empty"
            )
        }
        if (trimmed.any { it.isWhitespace() }) {
            return ParsedUrlSnapshot(
                rawUrl = trimmed,
                validSyntax = false,
                errorDetail = "URL contains whitespace characters"
            )
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return ParsedUrlSnapshot(
                rawUrl = trimmed,
                validSyntax = false,
                errorDetail = "Malformed RFC 3986 URI"
            )
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (scheme !in setOf("http", "https")) {
            return ParsedUrlSnapshot(
                rawUrl = trimmed,
                validSyntax = false,
                scheme = scheme,
                host = host,
                errorDetail = "Scheme must be https:// or http:// (got '${scheme.ifBlank { "none" }}')"
            )
        }
        if (host.isBlank()) {
            return ParsedUrlSnapshot(
                rawUrl = trimmed,
                validSyntax = false,
                scheme = scheme,
                errorDetail = "Missing hostname / authority"
            )
        }
        val effectivePort = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
        val path = uri.rawPath.orEmpty().ifBlank { "/" }
        val queryPairs = parseQueryMap(uri.rawQuery.orEmpty())
        val tokenKey = listOf("token", "access_token", "api_key", "key")
            .firstOrNull { !queryPairs[it].isNullOrBlank() }
        val isLocal = privateHostRegex.matches(host)
        val isTemp = host.endsWith(".loca.lt") || host.endsWith(".trycloudflare.com")
        return ParsedUrlSnapshot(
            rawUrl = trimmed,
            validSyntax = true,
            scheme = scheme,
            host = host,
            port = effectivePort,
            path = path,
            queryParamKeys = queryPairs.keys.toList(),
            hasQueryToken = tokenKey != null,
            tokenParamName = tokenKey,
            isLocalOrLan = isLocal,
            isTemporaryTunnel = isTemp
        )
    }

    suspend fun runSimulation(
        targetUrl: String,
        profile: ConnectorClientProfile,
        config: ServerConfig,
        serverRunning: Boolean,
        actualBoundPort: Int
    ): ConnectorSimulationReport = withContext(Dispatchers.IO) {
        val overallStart = System.currentTimeMillis()
        val parsed = parseUrl(targetUrl)
        val steps = mutableListOf<DiagnosticStepResult>()
        val activePort = if (actualBoundPort > 0) actualBoundPort else config.port
        val localBaseUrl = "http://127.0.0.1:$activePort"

        // ============================================================
        // PHASE 1: URL PARSING & TRANSPORT VERIFICATION
        // ============================================================
        steps += verifyUrlSyntax(parsed)
        steps += verifyUrlTransportPolicy(parsed, profile)
        steps += verifyEndpointRoutingAndAuthQuery(parsed, config)
        steps += probePublicOrTargetEndpoint(parsed, profile, config)

        // ============================================================
        // PHASE 2: OAUTH 2.1 DISCOVERY & PKCE TOKEN EXCHANGE
        // ============================================================
        if (!serverRunning) {
            steps += DiagnosticStepResult(
                id = "oauth_server_stopped",
                phase = DiagnosticPhase.OAUTH_EXCHANGE,
                title = "OAuth Discovery & PKCE Simulation",
                severity = CheckSeverity.FAIL,
                durationMs = 0L,
                summary = "Local MCP HTTP server is stopped — start the server to verify OAuth discovery & token exchange.",
                remediationHint = "Tap 'Start Server & Run Simulation' below."
            )
            steps += DiagnosticStepResult(
                id = "rpc_server_stopped",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "JSON-RPC 2.0 Wire Handshake",
                severity = CheckSeverity.FAIL,
                durationMs = 0L,
                summary = "Local MCP HTTP server is stopped — cannot verify JSON-RPC 2.0 responses.",
                remediationHint = "Tap 'Start Server & Run Simulation' below."
            )
            return@withContext ConnectorSimulationReport(
                startedAtMs = overallStart,
                totalDurationMs = (System.currentTimeMillis() - overallStart).coerceAtLeast(1L),
                profile = profile,
                targetUrl = targetUrl,
                parsedUrl = parsed,
                serverAuthMode = config.authMode,
                serverRunning = false,
                serverPort = activePort,
                steps = steps
            )
        }

        steps += verifyOAuthDiscovery(localBaseUrl, config)
        steps += simulateOAuthPkceTokenExchange(localBaseUrl, profile, config)
        steps += verifyAuthEnforcementOnMcp(localBaseUrl, config)

        // ============================================================
        // PHASE 3: MCP JSON-RPC 2.0 HANDSHAKE & SCHEMA VALIDATION
        // ============================================================
        val (initStep, sessionId, negotiatedProto) = verifyRpcInitialize(localBaseUrl, profile, config)
        steps += initStep
        steps += verifyRpcNotificationIdNull(localBaseUrl, sessionId, config)
        val (toolsStep, discoveredTools) = verifyRpcToolsListAndSchemas(localBaseUrl, sessionId, profile, config)
        steps += toolsStep
        steps += verifyRpcResourcesAndPrompts(localBaseUrl, sessionId, config)
        steps += verifyRpcToolCallAndErrorFormat(localBaseUrl, sessionId, config)

        ConnectorSimulationReport(
            startedAtMs = overallStart,
            totalDurationMs = (System.currentTimeMillis() - overallStart).coerceAtLeast(1L),
            profile = profile,
            targetUrl = targetUrl,
            parsedUrl = parsed,
            serverAuthMode = config.authMode,
            serverRunning = true,
            serverPort = activePort,
            toolCount = discoveredTools,
            protocolVersion = negotiatedProto,
            steps = steps
        )
    }

    private fun verifyUrlSyntax(parsed: ParsedUrlSnapshot): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        return if (parsed.validSyntax) {
            DiagnosticStepResult(
                id = "url_syntax",
                phase = DiagnosticPhase.URL_PARSING,
                title = "URI Syntax & Authority Parsing",
                severity = CheckSeverity.PASS,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Valid ${parsed.scheme.uppercase()} URI -> host=${parsed.host}, port=${parsed.port}, path=${parsed.path}",
                requestTrace = "Input URL:\n${parsed.rawUrl}",
                responseTrace = JSONObject().apply {
                    put("scheme", parsed.scheme)
                    put("host", parsed.host)
                    put("port", parsed.port)
                    put("path", parsed.path)
                    put("query_keys", JSONArray(parsed.queryParamKeys))
                }.toString(2)
            )
        } else {
            DiagnosticStepResult(
                id = "url_syntax",
                phase = DiagnosticPhase.URL_PARSING,
                title = "URI Syntax & Authority Parsing",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = parsed.errorDetail ?: "Invalid URL format",
                requestTrace = "Input URL:\n${parsed.rawUrl}",
                remediationHint = "Paste the canonical Universal Single MCP URL ending in /mcp."
            )
        }
    }

    private fun verifyUrlTransportPolicy(
        parsed: ParsedUrlSnapshot,
        profile: ConnectorClientProfile
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        if (!parsed.validSyntax) {
            return DiagnosticStepResult(
                id = "url_transport",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Cloud TLS & Tunnel Policy",
                severity = CheckSeverity.SKIPPED,
                durationMs = 0L,
                summary = "Skipped because URI syntax is invalid."
            )
        }
        return when {
            profile.requiresPublicHttps && parsed.scheme != "https" -> DiagnosticStepResult(
                id = "url_transport",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Cloud TLS & Tunnel Policy",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "${profile.displayName} rejects http:// URLs (${parsed.host}). Public https:// is required.",
                remediationHint = "Enable Permanent Cloud Relay, Cloudflare Named Tunnel, ngrok, or Tailscale Funnel to obtain an https://.../mcp URL."
            )
            profile.requiresPublicHttps && parsed.isLocalOrLan -> DiagnosticStepResult(
                id = "url_transport",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Cloud TLS & Tunnel Policy",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Cloud servers (${profile.displayName}) cannot reach private/LAN host '${parsed.host}'.",
                remediationHint = "Use a public HTTPS tunnel/relay instead of a local LAN IP."
            )
            profile.requiresPublicHttps && parsed.host.endsWith(".loca.lt") -> DiagnosticStepResult(
                id = "url_transport",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Cloud TLS & Tunnel Policy",
                severity = CheckSeverity.WARN,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Temporary *.loca.lt domain detected — LocalTunnel blocks cloud connectors without Bypass-Tunnel-Reminder.",
                remediationHint = "Switch to Permanent Cloud Relay (free Cloudflare Worker), Cloudflare Named Tunnel, ngrok, or Tailscale Funnel so ${profile.displayName} connects on first paste."
            )
            else -> DiagnosticStepResult(
                id = "url_transport",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Cloud TLS & Tunnel Policy",
                severity = CheckSeverity.PASS,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Transport policy compatible with ${profile.displayName} (${parsed.scheme}://${parsed.host})."
            )
        }
    }

    private fun verifyEndpointRoutingAndAuthQuery(
        parsed: ParsedUrlSnapshot,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        if (!parsed.validSyntax) {
            return DiagnosticStepResult(
                id = "url_routing",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Endpoint Path & Query Auth",
                severity = CheckSeverity.SKIPPED,
                durationMs = 0L,
                summary = "Skipped due to invalid URL."
            )
        }
        val cleanPath = if (parsed.path.length > 1) parsed.path.trimEnd('/') else parsed.path
        val recognizedPath = cleanPath in setOf("/mcp", "/sse", "/")
        return when {
            !recognizedPath -> DiagnosticStepResult(
                id = "url_routing",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Endpoint Path & Query Auth",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Path '${parsed.path}' is not an MCP endpoint (McpHttpServer serves /mcp, /sse, and /).",
                remediationHint = "Update the path to /mcp."
            )
            config.authMode == AuthMode.BEARER_TOKEN && !parsed.hasQueryToken -> DiagnosticStepResult(
                id = "url_routing",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Endpoint Path & Query Auth",
                severity = CheckSeverity.WARN,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Path '$cleanPath' OK, but Auth Mode is Bearer Token and URL omits ?token=...",
                remediationHint = "Include ?token=<bearer> in the single URL or switch Auth Mode to No API Key (Direct)."
            )
            config.authMode == AuthMode.OAUTH_2_1 && parsed.hasQueryToken -> DiagnosticStepResult(
                id = "url_routing",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Endpoint Path & Query Auth",
                severity = CheckSeverity.PASS,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Path '$cleanPath' OK • Embedded '${parsed.tokenParamName}' parameter recognized alongside OAuth 2.1."
            )
            else -> DiagnosticStepResult(
                id = "url_routing",
                phase = DiagnosticPhase.URL_PARSING,
                title = "Endpoint Path & Query Auth",
                severity = CheckSeverity.PASS,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Canonical path '$cleanPath' verified • AuthMode=${config.authMode.label}${if (parsed.hasQueryToken) " (query '${parsed.tokenParamName}' present)" else ""}."
            )
        }
    }

    private fun probePublicOrTargetEndpoint(
        parsed: ParsedUrlSnapshot,
        profile: ConnectorClientProfile,
        config: ServerConfig
    ): DiagnosticStepResult {
        if (!parsed.validSyntax) {
            return DiagnosticStepResult(
                id = "url_probe",
                phase = DiagnosticPhase.URL_PARSING,
                title = "External Connector Reachability Probe",
                severity = CheckSeverity.SKIPPED,
                durationMs = 0L,
                summary = "Skipped due to invalid URL."
            )
        }
        val t0 = System.currentTimeMillis()
        val initBody = buildInitializePayload(profile).toString()
        val reqBuilder = Request.Builder()
            .url(parsed.rawUrl)
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "application/json, text/event-stream")
            .addHeader("User-Agent", profile.defaultUserAgent)
            .post(initBody.toRequestBody("application/json".toMediaType()))
        if (config.authMode == AuthMode.BEARER_TOKEN && !parsed.hasQueryToken) {
            reqBuilder.addHeader("Authorization", "Bearer ${config.bearerToken}")
        }
        val request = reqBuilder.build()

        return runCatching {
            httpClient.newCall(request).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                val contentType = resp.header("Content-Type").orEmpty()
                val isLocaLtWall = resp.code == 401 || resp.code == 511 ||
                    body.contains("Reminder", ignoreCase = true) ||
                    body.contains("Tunnel Password", ignoreCase = true) ||
                    body.contains("localtunnel", ignoreCase = true) ||
                    contentType.contains("text/html", ignoreCase = true)

                val reqTrace = "POST ${parsed.rawUrl}\nUser-Agent: ${profile.defaultUserAgent}\nAccept: application/json, text/event-stream\n\n$initBody"
                val respTrace = "HTTP ${resp.code} ${resp.message}\nContent-Type: $contentType\nMcp-Session-Id: ${resp.header("Mcp-Session-Id").orEmpty()}\n\n${body.take(800)}"

                when {
                    resp.isSuccessful && body.contains("\"serverInfo\"") -> DiagnosticStepResult(
                        id = "url_probe",
                        phase = DiagnosticPhase.URL_PARSING,
                        title = "External Connector Reachability Probe",
                        severity = CheckSeverity.PASS,
                        durationMs = elapsed,
                        summary = "Target answered HTTP ${resp.code} with valid MCP initialize JSON in ${elapsed}ms.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace
                    )
                    parsed.host.endsWith(".loca.lt") && isLocaLtWall -> DiagnosticStepResult(
                        id = "url_probe",
                        phase = DiagnosticPhase.URL_PARSING,
                        title = "External Connector Reachability Probe",
                        severity = CheckSeverity.FAIL,
                        durationMs = elapsed,
                        summary = "Blocked by *.loca.lt HTML splash wall (HTTP ${resp.code}) — exact cause of 'We had trouble connecting to this server'.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace,
                        remediationHint = "Switch Tunnel Mode to Permanent Cloud Relay, Cloudflare Named Tunnel, ngrok, or Tailscale Funnel."
                    )
                    resp.code == 401 && config.authMode != AuthMode.OPEN_LAN -> DiagnosticStepResult(
                        id = "url_probe",
                        phase = DiagnosticPhase.URL_PARSING,
                        title = "External Connector Reachability Probe",
                        severity = CheckSeverity.WARN,
                        durationMs = elapsed,
                        summary = "Target reachable (HTTP 401 Unauthorized) because Auth Mode is ${config.authMode.label}.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace,
                        remediationHint = "Switch Auth Mode to No API Key (Direct) for 1-paste connectors or complete OAuth 2.1."
                    )
                    else -> DiagnosticStepResult(
                        id = "url_probe",
                        phase = DiagnosticPhase.URL_PARSING,
                        title = "External Connector Reachability Probe",
                        severity = CheckSeverity.FAIL,
                        durationMs = elapsed,
                        summary = "Unexpected HTTP ${resp.code} (${contentType.ifBlank { "no content-type" }}) from target URL.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace,
                        remediationHint = "Verify tunnel is connected and pointing to port ${config.port}."
                    )
                }
            }
        }.getOrElse { err ->
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            DiagnosticStepResult(
                id = "url_probe",
                phase = DiagnosticPhase.URL_PARSING,
                title = "External Connector Reachability Probe",
                severity = if (parsed.isLocalOrLan) CheckSeverity.FAIL else CheckSeverity.WARN,
                durationMs = elapsed,
                summary = "Target URL unreachable (${err.javaClass.simpleName}: ${err.localizedMessage ?: "connection failed"}).",
                requestTrace = "POST ${parsed.rawUrl}",
                remediationHint = "Start the MCP server and HTTPS tunnel/relay before pasting into ${profile.displayName}."
            )
        }
    }

    private fun verifyOAuthDiscovery(
        localBaseUrl: String,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        val prmUrl = "$localBaseUrl/.well-known/oauth-protected-resource/mcp"
        val asUrl = "$localBaseUrl/.well-known/oauth-authorization-server"
        return runCatching {
            val prmReq = Request.Builder().url(prmUrl).get().build()
            val asReq = Request.Builder().url(asUrl).get().build()
            val (prmCode, prmBody) = httpClient.newCall(prmReq).execute().use { it.code to it.body?.string().orEmpty() }
            val (asCode, asBody) = httpClient.newCall(asReq).execute().use { it.code to it.body?.string().orEmpty() }
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)

            val reqTrace = "GET $prmUrl\nGET $asUrl"
            val respTrace = "PRM HTTP $prmCode:\n$prmBody\n\nAS Metadata HTTP $asCode:\n$asBody"

            if (config.authMode != AuthMode.OAUTH_2_1) {
                if (prmCode == 404 && asCode == 404) {
                    DiagnosticStepResult(
                        id = "oauth_discovery",
                        phase = DiagnosticPhase.OAUTH_EXCHANGE,
                        title = "RFC 9728 / 8414 OAuth Discovery",
                        severity = CheckSeverity.PASS,
                        durationMs = elapsed,
                        summary = "Returned HTTP 404 cleanly in ${config.authMode.label} mode so keyless connectors skip OAuth prompts.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace
                    )
                } else {
                    DiagnosticStepResult(
                        id = "oauth_discovery",
                        phase = DiagnosticPhase.OAUTH_EXCHANGE,
                        title = "RFC 9728 / 8414 OAuth Discovery",
                        severity = CheckSeverity.WARN,
                        durationMs = elapsed,
                        summary = "Expected HTTP 404 in ${config.authMode.label} mode, got PRM=$prmCode / AS=$asCode.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace
                    )
                }
            } else {
                val prmJson = runCatching { JSONObject(prmBody) }.getOrNull()
                val asJson = runCatching { JSONObject(asBody) }.getOrNull()
                val hasResource = prmJson?.optString("resource", "")?.isNotBlank() == true
                val hasTokenEp = asJson?.optString("token_endpoint", "")?.endsWith("/oauth/token") == true
                val hasS256 = asJson?.optJSONArray("code_challenge_methods_supported")?.toString()?.contains("S256") == true
                if (prmCode == 200 && asCode == 200 && hasResource && hasTokenEp && hasS256) {
                    DiagnosticStepResult(
                        id = "oauth_discovery",
                        phase = DiagnosticPhase.OAUTH_EXCHANGE,
                        title = "RFC 9728 / 8414 OAuth Discovery",
                        severity = CheckSeverity.PASS,
                        durationMs = elapsed,
                        summary = "OAuth 2.1 metadata valid: resource, authorization_endpoint, token_endpoint & PKCE S256 advertised.",
                        requestTrace = reqTrace,
                        responseTrace = respTrace
                    )
                } else {
                    DiagnosticStepResult(
                        id = "oauth_discovery",
                        phase = DiagnosticPhase.OAUTH_EXCHANGE,
                        title = "RFC 9728 / 8414 OAuth Discovery",
                        severity = CheckSeverity.FAIL,
                        durationMs = elapsed,
                        summary = "OAuth 2.1 discovery incomplete (PRM=$prmCode, AS=$asCode, S256=$hasS256).",
                        requestTrace = reqTrace,
                        responseTrace = respTrace
                    )
                }
            }
        }.getOrElse { err ->
            DiagnosticStepResult(
                id = "oauth_discovery",
                phase = DiagnosticPhase.OAUTH_EXCHANGE,
                title = "RFC 9728 / 8414 OAuth Discovery",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Discovery probe failed: ${err.localizedMessage ?: "error"}"
            )
        }
    }

    private fun simulateOAuthPkceTokenExchange(
        localBaseUrl: String,
        profile: ConnectorClientProfile,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        var tempClientId: String? = null
        var mintedAccessToken: String? = null
        val traceLog = StringBuilder()

        try {
            // 1. Register ephemeral sandbox client (test live /oauth/register when OAuth 2.1 + DCR enabled)
            var dcrTestedOverHttp = false
            val redirectUri = profile.redirectUri
            if (config.authMode == AuthMode.OAUTH_2_1 && config.oauthSecurity.allowDynamicRegistration) {
                val regBody = JSONObject().apply {
                    put("client_name", "DiagSim-${profile.displayName}")
                    put("redirect_uris", JSONArray().put(redirectUri))
                }
                val regReq = Request.Builder()
                    .url("$localBaseUrl/oauth/register")
                    .post(regBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(regReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    traceLog.appendLine("1) POST /oauth/register -> HTTP ${resp.code}")
                    if (resp.code == 201) {
                        val parsedId = runCatching { JSONObject(raw).optString("client_id", "") }.getOrDefault("")
                        if (parsedId.isNotBlank()) {
                            tempClientId = parsedId
                            dcrTestedOverHttp = true
                        }
                    }
                }
            }

            if (tempClientId == null) {
                val created = OAuthManager.createClientCredential(
                    clientName = "DiagSim-${profile.displayName}",
                    clientType = OAuthClientType.PUBLIC_PKCE,
                    redirectUris = listOf(redirectUri),
                    allowedScopes = setOf(OAuthScope.TOOLS_READ, OAuthScope.TOOLS_WRITE, OAuthScope.OFFLINE_ACCESS),
                    isDynamicRegistration = false
                ).getOrThrow()
                tempClientId = created.credential.clientId
                traceLog.appendLine("1) Sandboxed PKCE client created -> $tempClientId")
            }

            val clientId = tempClientId!!

            // 2. Generate RFC 7636 S256 code_verifier & code_challenge
            val verifierBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
            val codeVerifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val digest = MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII))
            val codeChallenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

            val pending = OAuthManager.createAuthorizationRequest(
                clientId = clientId,
                redirectUri = redirectUri,
                state = "diag_state_1",
                codeChallenge = codeChallenge,
                codeChallengeMethod = "S256",
                requestedScopeRaw = "mcp:tools:read mcp:tools:write offline_access"
            ).getOrThrow()

            val approved = OAuthManager.approveRequest(pending.requestId)
            val (decisionStatus, redirectResult) = OAuthManager.pollDecisionRedirect(pending.requestId)
            val authCode = redirectResult
                ?.substringAfter("code=", "")
                ?.substringBefore("&")
                .orEmpty()

            if (!approved || decisionStatus != "approved" || authCode.isBlank()) {
                return DiagnosticStepResult(
                    id = "oauth_token_exchange",
                    phase = DiagnosticPhase.OAUTH_EXCHANGE,
                    title = "PKCE S256 & /oauth/token Exchange",
                    severity = CheckSeverity.FAIL,
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                    summary = "Failed to mint PKCE authorization code (status=$decisionStatus).",
                    responseTrace = traceLog.toString()
                )
            }
            traceLog.appendLine("2) PKCE S256 code approved -> ${authCode.take(16)}...")

            // 3. Execute real HTTP POST /oauth/token (authorization_code)
            val tokenForm = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", authCode)
                .add("client_id", clientId)
                .add("code_verifier", codeVerifier)
                .build()
            val tokenReq = Request.Builder()
                .url("$localBaseUrl/oauth/token")
                .post(tokenForm)
                .build()

            var refreshToken = ""
            var tokenJson = JSONObject()
            val tokenStatus = httpClient.newCall(tokenReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                tokenJson = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                resp.code
            }
            mintedAccessToken = tokenJson.optString("access_token", "")
            refreshToken = tokenJson.optString("refresh_token", "")
            val tokenType = tokenJson.optString("token_type", "")
            val expiresIn = tokenJson.optLong("expires_in", 0L)

            traceLog.appendLine("3) POST /oauth/token (authorization_code) -> HTTP $tokenStatus, token_type=$tokenType, expires_in=${expiresIn}s")

            if (tokenStatus != 200 || mintedAccessToken.isNullOrBlank() || tokenType != "Bearer" || expiresIn <= 0L) {
                return DiagnosticStepResult(
                    id = "oauth_token_exchange",
                    phase = DiagnosticPhase.OAUTH_EXCHANGE,
                    title = "PKCE S256 & /oauth/token Exchange",
                    severity = CheckSeverity.FAIL,
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                    summary = "Token exchange failed (HTTP $tokenStatus): ${tokenJson.optString("error_description", tokenJson.toString())}",
                    responseTrace = traceLog.toString()
                )
            }

            // 4. Test refresh_token rotation if issued
            if (refreshToken.isNotBlank()) {
                val refreshForm = FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refreshToken)
                    .add("client_id", clientId)
                    .build()
                val refreshReq = Request.Builder()
                    .url("$localBaseUrl/oauth/token")
                    .post(refreshForm)
                    .build()
                httpClient.newCall(refreshReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val rJson = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
                    val rotatedAccess = rJson.optString("access_token", "")
                    traceLog.appendLine("4) POST /oauth/token (refresh_token) -> HTTP ${resp.code}, rotated=${rotatedAccess.isNotBlank() && rotatedAccess != mintedAccessToken}")
                    if (resp.code != 200 || rotatedAccess.isBlank()) {
                        return DiagnosticStepResult(
                            id = "oauth_token_exchange",
                            phase = DiagnosticPhase.OAUTH_EXCHANGE,
                            title = "PKCE S256 & /oauth/token Exchange",
                            severity = CheckSeverity.FAIL,
                            durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                            summary = "Refresh token rotation failed (HTTP ${resp.code}).",
                            responseTrace = traceLog.toString()
                        )
                    }
                    mintedAccessToken = rotatedAccess
                }
            }

            // 5. Verify Bearer token works on POST /mcp & revokes cleanly on POST /oauth/revoke
            val mcpPing = JSONObject().put("jsonrpc", "2.0").put("id", 99).put("method", "ping").toString()
            val mcpAuthReq = Request.Builder()
                .url("$localBaseUrl/mcp")
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer $mintedAccessToken")
                .post(mcpPing.toRequestBody("application/json".toMediaType()))
                .build()
            val mcpCode = httpClient.newCall(mcpAuthReq).execute().use { it.code }
            traceLog.appendLine("5) POST /mcp with minted Bearer token -> HTTP $mcpCode")

            val revokeForm = FormBody.Builder().add("token", mintedAccessToken!!).build()
            val revokeReq = Request.Builder().url("$localBaseUrl/oauth/revoke").post(revokeForm).build()
            val revokeCode = httpClient.newCall(revokeReq).execute().use { it.code }
            traceLog.appendLine("6) POST /oauth/revoke cleanup -> HTTP $revokeCode")

            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            return if (mcpCode == 200 && revokeCode == 200) {
                DiagnosticStepResult(
                    id = "oauth_token_exchange",
                    phase = DiagnosticPhase.OAUTH_EXCHANGE,
                    title = "PKCE S256 & /oauth/token Exchange",
                    severity = CheckSeverity.PASS,
                    durationMs = elapsed,
                    summary = "Verified${if (dcrTestedOverHttp) " DCR +" else ""} PKCE S256 code exchange, refresh rotation, Bearer /mcp auth & revocation.",
                    requestTrace = "POST /oauth/token (grant_type=authorization_code + code_verifier)\nPOST /oauth/token (grant_type=refresh_token)\nPOST /mcp (Bearer <access_token>)\nPOST /oauth/revoke",
                    responseTrace = traceLog.toString().trim()
                )
            } else {
                DiagnosticStepResult(
                    id = "oauth_token_exchange",
                    phase = DiagnosticPhase.OAUTH_EXCHANGE,
                    title = "PKCE S256 & /oauth/token Exchange",
                    severity = CheckSeverity.FAIL,
                    durationMs = elapsed,
                    summary = "OAuth token acceptance or revocation failed (mcp=$mcpCode, revoke=$revokeCode).",
                    responseTrace = traceLog.toString().trim()
                )
            }
        } catch (e: Exception) {
            return DiagnosticStepResult(
                id = "oauth_token_exchange",
                phase = DiagnosticPhase.OAUTH_EXCHANGE,
                title = "PKCE S256 & /oauth/token Exchange",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "OAuth simulation error: ${e.localizedMessage ?: e.javaClass.simpleName}",
                responseTrace = traceLog.toString().trim()
            )
        } finally {
            mintedAccessToken?.let { OAuthManager.revokeToken(it) }
            tempClientId?.let { OAuthManager.deleteClientCredential(it) }
        }
    }

    private fun verifyAuthEnforcementOnMcp(
        localBaseUrl: String,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        val pingJson = JSONObject().put("jsonrpc", "2.0").put("id", 77).put("method", "ping").toString()
        val req = Request.Builder()
            .url("$localBaseUrl/mcp")
            .addHeader("Content-Type", "application/json")
            .post(pingJson.toRequestBody("application/json".toMediaType()))
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val wwwAuth = resp.header("WWW-Authenticate").orEmpty()
                val body = resp.body?.string().orEmpty()
                if (config.authMode == AuthMode.OPEN_LAN) {
                    if (resp.code == 200) {
                        DiagnosticStepResult(
                            id = "oauth_auth_gate",
                            phase = DiagnosticPhase.OAUTH_EXCHANGE,
                            title = "Auth Mode Gate Verification",
                            severity = CheckSeverity.PASS,
                            durationMs = elapsed,
                            summary = "No API Key (Direct) mode allowed unauthenticated MCP request (HTTP 200).",
                            requestTrace = "POST $localBaseUrl/mcp (no Authorization header)",
                            responseTrace = "HTTP ${resp.code}\n$body"
                        )
                    } else {
                        DiagnosticStepResult(
                            id = "oauth_auth_gate",
                            phase = DiagnosticPhase.OAUTH_EXCHANGE,
                            title = "Auth Mode Gate Verification",
                            severity = CheckSeverity.FAIL,
                            durationMs = elapsed,
                            summary = "Expected HTTP 200 in No API Key mode, got HTTP ${resp.code}.",
                            responseTrace = "HTTP ${resp.code}\n$body"
                        )
                    }
                } else {
                    if (resp.code == 401 && wwwAuth.contains("Bearer", ignoreCase = true)) {
                        DiagnosticStepResult(
                            id = "oauth_auth_gate",
                            phase = DiagnosticPhase.OAUTH_EXCHANGE,
                            title = "Auth Mode Gate Verification",
                            severity = CheckSeverity.PASS,
                            durationMs = elapsed,
                            summary = "${config.authMode.label} rejected unauthenticated call with HTTP 401 + WWW-Authenticate.",
                            requestTrace = "POST $localBaseUrl/mcp (no Authorization header)",
                            responseTrace = "HTTP ${resp.code}\nWWW-Authenticate: $wwwAuth\n$body"
                        )
                    } else {
                        DiagnosticStepResult(
                            id = "oauth_auth_gate",
                            phase = DiagnosticPhase.OAUTH_EXCHANGE,
                            title = "Auth Mode Gate Verification",
                            severity = CheckSeverity.FAIL,
                            durationMs = elapsed,
                            summary = "Expected HTTP 401 + Bearer challenge in ${config.authMode.label} mode, got HTTP ${resp.code}.",
                            responseTrace = "HTTP ${resp.code}\nWWW-Authenticate: $wwwAuth\n$body"
                        )
                    }
                }
            }
        }.getOrElse { err ->
            DiagnosticStepResult(
                id = "oauth_auth_gate",
                phase = DiagnosticPhase.OAUTH_EXCHANGE,
                title = "Auth Mode Gate Verification",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Auth check failed: ${err.localizedMessage ?: "error"}"
            )
        }
    }

    private fun verifyRpcInitialize(
        localBaseUrl: String,
        profile: ConnectorClientProfile,
        config: ServerConfig
    ): Triple<DiagnosticStepResult, String, String> {
        val t0 = System.currentTimeMillis()
        val payload = buildInitializePayload(profile).toString()
        val req = authorizedMcpPost("$localBaseUrl/mcp", payload, "", profile.defaultUserAgent, config)
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                val sessionId = resp.header("Mcp-Session-Id").orEmpty()
                val protoHeader = resp.header("MCP-Protocol-Version").orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                val result = json?.optJSONObject("result")
                val proto = result?.optString("protocolVersion", "").orEmpty()
                val serverName = result?.optJSONObject("serverInfo")?.optString("name", "").orEmpty()
                val hasToolsCap = result?.optJSONObject("capabilities")?.has("tools") == true
                val ok = resp.code == 200 &&
                    json?.optString("jsonrpc") == "2.0" &&
                    json.optInt("id", -1) == 1 &&
                    sessionId.isNotBlank() &&
                    proto.isNotBlank() &&
                    serverName.isNotBlank() &&
                    hasToolsCap

                val step = DiagnosticStepResult(
                    id = "rpc_initialize",
                    phase = DiagnosticPhase.JSON_RPC_WIRE,
                    title = "initialize Request & Session Headers",
                    severity = if (ok) CheckSeverity.PASS else CheckSeverity.FAIL,
                    durationMs = elapsed,
                    summary = if (ok) {
                        "JSON-RPC 2.0 OK • protocol=$proto, server=$serverName, Mcp-Session-Id=${sessionId.take(12)}..."
                    } else {
                        "Invalid initialize response (HTTP ${resp.code}, session=${sessionId.isNotBlank()}, capTools=$hasToolsCap)"
                    },
                    requestTrace = "POST $localBaseUrl/mcp\n$payload",
                    responseTrace = "HTTP ${resp.code} | Mcp-Session-Id: $sessionId | MCP-Protocol-Version: $protoHeader\n$body"
                )
                Triple(step, sessionId, proto)
            }
        }.getOrElse { err ->
            Triple(
                DiagnosticStepResult(
                    id = "rpc_initialize",
                    phase = DiagnosticPhase.JSON_RPC_WIRE,
                    title = "initialize Request & Session Headers",
                    severity = CheckSeverity.FAIL,
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                    summary = "initialize call failed: ${err.localizedMessage ?: "error"}"
                ),
                "",
                ""
            )
        }
    }

    private fun verifyRpcNotificationIdNull(
        localBaseUrl: String,
        sessionId: String,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", JSONObject.NULL)
            put("method", "notifications/initialized")
        }.toString()
        val req = authorizedMcpPost("$localBaseUrl/mcp", payload, sessionId, "Gemini-Diag/1.0", config)
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                val ok = resp.code == 202 && body.isEmpty()
                DiagnosticStepResult(
                    id = "rpc_notif_null",
                    phase = DiagnosticPhase.JSON_RPC_WIRE,
                    title = "notifications/initialized (id: null)",
                    severity = if (ok) CheckSeverity.PASS else CheckSeverity.FAIL,
                    durationMs = elapsed,
                    summary = if (ok) {
                        "HTTP 202 Accepted with empty body (handles id:null without returning -32601)."
                    } else {
                        "Expected HTTP 202 with empty body, got HTTP ${resp.code}: ${body.take(120)}"
                    },
                    requestTrace = "POST $localBaseUrl/mcp\n$payload",
                    responseTrace = "HTTP ${resp.code} ${resp.message}\nContent-Length: ${resp.header("Content-Length") ?: body.length}\nBody: ${body.ifEmpty { "<empty>" }}"
                )
            }
        }.getOrElse { err ->
            DiagnosticStepResult(
                id = "rpc_notif_null",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "notifications/initialized (id: null)",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "Notification probe failed: ${err.localizedMessage ?: "error"}"
            )
        }
    }

    private fun verifyRpcToolsListAndSchemas(
        localBaseUrl: String,
        sessionId: String,
        profile: ConnectorClientProfile,
        config: ServerConfig
    ): Pair<DiagnosticStepResult, Int> {
        val t0 = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 2)
            put("method", "tools/list")
        }.toString()
        val req = authorizedMcpPost("$localBaseUrl/mcp", payload, sessionId, profile.defaultUserAgent, config)
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                val root = runCatching { JSONObject(body) }.getOrNull()
                val toolsArr = root?.optJSONObject("result")?.optJSONArray("tools")
                if (resp.code != 200 || toolsArr == null) {
                    return@use DiagnosticStepResult(
                        id = "rpc_tools_list",
                        phase = DiagnosticPhase.JSON_RPC_WIRE,
                        title = "tools/list & Gemini Schema Validator",
                        severity = CheckSeverity.FAIL,
                        durationMs = elapsed,
                        summary = "tools/list failed (HTTP ${resp.code}): ${body.take(150)}",
                        requestTrace = "POST $localBaseUrl/mcp\n$payload",
                        responseTrace = body.take(800)
                    ) to 0
                }
                val invalidNames = mutableListOf<String>()
                val forbiddenSchemaHits = mutableListOf<String>()
                val nonObjectSchemas = mutableListOf<String>()
                for (i in 0 until toolsArr.length()) {
                    val tool = toolsArr.optJSONObject(i) ?: continue
                    val name = tool.optString("name", "")
                    if (!toolNameRegex.matches(name)) invalidNames += name
                    val schema = tool.optJSONObject("inputSchema")
                    if (schema == null || schema.optString("type") != "object") {
                        nonObjectSchemas += name
                    } else if (containsForbiddenGeminiKeywords(schema)) {
                        forbiddenSchemaHits += name
                    }
                }
                val sampleTool = toolsArr.optJSONObject(0)?.toString(2).orEmpty()
                val ok = invalidNames.isEmpty() && nonObjectSchemas.isEmpty() &&
                    (!profile.strictGeminiSchema || forbiddenSchemaHits.isEmpty())

                val summary = if (ok) {
                    "Validated ${toolsArr.length()} tools: 0 invalid names, 0 non-object schemas, 0 additionalProperties/\$schema."
                } else {
                    "Schema issues: invalidNames=${invalidNames.take(3)}, nonObject=${nonObjectSchemas.take(3)}, forbiddenKeys=${forbiddenSchemaHits.take(3)}"
                }
                DiagnosticStepResult(
                    id = "rpc_tools_list",
                    phase = DiagnosticPhase.JSON_RPC_WIRE,
                    title = "tools/list & Gemini Schema Validator",
                    severity = if (ok) CheckSeverity.PASS else CheckSeverity.FAIL,
                    durationMs = elapsed,
                    summary = summary,
                    requestTrace = "POST $localBaseUrl/mcp\n$payload",
                    responseTrace = "HTTP ${resp.code} • ${toolsArr.length()} tools\nSample tool[0]:\n${sampleTool.take(800)}"
                ) to toolsArr.length()
            }
        }.getOrElse { err ->
            DiagnosticStepResult(
                id = "rpc_tools_list",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "tools/list & Gemini Schema Validator",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "tools/list failed: ${err.localizedMessage ?: "error"}"
            ) to 0
        }
    }

    private fun verifyRpcResourcesAndPrompts(
        localBaseUrl: String,
        sessionId: String,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        val resPayload = JSONObject().put("jsonrpc", "2.0").put("id", 3).put("method", "resources/list").toString()
        val prmPayload = JSONObject().put("jsonrpc", "2.0").put("id", 4).put("method", "prompts/list").toString()
        return runCatching {
            val resResp = httpClient.newCall(authorizedMcpPost("$localBaseUrl/mcp", resPayload, sessionId, "Diag/1.0", config)).execute().use {
                it.code to it.body?.string().orEmpty()
            }
            val prmResp = httpClient.newCall(authorizedMcpPost("$localBaseUrl/mcp", prmPayload, sessionId, "Diag/1.0", config)).execute().use {
                it.code to it.body?.string().orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val resArr = runCatching { JSONObject(resResp.second).getJSONObject("result").getJSONArray("resources") }.getOrNull()
            val prmArr = runCatching { JSONObject(prmResp.second).getJSONObject("result").getJSONArray("prompts") }.getOrNull()
            val ok = resResp.first == 200 && prmResp.first == 200 && resArr != null && prmArr != null
            DiagnosticStepResult(
                id = "rpc_res_prompts",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "resources/list & prompts/list Formats",
                severity = if (ok) CheckSeverity.PASS else CheckSeverity.FAIL,
                durationMs = elapsed,
                summary = if (ok) {
                    "Valid JSON-RPC 2.0 arrays: ${resArr!!.length()} resources, ${prmArr!!.length()} prompts."
                } else {
                    "Malformed resources/prompts response (res=${resResp.first}, prm=${prmResp.first})."
                },
                requestTrace = "$resPayload\n$prmPayload",
                responseTrace = "resources/list (${resResp.first}): ${resResp.second.take(350)}\nprompts/list (${prmResp.first}): ${prmResp.second.take(350)}"
            )
        }.getOrElse { err ->
            DiagnosticStepResult(
                id = "rpc_res_prompts",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "resources/list & prompts/list Formats",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "resources/prompts probe failed: ${err.localizedMessage ?: "error"}"
            )
        }
    }

    private fun verifyRpcToolCallAndErrorFormat(
        localBaseUrl: String,
        sessionId: String,
        config: ServerConfig
    ): DiagnosticStepResult {
        val t0 = System.currentTimeMillis()
        val callPayload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 5)
            put("method", "tools/call")
            put("params", JSONObject().apply {
                put("name", "get_device_info")
                put("arguments", JSONObject())
            })
        }.toString()
        val badPayload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 6)
            put("method", "diag/nonexistent_method")
        }.toString()
        return runCatching {
            val callResp = httpClient.newCall(authorizedMcpPost("$localBaseUrl/mcp", callPayload, sessionId, "Diag/1.0", config)).execute().use {
                it.code to it.body?.string().orEmpty()
            }
            val badResp = httpClient.newCall(authorizedMcpPost("$localBaseUrl/mcp", badPayload, sessionId, "Diag/1.0", config)).execute().use {
                it.code to it.body?.string().orEmpty()
            }
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val callResult = runCatching { JSONObject(callResp.second).getJSONObject("result") }.getOrNull()
            val contentArr = callResult?.optJSONArray("content")
            val firstType = contentArr?.optJSONObject(0)?.optString("type")
            val badErr = runCatching { JSONObject(badResp.second).getJSONObject("error") }.getOrNull()
            val errCode = badErr?.optInt("code", 0) ?: 0
            val ok = callResp.first == 200 && firstType == "text" && badResp.first == 200 && errCode == -32601

            DiagnosticStepResult(
                id = "rpc_call_and_error",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "tools/call & JSON-RPC -32601 Error Envelope",
                severity = if (ok) CheckSeverity.PASS else CheckSeverity.FAIL,
                durationMs = elapsed,
                summary = if (ok) {
                    "tools/call returned content[0].type=text; unknown method returned JSON-RPC -32601."
                } else {
                    "Unexpected tool/error envelope (call=${callResp.first}/type=$firstType, errCode=$errCode)."
                },
                requestTrace = "$callPayload\n$badPayload",
                responseTrace = "tools/call:\n${callResp.second.take(450)}\n\nerror probe:\n${badResp.second.take(300)}"
            )
        }.getOrElse { err ->
            DiagnosticStepResult(
                id = "rpc_call_and_error",
                phase = DiagnosticPhase.JSON_RPC_WIRE,
                title = "tools/call & JSON-RPC -32601 Error Envelope",
                severity = CheckSeverity.FAIL,
                durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
                summary = "tools/call probe failed: ${err.localizedMessage ?: "error"}"
            )
        }
    }

    private fun authorizedMcpPost(
        url: String,
        body: String,
        sessionId: String,
        userAgent: String,
        config: ServerConfig
    ): Request = Request.Builder()
        .url(url)
        .addHeader("Content-Type", "application/json")
        .addHeader("Accept", "application/json, text/event-stream")
        .addHeader("User-Agent", userAgent)
        .apply {
            if (sessionId.isNotBlank()) addHeader("Mcp-Session-Id", sessionId)
            if (config.authMode != AuthMode.OPEN_LAN) {
                addHeader("Authorization", "Bearer ${config.bearerToken}")
            }
        }
        .post(body.toRequestBody("application/json".toMediaType()))
        .build()

    private fun buildInitializePayload(profile: ConnectorClientProfile): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", 1)
        put("method", "initialize")
        put("params", JSONObject().apply {
            put("protocolVersion", McpJsonRpcHandler.PROTOCOL_VERSION)
            put("capabilities", JSONObject())
            put("clientInfo", JSONObject().apply {
                // Uses claude-diagnostic/self-test tag so running diagnostics doesn't fire the external link chime
                put("name", "${profile.id}-self-test")
                put("version", "1.0")
            })
        })
    }

    private fun containsForbiddenGeminiKeywords(schema: JSONObject): Boolean {
        if (schema.has("additionalProperties") || schema.has("\$schema")) return true
        val props = schema.optJSONObject("properties")
        if (props != null) {
            val keys = props.keys()
            while (keys.hasNext()) {
                val child = props.optJSONObject(keys.next())
                if (child != null && containsForbiddenGeminiKeywords(child)) return true
            }
        }
        val items = schema.optJSONObject("items")
        if (items != null && containsForbiddenGeminiKeywords(items)) return true
        return false
    }

    private fun parseQueryMap(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
                val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
                k to v
            }
        }.toMap()
    }
}
