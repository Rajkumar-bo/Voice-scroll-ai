package com.example.ui.search

import com.example.data.AuditLogEntry
import com.example.data.DeviceDownloadEntry
import com.example.data.GestureMacro
import com.example.data.McpToolDescriptor
import com.example.data.OAuthAuthorizedClient
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.data.TermuxCommandHistoryItem
import com.example.mcp.McpToolRegistry
import com.example.playbook.Playbook
import com.example.playbook.SamplePlaybooks
import com.example.ui.AppDestination
import com.example.vfs.VfsEntry
import java.util.Locale

enum class SearchCategory(val label: String, val emoji: String) {
    ALL("All", "✨"),
    SCREENS("Screens", "🧭"),
    ACTIONS("Actions", "🚀"),
    TOOLS("Tools", "🧰"),
    PLAYBOOKS("Playbooks", "⚡"),
    MACROS("Macros", "👆"),
    LOGS("Logs", "📋"),
    FILES("Files", "📁"),
    SECURITY("Security", "🛡️"),
    TERMINAL("Termux", "💻")
}

sealed interface SearchActionTarget {
    data class NavigateDestination(val destination: AppDestination) : SearchActionTarget
    data object OpenTunnelConfig : SearchActionTarget
    data object OpenUpdates : SearchActionTarget
    data object OpenSecuritySessions : SearchActionTarget
    data object OpenConnectorDiagnostics : SearchActionTarget
    data object OpenAccessibilityInspector : SearchActionTarget
    data object OpenGestureRecorder : SearchActionTarget
    data object OpenThemeSwitcher : SearchActionTarget
    data class OpenToolPlayground(val toolName: String) : SearchActionTarget
    data class OpenPlaybook(val playbookId: String) : SearchActionTarget
    data class PlayGestureMacro(val macroId: String) : SearchActionTarget
    data class OpenTelemetryLogs(val category: TelemetryLogCategory? = null) : SearchActionTarget
    data class PreviewDownload(val entryId: String) : SearchActionTarget
    data class PreviewVfsFile(val virtualPath: String) : SearchActionTarget
    data class RunPhoneSearch(val query: String) : SearchActionTarget
    data object ToggleServer : SearchActionTarget
    data object PingTunnel : SearchActionTarget
    data object ReconnectTunnel : SearchActionTarget
    data object CheckUpdates : SearchActionTarget
    data object CopyEndpointUrl : SearchActionTarget
    data object OpenSurvivalChecklist : SearchActionTarget
    data object OpenErrorLogs : SearchActionTarget
    data object ExtendExpiringToken : SearchActionTarget
    data object ShareRecoverySummary : SearchActionTarget
    data object RunRecoveryCheck : SearchActionTarget
    data object SwitchBackupRelay : SearchActionTarget
    data object ExportPortsJson : SearchActionTarget
    data object ImportPortsJson : SearchActionTarget
    data object SnoozeAlertsOneHour : SearchActionTarget
    data object ReturnPrimaryRelay : SearchActionTarget
    data object AutoConnectGeminiWeb : SearchActionTarget
    data object AutoConnectClaudeWeb : SearchActionTarget
}

data class GlobalSearchItem(
    val id: String,
    val category: SearchCategory,
    val title: String,
    val subtitle: String,
    val emoji: String,
    val badge: String,
    val target: SearchActionTarget,
    val keywords: String = "",
    val isErrorEntry: Boolean = false,
    val errorSource: String = ""
)

data class GlobalSearchSnapshot(
    val isServerRunning: Boolean = false,
    val tools: List<McpToolDescriptor> = McpToolRegistry.allTools,
    val playbooks: List<Playbook> = SamplePlaybooks.ALL,
    val gestureMacros: List<GestureMacro> = emptyList(),
    val telemetryLogs: List<TelemetryEventLog> = emptyList(),
    val auditLogs: List<AuditLogEntry> = emptyList(),
    val deviceDownloads: List<DeviceDownloadEntry> = emptyList(),
    val vfsEntries: List<VfsEntry> = emptyList(),
    val authorizedClients: List<OAuthAuthorizedClient> = emptyList(),
    val termuxHistory: List<TermuxCommandHistoryItem> = emptyList()
)

