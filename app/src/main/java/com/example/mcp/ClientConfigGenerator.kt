package com.example.mcp

import com.example.data.AuthMode
import com.example.data.ServerConfig
import com.example.data.TunnelMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ClientGuideSnippet(
    val id: String,
    val clientName: String,
    val subtitle: String,
    val steps: List<String>,
    val snippetLabel: String,
    val snippetContent: String
)

data class LoopbackTestResult(
    val success: Boolean,
    val summary: String,
    val latencyMs: Long,
    val toolCount: Int = 0
)

/**
 * Generates verified connection profiles for Claude Desktop, Claude.ai, Claude Code,
 * ChatGPT, Gemini CLI, Cursor, and ADB reverse bridge, plus executes real loopback
 * JSON-RPC 2.0 verification against the running embedded MCP server.
 */
object ClientConfigGenerator {

    private val testHttp = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun claudeSseUrl(config: ServerConfig, localIp: String, liveTunnelUrl: String = ""): String {
        val sse = config.sseEndpoint(localIp, liveTunnelUrl)
        return if (config.authMode == AuthMode.OPEN_LAN) {
            sse
        } else {
            "$sse?token=${config.bearerToken}"
        }
    }

    fun claudeMcpUrl(config: ServerConfig, localIp: String, liveTunnelUrl: String = ""): String {
        val mcp = config.mcpEndpoint(localIp, liveTunnelUrl)
        return if (config.authMode == AuthMode.OPEN_LAN) {
            mcp
        } else {
            "$mcp?token=${config.bearerToken}"
        }
    }

    /**
     * Returns a verified https://.../mcp URL for Claude.ai / Claude Mobile Connectors,
     * or null when only an http:// LAN address is currently active.
     */
    fun claudeHttpsMcpUrl(config: ServerConfig, liveTunnelUrl: String = ""): String? {
        val httpsMcp = config.claudeHttpsMcpEndpoint(liveTunnelUrl) ?: return null
        return if (config.authMode == AuthMode.OPEN_LAN) {
            httpsMcp
        } else {
            "$httpsMcp?token=${config.bearerToken}"
        }
    }

    /**
     * Single canonical MCP URL capable of connecting instantly when pasted into ANY AI
     * custom connector (Claude, ChatGPT, Cursor, Windsurf, Gemini, VS Code, Zapier, n8n).
     */
    fun universalMcpUrl(config: ServerConfig, localIp: String, liveTunnelUrl: String = ""): String =
        config.universalConnectorUrl(localIp, liveTunnelUrl)

    fun universalHttpsMcpUrl(config: ServerConfig, liveTunnelUrl: String = ""): String? =
        claudeHttpsMcpUrl(config, liveTunnelUrl)

