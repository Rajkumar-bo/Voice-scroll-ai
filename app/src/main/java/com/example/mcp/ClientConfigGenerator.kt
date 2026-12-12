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

    fun buildClientGuides(config: ServerConfig, localIp: String): List<ClientGuideSnippet> {
        val endpoint = config.mcpEndpoint(localIp)
        val authHeaderSnippet = if (config.authMode == AuthMode.OPEN_LAN) {
            ""
        } else {
            ",\n        \"headers\": {\n          \"Authorization\": \"Bearer ${config.bearerToken}\"\n        }"
        }

        return listOf(
            ClientGuideSnippet(
                id = "claude_ai",
                clientName = "Claude (Web, Mobile & Desktop)",
                subtitle = "Native OAuth 2.1 Custom Connector or Claude Desktop mcpServers",
                steps = listOf(
                    "For Claude.ai / Claude Mobile: start server, expose via HTTPS tunnel, then go to Settings -> Connectors -> Add custom connector.",
                    "Paste the MCP URL below. When prompted, match the 2-digit code shown on this phone.",
                    "For Claude Desktop / Claude Code on LAN: paste the JSON config into claude_desktop_config.json."
                ),
                snippetLabel = "Claude MCP Config (mcpServers)",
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
                    "Enable an HTTPS tunnel (Cloudflare, ngrok, or E2E relay) and paste the HTTPS base URL in Tunnel Config.",
                    "In ChatGPT -> Settings -> Connectors -> Create, enter the MCP Server URL ending in /mcp.",
                    "Select OAuth authentication; approve the 2-digit verification banner inside Remote MCP."
                ),
                snippetLabel = "ChatGPT Custom Connector URL",
                snippetContent = endpoint
            ),
            ClientGuideSnippet(
                id = "gemini_cli",
                clientName = "Gemini CLI & Code Assist",
                subtitle = "Streamable HTTP MCP server in ~/.gemini/settings.json",
                steps = listOf(
                    "Or use the built-in Gemini AI Agent tab right inside this app with zero configuration.",
                    "For Gemini CLI on desktop, add the snippet below to ~/.gemini/settings.json.",
                    "Run `gemini` and ask it to read your Android screen or open any app."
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
                    "Ensure your desktop is on the same Wi-Fi network (or run `adb forward tcp:${config.port} tcp:${config.port}`).",
                    "Run the curl command below to test the live MCP initialize handshake."
                ),
                snippetLabel = "curl JSON-RPC Test",
                snippetContent = buildString {
                    append("curl -X POST \"$endpoint\" \\\n")
                    append("  -H \"Content-Type: application/json\" \\\n")
                    if (config.authMode != AuthMode.OPEN_LAN) {
                        append("  -H \"Authorization: Bearer ${config.bearerToken}\" \\\n")
                    }
                    append("  -d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}'")
                }
            )
        )
    }

    fun tunnelCommandHint(mode: TunnelMode, port: Int): String = when (mode) {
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
