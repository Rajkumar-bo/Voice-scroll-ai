package com.example.service

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.AuditLogEntry
import com.example.data.GestureMacroRunRecord
import com.example.data.NetworkLatencyTelemetry
import com.example.data.OAuthAuthorizedClient
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TelemetryEventLog
import com.example.data.TunnelConnectionMetrics
import com.example.mcp.AndroidUidTrafficReader
import com.example.mcp.TunnelProbeState
import com.example.mcp.WebSocketPingState
import com.example.security.TokenVaultStatus
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DiagnosticArchiveInput(
    val config: ServerConfig,
    val runtimeStats: ServerRuntimeStats,
    val tunnelMetrics: TunnelConnectionMetrics,
    val tunnelProbeState: TunnelProbeState,
    val wsPingState: WebSocketPingState,
    val networkLatency: NetworkLatencyTelemetry,
    val accessibilityTelemetry: AccessibilityTelemetry,
    val gestureVisualEvents: List<GestureVisualEvent>,
    val gestureMacroRunHistory: List<GestureMacroRunRecord>,
    val telemetryEventLogs: List<TelemetryEventLog>,
    val auditLogs: List<AuditLogEntry>,
    val authorizedOAuthSessions: List<OAuthAuthorizedClient>,
    val pendingOAuthApprovalsCount: Int,
    val tokenVaultStatus: TokenVaultStatus,
    val uidRxBytes: Long = -1L,
    val uidTxBytes: Long = -1L,
    val exportedAtMs: Long = System.currentTimeMillis()
)

data class DiagnosticArchiveExportResult(
    val fileName: String,
    val contentUri: Uri,
    val jsonContent: String,
    val byteSize: Int,
    val tunnelEventCount: Int,
    val gestureTraceCount: Int,
    val auditEventCount: Int
)

/**
 * Bundles recent tunnel network telemetry, accessibility gesture traces, and security audit
 * events into a strictly redacted, shareable JSON diagnostic archive via Android FileProvider
 * (zero storage permissions required).
 */
object DiagnosticArchiveExporter {

    const val SCHEMA_VERSION = "remote_mcp.diagnostic_archive.v1"
    private const val EXPORTS_DIR = "exports"
    private const val MAX_PROBE_SAMPLES = 40
    private const val MAX_WS_SAMPLES = 40
    private const val MAX_RECONNECT_EVENTS = 50
    private const val MAX_GESTURE_TRACES = 60
    private const val MAX_MACRO_RUNS = 40
    private const val MAX_TELEMETRY_LOGS = 120
    private const val MAX_AUDIT_EVENTS = 150