object GlobalAppSearchEngine {

    val quickSuggestions: List<String> = listOf(
        "tunnel",
        "gemini",
        "claude",
        "screenshot",
        "shizuku",
        "termux",
        "token",
        "playbook",
        "macro",
        "update",
        "502",
        "error"
    )

    fun buildIndex(snapshot: GlobalSearchSnapshot): List<GlobalSearchItem> {
        val items = ArrayList<GlobalSearchItem>(180)

        // 1. Screens & Navigation Hubs
        items += listOf(
            GlobalSearchItem(
                id = "screen_control",
                category = SearchCategory.SCREENS,
                title = "Control Dashboard",
                subtitle = "Server toggle, WakeLock, Shizuku, Termux, Downloads & VFS",
                emoji = "🎛️",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.CONTROL),
                keywords = "home main dashboard server start stop battery shizuku termux downloads vfs settings"
            ),
            GlobalSearchItem(
                id = "screen_agent",
                category = SearchCategory.SCREENS,
                title = "AI Agent Console",
                subtitle = "On-device autonomous voice & chat assistant",
                emoji = "🤖",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.AGENT),
                keywords = "agent chat voice assistant autonomous workflow gemini"
            ),
            GlobalSearchItem(
                id = "screen_playground",
                category = SearchCategory.SCREENS,
                title = "MCP Tool Playground",
                subtitle = "Test and run ${snapshot.tools.size} MCP tools with live JSON responses",
                emoji = "🧪",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.PLAYGROUND),
                keywords = "playground test json rpc invoke tools debug"
            ),
            GlobalSearchItem(
                id = "screen_connect",
                category = SearchCategory.SCREENS,
                title = "Connect & AI Connectors",
                subtitle = "Claude, Gemini, ChatGPT URLs, Universal HTTPS & Permanent Relay",
                emoji = "🔌",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.CONNECT),
                keywords = "connect tunnel https claude gemini chatgpt serveo pinggy localhost.run relay worker"
            ),
            GlobalSearchItem(
                id = "screen_privacy",
                category = SearchCategory.SCREENS,
                title = "Privacy & Audit Logs",
                subtitle = "Read-only mode, disabled tools, redaction & request history",
                emoji = "🔒",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.PRIVACY),
                keywords = "privacy audit logs history permissions read only disabled tools"
            ),
            GlobalSearchItem(
                id = "screen_security",
                category = SearchCategory.SCREENS,
                title = "Security & Token Vault",
                subtitle = "Bearer token, OAuth 2.1 clients, scopes & approvals",
                emoji = "🛡️",
                badge = "SECURITY",
                target = SearchActionTarget.NavigateDestination(AppDestination.SECURITY),
                keywords = "security token bearer oauth vault key client secret approval rotate"
            ),
            GlobalSearchItem(
                id = "screen_security_sessions",
                category = SearchCategory.SCREENS,
                title = "Active OAuth Sessions",
                subtitle = "Review, refresh, rotate or revoke connected AI client tokens",
                emoji = "🔑",
                badge = "SECURITY",
                target = SearchActionTarget.OpenSecuritySessions,
                keywords = "oauth session refresh expire revoke claude gemini chatgpt alert"
            ),
            GlobalSearchItem(
                id = "screen_telemetry",
                category = SearchCategory.SCREENS,
                title = "Telemetry & Alert Logs",
                subtitle = "Live WebSocket drops, tunnel errors, keepalives & warnings",
                emoji = "📈",
                badge = "LOGS",
                target = SearchActionTarget.OpenTelemetryLogs(),
                keywords = "telemetry logs alerts errors ws websocket drop reconnect 502 serveo warning"
            ),
            GlobalSearchItem(
                id = "screen_diagnostics",
                category = SearchCategory.SCREENS,
                title = "Connector Diagnostics",
                subtitle = "Handshake simulator for Claude, Gemini, ChatGPT & Cursor",
                emoji = "🩺",
                badge = "SCREEN",
                target = SearchActionTarget.OpenConnectorDiagnostics,
                keywords = "diagnostics handshake simulator test mcp initialize claude gemini chatgpt cursor"
            ),
            GlobalSearchItem(
                id = "screen_playbooks",
                category = SearchCategory.SCREENS,
                title = "Multi-App Playbook Flowcharts",
                subtitle = "3D node flowcharts, audio sound packs & automated runs",
                emoji = "🗺️",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.PLAYBOOK_FLOWCHART),
                keywords = "playbook flowchart workflow automation nodes multi app audio sound pack"
            ),
            GlobalSearchItem(
                id = "screen_spatial_3d",
                category = SearchCategory.SCREENS,
                title = "Spatial 3D Dashboard",
                subtitle = "Live 3D device telemetry & holographic mirror",
                emoji = "🧊",
                badge = "3D",
                target = SearchActionTarget.NavigateDestination(AppDestination.SPATIAL_3D_DASHBOARD),
                keywords = "spatial 3d hologram mirror dashboard visualizer telemetry"
            ),
            GlobalSearchItem(
                id = "screen_a11y_viz",
                category = SearchCategory.SCREENS,
                title = "Accessibility Visualizer",
                subtitle = "Live UI hierarchy tree, node bounds & touch inspector",
                emoji = "👁️",
                badge = "SCREEN",
                target = SearchActionTarget.NavigateDestination(AppDestination.ACCESSIBILITY_VISUALIZER),
                keywords = "accessibility tree node inspector hierarchy screen mirror bounds"
            ),
            GlobalSearchItem(
                id = "screen_macro_retry",
                category = SearchCategory.SCREENS,
                title = "Macro Retry & Latency Config",
                subtitle = "Backoff policies, latency thresholds & retry intervals",
                emoji = "⏱️",
                badge = "SETTINGS",
                target = SearchActionTarget.NavigateDestination(AppDestination.MACRO_RETRY_CONFIG),
                keywords = "macro retry latency threshold backoff interval jitter settings"
            ),
            GlobalSearchItem(
                id = "screen_tunnel_config",
                category = SearchCategory.SCREENS,
                title = "Tunnel & Permanent URL Settings",
                subtitle = "Built-in Universal HTTPS, Permanent Relay, Turbo & Proxy",
                emoji = "🌐",
                badge = "SETTINGS",
                target = SearchActionTarget.OpenTunnelConfig,
                keywords = "tunnel url permanent relay cloudflare worker proxy turbo keepalive https"
            ),
            GlobalSearchItem(
                id = "screen_updates",
                category = SearchCategory.SCREENS,
                title = "App Updates & GitHub Releases",
                subtitle = "Auto-update checker, APK download & live hot-sync",
                emoji = "📦",
                badge = "UPDATES",
                target = SearchActionTarget.OpenUpdates,
                keywords = "update apk release github version download install hotsync"
            ),
            GlobalSearchItem(
                id = "screen_theme",
                category = SearchCategory.SCREENS,
                title = "Theme & Glassmorphism Style",
                subtitle = "Switch Dark / Light mode and glass visual style",
                emoji = "🎨",
                badge = "SETTINGS",
                target = SearchActionTarget.OpenThemeSwitcher,
                keywords = "theme dark light glass glassmorphism style color appearance"
            )
        )

        // 2. Quick Actions
        items += listOf(
            GlobalSearchItem(
                id = "action_toggle_server",
                category = SearchCategory.ACTIONS,
                title = if (snapshot.isServerRunning) "Stop MCP Server" else "Start MCP Server",
                subtitle = if (snapshot.isServerRunning) "Server is currently running" else "Launch local MCP server and tunnel",
                emoji = if (snapshot.isServerRunning) "⏹️" else "▶️",
                badge = "ACTION",
                target = SearchActionTarget.ToggleServer,
                keywords = "start stop toggle server launch run power"
            ),
            GlobalSearchItem(
                id = "action_ping_tunnel",
                category = SearchCategory.ACTIONS,
                title = "Ping Live Tunnel",
                subtitle = "Measure /health latency and check HTTPS reachability",
                emoji = "📡",
                badge = "ACTION",
                target = SearchActionTarget.PingTunnel,
                keywords = "ping test latency health check tunnel connection"
            ),
            GlobalSearchItem(
                id = "action_reconnect_tunnel",
                category = SearchCategory.ACTIONS,
                title = "Reconnect Tunnel Relay",
                subtitle = "Rebuild the HTTPS reverse tunnel connection",
                emoji = "🔄",
                badge = "ACTION",
                target = SearchActionTarget.ReconnectTunnel,
                keywords = "reconnect restart reset tunnel 502 drop fix relay"
            ),
            GlobalSearchItem(
                id = "action_copy_url",
                category = SearchCategory.ACTIONS,
                title = "Copy Active MCP Endpoint URL",
                subtitle = "Copy the live /mcp URL ready to paste into AI clients",
                emoji = "📋",
                badge = "ACTION",
                target = SearchActionTarget.CopyEndpointUrl,
                keywords = "copy url endpoint mcp link paste claude gemini chatgpt"
            ),
            GlobalSearchItem(
                id = "action_auto_connect_gemini",
                category = SearchCategory.ACTIONS,
                title = "Auto-Connect Gemini Web",
                subtitle = "Open Gemini, delete stale connector, paste HTTPS MCP URL & allow all permissions",
                emoji = "✨",
                badge = "AUTO",
                target = SearchActionTarget.AutoConnectGeminiWeb,
                keywords = "gemini web auto connect mcp connector clean delete permissions"
            ),
            GlobalSearchItem(
                id = "action_auto_connect_claude",
                category = SearchCategory.ACTIONS,
                title = "Auto-Connect Claude.ai",
                subtitle = "Open Claude.ai custom connectors modal, delete stale entry, paste HTTPS MCP URL",
                emoji = "🧠",
                badge = "AUTO",
                target = SearchActionTarget.AutoConnectClaudeWeb,
                keywords = "claude.ai auto connect mcp connector clean delete permissions"
            ),
            GlobalSearchItem(
                id = "action_check_updates",
                category = SearchCategory.ACTIONS,
                title = "Check for App Updates Now",
                subtitle = "Poll latest GitHub release APK and version info",
                emoji = "⬇️",
                badge = "ACTION",
                target = SearchActionTarget.CheckUpdates,
                keywords = "check update latest release apk version github"
            ),
            GlobalSearchItem(
                id = "action_survival_checklist",
                category = SearchCategory.ACTIONS,
                title = "HyperOS & Termux Survival Checklist",
                subtitle = "Autostart, RAM check, local port 3080 monitor & auto-restart",
                emoji = "🛡️",
                badge = "FIXES",
                target = SearchActionTarget.OpenSurvivalChecklist,
                keywords = "hyperos xiaomi miui ram low memory termux battery autostart survival checklist 3080 502 connection closed https upgrade watchdog auto restart self heal"
            ),
            GlobalSearchItem(
                id = "action_error_logs",
                category = SearchCategory.LOGS,
                title = "Filtered Error & Warning Logs",
                subtitle = "Jump straight to 502s, dropped tunnels, RAM warnings & port drops",
                emoji = "🚨",
                badge = "ERRORS",
                target = SearchActionTarget.OpenErrorLogs,
                keywords = "error logs warnings filter 502 bad gateway drop reconnect port offline crash"
            ),
            GlobalSearchItem(
                id = "action_extend_oauth_token",
                category = SearchCategory.SECURITY,
                title = "Extend Expiring OAuth Token",
                subtitle = "One-tap extension keeps the same token active longer",
                emoji = "⏳",
                badge = "EXTEND",
                target = SearchActionTarget.ExtendExpiringToken,
                keywords = "extend oauth token expiry expire refresh keep same session longer"
            ),
            GlobalSearchItem(
                id = "action_share_recovery_summary",
                category = SearchCategory.ACTIONS,
                title = "Share Crash & Recovery Summary",
                subtitle = "Export RAM, tunnel, port states & recent restart attempts",
                emoji = "📤",
                badge = "SHARE",
                target = SearchActionTarget.ShareRecoverySummary,
                keywords = "share crash recovery summary report export 3080 paused restart history"
            ),
            GlobalSearchItem(
                id = "action_run_recovery_check",
                category = SearchCategory.ACTIONS,
                title = "Run Recovery Check Now",
                subtitle = "Probe monitored ports, check tunnel handoff & review reboot status",
                emoji = "🩺",
                badge = "CHECK",
                target = SearchActionTarget.RunRecoveryCheck,
                keywords = "run recovery check reboot network handoff 4g 5g ports preset dsh node python ssh 3080"
            ),
            GlobalSearchItem(
                id = "action_switch_backup_relay",
                category = SearchCategory.ACTIONS,
                title = "Switch to Backup Tunnel Relay",
                subtitle = "Rotate to the next splash-free relay (auto-switches after 3 drops)",
                emoji = "🔀",
                badge = "FAILOVER",
                target = SearchActionTarget.SwitchBackupRelay,
                keywords = "backup relay failover switch drop 3 drops 502 pinggy localhost.run serveo retry backoff"
            ),
            GlobalSearchItem(
                id = "action_export_ports_json",
                category = SearchCategory.ACTIONS,
                title = "Export Monitored Ports JSON",
                subtitle = "Portable backup with Termux restart commands turned off",
                emoji = "💾",
                badge = "BACKUP",
                target = SearchActionTarget.ExportPortsJson,
                keywords = "export backup json monitored ports 3080 dsh node python ssh safe"
            ),
            GlobalSearchItem(
                id = "action_import_ports_json",
                category = SearchCategory.ACTIONS,
                title = "Import Monitored Ports JSON",
                subtitle = "Merge or replace ports from backup (restart commands forced off)",
                emoji = "📥",
                badge = "RESTORE",
                target = SearchActionTarget.ImportPortsJson,
                keywords = "import restore merge replace json monitored ports backup 3080 safe"
            ),
            GlobalSearchItem(
                id = "action_snooze_alerts_1h",
                category = SearchCategory.ACTIONS,
                title = "Mute Alerts for 1 Hour",
                subtitle = "Temporarily silence background port and tunnel drop notifications",
                emoji = "🔕",
                badge = "SNOOZE",
                target = SearchActionTarget.SnoozeAlertsOneHour,
                keywords = "mute snooze silence pause alerts notifications 1 hour termux"
            ),
            GlobalSearchItem(
                id = "action_return_primary_relay",
                category = SearchCategory.ACTIONS,
                title = "Return to Primary Tunnel Relay",
                subtitle = "Reset failover pin back to Pinggy Primary (443)",
                emoji = "↩️",
                badge = "PRIMARY",
                target = SearchActionTarget.ReturnPrimaryRelay,
                keywords = "return primary pinggy reset failover relay backup serveo"
            ),
            GlobalSearchItem(
                id = "action_record_macro",
                category = SearchCategory.ACTIONS,
                title = "Record New Gesture Macro",
                subtitle = "Open the multi-touch gesture recorder studio",
                emoji = "🎬",
                badge = "ACTION",
                target = SearchActionTarget.OpenGestureRecorder,
                keywords = "record create new gesture macro swipe tap pinch studio"
            ),
            GlobalSearchItem(
                id = "action_a11y_inspector",
                category = SearchCategory.ACTIONS,
                title = "Open Accessibility Inspector",
                subtitle = "Scan live screen nodes and run gesture self-test",
                emoji = "🔍",
                badge = "ACTION",
                target = SearchActionTarget.OpenAccessibilityInspector,
                keywords = "inspect accessibility scan nodes ui tree self test"
            )
        )

        // 3. MCP Tools (all real tools in McpToolRegistry)
        snapshot.tools.forEach { tool ->
            items += GlobalSearchItem(
                id = "tool_${tool.name}",
                category = SearchCategory.TOOLS,
                title = tool.title,
                subtitle = "${tool.name} • ${tool.description}",
                emoji = if (tool.isWriteAction) "🛠️" else "📖",
                badge = if (tool.isWriteAction) "WRITE" else "READ",
                target = SearchActionTarget.OpenToolPlayground(tool.name),
                keywords = "${tool.name} ${tool.category.name} ${tool.description}"
            )
        }

        // 4. Playbooks
        snapshot.playbooks.forEach { playbook ->
            items += GlobalSearchItem(
                id = "playbook_${playbook.id}",
                category = SearchCategory.PLAYBOOKS,
                title = playbook.name,
                subtitle = "${playbook.category} • ${playbook.nodes.size} nodes • ${playbook.description}",
                emoji = playbook.emoji,
                badge = if (playbook.isMultiApp) "MULTI-APP" else "PLAYBOOK",
                target = SearchActionTarget.OpenPlaybook(playbook.id),
                keywords = "${playbook.category} ${playbook.appBadges.joinToString(" ")} ${playbook.description}"
            )
        }

        // 5. Gesture Macros
        snapshot.gestureMacros.forEach { macro ->
            items += GlobalSearchItem(
                id = "macro_${macro.id}",
                category = SearchCategory.MACROS,
                title = macro.name,
                subtitle = "${macro.steps.size} steps • ${macro.description.ifBlank { macro.targetPackage.ifBlank { "Tap to replay" } }}",
                emoji = "👆",
                badge = "MACRO",
                target = SearchActionTarget.PlayGestureMacro(macro.id),
                keywords = "${macro.tags.joinToString(" ")} ${macro.targetPackage} ${macro.voiceTriggerPhrase} ${macro.description}"
            )
        }

        // 6. Security: Authorized OAuth Clients
        snapshot.authorizedClients.forEach { client ->
            items += GlobalSearchItem(
                id = "oauth_${client.sessionId}",
                category = SearchCategory.SECURITY,
                title = client.clientName.ifBlank { client.clientId },
                subtitle = "OAuth client • ${client.tokenFingerprint} • ${client.grantType}",
                emoji = "🔐",
                badge = "SESSION",
                target = SearchActionTarget.OpenSecuritySessions,
                keywords = "${client.clientId} ${client.clientName} ${client.grantedScopes.joinToString(" ") { it.id }}"
            )
        }

        // 7. Recent Telemetry Logs (up to 60 newest)
        snapshot.telemetryLogs.take(60).forEach { log ->
            val isErr = log.severity == TelemetryLogSeverity.ERROR || log.severity == TelemetryLogSeverity.WARNING
            items += GlobalSearchItem(
                id = "telemetry_${log.id}",
                category = SearchCategory.LOGS,
                title = log.title,
                subtitle = log.message,
                emoji = when (log.severity) {
                    TelemetryLogSeverity.ERROR -> "🔥"
                    TelemetryLogSeverity.WARNING -> "⚠️"
                    TelemetryLogSeverity.INFO -> "ℹ️"
                },
                badge = log.severity.name,
                target = SearchActionTarget.OpenTelemetryLogs(log.category),
                keywords = "${log.category.name} ${log.source} ${log.detail}",
                isErrorEntry = isErr,
                errorSource = log.source
            )
        }

        // 8. Recent Audit Logs (up to 40 newest)
        snapshot.auditLogs.take(40).forEach { entry ->
            items += GlobalSearchItem(
                id = "audit_${entry.id}",
                category = SearchCategory.LOGS,
                title = entry.toolName?.takeIf { it.isNotBlank() } ?: entry.method,
                subtitle = "${entry.source} • ${entry.responseSummary}",
                emoji = "📝",
                badge = "AUDIT",
                target = SearchActionTarget.NavigateDestination(AppDestination.PRIVACY),
                keywords = "${entry.method} ${entry.source} ${entry.toolName.orEmpty()} ${entry.requestSummary} ${entry.responseSummary}"
            )
        }

        // 9. Device Downloads & Picked Files (up to 50)
        snapshot.deviceDownloads.take(50).forEach { dl ->
            items += GlobalSearchItem(
                id = "download_${dl.id}",
                category = SearchCategory.FILES,
                title = dl.displayName,
                subtitle = "${dl.relativePath} • ${dl.mimeType}",
                emoji = "📄",
                badge = "FILE",
                target = SearchActionTarget.PreviewDownload(dl.id),
                keywords = "${dl.displayName} ${dl.relativePath} ${dl.mimeType}"
            )
        }

        // 10. VFS Entries (up to 40)
        snapshot.vfsEntries.take(40).forEach { vfs ->
            items += GlobalSearchItem(
                id = "vfs_${vfs.virtualPath}",
                category = SearchCategory.FILES,
                title = vfs.name,
                subtitle = vfs.virtualPath,
                emoji = if (vfs.isDirectory) "📂" else "📃",
                badge = if (vfs.isDirectory) "DIR" else "VFS",
                target = if (vfs.isDirectory) {
                    SearchActionTarget.NavigateDestination(AppDestination.CONTROL)
                } else {
                    SearchActionTarget.PreviewVfsFile(vfs.virtualPath)
                },
                keywords = "${vfs.name} ${vfs.virtualPath} ${vfs.mountRoot}"
            )
        }

        // 11. Termux Command History (up to 30)
        snapshot.termuxHistory.take(30).forEach { cmd ->
            items += GlobalSearchItem(
                id = "termux_${cmd.id}",
                category = SearchCategory.TERMINAL,
                title = cmd.command,
                subtitle = "exit ${cmd.exitCode} • ${cmd.outputPreview.take(80).ifBlank { cmd.target }}",
                emoji = if (cmd.success) "💻" else "❌",
                badge = if (cmd.success) "OK" else "FAIL",
                target = SearchActionTarget.NavigateDestination(AppDestination.CONTROL),
                keywords = "${cmd.command} ${cmd.target} ${cmd.outputPreview}",
                isErrorEntry = !cmd.success,
                errorSource = "TermuxShellBridge"
            )
        }

        return items
    }

    fun countByCategory(index: List<GlobalSearchItem>, query: String): Map<SearchCategory, Int> {
        val trimmed = query.trim()
        val matched = if (trimmed.isEmpty()) index else search(trimmed, SearchCategory.ALL, index, limit = Int.MAX_VALUE)
        val counts = LinkedHashMap<SearchCategory, Int>(SearchCategory.entries.size)
        counts[SearchCategory.ALL] = matched.size
        SearchCategory.entries.forEach { cat ->
            if (cat != SearchCategory.ALL) {
                counts[cat] = matched.count { it.category == cat }
            }
        }
        return counts
    }

    fun search(
        query: String,
        categoryFilter: SearchCategory,
        index: List<GlobalSearchItem>,
        limit: Int = 80
    ): List<GlobalSearchItem> {
        val filtered = if (categoryFilter == SearchCategory.ALL) {
            index
        } else {
            index.filter { it.category == categoryFilter }
        }

        val normalizedQuery = query.trim().lowercase(Locale.US)
        if (normalizedQuery.isEmpty()) {
            return filtered.take(limit)
        }

        val tokens = normalizedQuery.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val scored = ArrayList<Pair<Int, GlobalSearchItem>>()

        for (item in filtered) {
            val titleLower = item.title.lowercase(Locale.US)
            val subtitleLower = item.subtitle.lowercase(Locale.US)
            val keywordsLower = item.keywords.lowercase(Locale.US)
            val badgeLower = item.badge.lowercase(Locale.US)
            val catLower = item.category.label.lowercase(Locale.US)
            val haystack = "$titleLower $subtitleLower $keywordsLower $badgeLower $catLower"

            if (!tokens.all { haystack.contains(it) }) continue

            var score = 0
            if (titleLower == normalizedQuery) score += 200
            else if (titleLower.startsWith(normalizedQuery)) score += 120
            else if (titleLower.contains(normalizedQuery)) score += 80

            for (tok in tokens) {
                when {
                    titleLower.startsWith(tok) -> score += 35
                    titleLower.contains(tok) -> score += 22
                    badgeLower == tok || catLower.contains(tok) -> score += 15
                    subtitleLower.contains(tok) -> score += 10
                    keywordsLower.contains(tok) -> score += 6
                }
            }

            // Slightly boost screens & actions so navigation feels instantaneous
            if (item.category == SearchCategory.SCREENS || item.category == SearchCategory.ACTIONS) {
                score += 8
            }

            scored += score to item
        }

        return scored
            .sortedWith(
                compareByDescending<Pair<Int, GlobalSearchItem>> { it.first }
                    .thenBy { it.second.category.ordinal }
                    .thenBy { it.second.title.lowercase(Locale.US) }
            )
            .take(limit)
            .map { it.second }
    }
}
