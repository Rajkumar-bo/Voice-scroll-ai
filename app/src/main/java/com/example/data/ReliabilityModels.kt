package com.example.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Specific, user-actionable error codes replacing generic failure strings across the app.
 */
enum class AppErrorCode(val code: String) {
    ACCESSIBILITY_DISABLED("ACCESSIBILITY_DISABLED"),
    SERVER_KILLED("SERVER_KILLED"),
    PORT_IN_USE("PORT_IN_USE"),
    TUNNEL_DOWN("TUNNEL_DOWN"),
    TUNNEL_DOMAIN_CHANGED("TUNNEL_DOMAIN_CHANGED"),
    TIMEOUT("TIMEOUT");

    fun formatMessage(
        appName: String = "Remote MCP",
        port: Int = 3080,
        detail: String? = null
    ): String {
        val base = when (this) {
            ACCESSIBILITY_DISABLED ->
                "Accessibility service is off. Enable it in Settings → Accessibility → $appName."
            SERVER_KILLED ->
                "Server was stopped by the OS. Watchdog restarted it."
            PORT_IN_USE ->
                "Port $port is already used by another process."
            TUNNEL_DOWN ->
                "Tunnel is offline. Restarting the same domain."
            TUNNEL_DOMAIN_CHANGED ->
                "Tunnel returned a different address. Check the reserved domain setting."
            TIMEOUT ->
                "Request timed out after 10 seconds."
        }
        val cleanDetail = detail?.trim().orEmpty()
        return if (cleanDetail.isNotEmpty() && !cleanDetail.contains(base)) {
            "$base ($cleanDetail)"
        } else {
            base
        }
    }
}

/**
 * Recorded connection or process drop incident displayed in Diagnostics (last 10 drops).
 */
data class DropIncidentRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val source: String,
    val errorCode: AppErrorCode,
    val cause: String,
    val endpoint: String = ""
) {
    fun formattedTimestamp(): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
}

/**
 * Ordered self-test check result (Steps 1–5).
 */
data class SelfTestStepResult(
    val stepNumber: Int,
    val title: String,
    val passed: Boolean,
    val detail: String,
    val durationMs: Long = 0L
) {
    val statusLabel: String get() = if (passed) "PASS" else "FAIL"
}

data class ReliabilitySelfTestReport(
    val ranAtMs: Long = System.currentTimeMillis(),
    val steps: List<SelfTestStepResult> = emptyList(),
    val totalDurationMs: Long = 0L
) {
    val allPassed: Boolean get() = steps.isNotEmpty() && steps.all { it.passed }

    fun toCopyableSummary(): String = buildString {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ranAtMs))
        appendLine("=== Remote MCP Reliability Self-Test ($ts) ===")
        steps.forEach { step ->
            appendLine("${step.stepNumber}. [${step.statusLabel}] ${step.title} (${step.durationMs}ms): ${step.detail}")
        }
        appendLine("Result: ${if (allPassed) "ALL PASS" else "CHECK FAILED STEPS"} (${totalDurationMs}ms)")
    }
}

/**
 * Sanitizes technical errors for UI display (no raw stack traces, no leaked tokens).
 */
object ReliabilitySanitizer {

    private val STACK_TRACE_LINE_REGEX = Regex("""^\s*(at\s+|Caused by:|Suppressed:).*""", RegexOption.MULTILINE)
    private val TOKEN_QUERY_REGEX = Regex("""([?&](?:token|secret|auth|key)=)([^&\s]+)""", RegexOption.IGNORE_CASE)
    private val BEARER_REGEX = Regex("""(Bearer\s+)([A-Za-z0-9._\-]{6,})""", RegexOption.IGNORE_CASE)

    fun maskSecret(secret: String): String {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return "Not set"
        return if (trimmed.length <= 4) {
            "••••"
        } else {
            "••••${trimmed.takeLast(4)}"
        }
    }

    fun redactTokens(text: String, knownSecrets: Collection<String> = emptyList()): String {
        var sanitized = TOKEN_QUERY_REGEX.replace(text, "$1[REDACTED]")
        sanitized = BEARER_REGEX.replace(sanitized, "$1[REDACTED]")
        knownSecrets.forEach { secret ->
            val clean = secret.trim()
            if (clean.length >= 6) {
                sanitized = sanitized.replace(clean, "[REDACTED]")
            }
        }
        return sanitized
    }

    fun sanitizeUiMessage(
        rawMessage: String?,
        fallbackCode: AppErrorCode? = null,
        port: Int = 3080,
        appName: String = "Remote MCP",
        knownSecrets: Collection<String> = emptyList()
    ): String {
        val raw = redactTokens(rawMessage.orEmpty(), knownSecrets)
            .replace(STACK_TRACE_LINE_REGEX, "")
            .replace(Regex("\\s+"), " ")
            .trim()
        val lower = raw.lowercase(Locale.US)
        val matchedCode = when {
            lower.contains("accessibility") && (lower.contains("off") || lower.contains("not enabled") || lower.contains("not active")) ->
                AppErrorCode.ACCESSIBILITY_DISABLED
            lower.contains("bindexception") || lower.contains("address already in use") || lower.contains("eaddrinuse") ->
                AppErrorCode.PORT_IN_USE
            lower.contains("timeout") || lower.contains("timed out") ->
                AppErrorCode.TIMEOUT
            else -> fallbackCode
        }
        return if (matchedCode != null && (raw.isEmpty() || matchedCode == AppErrorCode.PORT_IN_USE || matchedCode == AppErrorCode.ACCESSIBILITY_DISABLED)) {
            matchedCode.formatMessage(appName = appName, port = port)
        } else if (raw.isNotEmpty()) {
            raw.take(240)
        } else {
            fallbackCode?.formatMessage(appName = appName, port = port) ?: "Unexpected service interruption."
        }
    }
}
