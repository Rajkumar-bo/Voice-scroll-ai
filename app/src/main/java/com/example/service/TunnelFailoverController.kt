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
    val lastGroupedAlertAtMs: Long? = null,
    val failedRelaysInCycle: Set<String> = emptySet(),
    val activeBackupRelay: String = "",
    val snoozedUntilMs: Long? = null
) {
    val isUsingServeoFallback: Boolean
        get() = activeBackupRelay.contains("serveo", ignoreCase = true)

    fun isSnoozed(nowMs: Long = System.currentTimeMillis()): Boolean =
        snoozedUntilMs != null && snoozedUntilMs > nowMs
}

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
    private const val KEY_FAILED_RELAYS_CYCLE = "failed_relays_cycle"
    private const val KEY_ACTIVE_BACKUP_RELAY = "active_backup_relay"
    private const val KEY_SNOOZED_UNTIL_MS = "alerts_snoozed_until_ms"

    const val DROP_THRESHOLD_BEFORE_SWITCH = 3
    const val ALERT_COOLDOWN_MS = 5 * 60_000L
    const val DEFAULT_SNOOZE_MS = 60 * 60_000L

    val FALLBACK_SERVEO_RELAY = "https://serveo.net"

    val RELIABLE_RELAY_ORDER: List<String> = listOf(
        "https://a.pinggy.io",
        "https://localhost.run",
        "https://free.pinggy.io"
    )

    val RELAY_ORDER: List<String> = RELIABLE_RELAY_ORDER + FALLBACK_SERVEO_RELAY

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
     * Picks the next backup relay while avoiding Serveo unless every reliable relay
     * (Pinggy Primary, localhost.run, Pinggy Edge) has already failed in this cycle.
     */
    fun nextBackupRelay(
        currentRelayHost: String,
        failedRelaysInCycle: Set<String> = emptySet()
    ): String {
        val current = normalizeRelayHost(currentRelayHost)
        val failedNormalized = failedRelaysInCycle.map { normalizeRelayHost(it) }.toSet() + current
        val reliableIdx = RELIABLE_RELAY_ORDER.indexOfFirst { it.equals(current, ignoreCase = true) }
        val rotatedReliable = if (reliableIdx >= 0) {
            (1..RELIABLE_RELAY_ORDER.size).map { offset ->
                RELIABLE_RELAY_ORDER[(reliableIdx + offset) % RELIABLE_RELAY_ORDER.size]
            }
        } else {
            RELIABLE_RELAY_ORDER
        }
        val nextReliable = rotatedReliable.firstOrNull { candidate -> candidate !in failedNormalized }
        if (nextReliable != null) {
            return nextReliable
        }
        // Only fall back to Serveo after all 3 reliable relays have failed in the active cycle.
        return if (!current.equals(FALLBACK_SERVEO_RELAY, ignoreCase = true) && FALLBACK_SERVEO_RELAY !in failedNormalized) {
            FALLBACK_SERVEO_RELAY
        } else {
            RELIABLE_RELAY_ORDER.first()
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
        val rawFailed = prefs.getString(KEY_FAILED_RELAYS_CYCLE, "").orEmpty()
        val failedSet = rawFailed
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { normalizeRelayHost(it) }
            .toSet()
        return RelayFailoverState(
            consecutiveDrops = prefs.getInt(KEY_CONSECUTIVE_DROPS, 0).coerceAtLeast(0),
            lastSwitchAtMs = prefs.getLong(KEY_LAST_SWITCH_MS, 0L).takeIf { it > 0L },
            fromRelay = prefs.getString(KEY_FROM_RELAY, "").orEmpty(),
            toRelay = prefs.getString(KEY_TO_RELAY, "").orEmpty(),
            switchReason = prefs.getString(KEY_SWITCH_REASON, "").orEmpty(),
            totalSwitches = prefs.getInt(KEY_TOTAL_SWITCHES, 0).coerceAtLeast(0),
            lastGroupedAlertAtMs = prefs.getLong(KEY_LAST_GROUPED_ALERT_MS, 0L).takeIf { it > 0L },
            failedRelaysInCycle = failedSet,
            activeBackupRelay = prefs.getString(KEY_ACTIVE_BACKUP_RELAY, "").orEmpty(),
            snoozedUntilMs = prefs.getLong(KEY_SNOOZED_UNTIL_MS, 0L).takeIf { it > 0L }
        )
    }

    fun remainingSnoozeSeconds(
        snoozedUntilMs: Long?,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        if (snoozedUntilMs == null || snoozedUntilMs <= nowMs) return 0L
        return ((snoozedUntilMs - nowMs) + 999L) / 1_000L
    }

    fun snoozeAlertsFor(
        context: Context,
        durationMs: Long = DEFAULT_SNOOZE_MS,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val untilMs = nowMs + durationMs.coerceAtLeast(60_000L)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_SNOOZED_UNTIL_MS, untilMs)
            .apply()
        return untilMs
    }

    fun clearAlertSnooze(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_SNOOZED_UNTIL_MS)
            .apply()
    }

    fun isAlertsSnoozed(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val until = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_SNOOZED_UNTIL_MS, 0L)
        return until > nowMs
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

    /**
     * Clears drop counter and failed-relay cycle while remembering the working relay so
     * failover stays on a healthy backup instead of churning back to a flapping primary.
     */
    fun recordConnected(context: Context, connectedRelayHost: String = "") {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_CONSECUTIVE_DROPS, 0)
            .remove(KEY_FAILED_RELAYS_CYCLE)
        if (connectedRelayHost.isNotBlank()) {
            editor.putString(KEY_ACTIVE_BACKUP_RELAY, normalizeRelayHost(connectedRelayHost))
        }
        editor.apply()
    }

    /**
     * Resets failover state back to the primary Pinggy relay on explicit user request.
     */
    fun resetToPrimaryRelay(
        context: Context,
        fromRelay: String,
        reason: String = "Manual return to primary relay",
        nowMs: Long = System.currentTimeMillis()
    ): RelayFailoverState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val primary = RELIABLE_RELAY_ORDER.first()
        val normFrom = normalizeRelayHost(fromRelay)
        val changed = !normFrom.equals(primary, ignoreCase = true)
        val total = prefs.getInt(KEY_TOTAL_SWITCHES, 0).coerceAtLeast(0) + if (changed) 1 else 0
        val editor = prefs.edit()
            .putInt(KEY_CONSECUTIVE_DROPS, 0)
            .remove(KEY_FAILED_RELAYS_CYCLE)
            .putString(KEY_ACTIVE_BACKUP_RELAY, primary)
        if (changed) {
            editor.putLong(KEY_LAST_SWITCH_MS, nowMs)
            editor.putString(KEY_FROM_RELAY, labelForRelay(normFrom))
            editor.putString(KEY_TO_RELAY, labelForRelay(primary))
            editor.putString(KEY_SWITCH_REASON, reason.take(120))
            editor.putInt(KEY_TOTAL_SWITCHES, total)
        }
        editor.apply()
        return loadState(context)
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
        val normFrom = normalizeRelayHost(fromRelay)
        val normTo = normalizeRelayHost(toRelay)
        val existingFailed = prefs.getString(KEY_FAILED_RELAYS_CYCLE, "").orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { normalizeRelayHost(it) }
            .toMutableSet()
        // If we rotated all the way back to primary from Serveo, start a fresh cycle.
        val nextFailed = if (normFrom.equals(FALLBACK_SERVEO_RELAY, ignoreCase = true) &&
            normTo.equals(RELIABLE_RELAY_ORDER.first(), ignoreCase = true)
        ) {
            emptySet()
        } else {
            existingFailed.apply { add(normFrom) }
        }
        prefs.edit()
            .putInt(KEY_CONSECUTIVE_DROPS, 0)
            .putLong(KEY_LAST_SWITCH_MS, nowMs)
            .putString(KEY_FROM_RELAY, labelForRelay(normFrom))
            .putString(KEY_TO_RELAY, labelForRelay(normTo))
            .putString(KEY_SWITCH_REASON, cleanReason)
            .putInt(KEY_TOTAL_SWITCHES, total)
            .putString(KEY_FAILED_RELAYS_CYCLE, nextFailed.joinToString(","))
            .putString(KEY_ACTIVE_BACKUP_RELAY, normTo)
            .apply()
        return loadState(context)
    }

    fun shouldSendAlertNow(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val snoozedUntil = prefs.getLong(KEY_SNOOZED_UNTIL_MS, 0L)
        if (snoozedUntil > nowMs) return false
        val last = prefs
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