    private val QUERY_SECRET_REGEX = Regex(
        pattern = "([?&](?:token|secret|key|access_token|refresh_token|api_key|apikey|code|auth)=)[^&#\\s\"']+",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val BEARER_HEADER_REGEX = Regex(
        pattern = "(Bearer\\s+)[A-Za-z0-9._~+/=-]{6,}",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val KV_SECRET_REGEX = Regex(
        pattern = "((?:bearerToken|persistentRelaySecret|githubUpdateToken|claudeApiKey|openAiApiKey|accessToken|refreshToken|clientSecret|authorization)[\"'=:\\s]+)([^\\s,\"'&}]+)",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val TOKEN_PREFIX_REGEX = Regex(
        pattern = "\\b(arc_(?:mcp|at|rt|cs)_[A-Za-z0-9_-]{4,}|ghp_[A-Za-z0-9]{8,}|github_pat_[A-Za-z0-9_]{8,}|sk-(?:ant-|proj-)?[A-Za-z0-9_-]{8,})\\b"
    )

    fun buildSuggestedFileName(timestampMs: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestampMs))
        return "remote_mcp_diagnostics_$stamp.json"
    }

    /**
     * Strips URL query tokens, Authorization Bearer headers, API keys, and known token prefixes
     * from any diagnostic string before writing to disk or sharing.
     */
    fun redactSensitiveText(raw: String, additionalSecrets: List<String> = emptyList()): String {
        if (raw.isEmpty()) return raw
        var sanitized = raw
        for (secret in additionalSecrets) {
            val trimmed = secret.trim()
            if (trimmed.length >= 6) {
                sanitized = sanitized.replace(trimmed, "[REDACTED]")
            }
        }
        sanitized = QUERY_SECRET_REGEX.replace(sanitized) { "${it.groupValues[1]}[REDACTED]" }
        sanitized = BEARER_HEADER_REGEX.replace(sanitized) { "${it.groupValues[1]}[REDACTED]" }
        sanitized = KV_SECRET_REGEX.replace(sanitized) { "${it.groupValues[1]}[REDACTED]" }
        sanitized = TOKEN_PREFIX_REGEX.replace(sanitized, "[REDACTED]")
        return sanitized
    }

    fun buildDiagnosticArchiveJson(
        input: DiagnosticArchiveInput,
        packageName: String = "com.example",
        versionName: String = BuildConfig.VERSION_NAME,
        versionCode: Int = BuildConfig.VERSION_CODE
    ): String {
        val secretsToScrub = buildList {
            add(input.config.bearerToken)
            add(input.config.persistentRelaySecret)
            add(input.config.githubUpdateToken)
            add(input.config.claudeApiKey)
            add(input.config.openAiApiKey)
            input.authorizedOAuthSessions.forEach { session ->
                add(session.accessToken)
                session.refreshToken?.let { add(it) }
            }
        }.filter { it.isNotBlank() }

        fun scrub(value: String?): String = redactSensitiveText(value.orEmpty(), secretsToScrub)

        val root = JSONObject().apply {
            put("schema", SCHEMA_VERSION)
            put("exported_at_iso", formatIsoUtc(input.exportedAtMs))
            put("exported_at_ms", input.exportedAtMs)

            put("app", JSONObject().apply {
                put("package_name", packageName)
                put("version_name", versionName)
                put("version_code", versionCode)
                put("android_sdk", Build.VERSION.SDK_INT)
                put("device", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            })

            put("tunnel_network", buildTunnelNetworkJson(input, ::scrub))
            put("accessibility_gesture_traces", buildAccessibilityTracesJson(input, ::scrub))
            put("security_audit_events", buildSecurityAuditJson(input, ::scrub))
        }

        return root.toString(2)
    }

    private fun buildTunnelNetworkJson(
        input: DiagnosticArchiveInput,
        scrub: (String?) -> String
    ): JSONObject {
        val metrics = input.tunnelMetrics
        val probe = input.tunnelProbeState
        val ws = input.wsPingState
        val stats = input.runtimeStats
        val config = input.config

        val activeBaseUrl = scrub(
            config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl)
        )
        val probeTargetUrl = scrub(probe.targetBaseUrl)

        return JSONObject().apply {
            put("server_running", stats.isRunning)
            put("port", config.port)
            put("tunnel_mode", config.tunnelMode.name)
            put("tunnel_status", metrics.status.name)
            put("active_base_url", activeBaseUrl)
            put("live_tunnel_url", scrub(stats.liveTunnelUrl))
            put("relay_host", metrics.relayHost)
            put("relay_label", metrics.relayLabel)
            put("resolved_relay_ip", metrics.resolvedRelayIp ?: JSONObject.NULL)
            put("transport_protocol", metrics.transportProtocol)
            put("transport_profile", metrics.transportProfileLabel)
            put("active_workers", metrics.activeWorkers)
            put("active_bridges", metrics.activeBridges)
            put("active_sse_clients", stats.activeSseClients)
            put("last_handshake_latency_ms", metrics.lastHandshakeLatencyMs ?: JSONObject.NULL)
            put("reconnect_count", metrics.reconnectCount)
            put("connection_reset_count", metrics.connectionResetCount)
            put("consecutive_failures", metrics.consecutiveFailures)
            put("last_reset_reason", metrics.lastResetReason?.let(scrub) ?: JSONObject.NULL)
            put("turbo_tunnel_enabled", config.turboTunnelEnabled)
            put("total_server_requests", stats.totalRequests)
            put("total_tool_calls", stats.totalToolCalls)
            put("last_server_error", stats.lastError?.let(scrub) ?: JSONObject.NULL)

            put("uid_traffic_bytes", JSONObject().apply {
                put("supported", input.uidRxBytes >= 0L && input.uidTxBytes >= 0L)
                put("rx_bytes", input.uidRxBytes)
                put("tx_bytes", input.uidTxBytes)
            })

            put("http_probe_summary", JSONObject().apply {
                put("target_url", probeTargetUrl)
                put("health", probe.health.label)
                put("is_public_tunnel", probe.isPublicTunnel)
                put("last_latency_ms", probe.lastLatencyMs ?: JSONObject.NULL)
                put("avg_latency_ms", probe.avgLatencyMs ?: JSONObject.NULL)
                put("min_latency_ms", probe.minLatencyMs ?: JSONObject.NULL)
                put("max_latency_ms", probe.maxLatencyMs ?: JSONObject.NULL)
                put("p95_latency_ms", probe.p95LatencyMs ?: JSONObject.NULL)
                put("jitter_ms", probe.jitterMs ?: JSONObject.NULL)
                put("total_probes", probe.totalProbes)
                put("successful_probes", probe.successfulProbes)
                put("success_rate_percent", probe.successRatePercent)
                put("last_http_code", probe.lastHttpCode ?: JSONObject.NULL)
                put("last_message", scrub(probe.lastMessage))
                probe.latestTlsInfo?.let { tls ->
                    put("tls", JSONObject().apply {
                        put("is_tls", tls.isTls)
                        put("verified", tls.verified)
                        put("tls_version", tls.tlsVersion ?: JSONObject.NULL)
                        put("cipher_suite", tls.cipherSuite ?: JSONObject.NULL)
                        put("issuer_name", tls.issuerName ?: JSONObject.NULL)
                        put("days_remaining", tls.daysRemaining ?: JSONObject.NULL)
                        put("hostname_verified", tls.hostnameVerified)
                        put("error", tls.errorMessage?.let(scrub) ?: JSONObject.NULL)
                    })
                }
            })

            put("websocket_ping_monitor", JSONObject().apply {
                put("status", ws.status.label)
                put("registry_status", input.networkLatency.wsStatusLabel)
                put("endpoint_url", scrub(ws.wsEndpointUrl))
                put("is_public_wss", ws.isPublicWss)
                put("last_rtt_ms", ws.lastRttMs ?: input.networkLatency.lastRttMs ?: JSONObject.NULL)
                put("avg_rtt_ms", ws.avgRttMs ?: input.networkLatency.avgRttMs ?: JSONObject.NULL)
                put("min_rtt_ms", ws.minRttMs ?: JSONObject.NULL)
                put("max_rtt_ms", ws.maxRttMs ?: JSONObject.NULL)
                put("jitter_ms", ws.jitterMs ?: input.networkLatency.jitterMs ?: JSONObject.NULL)
                put("sent_count", ws.sentCount)
                put("received_count", ws.receivedCount)
                put("packet_loss_percent", ws.packetLossPercent)
                put("reconnect_count", ws.reconnectCount)
                put("status_detail", scrub(ws.statusDetail))
            })

            put("recent_probe_samples", JSONArray().apply {
                probe.history.takeLast(MAX_PROBE_SAMPLES).forEach { sample ->
                    put(JSONObject().apply {
                        put("timestamp_iso", formatIsoUtc(sample.timestampMs))
                        put("timestamp_ms", sample.timestampMs)
                        put("latency_ms", sample.latencyMs ?: JSONObject.NULL)
                        put("http_code", sample.httpCode ?: JSONObject.NULL)
                        put("reachable", sample.reachable)
                        put("detail", scrub(sample.detail))
                    })
                }
            })

            put("recent_ws_samples", JSONArray().apply {
                ws.history.takeLast(MAX_WS_SAMPLES).forEach { sample ->
                    put(JSONObject().apply {
                        put("seq", sample.seq)
                        put("timestamp_iso", formatIsoUtc(sample.timestampMs))
                        put("timestamp_ms", sample.timestampMs)
                        put("rtt_ms", sample.rttMs)
                        put("success", sample.success)
                    })
                }
            })

            put("reconnect_events", JSONArray().apply {
                metrics.recentEvents.take(MAX_RECONNECT_EVENTS).forEach { evt ->
                    put(JSONObject().apply {
                        put("id", evt.id)
                        put("timestamp_iso", formatIsoUtc(evt.timestampMs))
                        put("timestamp_ms", evt.timestampMs)
                        put("kind", evt.kind.name)
                        put("title", scrub(evt.title))
                        put("detail", scrub(evt.detail))
                        put("latency_ms", evt.latencyMs ?: JSONObject.NULL)
                    })
                }
            })
        }
    }

    private fun buildAccessibilityTracesJson(
        input: DiagnosticArchiveInput,
        scrub: (String?) -> String
    ): JSONObject {
        val a11y = input.accessibilityTelemetry
        return JSONObject().apply {
            put("service_connected", a11y.connected)
            put("foreground_package", a11y.foregroundPackage)
            put("active_window_title", scrub(a11y.activeWindowTitle))
            put("screen_width", a11y.screenWidth)
            put("screen_height", a11y.screenHeight)
            put("interactive_window_count", a11y.interactiveWindowCount)
            put("cached_node_count", a11y.cachedNodeCount)
            put("gestures_dispatched", a11y.gesturesDispatched)
            put("gestures_failed", a11y.gesturesFailed)
            put("last_gesture_label", scrub(a11y.lastGestureLabel))
            put("last_gesture_at_ms", a11y.lastGestureAtMs ?: JSONObject.NULL)

            put("visual_gesture_traces", JSONArray().apply {
                input.gestureVisualEvents.take(MAX_GESTURE_TRACES).forEach { event ->
                    put(JSONObject().apply {
                        put("id", event.id)
                        put("type", event.type.name)
                        put("label", scrub(event.label))
                        put("status", event.status.name)
                        put("started_at_iso", formatIsoUtc(event.startedAtMs))
                        put("started_at_ms", event.startedAtMs)
                        put("duration_ms", event.durationMs)
                        put("hold_duration_ms", event.holdDurationMs)
                        put("screen_width", event.screenWidth)
                        put("screen_height", event.screenHeight)
                        put("is_live_injection", event.isLiveInjection)
                        put("target_ref_id", event.targetRefId ?: JSONObject.NULL)
                        put("strokes", JSONArray().apply {
                            event.strokes.forEach { stroke ->
                                put(JSONObject().apply {
                                    put("start_time_ms", stroke.startTimeMs)
                                    put("duration_ms", stroke.durationMs)
                                    put("points", JSONArray().apply {
                                        stroke.points.forEach { pt ->
                                            put(JSONArray().apply {
                                                put(pt.x.toDouble())
                                                put(pt.y.toDouble())
                                            })
                                        }
                                    })
                                })
                            }
                        })
                    })
                }
            })

            put("recent_macro_runs", JSONArray().apply {
                input.gestureMacroRunHistory.take(MAX_MACRO_RUNS).forEach { run ->
                    put(JSONObject().apply {
                        put("run_id", run.runId)
                        put("macro_id", run.macroId)
                        put("macro_name", run.macroName)
                        put("succeeded", run.succeeded)
                        put("executed_steps", run.executedSteps)
                        put("total_steps", run.totalSteps)
                        put("repeats_completed", run.repeatsCompleted)
                        put("total_repeats", run.totalRepeats)
                        put("backend_used", run.backendUsed)
                        put("duration_ms", run.durationMs)
                        put("timestamp_iso", formatIsoUtc(run.timestampMs))
                        put("timestamp_ms", run.timestampMs)
                        put("failed_step_index", run.failedStepIndex ?: JSONObject.NULL)
                        put("retry_count", run.retryCount)
                        put("retry_reason", scrub(run.retryReason))
                        put("message", scrub(run.message))
                    })
                }
            })

            put("telemetry_event_logs", JSONArray().apply {
                input.telemetryEventLogs.take(MAX_TELEMETRY_LOGS).forEach { log ->
                    put(JSONObject().apply {
                        put("id", log.id)
                        put("timestamp_iso", formatIsoUtc(log.timestampMs))
                        put("timestamp_ms", log.timestampMs)
                        put("category", log.category.name)
                        put("severity", log.severity.name)
                        put("title", scrub(log.title))
                        put("message", scrub(log.message))
                        put("source", scrub(log.source))
                        if (log.detail.isNotBlank()) {
                            put("detail", scrub(log.detail))
                        }
                    })
                }
            })
        }
    }

    private fun buildSecurityAuditJson(
        input: DiagnosticArchiveInput,
        scrub: (String?) -> String
    ): JSONObject {
        val vault = input.tokenVaultStatus
        val config = input.config
        return JSONObject().apply {
            put("auth_mode", config.authMode.name)
            put("read_only_mode", config.readOnlyMode)
            put("disabled_tools_count", config.disabledTools.size)
            put("pii_protection_enabled", config.privacy.enabled)
            put("pii_restore_on_type", config.privacy.restoreOnType)
            put("pii_total_redactions", input.runtimeStats.totalPiiRedactions)
            put("estimated_tokens_saved", input.runtimeStats.totalTokensSaved)
            put("pending_oauth_approvals_count", input.pendingOAuthApprovalsCount)

            put("oauth_token_vault", JSONObject().apply {
                put("is_encrypted", vault.isEncrypted)
                put("backed_by_android_keystore", vault.backedByAndroidKeystore)
                put("algorithm", vault.algorithm)
                put("key_version", vault.keyVersion)
                put("persisted_session_count", vault.persistedSessionCount)
                put("last_key_rotation_at_ms", vault.lastKeyRotationAtMs ?: JSONObject.NULL)
                put("last_token_rotation_at_ms", vault.lastTokenRotationAtMs ?: JSONObject.NULL)
            })

            put("active_oauth_sessions", JSONArray().apply {
                input.authorizedOAuthSessions.forEach { session ->
                    put(JSONObject().apply {
                        put("session_id", session.sessionId)
                        put("client_id", session.clientId)
                        put("client_name", session.clientName)
                        put("grant_type", session.grantType)
                        put("token_fingerprint", session.tokenFingerprint)
                        put("scopes", JSONArray(session.grantedScopes.map { it.name }))
                        put("request_count", session.requestCount)
                        put("granted_at_ms", session.grantedAtMs)
                        put("expires_at_ms", session.expiresAtMs)
                        put("last_used_at_ms", session.lastUsedAtMs ?: JSONObject.NULL)
                    })
                }
            })

            put("audit_entries", JSONArray().apply {
                input.auditLogs.take(MAX_AUDIT_EVENTS).forEach { entry ->
                    put(JSONObject().apply {
                        put("id", entry.id)
                        put("timestamp_iso", formatIsoUtc(entry.timestampMs))
                        put("timestamp_ms", entry.timestampMs)
                        put("source", scrub(entry.source))
                        put("method", entry.method)
                        put("tool_name", entry.toolName ?: JSONObject.NULL)
                        put("success", entry.success)
                        put("duration_ms", entry.durationMs)
                        put("pii_redactions", entry.piiRedactions)
                        put("estimated_tokens_saved", entry.estimatedTokensSaved)
                        put("request_summary", scrub(entry.requestSummary))
                        put("response_summary", scrub(entry.responseSummary))
                    })
                }
            })
        }
    }

    fun prepareDiagnosticArchiveFile(
        context: Context,
        input: DiagnosticArchiveInput
    ): Result<DiagnosticArchiveExportResult> = runCatching {
        val (rx, tx) = runCatching { AndroidUidTrafficReader.readUidBytes() }.getOrDefault(-1L to -1L)
        val enrichedInput = if (input.uidRxBytes < 0L && input.uidTxBytes < 0L) {
            input.copy(uidRxBytes = rx, uidTxBytes = tx)
        } else {
            input
        }

        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: BuildConfig.VERSION_NAME

        val json = buildDiagnosticArchiveJson(
            input = enrichedInput,
            packageName = context.packageName,
            versionName = versionName,
            versionCode = BuildConfig.VERSION_CODE
        )
        val fileName = buildSuggestedFileName(enrichedInput.exportedAtMs)
        val exportDir = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }
        // Clean stale export files older than 24 hours
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        exportDir.listFiles()?.forEach { old ->
            if (old.isFile && old.lastModified() < cutoff) {
                runCatching { old.delete() }
            }
        }
        val outFile = File(exportDir, fileName)
        val bytes = json.toByteArray(Charsets.UTF_8)
        outFile.writeBytes(bytes)

        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, outFile)

