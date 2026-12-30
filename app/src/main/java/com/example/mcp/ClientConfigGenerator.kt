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

    const val CLAUDE_CONNECTOR_URL = "https://claude.ai/new?modal=add-custom-connector#customize/connectors/yours"
    const val CHATGPT_CONNECTORS_URL = "https://chatgpt.com/#settings/Connectors"
    const val GEMINI_APP_URL = "https://gemini.google.com/app"

    fun buildClientGuides(
        config: ServerConfig,
        localIp: String,
        liveTunnelUrl: String = ""
    ): List<ClientGuideSnippet> {
        val endpoint = config.mcpEndpoint(localIp, liveTunnelUrl)
        val universalUrl = universalMcpUrl(config, localIp, liveTunnelUrl)
        val httpsClaudeUrl = claudeHttpsMcpUrl(config, liveTunnelUrl)
        val hasPublicHttps = httpsClaudeUrl != null

        val durability = config.endpointDurability(liveTunnelUrl)
        val httpsHint = when {
            hasPublicHttps && !durability.isTemporary ->
                "Fixed static HTTPS endpoint is LOCKED (${durability.badge}) — paste this single https:// URL once into any AI custom connector."
            hasPublicHttps && durability.isTemporary ->
                "Temporary HTTPS URL (${durability.badge}) detected — switch to a free reserved static domain (ngrok / Cloudflare Tunnel / Tailscale Funnel) so the URL never changes."
            else ->
                "Static domain needed: set your free ngrok, Cloudflare Tunnel, or Tailscale Funnel HTTPS domain on the Dashboard to lock one permanent https://.../mcp URL."
        }

        val authStepNote = when (config.authMode) {
            AuthMode.OPEN_LAN -> "No Auth (Direct) mode is active — leave API Key, Bearer Token, and OAuth Client ID/Secret blank."
            AuthMode.BEARER_TOKEN -> "Bearer Token auth is active — the URL already includes ?token=... or pass header Authorization: Bearer ${config.bearerToken}."
            AuthMode.OAUTH_2_1 -> "OAuth 2.1 is active — approve the 2-digit pairing prompt on this phone when the AI client connects."
        }

        return listOf(
            ClientGuideSnippet(
                id = "universal_single_url",
                clientName = "Any AI Custom Connector (Single Universal URL)",
                subtitle = "Claude • Gemini • ChatGPT • Cursor • VS Code • Windsurf • n8n • Zapier",
                steps = listOf(
                    httpsHint,
                    "Paste this single URL into the MCP Server URL field of any AI custom connector.",
                    "Uses Streamable HTTP (POST /mcp & GET /mcp event stream) on one URL. $authStepNote"
                ),
                snippetLabel = "Universal Single MCP URL",
                snippetContent = universalUrl
            ),
            ClientGuideSnippet(
                id = "claude_ai",
                clientName = "Claude.ai & Claude Mobile (Custom Connector)",
                subtitle = "Settings → Connectors → Add custom connector (requires public HTTPS)",
                steps = listOf(
                    httpsHint,
                    "Open Claude.ai (Web or Mobile) → Settings → Connectors → Add custom connector.",
                    "Name it \"Android Remote Control\" and paste the https:// URL below into Remote MCP Server URL.",
                    authStepNote
                ),
                snippetLabel = when {
                    !hasPublicHttps -> "HTTPS Required — Start HTTPS Tunnel First"
                    config.authMode == AuthMode.OPEN_LAN -> "Claude.ai HTTPS No-Key Connector URL (/mcp)"
                    else -> "Claude.ai HTTPS Connector URL (/mcp)"
                },
                snippetContent = httpsClaudeUrl ?: universalUrl
            ),
            ClientGuideSnippet(
                id = "claude_desktop_native",
                clientName = "Claude Desktop (Single URL Config)",
                subtitle = "Paste into claude_desktop_config.json — uses the same universal MCP URL",
                steps = listOf(
                    "Open claude_desktop_config.json (macOS: ~/Library/Application Support/Claude/claude_desktop_config.json | Windows: %APPDATA%\\Claude\\claude_desktop_config.json).",
                    "Paste the JSON below under \"mcpServers\" and save.",
                    "Ensure your computer is on the same Wi-Fi as your phone or using the live HTTPS URL.",
                    "Fully quit and restart Claude Desktop — Android MCP tools will appear!"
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
                id = "gemini_app",
                clientName = "Gemini (Remote MCP / Connected Apps)",
                subtitle = "Gemini Web, Enterprise & custom Streamable HTTP MCP connectors",
                steps = listOf(
                    httpsHint,
                    "In Gemini's MCP / Custom App integration dialog, choose Streamable HTTP / Remote MCP.",
                    "Paste the https://.../mcp URL below (schemas are automatically cleaned for Gemini).",
                    authStepNote
                ),
                snippetLabel = if (hasPublicHttps) "Gemini HTTPS MCP URL (/mcp)" else "HTTPS Required — Start HTTPS Tunnel First",
                snippetContent = httpsClaudeUrl ?: universalUrl
            ),
            ClientGuideSnippet(
                id = "gemini_cli",
                clientName = "Gemini CLI & Code Assist",
                subtitle = "Streamable HTTP MCP server in ~/.gemini/settings.json",
                steps = listOf(
                    "Paste the JSON below into ~/.gemini/settings.json (or run: gemini mcp add --transport http android-remote \"$universalUrl\").",
                    "Run `gemini` in terminal and type `/mcp` to confirm Android Remote tools are connected."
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
                id = "chatgpt",
                clientName = "ChatGPT (Apps & Connectors / Developer Mode)",
                subtitle = "Remote MCP connector for OpenAI ChatGPT",
                steps = listOf(
                    httpsHint,
                    "In ChatGPT → Settings → Apps & Connectors (or Security / Developer Mode) → Create.",
                    "Paste the https://.../mcp URL below as the MCP Server URL.",
                    authStepNote
                ),
                snippetLabel = if (hasPublicHttps) "ChatGPT HTTPS Connector URL (/mcp)" else "HTTPS Required — Start HTTPS Tunnel First",
                snippetContent = httpsClaudeUrl ?: universalUrl
            ),
            ClientGuideSnippet(
                id = "cursor",
                clientName = "Cursor IDE",
                subtitle = "Streamable HTTP MCP server in ~/.cursor/mcp.json",
                steps = listOf(
                    "In Cursor, open Settings → Tools & Integrations → MCP → New MCP Server (or edit ~/.cursor/mcp.json).",
                    "Paste the JSON snippet below and save.",
                    "Reload Cursor MCP status to see the Android tools turn green."
                ),
                snippetLabel = "Cursor mcp.json",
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
                id = "vscode",
                clientName = "VS Code (GitHub Copilot MCP)",
                subtitle = "Add to .vscode/mcp.json or User Settings",
                steps = listOf(
                    "Open Command Palette → \"MCP: Open User Configuration\" (or create .vscode/mcp.json).",
                    "Paste the JSON block below and save.",
                    "Click Start above the server entry inside VS Code to connect."
                ),
                snippetLabel = "VS Code .vscode/mcp.json",
                snippetContent = """
                    {
                      "servers": {
                        "android-remote": {
                          "type": "http",
                          "url": "$universalUrl"
                        }
                      }
                    }
                """.trimIndent()
            ),
            ClientGuideSnippet(
                id = "windsurf",
                clientName = "Windsurf (Cascade MCP)",
                subtitle = "Paste into ~/.codeium/windsurf/mcp_config.json",
                steps = listOf(
                    "Open Windsurf → Settings → Cascade → View raw config.",
                    "Paste the JSON block below and save, then hit Refresh in Cascade MCP."
                ),
                snippetLabel = "Windsurf mcp_config.json",
                snippetContent = """
                    {
                      "mcpServers": {
                        "android-remote": {
                          "serverUrl": "$universalUrl"
                        }
                      }
                    }
                """.trimIndent()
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
                clientName = "Direct Streamable HTTP URL",
                subtitle = "Canonical single-field MCP URL (/mcp)",
                steps = listOf(
                    "Copy the canonical Streamable HTTP URL below (/mcp) for any modern MCP client.",
                    authStepNote
                ),
                snippetLabel = "Direct MCP Endpoint",
                snippetContent = universalUrl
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
                    append("  -H \"Accept: application/json, text/event-stream\" \\\n")
                    if (endpoint.contains(".ngrok", ignoreCase = true)) {
                        append("  -H \"ngrok-skip-browser-warning: true\" \\\n")
                    }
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
        TunnelMode.NGROK -> "ngrok http --url=<your-static-domain>.ngrok-free.app $port"
        TunnelMode.CLOUDFLARE -> "cloudflared tunnel run --token <YOUR_KEYSTORE_TOKEN>  # Permanent Named Tunnel -> 127.0.0.1:$port"
        TunnelMode.CUSTOM_E2E -> "tailscale funnel --bg $port  # Free permanent *.ts.net HTTPS URL"
        TunnelMode.PERSISTENT_RELAY -> "Built-in 24/7 WSS reverse tunnel -> your free *.workers.dev relay -> 127.0.0.1:$port"
        TunnelMode.BUILT_IN_HTTPS -> "Legacy rotating tunnel disabled by default — use ngrok / Cloudflare Tunnel / Tailscale Funnel"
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
