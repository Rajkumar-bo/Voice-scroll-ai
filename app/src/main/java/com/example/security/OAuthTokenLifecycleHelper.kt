package com.example.security

import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthSecurityPolicy

/**
 * Snapshot of an active OAuth 2.1 session's remaining time-to-live and auto-refresh state.
 */
data class OAuthTokenCountdownSnapshot(
    val session: OAuthAuthorizedClient,
    val totalTtlMs: Long,
    val remainingMs: Long,
    val progressFraction: Float,
    val leadWindowMs: Long,
    val leadThresholdFraction: Float,
    val msUntilAutoRefresh: Long,
    val hasValidRefresh: Boolean,
    val isExpired: Boolean,
    val isInsideLeadWindow: Boolean,
    val isInWarningWindow: Boolean,
    val autoRefreshArmed: Boolean
)

/**
 * Pure deterministic calculations for OAuth 2.1 token countdown timers,
 * animated progress fractions, and auto-refresh lead-window tracking.
 */
object OAuthTokenLifecycleHelper {

    /**
     * Lead time before token expiration at which the app prompts the user with a one-tap Extend action
     * (at least 5 minutes, up to 30 minutes, or 25% of total TTL).
     */
    fun preExpiryPromptWindowMs(totalTtlMs: Long): Long {
        val safeTtl = totalTtlMs.coerceAtLeast(60_000L)
        return minOf(30L * 60_000L, maxOf(5L * 60_000L, (safeTtl * 25L) / 100L))
    }

    fun computeSnapshot(
        session: OAuthAuthorizedClient,
        policy: OAuthSecurityPolicy,
        nowMs: Long = System.currentTimeMillis()
    ): OAuthTokenCountdownSnapshot {
        val totalTtlMs = (session.expiresAtMs - session.grantedAtMs).coerceAtLeast(60_000L)
        val remainingMs = (session.expiresAtMs - nowMs).coerceAtLeast(0L)
        val progressFraction = (remainingMs.toFloat() / totalTtlMs.toFloat()).coerceIn(0f, 1f)

        val leadMinutes = policy.rotationLeadMinutes.coerceIn(5, 60)
        val leadWindowMs = leadMinutes.toLong() * 60_000L
        val leadThresholdFraction = (leadWindowMs.toFloat() / totalTtlMs.toFloat()).coerceIn(0.04f, 0.90f)

        val refreshMaxAgeMs = policy.refreshTokenTtlDays.toLong() * 24L * 60L * 60_000L
        val hasValidRefresh = !session.refreshToken.isNullOrBlank() &&
            (nowMs - session.grantedAtMs) <= refreshMaxAgeMs

        val warningWindowMs = preExpiryPromptWindowMs(totalTtlMs)
        val isExpired = remainingMs <= 0L
        val isInsideLeadWindow = !isExpired && remainingMs <= leadWindowMs
        val isInWarningWindow = !isExpired && remainingMs <= maxOf(warningWindowMs, if (policy.autoRotateExpiringTokens) leadWindowMs else 0L)
        val autoRefreshArmed = policy.autoRotateExpiringTokens && hasValidRefresh && !isExpired
        val msUntilAutoRefresh = if (autoRefreshArmed) {
            (remainingMs - leadWindowMs).coerceAtLeast(0L)
        } else {
            0L
        }

        return OAuthTokenCountdownSnapshot(
            session = session,
            totalTtlMs = totalTtlMs,
            remainingMs = remainingMs,
            progressFraction = progressFraction,
            leadWindowMs = leadWindowMs,
            leadThresholdFraction = leadThresholdFraction,
            msUntilAutoRefresh = msUntilAutoRefresh,
            hasValidRefresh = hasValidRefresh,
            isExpired = isExpired,
            isInsideLeadWindow = isInsideLeadWindow,
            isInWarningWindow = isInWarningWindow,
            autoRefreshArmed = autoRefreshArmed
        )
    }

    /**
     * Picks the explicitly selected session when still active, or falls back to
     * the soonest-to-expire active session so the countdown timer tracks the most urgent token.
     */
    fun selectTrackedSession(
        sessions: List<OAuthAuthorizedClient>,
        preferredSessionId: String? = null
    ): OAuthAuthorizedClient? {
        if (sessions.isEmpty()) return null
        if (!preferredSessionId.isNullOrBlank()) {
            sessions.firstOrNull { it.sessionId == preferredSessionId }?.let { return it }
        }
        return sessions.minByOrNull { it.expiresAtMs }
    }

    /**
     * Formats remaining milliseconds with second-level resolution (`HH:MM:SS` or `MM:SS`)
     * so live countdown timers animate smoothly on every 1-second tick.
     */
    fun formatDetailedCountdown(remainingMs: Long): String {
        val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            "%02d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }
}
