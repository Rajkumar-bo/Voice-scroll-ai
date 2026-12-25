package com.example.service

import android.content.Context
import java.net.URI
import java.util.Locale

data class RelayFailoverState(
    val consecutiveDrops: Int = 0,
    val lastSwitchAtMs: Long? = null,
    val fromRelay: String = "",
    val toRelay: String = "",
    val switchReason: String = "",
    val totalSwitches: Int = 0,
    val lastGroupedAlertAtMs: Long? = null
)

/**
 * Coordinates automatic backup relay failover after repeated tunnel drops and enforces a
 * 5-minute cooldown across grouped background port/tunnel alert notifications so flaky
 * mobile signal never spams the shade.
 */
object TunnelFailoverController {

    private const val PREFS_NAME = "tunnel_failover_prefs"
    private const val KEY_CONSECUTIVE_DROPS = "consecutive_drops"
    private const val KEY_LAST_SWITCH_MS = "last_switch_ms"
    private const val KEY_FROM_RELAY = "from_relay"
    private const val KEY_TO_RELAY = "to_relay"
    private const val KEY_SWITCH_REASON = "switch_reason"
    private const val KEY_TOTAL_SWITCHES = "total_switches"
    private const val KEY_LAST_GROUPED_ALERT_MS = "last_grouped_alert_ms"

    const val DROP_THRESHOLD_BEFORE_SWITCH = 3
    const val ALERT_COOLDOWN_MS = 5 * 60_000L

    val RELAY_ORDER: List<String> = listOf(
        "https://a.pinggy.io",
        "https://localhost.run",
        "https://free.pinggy.io",
        "https://serveo.net"
    )