    fun buildClientGuides(
        config: ServerConfig,
        localIp: String,
        liveTunnelUrl: String = ""
    ): List<ClientGuideSnippet> {
        val endpoint = config.mcpEndpoint(localIp, liveTunnelUrl)
        val sseUrl = claudeSseUrl(config, localIp, liveTunnelUrl)
        val mcpUrl = claudeMcpUrl(config, localIp, liveTunnelUrl)
        val universalUrl = universalMcpUrl(config, localIp, liveTunnelUrl)
        val httpsClaudeUrl = claudeHttpsMcpUrl(config, liveTunnelUrl)
        val hasPublicHttps = httpsClaudeUrl != null

        val durability = config.endpointDurability(liveTunnelUrl)
        val httpsHint = when {
            hasPublicHttps && !durability.isTemporary ->
                "Permanent HTTPS endpoint is LIVE (${durability.badge}) — paste this single https:// URL directly into any AI custom connector."
            hasPublicHttps && durability.isTemporary ->
                "HTTPS tunnel is LIVE (${durability.badge}) — accepted by Claude, ChatGPT & remote AI connectors. Switch to Permanent Cloud Relay for 24/7 uptime."
            else ->
                "HTTPS REQUIRED for cloud AI connectors: Tap 'Start HTTPS' above to upgrade your local URL to https://.../mcp."
        }

        return listOf(
            ClientGuideSnippet(
                id = "universal_single_url",
                clientName = "Any AI Custom Connector (Single Universal URL)",
                subtitle = "Claude • ChatGPT • Cursor • Gemini • VS Code • Windsurf • n8n • Zapier",
                steps = listOf(
                    httpsHint,
                    "Paste this single URL into the MCP Server URL field of any AI custom connector.",
                    "Supports Streamable HTTP (POST /mcp) and SSE (GET /mcp) automatically on one URL — leave API key / OAuth blank in No-Key mode."
                ),
                snippetLabel = "Universal Single MCP URL",
                snippetContent = universalUrl
            ),
            ClientGuideSnippet(
                id = "claude_desktop_native",
                clientName = "Claude Desktop (Single URL Config)",
                subtitle = "Paste into claude_desktop_config.json — uses the same universal MCP URL",
                steps = listOf(
                    "Open claude_desktop_config.json on your computer (macOS: ~/Library/Application Support/Claude/claude_desktop_config.json | Windows: %APPDATA%\\Claude\\claude_desktop_config.json).",
                    "Paste the JSON below under \"mcpServers\" and save.",
                    "Ensure your computer is on the same Wi-Fi as your phone (or run `adb reverse tcp:${config.port} tcp:${config.port}` via USB).",
                    "Restart Claude Desktop — Remote MCP tools will be active!"
                ),
                snippetLabel = "Claude Desktop mcpServers JSON",
                snippetContent = """
                    {
                      "mcpServers": {
                        "android-remote": {
                          "url": "$universalUrl"
                        }
                      }
                    }
                """.trimIndent()
            ),
            ClientGuideSnippet(
                id = "claude_desktop_bridge",
                clientName = "Claude Desktop (Universal mcp-remote Bridge)",
                subtitle = "Works with ANY Claude Desktop version on Mac & Windows via stdio",
                steps = listOf(
                    "If your Claude Desktop version reports 'unsupported transport', use this universal Node.js bridge.",
                    "Paste the JSON below into claude_desktop_config.json.",
                    "Requires Node.js / npx installed on your computer."
                ),
                snippetLabel = "Claude Desktop mcp-remote Bridge JSON",
                snippetContent = """
                    {
                      "mcpServers": {
                        "android-remote": {
                          "command": "npx",
                          "args": [
                            "-y",
                            "mcp-remote",
                            "$universalUrl"
                          ]
                        }
                      }
                    }
                """.trimIndent()
            ),
            ClientGuideSnippet(
                id = "claude_code",
                clientName = "Claude Code CLI",
                subtitle = "1-command setup in terminal for Anthropic Claude Code",
                steps = listOf(
                    "Run the command below in your terminal on your PC/Mac:",
                    "Claude Code will register Remote MCP and display available Android automation tools."
                ),
                snippetLabel = "Claude Code Command",
                snippetContent = "claude mcp add --transport http android-remote \"$universalUrl\""
            ),
            ClientGuideSnippet(
                id = "claude_ai",
                clientName = "Claude.ai & Claude Mobile (HTTPS No-Key Connector)",
                subtitle = "Requires https:// URL — Settings -> Connectors -> Add custom connector (leave API Key / OAuth blank)",
                steps = listOf(
                    httpsHint,
                    "In Claude.ai (Web browser or Mobile app), open Settings -> Connectors -> Add custom connector.",
                    "Paste the https:// URL below into the MCP Server URL field and leave OAuth Client ID / Secret and API Key blank.",
                    if (config.authMode == AuthMode.OPEN_LAN) {
                        "No API Key (Direct) mode is active — Claude will connect immediately with zero API key!"
                    } else {
                        "Tip: Switch Auth Mode to 'No API Key (Direct)' or paste the URL below (token embedded) so Claude never asks for an API key."
                    }
                ),
                snippetLabel = when {
                    !hasPublicHttps -> "HTTPS Required — Start HTTPS Tunnel First"
                    config.authMode == AuthMode.OPEN_LAN -> "Claude.ai HTTPS No-Key Connector URL (/mcp)"
                    else -> "Claude.ai HTTPS Connector URL (/mcp)"
                },
                snippetContent = httpsClaudeUrl
                    ?: "# HTTPS required by Claude. Tap 'Enable HTTPS URL for Claude' above to start your https://.../mcp endpoint."
            ),
            ClientGuideSnippet(
                id = "adb_usb_reverse",
                clientName = "USB Cable Bridge (Zero-Latency ADB)",
                subtitle = "100% reliable — bypasses all Wi-Fi router isolation and firewalls",
                steps = listOf(
                    "Connect phone to PC/Mac via USB cable with USB Debugging enabled.",
                    "Run in your computer terminal: adb reverse tcp:${config.port} tcp:${config.port}",
                    "In your MCP client, use: \"url\": \"https://localhost:${config.port}/mcp\" (or enable Universal HTTPS above for zero-USB remote access)",
                    "Connects instantly with zero lag and works even with Wi-Fi turned off!"
                ),
                snippetLabel = "ADB Reverse Command",
                snippetContent = "adb reverse tcp:${config.port} tcp:${config.port}"
            ),
            ClientGuideSnippet(
                id = "direct_auth_url",
                clientName = "Direct Authenticated URL (Single Field)",
                subtitle = "Includes embedded token if auth is active to prevent HTTP 401 Unauthorized errors",
                steps = listOf(
                    "Copy the URL below and paste it into any MCP client that only has a single URL input field.",
                    "Works across both Wi-Fi LAN and HTTPS tunnels."
                ),
                snippetLabel = "Direct MCP Endpoint",
                snippetContent = universalUrl
            ),
            ClientGuideSnippet(
                id = "chatgpt",
                clientName = "ChatGPT (Developer Mode Connector)",
                subtitle = "Remote MCP connector for OpenAI ChatGPT",
                steps = listOf(
                    httpsHint,
                    "In ChatGPT -> Settings -> Apps & Connectors -> Create, paste this same single MCP URL below.",
                    "Select No Auth (in Direct mode) or OAuth/Bearer."
                ),
                snippetLabel = "ChatGPT Custom Connector URL",
                snippetContent = universalUrl
            ),
            ClientGuideSnippet(
                id = "gemini_cli",
                clientName = "Gemini CLI & Code Assist",
                subtitle = "Streamable HTTP MCP server in ~/.gemini/settings.json",
                steps = listOf(
                    "Paste the JSON below into ~/.gemini/settings.json.",
                    "Run `gemini` in terminal to interact with your phone."
                ),
                snippetLabel = "Gemini CLI settings.json",
                snippetContent = """
                    {
                      "mcpServers": {
                        "android-remote": {
                          "httpUrl": "$universalUrl"
                        }
                      }
                    }
                """.trimIndent()
            ),
            ClientGuideSnippet(
                id = "cursor_curl",
                clientName = "curl Handshake Test",
                subtitle = "Direct JSON-RPC 2.0 handshake from terminal",
                steps = listOf(
                    "Run this curl command from any computer on the same Wi-Fi or via tunnel to test responsiveness."
                ),
                snippetLabel = "curl Test Command",
                snippetContent = buildString {
                    append("curl -X POST \"$endpoint\" \\\n")
                    append("  -H \"Content-Type: application/json\" \\\n")
                    if (endpoint.contains(".loca.lt", ignoreCase = true)) {
                        append("  -H \"bypass-tunnel-reminder: true\" \\\n")
                    }
                    if (config.authMode != AuthMode.OPEN_LAN) {
                        append("  -H \"Authorization: Bearer ${config.bearerToken}\" \\\n")
                    }
                    append("  -d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}'")
                }
            )
        )
    }

