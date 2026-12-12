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
 * Generates ready-to-paste connection profiles for Claude, ChatGPT, Gemini CLI, Cursor,
 * and tunnel commands, plus executes real loopback JSON-RPC 2.0 verification against the
 * running embedded MCP server.
 */
object ClientConfigGenerator {

    private val testHttp = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun buildClientGuides(
        config: ServerConfig,
        localIp: String,
        liveTunnelUrl: String = ""
    ): List<ClientGuideSnippet> {
        val endpoint = config.mcpEndpoint(localIp, liveTunnelUrl)
        val hasPublicHttps = config.hasPublicHttpsUrl(liveTunnelUrl)
        val extraHeaders = buildList {
            if (config.authMode != AuthMode.OPEN_LAN) {
                add("\"Authorization\": \"Bearer ${config.bearerToken}\"")
            }
            if (config.tunnelMode == TunnelMode.BUILT_IN_HTTPS) {
                add("\"bypass-tunnel-reminder\": \"true\"")
            }
        }
        val authHeaderSnippet = if (extraHeaders.isEmpty()) {
            ""
        } else {
            ",\n        \"headers\": {\n          ${extraHeaders.joinToString(",\n          ")}\n        }"
        }

        val httpsHint = if (hasPublicHttps) {
            "Public HTTPS tunnel is LIVE — paste the URL below directly into the connector."
        } else {
            "Start the MCP Server (with Built-in HTTPS Tunnel enabled) or paste a Cloudflare/ngrok HTTPS URL above so cloud clients can reach your phone."
        }

        val authEndpoint = if (config.authMode == AuthMode.OPEN_LAN) {
            endpoint
        } else {
            "$endpoint?token=${config.bearerToken}"
        }

        return listOf(
            ClientGuideSnippet(
                id = "direct_auth_url",
                clientName = "Direct Authenticated URL (No Headers Needed)",
                subtitle = "Fixes HTTP 401 in clients that only accept a single MCP URL field",
                steps = listOf(
                    httpsHint,
                    "Copy the Authenticated MCP URL below (includes ?token=...) and paste it into any MCP client that does not let you configure an Authorization header or OAuth 2.1.",
                    "If your client supports custom headers instead, send Authorization: Bearer ${config.bearerToken} (or X-API-Key: ${config.bearerToken})."
                ),
                snippetLabel = "Authenticated MCP URL (?token=...)",
                snippetContent = authEndpoint
            ),
            ClientGuideSnippet(
                id = "claude_ai",
                clientName = "Claude.ai & Claude Mobile (Custom Connector)",
                subtitle = "Paste HTTPS Tunnel URL into Settings -> Connectors -> Add custom connector",
                steps = listOf(
                    httpsHint,
                    "In Claude.ai (Web or Mobile), open Settings -> Connectors -> Add custom connector and paste the MCP URL below.",
                    "Approve the 2-digit OAuth verification banner shown on your phone (or use the Authenticated URL above if OAuth is unavailable)."
                ),
                snippetLabel = "Claude Connector URL (/mcp)",
                snippetContent = endpoint
            ),
            ClientGuideSnippet(
                id = "claude_desktop",
                clientName = "Claude Desktop / Claude Code (JSON)",
                subtitle = "Streamable HTTP mcpServers config for claude_desktop_config.json",
                steps = listOf(
                    "Open claude_desktop_config.json (or ~/.claude.json for Claude Code).",
                    "Paste the JSON block below and restart Claude Desktop."
                ),
                snippetLabel = "Claude Desktop mcpServers JSON",
                snippetContent = """
                    {
                      "mcpServers": {
                        "android-remote": {
                          "type": "http",
                          "url": "$endpoint"$authHeaderSnippet
                        }
                      }
                    }
                """.trimIndent()
            ),
            ClientGuideSnippet(
                id = "chatgpt",
                clientName = "ChatGPT (Developer Mode Connector)",
                subtitle = "OAuth 2.1 + PKCE remote MCP connector",
                steps = listOf(
                    httpsHint,
                    "In ChatGPT -> Settings -> Apps & Connectors -> Create, paste the MCP Server URL below.",
                    "Select OAuth authentication and approve the 2-digit verification banner inside Remote MCP."
                ),
                snippetLabel = "ChatGPT Custom Connector URL",
                snippetContent = endpoint
            ),
            ClientGuideSnippet(
                id = "gemini_cli",
                clientName = "Gemini CLI & Code Assist",
                subtitle = "Streamable HTTP MCP server in ~/.gemini/settings.json",
                steps = listOf(
                    "You can also use the built-in Gemini AI Agent tab inside this app with zero setup.",
                    "For Gemini CLI on desktop, paste the JSON below into ~/.gemini/settings.json using either your HTTPS tunnel URL or LAN URL.",
                    "Run `gemini` and ask it to read your Android screen, notifications, or open any app."
                ),
                snippetLabel = "Gemini CLI settings.json",
                snippetContent = """
                    {
                      "mcpServers": {
                        "android-remote": {
                          "httpUrl": "$endpoint"$authHeaderSnippet
                        }
                      }
                    }
                """.trimIndent()
            ),
            ClientGuideSnippet(
                id = "cursor_curl",
                clientName = "Cursor / Windsurf / curl Test",
                subtitle = "Direct JSON-RPC 2.0 Streamable HTTP verification",
                steps = listOf(
                    "Run the curl command below from any computer (via HTTPS tunnel) or same Wi-Fi network.",
                    "Verify the live MCP tools/list JSON-RPC response."
                ),
                snippetLabel = "curl JSON-RPC Test",
                snippetContent = buildString {
                    append("curl -X POST \"$endpoint\" \\\n")
                    append("  -H \"Content-Type: application/json\" \\\n")
                    if (config.tunnelMode == TunnelMode.BUILT_IN_HTTPS) {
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
        TunnelMode.BUILT_IN_HTTPS -> "Runs directly on-device via built-in HTTPS reverse tunnel -> 127.0.0.1:$port"
        TunnelMode.LOCAL_LAN -> "adb forward tcp:$port tcp:$port"
        TunnelMode.CLOUDFLARE -> "cloudflared tunnel --url http://127.0.0.1:$port"
        TunnelMode.NGROK -> "ngrok http $port"
        TunnelMode.CUSTOM_E2E -> "tailscale funnel $port  # or reverse proxy -> https://your-domain/mcp"
    }

    suspend fun runLoopbackSelfTest(config: ServerConfig): LoopbackTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val url = "http://127.0.0.1:${config.port}/mcp"
        try {
            val initPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "initialize")
                put("params", JSONObject().apply {
                    put("protocolVersion", McpJsonRpcHandler.PROTOCOL_VERSION)
                    put("clientInfo", JSONObject().put("name", "self-test").put("version", "1.0"))
                })
            }
            val initReq = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer ${config.bearerToken}")
                .post(initPayload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val serverName = testHttp.newCall(initReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext LoopbackTestResult(
                        false,
                        "HTTP ${resp.code}: ${body.take(120)}",
                        System.currentTimeMillis() - start
                    )
                }
                JSONObject(body).getJSONObject("result").getJSONObject("serverInfo").optString("name", "mcp")
            }

            val listPayload = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 2)
                put("method", "tools/list")
            }
            val listReq = Request.Builder()
                .url(url)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer ${config.bearerToken}")
                .post(listPayload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val toolCount = testHttp.newCall(listReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) 0
                else JSONObject(body).getJSONObject("result").getJSONArray("tools").length()
            }

            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            LoopbackTestResult(
                success = true,
                summary = "Handshake OK ($serverName) • $toolCount tools advertised in ${latency}ms",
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