    fun normalizeRelayHost(raw: String): String {
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.isEmpty()) return RELAY_ORDER.first()
        val host = runCatching {
            val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            URI(withScheme).host
        }.getOrNull()?.lowercase(Locale.US).orEmpty()
        return when {
            host.contains("free.pinggy.io") -> "https://free.pinggy.io"
            host.contains("pinggy") -> "https://a.pinggy.io"
            host.contains("localhost.run") || host.contains("lhr.life") -> "https://localhost.run"
            host.contains("serveo") -> "https://serveo.net"
            host.isNotBlank() -> "https://$host"
            else -> RELAY_ORDER.first()
        }
    }

    fun labelForRelay(relayHost: String): String {
        val norm = normalizeRelayHost(relayHost)
        return when {
            norm.contains("free.pinggy.io") -> "Pinggy Edge (443)"
            norm.contains("a.pinggy.io") -> "Pinggy Primary (443)"
            norm.contains("localhost.run") -> "localhost.run SSH (22)"
            norm.contains("serveo.net") -> "Serveo HTTPS (22)"
            else -> norm.removePrefix("https://").ifBlank { "Backup Relay" }
        }
    }

    /**
     * Picks the next backup relay in deterministic failover order.
     */
    fun nextBackupRelay(currentRelayHost: String): String {
        val current = normalizeRelayHost(currentRelayHost)
        val idx = RELAY_ORDER.indexOfFirst { it.equals(current, ignoreCase = true) }
        return if (idx >= 0) {
            RELAY_ORDER[(idx + 1) % RELAY_ORDER.size]
        } else {
            RELAY_ORDER[1]
        }
    }

    fun shouldAutoSwitchRelay(
        consecutiveDrops: Int,
        threshold: Int = DROP_THRESHOLD_BEFORE_SWITCH
    ): Boolean = consecutiveDrops >= threshold

    fun canPostGroupedAlert(
        lastPostedAtMs: Long?,
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = ALERT_COOLDOWN_MS
    ): Boolean {
        if (lastPostedAtMs == null || lastPostedAtMs <= 0L) return true
        return (nowMs - lastPostedAtMs) >= cooldownMs
    }

    fun remainingAlertCooldownSeconds(
        lastPostedAtMs: Long?,
        nowMs: Long = System.currentTimeMillis(),
        cooldownMs: Long = ALERT_COOLDOWN_MS
    ): Long {
        if (lastPostedAtMs == null || lastPostedAtMs <= 0L) return 0L
        val elapsed = nowMs - lastPostedAtMs
        if (elapsed >= cooldownMs) return 0L
        return ((cooldownMs - elapsed) + 999L) / 1_000L
    }

    fun formatGroupedAlertSummary(
        offlinePorts: List<MonitoredPortEntry>,
        tunnelDropped: Boolean,
        activeRelayLabel: String
    ): Pair<String, String> {
        val hasPorts = offlinePorts.isNotEmpty()
        return when {
            tunnelDropped && hasPorts -> {
                val portList = offlinePorts.take(3).joinToString(", ") { ":${it.port}" }
                val extra = if (offlinePorts.size > 3) " +${offlinePorts.size - 3}" else ""
                val relay = activeRelayLabel.ifBlank { "Tunnel" }
                "Tunnel & ${offlinePorts.size} port(s) need attention" to
                    "$relay dropped • Offline: $portList$extra (muted 5 min)"
            }
            tunnelDropped -> {
                val relay = activeRelayLabel.ifBlank { "HTTPS relay" }
                "Tunnel connection dropped" to
                    "$relay disconnected • Auto-failover active (muted 5 min)"
            }
            offlinePorts.size > 1 -> {
                val portList = offlinePorts.take(4).joinToString(", ") { ":${it.port}" }
                val extra = if (offlinePorts.size > 4) " +${offlinePorts.size - 4}" else ""
                "${offlinePorts.size} monitored ports offline" to
                    "Offline: $portList$extra on 127.0.0.1 (muted 5 min)"
            }
            hasPorts -> {
                val first = offlinePorts.first()
                val label = first.label.ifBlank { "127.0.0.1:${first.port}" }
                "Port :${first.port} offline" to
                    "$label stopped on 127.0.0.1. Tap Restart or inspect Error Logs."
            }
            else -> "Connection alert" to "Tap to inspect Survival Checklist."
        }
    }

    fun loadState(context: Context): RelayFailoverState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RelayFailoverState(
            consecutiveDrops = prefs.getInt(KEY_CONSECUTIVE_DROPS, 0).coerceAtLeast(0),
            lastSwitchAtMs = prefs.getLong(KEY_LAST_SWITCH_MS, 0L).takeIf { it > 0L },
            fromRelay = prefs.getString(KEY_FROM_RELAY, "").orEmpty(),
            toRelay = prefs.getString(KEY_TO_RELAY, "").orEmpty(),
            switchReason = prefs.getString(KEY_SWITCH_REASON, "").orEmpty(),
            totalSwitches = prefs.getInt(KEY_TOTAL_SWITCHES, 0).coerceAtLeast(0),
            lastGroupedAlertAtMs = prefs.getLong(KEY_LAST_GROUPED_ALERT_MS, 0L).takeIf { it > 0L }
        )
    }

    /**
     * Records a tunnel drop and returns true when consecutive drops reach the auto-switch threshold.
     */
    fun recordDrop(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextDrops = prefs.getInt(KEY_CONSECUTIVE_DROPS, 0).coerceAtLeast(0) + 1
        prefs.edit().putInt(KEY_CONSECUTIVE_DROPS, nextDrops).apply()
        return shouldAutoSwitchRelay(nextDrops)
    }

    fun recordConnected(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CONSECUTIVE_DROPS, 0)
            .apply()
    }

    fun recordSwitch(
        context: Context,
        fromRelay: String,
        toRelay: String,
        reason: String,
        nowMs: Long = System.currentTimeMillis()
    ): RelayFailoverState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val total = prefs.getInt(KEY_TOTAL_SWITCHES, 0).coerceAtLeast(0) + 1
        val cleanReason = reason.replace(Regex("\\s+"), " ").trim().take(120)
        prefs.edit()
            .putInt(KEY_CONSECUTIVE_DROPS, 0)
            .putLong(KEY_LAST_SWITCH_MS, nowMs)
            .putString(KEY_FROM_RELAY, labelForRelay(fromRelay))
            .putString(KEY_TO_RELAY, labelForRelay(toRelay))
            .putString(KEY_SWITCH_REASON, cleanReason)
            .putInt(KEY_TOTAL_SWITCHES, total)
            .apply()
        return loadState(context)
    }

    fun shouldSendAlertNow(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val last = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_GROUPED_ALERT_MS, 0L)
            .takeIf { it > 0L }
        return canPostGroupedAlert(last, nowMs)
    }

    fun markAlertSent(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_GROUPED_ALERT_MS, nowMs)
            .apply()
    }
}
