package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppStateRegistry
import com.example.data.TelemetryLogSeverity
import com.example.service.DiagnosticArchiveExporter
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Builds clean, secret-redacted, paste-ready diagnostic error reports from any error surface
 * across the app so users can copy any failure in one tap and share it for fast debugging.
 */
object ErrorReportBuilder {

    fun buildReport(
        context: Context?,
        title: String,
        message: String,
        source: String? = null,
        extraDetails: Map<String, String> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val cfg = AppStateRegistry.config.value
        val stats = AppStateRegistry.runtimeStats.value
        val metrics = AppStateRegistry.tunnelMetrics.value
        val secrets = buildList {
            if (cfg.bearerToken.isNotBlank()) add(cfg.bearerToken)
            if (cfg.persistentRelaySecret.isNotBlank()) add(cfg.persistentRelaySecret)
            if (cfg.tunnelAuthToken.isNotBlank()) add(cfg.tunnelAuthToken)
            if (cfg.claudeApiKey.isNotBlank()) add(cfg.claudeApiKey)
            if (cfg.openAiApiKey.isNotBlank()) add(cfg.openAiApiKey)
        }
        fun scrub(raw: String): String = DiagnosticArchiveExporter.redactSensitiveText(raw, secrets)

        val isoTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(nowMs))

        val pkgVersion = context?.let { ctx ->
            runCatching {
                val pInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                pInfo.versionName ?: "unknown"
            }.getOrDefault("unknown")
        } ?: "unknown"

        val recentErrors = AppStateRegistry.telemetryEventLogs.value
            .filter { it.severity == TelemetryLogSeverity.ERROR || it.severity == TelemetryLogSeverity.WARNING }
            .take(5)

        return buildString {
            appendLine("[Remote MCP Error Report]")
            appendLine("Time: $isoTime")
            appendLine("App: v$pkgVersion (SDK ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL})")
            if (!source.isNullOrBlank()) appendLine("Source: ${scrub(source)}")
            appendLine("Error: ${scrub(title.trim())}")
            appendLine("Message: ${scrub(message.trim())}")
            appendLine("Server: running=${stats.isRunning} bound=${stats.boundAddress.ifBlank { "none" }} port=${cfg.port} auth=${cfg.authMode.name}")
            appendLine(
                "Tunnel: mode=${cfg.tunnelMode.name} status=${stats.tunnelStatus.name} " +
                    "retries=${metrics.currentRetryAttempt} consecutiveFailures=${metrics.consecutiveFailures}"
            )
            val relayHost = metrics.relayHost.ifBlank { cfg.normalizedPersistentRelayBase() }
            if (relayHost.isNotBlank()) {
                appendLine("RelayHost: ${scrub(relayHost)}")
            }
            if (stats.liveTunnelUrl.isNotBlank()) {
                appendLine("LiveUrl: ${scrub(stats.liveTunnelUrl)}")
            }
            if (!metrics.lastResetReason.isNullOrBlank()) {
                appendLine("LastResetReason: ${scrub(metrics.lastResetReason)}")
            }
            if (extraDetails.isNotEmpty()) {
                extraDetails.forEach { (k, v) ->
                    appendLine("${scrub(k)}: ${scrub(v)}")
                }
            }
            if (recentErrors.isNotEmpty()) {
                appendLine("RecentAlerts:")
                recentErrors.forEach { ev ->
                    appendLine("- [${ev.severity.name}/${ev.category.name}] ${scrub(ev.title)}: ${scrub(ev.message)}")
                }
            }
        }.trimEnd()
    }

    fun copyToClipboard(
        context: Context,
        title: String,
        message: String,
        source: String? = null,
        extraDetails: Map<String, String> = emptyMap()
    ): String {
        val report = buildReport(
            context = context,
            title = title,
            message = message,
            source = source,
            extraDetails = extraDetails
        )
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Remote MCP Error Report", report))
        Toast.makeText(
            context,
            context.getString(R.string.copy_error_toast),
            Toast.LENGTH_SHORT
        ).show()
        return report
    }
}

/**
 * Compact 48dp accessible icon button to copy any error with full redacted diagnostics.
 */
@Composable
fun CopyErrorIconButton(
    title: String,
    message: String,
    source: String? = null,
    tint: Color = MaterialTheme.colorScheme.onErrorContainer,
    testTag: String = "copy_error_icon_button",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }
    IconButton(
        onClick = {
            ErrorReportBuilder.copyToClipboard(
                context = context,
                title = title,
                message = message,
                source = source
            )
            copied = true
        },
        modifier = modifier.testTag(testTag)
    ) {
        Icon(
            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            contentDescription = stringResource(R.string.copy_error_desc),
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Labeled 48dp accessible button for copying error details from any error card or banner.
 */
@Composable
fun CopyErrorButton(
    title: String,
    message: String,
    source: String? = null,
    label: String = stringResource(R.string.copy_error_btn),
    testTag: String = "copy_error_button",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }
    OutlinedButton(
        onClick = {
            ErrorReportBuilder.copyToClipboard(
                context = context,
                title = title,
                message = message,
                source = source
            )
            copied = true
        },
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            contentDescription = stringResource(R.string.copy_error_desc),
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (copied) stringResource(R.string.copy_error_copied_short) else label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
