package com.example.service

import com.example.data.HealthWatchdogState
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LocalHealthProbeResult(
    val ok: Boolean,
    val httpCode: Int?,
    val latencyMs: Long,
    val detail: String,
    val errorDetail: String? = null
)

/**
 * Pure, unit-testable helper for the HyperOS port 3080 /health self-watchdog.
 * Verifies both HTTP 2xx status and JSON `"status":"ok"` body on `http://127.0.0.1:<port>/health`,
 * evaluates consecutive failure thresholds, and formats copyable diagnostics.
 */
object HealthWatchdogHelper {
    const val DEFAULT_WATCHDOG_PORT = 3080
    const val DEFAULT_WATCHDOG_INTERVAL_MS = 15_000L
    const val DEFAULT_FAILURE_THRESHOLD = 2
    const val DEFAULT_LOCK_TAG = "RemoteMCP::ContinuousServerLock"
    const val BIND_RETRY_MAX_ATTEMPTS = 4
    val BIND_RETRY_BACKOFF_MS = longArrayOf(300L, 600L, 1_000L, 1_500L)

    fun parseHealthResponse(
        httpCode: Int,
        body: String,
        latencyMs: Long
    ): LocalHealthProbeResult {
        val safeLatency = latencyMs.coerceAtLeast(0L)
        if (httpCode !in 200..299) {
            val err = "HTTP $httpCode from local /health endpoint"
            return LocalHealthProbeResult(
                ok = false,
                httpCode = httpCode,
                latencyMs = safeLatency,
                detail = err,
                errorDetail = err
            )
        }
        val trimmed = body.trim()
        if (trimmed.isEmpty()) {
            return LocalHealthProbeResult(
                ok = true,
                httpCode = httpCode,
                latencyMs = safeLatency,
                detail = "HTTP $httpCode (${safeLatency}ms)"
            )
        }
        val parsed = runCatching { JSONObject(trimmed) }.getOrNull()
        if (parsed == null) {
            val err = "Malformed JSON on /health (${trimmed.take(80)})"
            return LocalHealthProbeResult(
                ok = false,
                httpCode = httpCode,
                latencyMs = safeLatency,
                detail = err,
                errorDetail = err
            )
        }
        val status = parsed.optString("status", "").trim()
        if (status.isNotEmpty() && !status.equals("ok", ignoreCase = true)) {
            val err = "/health reported status=\"$status\""
            return LocalHealthProbeResult(
                ok = false,
                httpCode = httpCode,
                latencyMs = safeLatency,
                detail = err,
                errorDetail = err
            )
        }
        return LocalHealthProbeResult(
            ok = true,
            httpCode = httpCode,
            latencyMs = safeLatency,
            detail = "HTTP $httpCode ok (${safeLatency}ms)"
        )
    }

    fun probeLocalHealth(
        port: Int,
        timeoutMs: Int = 2_500
    ): LocalHealthProbeResult {
        val safePort = port.coerceIn(1, 65535)
        val startedNs = System.nanoTime()
        return try {
            val conn = (URL("http://127.0.0.1:$safePort/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Connection", "close")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..399) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
                parseHealthResponse(code, body, elapsedMs)
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
            val errMsg = t.localizedMessage?.takeIf { it.isNotBlank() }
                ?: t::class.java.simpleName
            LocalHealthProbeResult(
                ok = false,
                httpCode = null,
                latencyMs = elapsedMs,
                detail = "Unreachable 127.0.0.1:$safePort/health ($errMsg)",
                errorDetail = "127.0.0.1:$safePort/health failed: $errMsg"
            )
        }
    }

    fun evaluateTick(
        current: HealthWatchdogState,
        probe: LocalHealthProbeResult,
        watchedPort: Int,
        foregroundActive: Boolean,
        wakeLockHeld: Boolean,
        wifiLockHeld: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD
    ): Pair<HealthWatchdogState, Boolean> {
        val threshold = failureThreshold.coerceAtLeast(1)
        val nextChecks = current.totalChecks + 1
        return if (probe.ok) {
            val nextState = current.copy(
                foregroundActive = foregroundActive,
                wakeLockHeld = wakeLockHeld,
                wifiLockHeld = wifiLockHeld,
                watchedPort = watchedPort,
                healthy = true,
                consecutiveFailures = 0,
                totalChecks = nextChecks,
                lastCheckAtMs = nowMs,
                lastHealthyAtMs = nowMs,
                lastLatencyMs = probe.latencyMs,
                lastStatusCode = probe.httpCode,
                lastError = null
            )
            nextState to false
        } else {
            val nextFailures = current.consecutiveFailures + 1
            val shouldHeal = nextFailures >= threshold
            val nextState = current.copy(
                foregroundActive = foregroundActive,
                wakeLockHeld = wakeLockHeld,
                wifiLockHeld = wifiLockHeld,
                watchedPort = watchedPort,
                healthy = false,
                consecutiveFailures = if (shouldHeal) 0 else nextFailures,
                totalChecks = nextChecks,
                healRestartCount = if (shouldHeal) current.healRestartCount + 1 else current.healRestartCount,
                lastCheckAtMs = nowMs,
                lastHealAtMs = if (shouldHeal) nowMs else current.lastHealAtMs,
                lastLatencyMs = probe.latencyMs,
                lastStatusCode = probe.httpCode,
                lastError = probe.errorDetail ?: probe.detail
            )
            nextState to shouldHeal
        }
    }

    fun buildErrorReport(state: HealthWatchdogState): String = buildString {
        appendLine("HyperOS Port ${state.watchedPort} Guard Report")
        appendLine("Foreground Service: ${if (state.foregroundActive) "ACTIVE" else "INACTIVE"}")
        appendLine("PARTIAL_WAKE_LOCK (${state.wakeLockTag}): ${if (state.wakeLockHeld) "HELD" else "NOT HELD"}")
        appendLine("Wi-Fi Low-Latency Lock: ${if (state.wifiLockHeld) "HELD" else "NOT HELD"}")
        appendLine("/health Watchdog: ${if (state.healthy) "OK" else "FAILING"} (checks=${state.totalChecks}, heals=${state.healRestartCount})")
        state.lastLatencyMs?.let { appendLine("Last Probe Latency: ${it}ms (HTTP ${state.lastStatusCode ?: "--"})") }
        if (!state.lastError.isNullOrBlank()) {
            appendLine("Error: ${state.lastError}")
        }
    }.trim()
}
