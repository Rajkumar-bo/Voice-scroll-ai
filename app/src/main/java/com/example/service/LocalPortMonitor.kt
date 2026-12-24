package com.example.service

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL

data class MonitoredPortEntry(
    val port: Int,
    val label: String = ""
)

enum class PortProbeState {
    CHECKING,
    HTTP_OK,
    HTTP_ERROR,
    TCP_OPEN,
    OFFLINE
}

data class PortProbeResult(
    val entry: MonitoredPortEntry,
    val state: PortProbeState,
    val httpCode: Int? = null,
    val latencyMs: Long? = null,
    val detail: String = "",
    val checkedAtMs: Long = System.currentTimeMillis()
)

/**
 * Loopback-only (127.0.0.1) custom port monitor for Termux and local services such as dsh (3080).
 * Never follows redirects or upgrades http:// to https://, avoiding TLS confusion and SSRF risk.
 */
object LocalPortMonitor {

    private const val PREFS_NAME = "local_port_monitor_prefs"
    private const val KEY_PORTS_JSON = "monitored_ports_json"
    private const val LOOPBACK_HOST = "127.0.0.1"
    const val MAX_MONITORED_PORTS = 12
    const val DEFAULT_DSH_PORT = 3080

    val DEFAULT_PORTS: List<MonitoredPortEntry> = listOf(
        MonitoredPortEntry(port = DEFAULT_DSH_PORT, label = "dsh / Local Web")
    )

    fun localHttpUrl(port: Int): String = "http://$LOOPBACK_HOST:$port"

    /**
     * Parses a port string such as "3080", "127.0.0.1:3080", or "http://localhost:3080/health".
     * Returns null if out of valid TCP range (1..65535) or malformed.
     */
    fun parsePortInput(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val direct = trimmed.toIntOrNull()
        if (direct != null) {
            return direct.takeIf { it in 1..65535 }
        }
        val candidate = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val parsedPort = runCatching {
            URL(candidate).port
        }.getOrNull() ?: return null
        return parsedPort.takeIf { it in 1..65535 }
    }

    fun loadPorts(context: Context): List<MonitoredPortEntry> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_PORTS_JSON, null) ?: return DEFAULT_PORTS
        return parsePortsJson(rawJson).ifEmpty { DEFAULT_PORTS }
    }

    fun savePorts(context: Context, ports: List<MonitoredPortEntry>) {
        val sanitized = ports
            .filter { it.port in 1..65535 }
            .distinctBy { it.port }
            .take(MAX_MONITORED_PORTS)
        val array = JSONArray()
        sanitized.forEach { entry ->
            array.put(
                JSONObject()
                    .put("port", entry.port)
                    .put("label", entry.label.trim().take(32))
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PORTS_JSON, array.toString())
            .apply()
    }

    internal fun parsePortsJson(rawJson: String): List<MonitoredPortEntry> {
        return runCatching {
            val array = JSONArray(rawJson)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val port = obj.optInt("port", -1)
                    if (port in 1..65535) {
                        val label = obj.optString("label", "").trim().take(32)
                        add(MonitoredPortEntry(port = port, label = label))
                    }
                }
            }.distinctBy { it.port }.take(MAX_MONITORED_PORTS)
        }.getOrDefault(emptyList())
    }

    suspend fun probeAll(
        entries: List<MonitoredPortEntry>,
        connectTimeoutMs: Int = 900,
        readTimeoutMs: Int = 1200
    ): List<PortProbeResult> = coroutineScope {
        entries.map { entry ->
            async(Dispatchers.IO) {
                probePort(
                    entry = entry,
                    connectTimeoutMs = connectTimeoutMs,
                    readTimeoutMs = readTimeoutMs
                )
            }
        }.awaitAll()
    }

    suspend fun probePort(
        entry: MonitoredPortEntry,
        connectTimeoutMs: Int = 900,
        readTimeoutMs: Int = 1200
    ): PortProbeResult = withContext(Dispatchers.IO) {
        if (entry.port !in 1..65535) {
            return@withContext PortProbeResult(
                entry = entry,
                state = PortProbeState.OFFLINE,
                detail = "Invalid port number"
            )
        }

        val tcpStartNs = System.nanoTime()
        val tcpResult = runCatching {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(LOOPBACK_HOST, entry.port), connectTimeoutMs)
            }
        }
        val tcpLatencyMs = ((System.nanoTime() - tcpStartNs) / 1_000_000L).coerceAtLeast(1L)

        if (tcpResult.isFailure) {
            val ex = tcpResult.exceptionOrNull()
            val detail = when (ex) {
                is ConnectException -> "Closed — service stopped or killed by HyperOS"
                is SocketTimeoutException -> "Timed out after ${connectTimeoutMs}ms"
                else -> ex?.message?.take(64) ?: "Unreachable on 127.0.0.1"
            }
            return@withContext PortProbeResult(
                entry = entry,
                state = PortProbeState.OFFLINE,
                latencyMs = tcpLatencyMs,
                detail = detail
            )
        }

        val httpStartNs = System.nanoTime()
        val httpCode = runCatching {
            val code = sendLoopbackHttpRequest(entry.port, "HEAD", connectTimeoutMs, readTimeoutMs)
            if (code == 405 || code == 501) {
                sendLoopbackHttpRequest(entry.port, "GET", connectTimeoutMs, readTimeoutMs)
            } else {
                code
            }
        }
        val httpLatencyMs = ((System.nanoTime() - httpStartNs) / 1_000_000L).coerceAtLeast(1L)

        if (httpCode.isSuccess) {
            val code = httpCode.getOrThrow()
            val (state, detail) = when {
                code in 200..299 -> PortProbeState.HTTP_OK to "Plain HTTP $code ready"
                code in 300..399 -> PortProbeState.HTTP_OK to "Plain HTTP $code redirect"
                code in 400..499 -> PortProbeState.HTTP_ERROR to "HTTP $code — service alive"
                code == 502 -> PortProbeState.HTTP_ERROR to "HTTP 502 — upstream closed"
                code in 500..599 -> PortProbeState.HTTP_ERROR to "HTTP $code — server error"
                else -> PortProbeState.TCP_OPEN to "HTTP $code response"
            }
            PortProbeResult(
                entry = entry,
                state = state,
                httpCode = code,
                latencyMs = httpLatencyMs,
                detail = detail
            )
        } else {
            val detail = when (httpCode.exceptionOrNull()) {
                is SocketTimeoutException -> "TCP open — HTTP read timed out"
                is IOException -> "TCP open — non-HTTP or reset"
                else -> "TCP open on 127.0.0.1:${entry.port}"
            }
            PortProbeResult(
                entry = entry,
                state = PortProbeState.TCP_OPEN,
                latencyMs = tcpLatencyMs,
                detail = detail
            )
        }
    }

    private fun sendLoopbackHttpRequest(
        port: Int,
        method: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Int {
        val url = URL("http://$LOOPBACK_HOST:$port/")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            setRequestProperty("Connection", "close")
            setRequestProperty("User-Agent", "RemoteMCP-PortMonitor/1.0")
        }
        return try {
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }
}
