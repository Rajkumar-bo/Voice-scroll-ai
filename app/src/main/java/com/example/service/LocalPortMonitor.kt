package com.example.service

import android.content.Context
import android.os.Build
import com.example.data.AppStateRegistry
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogSeverity
import com.example.data.TunnelStatus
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MonitoredPortEntry(
    val port: Int,
    val label: String = "",
    val restartCommand: String = "",
    val autoRestart: Boolean = false,
    val healthPath: String = "",
    val notes: String = ""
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

data class PortFailureState(
    val port: Int,
    val consecutiveFailures: Int = 0,
    val isPaused: Boolean = false,
    val lastAttemptAtMs: Long? = null,
    val lastOutcomeDetail: String = ""
)

data class PortRecoveryRecord(
    val timestampMs: Long,
    val port: Int,
    val label: String,
    val success: Boolean,
    val manual: Boolean,
    val detail: String
)

data class PortServicePreset(
    val shortName: String,
    val port: Int,
    val label: String,
    val restartCommand: String
)

data class RecoveryCheckStatus(
    val lastRebootResetAtMs: Long? = null,
    val lastRebootResetCount: Int = 0,
    val lastNetworkCheckAtMs: Long? = null,
    val lastNetworkCheckSummary: String = ""
)

data class PortImportResult(
    val ports: List<MonitoredPortEntry>,
    val skippedCount: Int = 0,
    val disabledAutoRestartCount: Int = 0
)

enum class PortImportMode {
    MERGE,
    REPLACE
}

data class PortUptimeStats(
    val port: Int,
    val totalProbes: Int = 0,
    val onlineProbes: Int = 0,
    val lastOnlineAtMs: Long? = null
) {
    val uptimePercent: Int?
        get() = if (totalProbes <= 0) null else ((onlineProbes * 100L) / totalProbes).toInt().coerceIn(0, 100)
}

/**
 * Loopback-only (127.0.0.1) custom port monitor for Termux and local services such as dsh (3080).
 * Never follows redirects or upgrades http:// to https://, avoiding TLS confusion and SSRF risk.
 * Supports optional user-configured Termux bridge auto-restart commands with cooldown protection,
 * a 3-strike pause circuit-breaker (automatically reset on device reboot), quick presets,
 * uptime/last-seen stats, safe JSON export/import, recovery history, and a shareable diagnostic summary.
 */
object LocalPortMonitor {

    private const val PREFS_NAME = "local_port_monitor_prefs"
    private const val KEY_PORTS_JSON = "monitored_ports_json"
    private const val KEY_FAILURE_STATES_JSON = "port_failure_states_json"
    private const val KEY_RECOVERY_HISTORY_JSON = "port_recovery_history_json"
    private const val KEY_UPTIME_STATS_JSON = "port_uptime_stats_json"
    private const val KEY_LAST_REBOOT_RESET_MS = "last_reboot_reset_ms"
    private const val KEY_LAST_REBOOT_RESET_COUNT = "last_reboot_reset_count"
    private const val KEY_LAST_NET_CHECK_MS = "last_network_check_ms"
    private const val KEY_LAST_NET_CHECK_SUMMARY = "last_network_check_summary"
    private const val KEY_MONITOR_INTERVAL_MS = "background_monitor_interval_ms"
    private const val LOOPBACK_HOST = "127.0.0.1"
    const val MAX_MONITORED_PORTS = 12
    const val MAX_RECOVERY_HISTORY = 25
    const val MAX_CONSECUTIVE_FAILURES = 3
    const val DEFAULT_DSH_PORT = 3080
    const val AUTO_RESTART_COOLDOWN_MS = 90_000L
    const val MAX_RESTART_CMD_LENGTH = 240
    const val MAX_HEALTH_PATH_LENGTH = 120
    const val MAX_NOTES_LENGTH = 160
    const val DEFAULT_MONITOR_INTERVAL_MS = 45_000L

    val MONITOR_INTERVAL_OPTIONS: List<Pair<Long, String>> = listOf(
        30_000L to "30s",
        45_000L to "45s",
        120_000L to "2m",
        300_000L to "5m"
    )

    val SERVICE_PRESETS: List<PortServicePreset> = listOf(
        PortServicePreset("dsh", 3080, "dsh / Local Web", "cd ~/dsh && npm start"),
        PortServicePreset("Node", 3000, "Node.js", "node server.js"),
        PortServicePreset("Python", 8000, "Python HTTP", "python3 -m http.server 8000"),
        PortServicePreset("SSH", 8022, "Termux SSH", "sshd")
    )

    val DEFAULT_PORTS: List<MonitoredPortEntry> = listOf(
        MonitoredPortEntry(port = DEFAULT_DSH_PORT, label = "dsh / Local Web")
    )

    /**
     * Normalizes an optional loopback HTTP health check path (e.g. "health" -> "/health").
     * Rejects schemes, host prefixes, backslashes, and control characters to keep probes strictly on 127.0.0.1.
     */
    fun normalizeHealthPath(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[\\r\\n\\t]"), "")
        if (cleaned.isEmpty()) return ""
        if (cleaned.contains("://") || cleaned.startsWith("//") || cleaned.contains("\\") || cleaned.contains("@")) {
            return ""
        }
        val withSlash = if (cleaned.startsWith("/")) cleaned else "/$cleaned"
        if (withSlash.startsWith("//")) return ""
        return withSlash.take(MAX_HEALTH_PATH_LENGTH)
    }

    fun formatIntervalLabel(intervalMs: Long): String =
        MONITOR_INTERVAL_OPTIONS.firstOrNull { it.first == intervalMs }?.second ?: "45s"

    fun loadMonitorIntervalMs(context: Context): Long {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_MONITOR_INTERVAL_MS, DEFAULT_MONITOR_INTERVAL_MS)
        return MONITOR_INTERVAL_OPTIONS.firstOrNull { it.first == raw }?.first ?: DEFAULT_MONITOR_INTERVAL_MS
    }

    fun saveMonitorIntervalMs(context: Context, intervalMs: Long): Long {
        val valid = MONITOR_INTERVAL_OPTIONS.firstOrNull { it.first == intervalMs }?.first
            ?: DEFAULT_MONITOR_INTERVAL_MS
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_MONITOR_INTERVAL_MS, valid)
            .apply()
        return valid
    }

    fun movePort(
        ports: List<MonitoredPortEntry>,
        fromIndex: Int,
        toIndex: Int
    ): List<MonitoredPortEntry> {
        if (fromIndex !in ports.indices || toIndex !in ports.indices || fromIndex == toIndex) {
            return ports
        }
        val mutable = ports.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun localHttpUrl(port: Int): String = "http://$LOOPBACK_HOST:$port"

    /**
     * Guards automatic Termux restarts with a minimum cooldown and circuit-breaker pause flag.
     */
    fun shouldAttemptAutoRestart(
        entry: MonitoredPortEntry,
        lastAttemptAtMs: Long?,
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = AUTO_RESTART_COOLDOWN_MS,
        isPaused: Boolean = false,
        consecutiveFailures: Int = 0
    ): Boolean {
        if (!entry.autoRestart || entry.restartCommand.isBlank()) return false
        if (isPaused || consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) return false
        if (lastAttemptAtMs == null || lastAttemptAtMs <= 0L) return true
        return (nowMs - lastAttemptAtMs) >= cooldownMs
    }

    fun shouldAttemptAutoRestart(
        entry: MonitoredPortEntry,
        failureState: PortFailureState?,
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = AUTO_RESTART_COOLDOWN_MS
    ): Boolean = shouldAttemptAutoRestart(
        entry = entry,
        lastAttemptAtMs = failureState?.lastAttemptAtMs,
        nowMs = nowMs,
        cooldownMs = cooldownMs,
        isPaused = failureState?.isPaused ?: false,
        consecutiveFailures = failureState?.consecutiveFailures ?: 0
    )

    /**
     * Formats concise persistent notification status text combining live tunnel state
     * and monitored local port health counts.
     */
    fun formatNotificationStatusText(
        tunnelStatus: TunnelStatus,
        totalPorts: Int,
        onlinePorts: Int,
        pausedPorts: Int = 0,
        fallbackEndpoint: String = ""
    ): String {
        val tunnelLabel = when (tunnelStatus) {
            TunnelStatus.CONNECTED -> "Tunnel: Live"
            TunnelStatus.CONNECTING -> "Tunnel: Connecting"
            TunnelStatus.ERROR -> "Tunnel: Error"
            TunnelStatus.IDLE -> "Tunnel: Off"
        }
        if (totalPorts <= 0) {
            return if (fallbackEndpoint.isNotBlank()) "$tunnelLabel • $fallbackEndpoint" else tunnelLabel
        }
        val safeOnline = onlinePorts.coerceIn(0, totalPorts)
        val pausedSuffix = if (pausedPorts > 0) " • $pausedPorts paused" else ""
        return "$tunnelLabel • Ports: $safeOnline/$totalPorts online$pausedSuffix"
    }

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
                    .put("restartCommand", entry.restartCommand.trim().take(MAX_RESTART_CMD_LENGTH))
                    .put("autoRestart", entry.autoRestart)
                    .put("healthPath", normalizeHealthPath(entry.healthPath))
                    .put("notes", entry.notes.trim().take(MAX_NOTES_LENGTH))
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PORTS_JSON, array.toString())
            .apply()
        AppStateRegistry.bumpMonitoredPortsRevision()
    }

    fun loadFailureStates(context: Context): Map<Int, PortFailureState> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_FAILURE_STATES_JSON, null) ?: return emptyMap()
        return runCatching {
            val array = JSONArray(rawJson)
            buildMap {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val port = obj.optInt("port", -1)
                    if (port in 1..65535) {
                        val lastAttempt = obj.optLong("lastAttemptAtMs", 0L).takeIf { it > 0L }
                        put(
                            port,
                            PortFailureState(
                                port = port,
                                consecutiveFailures = obj.optInt("consecutiveFailures", 0).coerceAtLeast(0),
                                isPaused = obj.optBoolean("isPaused", false),
                                lastAttemptAtMs = lastAttempt,
                                lastOutcomeDetail = obj.optString("lastOutcomeDetail", "").take(140)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveFailureStates(context: Context, states: Map<Int, PortFailureState>) {
        val array = JSONArray()
        states.values.forEach { st ->
            array.put(
                JSONObject()
                    .put("port", st.port)
                    .put("consecutiveFailures", st.consecutiveFailures)
                    .put("isPaused", st.isPaused)
                    .put("lastAttemptAtMs", st.lastAttemptAtMs ?: 0L)
                    .put("lastOutcomeDetail", st.lastOutcomeDetail.take(140))
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAILURE_STATES_JSON, array.toString())
            .apply()
    }

    fun loadRecoveryHistory(context: Context): List<PortRecoveryRecord> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_RECOVERY_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(rawJson)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val port = obj.optInt("port", -1)
                    if (port in 1..65535) {
                        add(
                            PortRecoveryRecord(
                                timestampMs = obj.optLong("timestampMs", 0L),
                                port = port,
                                label = obj.optString("label", "").take(32),
                                success = obj.optBoolean("success", false),
                                manual = obj.optBoolean("manual", false),
                                detail = obj.optString("detail", "").take(140)
                            )
                        )
                    }
                }
            }.sortedByDescending { it.timestampMs }.take(MAX_RECOVERY_HISTORY)
        }.getOrDefault(emptyList())
    }

    private fun saveRecoveryHistory(context: Context, records: List<PortRecoveryRecord>) {
        val array = JSONArray()
        records.sortedByDescending { it.timestampMs }.take(MAX_RECOVERY_HISTORY).forEach { rec ->
            array.put(
                JSONObject()
                    .put("timestampMs", rec.timestampMs)
                    .put("port", rec.port)
                    .put("label", rec.label.take(32))
                    .put("success", rec.success)
                    .put("manual", rec.manual)
                    .put("detail", rec.detail.take(140))
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECOVERY_HISTORY_JSON, array.toString())
            .apply()
    }

    /**
     * Records a restart attempt outcome, updates per-port consecutive failure tracking,
     * and pauses automatic restarts after MAX_CONSECUTIVE_FAILURES failed attempts.
     */
    fun recordRestartOutcome(
        context: Context,
        entry: MonitoredPortEntry,
        success: Boolean,
        manual: Boolean,
        detail: String,
        nowMs: Long = System.currentTimeMillis()
    ): PortFailureState {
        val states = loadFailureStates(context).toMutableMap()
        val prev = states[entry.port] ?: PortFailureState(port = entry.port)
        val cleanDetail = detail.replace(Regex("\\s+"), " ").trim().take(140)
        val next = if (success) {
            PortFailureState(
                port = entry.port,
                consecutiveFailures = 0,
                isPaused = false,
                lastAttemptAtMs = nowMs,
                lastOutcomeDetail = cleanDetail
            )
        } else {
            val failures = prev.consecutiveFailures + 1
            val shouldPause = !manual && failures >= MAX_CONSECUTIVE_FAILURES
            PortFailureState(
                port = entry.port,
                consecutiveFailures = failures,
                isPaused = shouldPause || (prev.isPaused && !manual),
                lastAttemptAtMs = nowMs,
                lastOutcomeDetail = cleanDetail
            )
        }
        states[entry.port] = next
        saveFailureStates(context, states)

        val history = loadRecoveryHistory(context).toMutableList()
        history.add(
            0,
            PortRecoveryRecord(
                timestampMs = nowMs,
                port = entry.port,
                label = entry.label.ifBlank { "127.0.0.1:${entry.port}" },
                success = success,
                manual = manual,
                detail = cleanDetail
            )
        )
        saveRecoveryHistory(context, history.take(MAX_RECOVERY_HISTORY))
        return next
    }

    /**
     * Clears failure counter and paused flag once a monitored port comes back online.
     */
    fun markPortOnline(context: Context, port: Int) {
        val states = loadFailureStates(context)
        val existing = states[port] ?: return
        if (existing.consecutiveFailures == 0 && !existing.isPaused) return
        val mutable = states.toMutableMap()
        mutable[port] = existing.copy(consecutiveFailures = 0, isPaused = false)
        saveFailureStates(context, mutable)
    }

    /**
     * Manually resumes auto-restart for a port that hit the 3-strike pause circuit-breaker.
     */
    fun resumeAutoRestart(context: Context, port: Int) {
        val states = loadFailureStates(context)
        val existing = states[port] ?: return
        val mutable = states.toMutableMap()
        mutable[port] = existing.copy(consecutiveFailures = 0, isPaused = false)
        saveFailureStates(context, mutable)
    }

    fun clearRecoveryHistory(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_RECOVERY_HISTORY_JSON)
            .apply()
    }

    /**
     * Resets all paused auto-restart port circuit-breakers after a phone reboot.
     * Returns the number of ports that had pause/failure state cleared.
     */
    fun resetAllPausedPortsOnReboot(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        val states = loadFailureStates(context)
        var resetCount = 0
        val updated = states.mapValues { (_, st) ->
            if (st.isPaused || st.consecutiveFailures > 0) {
                if (st.isPaused) resetCount++
                st.copy(consecutiveFailures = 0, isPaused = false, lastAttemptAtMs = null)
            } else {
                st
            }
        }
        saveFailureStates(context, updated)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_REBOOT_RESET_MS, nowMs)
            .putInt(KEY_LAST_REBOOT_RESET_COUNT, resetCount)
            .apply()
        return resetCount
    }

    fun recordNetworkRecoveryCheck(
        context: Context,
        summary: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_NET_CHECK_MS, nowMs)
            .putString(KEY_LAST_NET_CHECK_SUMMARY, summary.trim().take(120))
            .apply()
    }

    fun loadRecoveryCheckStatus(context: Context): RecoveryCheckStatus {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RecoveryCheckStatus(
            lastRebootResetAtMs = prefs.getLong(KEY_LAST_REBOOT_RESET_MS, 0L).takeIf { it > 0L },
            lastRebootResetCount = prefs.getInt(KEY_LAST_REBOOT_RESET_COUNT, 0),
            lastNetworkCheckAtMs = prefs.getLong(KEY_LAST_NET_CHECK_MS, 0L).takeIf { it > 0L },
            lastNetworkCheckSummary = prefs.getString(KEY_LAST_NET_CHECK_SUMMARY, "").orEmpty()
        )
    }

    fun loadUptimeStats(context: Context): Map<Int, PortUptimeStats> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawJson = prefs.getString(KEY_UPTIME_STATS_JSON, null) ?: return emptyMap()
        return runCatching {
            val array = JSONArray(rawJson)
            buildMap {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val port = obj.optInt("port", -1)
                    if (port in 1..65535) {
                        put(
                            port,
                            PortUptimeStats(
                                port = port,
                                totalProbes = obj.optInt("totalProbes", 0).coerceAtLeast(0),
                                onlineProbes = obj.optInt("onlineProbes", 0).coerceAtLeast(0),
                                lastOnlineAtMs = obj.optLong("lastOnlineAtMs", 0L).takeIf { it > 0L }
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveUptimeStats(context: Context, stats: Map<Int, PortUptimeStats>) {
        val array = JSONArray()
        stats.values.forEach { st ->
            array.put(
                JSONObject()
                    .put("port", st.port)
                    .put("totalProbes", st.totalProbes)
                    .put("onlineProbes", st.onlineProbes)
                    .put("lastOnlineAtMs", st.lastOnlineAtMs ?: 0L)
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UPTIME_STATS_JSON, array.toString())
            .apply()
    }

    /**
     * Updates rolling probe counts and last-seen online timestamp for each probed port.
     */
    fun recordProbeStats(
        context: Context,
        results: List<PortProbeResult>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<Int, PortUptimeStats> {
        if (results.isEmpty()) return loadUptimeStats(context)
        val current = loadUptimeStats(context).toMutableMap()
        results.forEach { result ->
            if (result.state == PortProbeState.CHECKING) return@forEach
            val port = result.entry.port
            if (port !in 1..65535) return@forEach
            val prev = current[port] ?: PortUptimeStats(port = port)
            val isOnline = result.state != PortProbeState.OFFLINE
            current[port] = prev.copy(
                totalProbes = (prev.totalProbes + 1).coerceAtMost(10_000),
                onlineProbes = (prev.onlineProbes + if (isOnline) 1 else 0).coerceAtMost(10_000),
                lastOnlineAtMs = if (isOnline) nowMs else prev.lastOnlineAtMs
            )
        }
        saveUptimeStats(context, current)
        return current
    }

    fun clearUptimeStats(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_UPTIME_STATS_JSON)
            .apply()
    }

    /**
     * Merges safely imported ports into the user's existing monitored list without overwriting
     * or stripping settings on ports already present. Returns (mergedList, newlyAddedCount).
     */
    fun mergeImportedPorts(
        existing: List<MonitoredPortEntry>,
        imported: List<MonitoredPortEntry>
    ): Pair<List<MonitoredPortEntry>, Int> {
        val result = existing.toMutableList()
        val seen = existing.map { it.port }.toMutableSet()
        var added = 0
        for (entry in imported) {
            if (result.size >= MAX_MONITORED_PORTS) break
            if (entry.port in 1..65535 && seen.add(entry.port)) {
                result += entry.copy(restartCommand = "", autoRestart = false)
                added++
            }
        }
        return result to added
    }

    /**
     * Builds a concise, secret-free plain-text crash and recovery summary ready for one-tap sharing.
     */
    fun buildShareableRecoverySummary(
        memory: DeviceMemorySnapshot,
        tunnelStatus: TunnelStatus,
        activeRelayLabel: String,
        tunnelError: String?,
        ports: List<MonitoredPortEntry>,
        probeResults: Map<Int, PortProbeResult>,
        failureStates: Map<Int, PortFailureState>,
        recoveryHistory: List<PortRecoveryRecord>,
        recentLogs: List<TelemetryEventLog>,
        checkStatus: RecoveryCheckStatus = RecoveryCheckStatus(),
        failoverState: RelayFailoverState = RelayFailoverState(),
        uptimeStats: Map<Int, PortUptimeStats> = emptyMap()
    ): String {
        val fmt = SimpleDateFormat("MMM dd HH:mm:ss", Locale.US)
        return buildString {
            appendLine("Remote MCP Crash & Recovery Summary")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
            val ramLine = when {
                memory.availableRamMb != null && memory.totalRamMb != null ->
                    "${memory.availableRamMb} / ${memory.totalRamMb} MB free"
                memory.availableRamMb != null -> "${memory.availableRamMb} MB free"
                else -> "unknown"
            }
            appendLine("RAM: $ramLine (lowMemory=${memory.isLowMemory})")
            val relayPart = activeRelayLabel.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""
            appendLine("Tunnel: ${tunnelStatus.name}$relayPart")
            if (!tunnelError.isNullOrBlank()) {
                appendLine("Tunnel Error: ${tunnelError.take(180)}")
            }
            if (failoverState.totalSwitches > 0 || failoverState.consecutiveDrops > 0) {
                val lastSwitchPart = failoverState.lastSwitchAtMs?.let { ts ->
                    " • last ${fmt.format(Date(ts))}: ${failoverState.fromRelay} -> ${failoverState.toRelay}"
                }.orEmpty()
                appendLine(
                    "Relay Failover: drops=${failoverState.consecutiveDrops}/${TunnelFailoverController.DROP_THRESHOLD_BEFORE_SWITCH} • switches=${failoverState.totalSwitches}$lastSwitchPart"
                )
            }
            checkStatus.lastRebootResetAtMs?.let { ts ->
                appendLine("Last Reboot Reset: ${fmt.format(Date(ts))} (paused reset=${checkStatus.lastRebootResetCount})")
            }
            checkStatus.lastNetworkCheckAtMs?.let { ts ->
                val detail = checkStatus.lastNetworkCheckSummary.ifBlank { "checked" }
                appendLine("Last Network Check: ${fmt.format(Date(ts))} — $detail")
            }
            appendLine()
            appendLine("Monitored Local Ports (${ports.size}):")
            if (ports.isEmpty()) {
                appendLine("- None configured")
            } else {
                ports.forEach { entry ->
                    val probe = probeResults[entry.port]
                    val fs = failureStates[entry.port]
                    val up = uptimeStats[entry.port]
                    val stateLabel = probe?.state?.name ?: "UNCHECKED"
                    val latency = probe?.latencyMs?.let { " ${it}ms" } ?: ""
                    val pausedFlag = when {
                        fs?.isPaused == true -> " [PAUSED ${fs.consecutiveFailures}/$MAX_CONSECUTIVE_FAILURES]"
                        (fs?.consecutiveFailures ?: 0) > 0 -> " [fails=${fs?.consecutiveFailures}/$MAX_CONSECUTIVE_FAILURES]"
                        entry.autoRestart && entry.restartCommand.isNotBlank() -> " [AUTO-HEAL]"
                        else -> ""
                    }
                    val uptimePart = up?.uptimePercent?.let { pct ->
                        val seen = up.lastOnlineAtMs?.let { ", last seen ${fmt.format(Date(it))}" } ?: ", never online"
                        " [uptime $pct% (${up.onlineProbes}/${up.totalProbes})$seen]"
                    }.orEmpty()
                    val lbl = entry.label.ifBlank { "127.0.0.1" }
                    val pathPart = normalizeHealthPath(entry.healthPath).takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
                    val notesPart = entry.notes.trim().takeIf { it.isNotEmpty() }?.let { " — ${it.take(80)}" }.orEmpty()
                    appendLine("- :${entry.port}$pathPart ($lbl): $stateLabel$latency$pausedFlag$uptimePart$notesPart")
                }
            }
            appendLine()
            appendLine("Recent Restart Attempts (${minOf(recoveryHistory.size, 8)}):")
            if (recoveryHistory.isEmpty()) {
                appendLine("- None recorded")
            } else {
                recoveryHistory.take(8).forEach { rec ->
                    val ts = fmt.format(Date(rec.timestampMs))
                    val outcome = if (rec.success) "OK" else "FAIL"
                    val trigger = if (rec.manual) "MANUAL" else "AUTO"
                    appendLine("- [$ts] :${rec.port} $outcome ($trigger): ${rec.detail.take(100)}")
                }
            }
            val warnLogs = recentLogs.filter { it.severity != TelemetryLogSeverity.INFO }.take(5)
            if (warnLogs.isNotEmpty()) {
                appendLine()
                appendLine("Recent Errors/Warnings (${warnLogs.size}):")
                warnLogs.forEach { log ->
                    val ts = fmt.format(Date(log.timestampMs))
                    appendLine("- [$ts] ${log.severity.name}: ${log.title} — ${log.message.take(100)}")
                }
            }
        }.trimEnd()
    }

    /**
     * Exports monitored ports as portable JSON with restart commands stripped and auto-restart
     * explicitly turned off so backups never leak or auto-execute shell commands.
     */
    fun exportPortsJsonSafe(ports: List<MonitoredPortEntry>): String {
        val array = JSONArray()
        ports
            .filter { it.port in 1..65535 }
            .distinctBy { it.port }
            .take(MAX_MONITORED_PORTS)
            .forEach { entry ->
                array.put(
                    JSONObject()
                        .put("port", entry.port)
                        .put("label", entry.label.trim().take(32))
                        .put("restartCommand", "")
                        .put("autoRestart", false)
                        .put("healthPath", normalizeHealthPath(entry.healthPath))
                        .put("notes", entry.notes.trim().take(MAX_NOTES_LENGTH))
                )
            }
        return JSONObject()
            .put("schemaVersion", 1)
            .put("restartCommandsIncluded", false)
            .put("ports", array)
            .toString(2)
    }

    /**
     * Safely imports monitored ports from either wrapped `{ "ports": [...] }` JSON or a raw array.
     * Unconditionally strips `restartCommand` and disables `autoRestart` on every imported port.
     */
    fun importPortsJsonSafe(rawJson: String): Result<PortImportResult> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Paste or pick a JSON backup first."))
        }
        return runCatching {
            val array = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("ports")
                        ?: throw IllegalArgumentException("JSON object is missing a \"ports\" array.")
                }
                else -> throw IllegalArgumentException("Input must be a JSON object or array.")
            }
            val parsed = mutableListOf<MonitoredPortEntry>()
            val seenPorts = mutableSetOf<Int>()
            var skipped = 0
            var disabledAuto = 0
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                if (obj == null) {
                    skipped++
                    continue
                }
                val port = obj.optInt("port", -1)
                if (port !in 1..65535 || !seenPorts.add(port) || parsed.size >= MAX_MONITORED_PORTS) {
                    skipped++
                    continue
                }
                val hadAutoOrCmd = obj.optBoolean("autoRestart", false) ||
                    obj.optString("restartCommand", "").isNotBlank()
                if (hadAutoOrCmd) {
                    disabledAuto++
                }
                val label = obj.optString("label", "").trim().take(32)
                val healthPath = normalizeHealthPath(obj.optString("healthPath", ""))
                val notes = obj.optString("notes", "").trim().take(MAX_NOTES_LENGTH)
                parsed += MonitoredPortEntry(
                    port = port,
                    label = label,
                    restartCommand = "",
                    autoRestart = false,
                    healthPath = healthPath,
                    notes = notes
                )
            }
            if (parsed.isEmpty()) {
                throw IllegalArgumentException("No valid ports (1–65535) found in JSON.")
            }
            PortImportResult(
                ports = parsed,
                skippedCount = skipped,
                disabledAutoRestartCount = disabledAuto
            )
        }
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
                        val restartCmd = obj.optString("restartCommand", "").trim().take(MAX_RESTART_CMD_LENGTH)
                        val autoRestart = obj.optBoolean("autoRestart", false)
                        val healthPath = normalizeHealthPath(obj.optString("healthPath", ""))
                        val notes = obj.optString("notes", "").trim().take(MAX_NOTES_LENGTH)
                        add(
                            MonitoredPortEntry(
                                port = port,
                                label = label,
                                restartCommand = restartCmd,
                                autoRestart = autoRestart,
                                healthPath = healthPath,
                                notes = notes
                            )
                        )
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

        val targetPath = normalizeHealthPath(entry.healthPath).ifEmpty { "/" }
        val pathSuffix = if (targetPath != "/") " ($targetPath)" else ""
        val httpStartNs = System.nanoTime()
        val httpCode = runCatching {
            val code = sendLoopbackHttpRequest(entry.port, targetPath, "HEAD", connectTimeoutMs, readTimeoutMs)
            if (code == 405 || code == 501) {
                sendLoopbackHttpRequest(entry.port, targetPath, "GET", connectTimeoutMs, readTimeoutMs)
            } else {
                code
            }
        }
        val httpLatencyMs = ((System.nanoTime() - httpStartNs) / 1_000_000L).coerceAtLeast(1L)

        if (httpCode.isSuccess) {
            val code = httpCode.getOrThrow()
            val (state, detail) = when {
                code in 200..299 -> PortProbeState.HTTP_OK to "Plain HTTP $code ready$pathSuffix"
                code in 300..399 -> PortProbeState.HTTP_OK to "Plain HTTP $code redirect$pathSuffix"
                code in 400..499 -> PortProbeState.HTTP_ERROR to "HTTP $code — service alive$pathSuffix"
                code == 502 -> PortProbeState.HTTP_ERROR to "HTTP 502 — upstream closed$pathSuffix"
                code in 500..599 -> PortProbeState.HTTP_ERROR to "HTTP $code — server error$pathSuffix"
                else -> PortProbeState.TCP_OPEN to "HTTP $code response$pathSuffix"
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
                is SocketTimeoutException -> "TCP open — HTTP read timed out$pathSuffix"
                is IOException -> "TCP open — non-HTTP or reset$pathSuffix"
                else -> "TCP open on 127.0.0.1:${entry.port}$pathSuffix"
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
        path: String,
        method: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int
    ): Int {
        val safePath = normalizeHealthPath(path).ifEmpty { "/" }
        val url = URL("http://$LOOPBACK_HOST:$port$safePath")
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
