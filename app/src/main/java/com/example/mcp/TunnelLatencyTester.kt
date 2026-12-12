package com.example.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

enum class ConnectionHealthState(val label: String) {
    OFFLINE("STANDBY"),
    CONNECTING("CONNECTING"),
    CHECKING("PINGING"),
    ONLINE("ONLINE"),
    DEGRADED("SLOW / WARN"),
    ERROR("UNREACHABLE")
}

data class LatencySample(
    val timestampMs: Long = System.currentTimeMillis(),
    val latencyMs: Long?,
    val httpCode: Int?,
    val reachable: Boolean,
    val detail: String
)

data class TunnelProbeState(
    val targetBaseUrl: String = "",
    val isPublicTunnel: Boolean = false,
    val health: ConnectionHealthState = ConnectionHealthState.OFFLINE,
    val isProbing: Boolean = false,
    val autoMonitorEnabled: Boolean = true,
    val lastLatencyMs: Long? = null,
    val avgLatencyMs: Long? = null,
    val minLatencyMs: Long? = null,
    val maxLatencyMs: Long? = null,
    val lastHttpCode: Int? = null,
    val lastCheckedAtMs: Long? = null,
    val lastMessage: String = "Start MCP Server or configure a tunnel URL to test latency.",
    val history: List<LatencySample> = emptyList()
)

/**
 * Probes the configured MCP tunnel/server /health endpoint over HTTP(S)
 * and measures true end-to-end round-trip latency.
 */
object TunnelLatencyTester {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun probeEndpoint(baseUrl: String): LatencySample = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (!isValidHttpUrl(cleanBase)) {
            return@withContext LatencySample(
                latencyMs = null,
                httpCode = null,
                reachable = false,
                detail = "Invalid tunnel URL (must start with http:// or https://)"
            )
        }

        val probeUrl = "$cleanBase/health"
        val request = Request.Builder()
            .url(probeUrl)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .header("Bypass-Tunnel-Reminder", "true")
            .header("User-Agent", "RemoteMCP-LatencyTester/1.0")
            .get()
            .build()

        val startNs = System.nanoTime()
        try {
            client.newCall(request).execute().use { resp ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val parsedStatus = runCatching { JSONObject(body).optString("status", "") }.getOrDefault("")
                    val detail = if (parsedStatus.equals("ok", ignoreCase = true)) {
                        "HTTP ${resp.code} OK • MCP /health verified (${elapsedMs}ms)"
                    } else {
                        "HTTP ${resp.code} reachable (${elapsedMs}ms)"
                    }
                    LatencySample(
                        latencyMs = elapsedMs,
                        httpCode = resp.code,
                        reachable = true,
                        detail = detail
                    )
                } else {
                    LatencySample(
                        latencyMs = elapsedMs,
                        httpCode = resp.code,
                        reachable = false,
                        detail = "HTTP ${resp.code} ${resp.message.ifBlank { "error" }} (${elapsedMs}ms)"
                    )
                }
            }
        } catch (e: Exception) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            LatencySample(
                latencyMs = null,
                httpCode = null,
                reachable = false,
                detail = "${e.javaClass.simpleName}: ${e.localizedMessage ?: "Connection failed"} (${elapsedMs}ms)"
            )
        }
    }

    private fun isValidHttpUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }
}