        DiagnosticArchiveExportResult(
            fileName = fileName,
            contentUri = uri,
            jsonContent = json,
            byteSize = bytes.size,
            tunnelEventCount = enrichedInput.tunnelMetrics.recentEvents.size +
                enrichedInput.tunnelProbeState.history.size +
                enrichedInput.wsPingState.history.size,
            gestureTraceCount = enrichedInput.gestureVisualEvents.size +
                enrichedInput.gestureMacroRunHistory.size,
            auditEventCount = enrichedInput.auditLogs.size +
                enrichedInput.telemetryEventLogs.size
        )
    }

    fun launchShareChooser(
        context: Context,
        exportResult: DiagnosticArchiveExportResult,
        chooserTitle: String
    ): Result<Unit> = runCatching {
        val summaryText = buildString {
            append("Remote MCP Diagnostic Archive (${exportResult.fileName})\n")
            append("Bundled: ${exportResult.tunnelEventCount} tunnel samples/events, ")
            append("${exportResult.gestureTraceCount} gesture traces/runs, ")
            append("${exportResult.auditEventCount} audit/telemetry logs (${exportResult.byteSize} bytes).")
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, exportResult.contentUri)
            putExtra(Intent.EXTRA_SUBJECT, exportResult.fileName)
            putExtra(Intent.EXTRA_TEXT, summaryText)
            clipData = ClipData.newUri(context.contentResolver, exportResult.fileName, exportResult.contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun formatIsoUtc(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(timestampMs))
    }
}