    fun tunnelCommandHint(mode: TunnelMode, port: Int): String = when (mode) {
        TunnelMode.PERSISTENT_RELAY -> "Built-in 24/7 WSS reverse tunnel -> your permanent HTTPS cloud relay -> 127.0.0.1:$port"
        TunnelMode.CLOUDFLARE -> "cloudflared tunnel run --token <YOUR_PERMANENT_TOKEN>  # Permanent Named Tunnel -> 127.0.0.1:$port"
        TunnelMode.NGROK -> "ngrok http --url=<your-static-domain>.ngrok-free.app $port"
        TunnelMode.CUSTOM_E2E -> "tailscale funnel --bg $port  # Permanent HTTPS URL (survives restarts)"
        TunnelMode.BUILT_IN_HTTPS -> "ssh -p 443 -R0:127.0.0.1:$port free@a.pinggy.io  # Splash-free Universal HTTPS"
        TunnelMode.LOCAL_LAN -> "adb reverse tcp:$port tcp:$port"
    }

    suspend fun runLoopbackSelfTest(
        config: ServerConfig,
        liveTunnelUrl: String = ""
    ): LoopbackTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val url = "http://127.0.0.1:${config.port}/mcp"
        try {
            val initPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "initialize")
                put("params", JSONObject().apply {
                    put("protocolVersion", McpJsonRpcHandler.PROTOCOL_VERSION)
                    put("capabilities", JSONObject())
                    put("clientInfo", JSONObject().put("name", "claude-diagnostic").put("version", "1.0"))
                })
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json, text/event-stream")
                .post(initPayload.toString().toRequestBody("application/json".toMediaType()))

            if (config.authMode != AuthMode.OPEN_LAN) {
                reqBuilder.addHeader("Authorization", "Bearer ${config.bearerToken}")
            }

            var sessionId = ""
            val serverName = testHttp.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext LoopbackTestResult(
                        false,
                        "Local HTTP ${resp.code}: ${body.take(120)}",
                        System.currentTimeMillis() - start
                    )
                }
                sessionId = resp.header("Mcp-Session-Id").orEmpty()
                JSONObject(body).getJSONObject("result").getJSONObject("serverInfo").optString("name", "mcp")
            }

            // Step 2: Verify notifications/initialized handshake (including explicit id:null sent by Gemini/Python SDKs)
            val notifPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", JSONObject.NULL)
                put("method", "notifications/initialized")
            }
            val notifReq = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .apply {
                    if (sessionId.isNotBlank()) addHeader("Mcp-Session-Id", sessionId)
                    if (config.authMode != AuthMode.OPEN_LAN) addHeader("Authorization", "Bearer ${config.bearerToken}")
                }
                .post(notifPayload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            testHttp.newCall(notifReq).execute().use { resp ->
                if (resp.code !in 200..204) {
                    return@withContext LoopbackTestResult(
                        false,
                        "notifications/initialized returned HTTP ${resp.code} (expected 202)",
                        System.currentTimeMillis() - start
                    )
                }
            }

            // Step 3: Verify tools/list and ensure schemas are Gemini-compatible (no additionalProperties / $schema)
            val listPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 2)
                put("method", "tools/list")
            }
            val listReqBuilder = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("Accept", "application/json, text/event-stream")
                .apply {
                    if (sessionId.isNotBlank()) addHeader("Mcp-Session-Id", sessionId)
                    if (config.authMode != AuthMode.OPEN_LAN) addHeader("Authorization", "Bearer ${config.bearerToken}")
                }
                .post(listPayload.toString().toRequestBody("application/json".toMediaType()))

            var schemaCompatWarning = ""
            val toolCount = testHttp.newCall(listReqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) 0
                else {
                    if (body.contains("\"additionalProperties\"") || body.contains("\"\$schema\"")) {
                        schemaCompatWarning = " | WARN: Tool schema contains unsupported keys"
                    }
                    JSONObject(body).getJSONObject("result").getJSONArray("tools").length()
                }
            }

            // Step 3b: Verify keyless OAuth probe returns 404 when No API Key (Direct) mode is active
            val keylessProbeNote = if (config.authMode == AuthMode.OPEN_LAN) {
                val probeReq = Request.Builder()
                    .url("http://127.0.0.1:${config.port}/.well-known/oauth-protected-resource/mcp")
                    .get()
                    .build()
                runCatching {
                    testHttp.newCall(probeReq).execute().use { resp ->
                        if (resp.code == 404) " • No API Key OK"
                        else " | WARN: OAuth discovery returned HTTP ${resp.code}"
                    }
                }.getOrDefault("")
            } else {
                ""
            }

            // Step 4: Test public HTTPS URL exactly as a cloud AI connector (Gemini/Claude/ChatGPT) sees it
            // — intentionally WITHOUT Bypass-Tunnel-Reminder so loca.lt interstitial blocks are caught!
            val publicMcpUrl = config.claudeHttpsMcpEndpoint(liveTunnelUrl).orEmpty()
            val tunnelNote = if (publicMcpUrl.isNotBlank()) {
                val pubStart = System.currentTimeMillis()
                val pubReq = Request.Builder()
                    .url(publicMcpUrl)
                    .addHeader("Content-Type", "application/json")
                    .addHeader("Accept", "application/json, text/event-stream")
                    .addHeader("User-Agent", "Gemini-MCP-Connector-Diagnostic/1.0")
                    .apply {
                        if (config.authMode != AuthMode.OPEN_LAN) {
                            addHeader("Authorization", "Bearer ${config.bearerToken}")
                        }
                    }
                    .post(initPayload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                runCatching {
                    testHttp.newCall(pubReq).execute().use { resp ->
                        val pubMs = (System.currentTimeMillis() - pubStart).coerceAtLeast(1L)
                        val body = resp.body?.string().orEmpty()
                        val tempTag = if (config.isUsingTemporaryTunnel(liveTunnelUrl)) " (temp loca.lt)" else " (permanent)"
                        val isLocaLtWall = resp.code == 401 || resp.code == 511 ||
                            body.contains("Reminder", ignoreCase = true) ||
                            body.contains("Tunnel Password", ignoreCase = true) ||
                            body.contains("localtunnel", ignoreCase = true)
                        when {
                            resp.isSuccessful && body.contains("\"serverInfo\"") ->
                                " | Public HTTPS OK$tempTag (${pubMs}ms)"
                            isLocaLtWall ->
                                " | WARN: *.loca.lt splash wall blocked cloud connector (HTTP ${resp.code}) — Gemini/Claude require Permanent Cloud Relay, Cloudflare Tunnel, ngrok, or Tailscale Funnel"
                            else ->
                                " | WARN: Public tunnel HTTP ${resp.code} (${pubMs}ms) — tap Reconnect Tunnel"
                        }
                    }
                }.getOrElse { err ->
                    " | WARN: Public tunnel unreachable (${err.localizedMessage ?: "timeout"})"
                }
            } else {
                " | HTTP only (start Permanent Relay or HTTPS tunnel)"
            }

            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            LoopbackTestResult(
                success = !tunnelNote.contains("WARN:") && !keylessProbeNote.contains("WARN:") && schemaCompatWarning.isEmpty(),
                summary = "MCP Handshake OK ($serverName) • $toolCount tools$keylessProbeNote (${latency}ms)$schemaCompatWarning$tunnelNote",
                latencyMs = latency,
                toolCount = toolCount
            )
        } catch (e: Exception) {
            LoopbackTestResult(
                success = false,
                summary = "Server unreachable on port ${config.port}: ${e.localizedMessage ?: "Start server first"}",
                latencyMs = System.currentTimeMillis() - start
            )
        }
    }
}
