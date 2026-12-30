package com.example.service

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.data.DeviceReadiness
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogSeverity
import com.example.data.TermuxBridgeStatus
import com.example.data.TunnelStatus
import com.example.mcp.TermuxBridgeClient

enum class HealthAlertSeverity {
    CRITICAL,
    WARNING,
    INFO
}

sealed interface HealthAlertAction {
    data object ReconnectTunnel : HealthAlertAction
    data object OpenSurvivalChecklist : HealthAlertAction
    data object OpenBatteryUnrestricted : HealthAlertAction
    data object CopyTermuxWatchdog : HealthAlertAction
    data object CopyLocalHttpUrl : HealthAlertAction
    data object OpenTermuxApp : HealthAlertAction
    data object PingTunnel : HealthAlertAction
    data object OpenErrorLogs : HealthAlertAction
}

data class LiveHealthAlert(
    val id: String,
    val severity: HealthAlertSeverity,
    val emoji: String,
    val title: String,
    val message: String,
    val primaryActionLabel: String,
    val primaryAction: HealthAlertAction,
    val secondaryActionLabel: String? = null,
    val secondaryAction: HealthAlertAction? = null,
    val copyableDetail: String
)

enum class SurvivalItemStatus {
    OK,
    NEEDS_ACTION,
    RECOMMENDED
}

enum class SurvivalDeepLinkAction {
    IGNORE_BATTERY_OPTIMIZATIONS,
    HYPEROS_AUTOSTART,
    HYPEROS_BATTERY_SAVER,
    APP_INFO_SELF,
    TERMUX_APP_INFO,
    OPEN_TERMUX,
    COPY_TERMUX_WATCHDOG,
    COPY_LOCAL_HTTP_URL,
    OPEN_CHROME_SETTINGS,
    ACCESSIBILITY_SETTINGS,
    RECONNECT_TUNNEL
}

data class SurvivalChecklistItem(
    val id: String,
    val status: SurvivalItemStatus,
    val emoji: String,
    val title: String,
    val subtitle: String,
    val primaryLabel: String,
    val primaryAction: SurvivalDeepLinkAction,
    val secondaryLabel: String? = null,
    val secondaryAction: SurvivalDeepLinkAction? = null
)

data class DeviceMemorySnapshot(
    val availableRamMb: Long? = null,
    val totalRamMb: Long? = null,
    val isLowMemory: Boolean = false
)

/**
 * Evaluates live mobile connection health (RAM pressure, Chrome HTTP->HTTPS upgrades,
 * tunnel drops/502s, Termux bridge outages, and battery restrictions) and generates
 * prioritized alerts plus a Xiaomi HyperOS & Termux survival checklist with deep links.
 */
object RuntimeHealthEvaluator {

    const val ALERT_CHROME_TLS = "chrome_tls_upgrade"
    const val ALERT_LOW_RAM = "low_ram_pressure"
    const val ALERT_TUNNEL_ERROR = "tunnel_unhealthy"
    const val ALERT_TERMUX_OFFLINE = "termux_offline"
    const val ALERT_BATTERY_RESTRICTED = "battery_restricted"
    const val ALERT_WATCHDOG_UNHEALTHY = "watchdog_unhealthy"

    const val LOW_RAM_WARNING_THRESHOLD_MB = 1200L
    const val RECENT_EVENT_WINDOW_MS = 10 * 60_000L

    fun isXiaomiOrHyperOs(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        return manufacturer.contains("xiaomi") ||
            manufacturer.contains("redmi") ||
            manufacturer.contains("poco") ||
            brand.contains("xiaomi") ||
            brand.contains("redmi") ||
            brand.contains("poco") ||
            hasSystemProperty("ro.miui.ui.version.name") ||
            hasSystemProperty("ro.mi.os.version.name")
    }

    fun readMemorySnapshot(context: Context): DeviceMemorySnapshot {
        return runCatching {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            DeviceMemorySnapshot(
                availableRamMb = info.availMem / (1024L * 1024L),
                totalRamMb = info.totalMem / (1024L * 1024L),
                isLowMemory = info.lowMemory
            )
        }.getOrDefault(DeviceMemorySnapshot())
    }

    fun evaluateAlerts(
        config: ServerConfig,
        stats: ServerRuntimeStats,
        readiness: DeviceReadiness,
        termuxStatus: TermuxBridgeStatus,
        telemetryLogs: List<TelemetryEventLog>,
        memory: DeviceMemorySnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): List<LiveHealthAlert> {
        val alerts = mutableListOf<LiveHealthAlert>()
        val localUrl = "http://127.0.0.1:${config.port}"

        // 1. Recent Chrome HTTP -> HTTPS TLS upgrade sent to plaintext local port
        val recentTlsEvent = telemetryLogs.firstOrNull { ev ->
            nowMs - ev.timestampMs <= RECENT_EVENT_WINDOW_MS &&
                (ev.title.contains("HTTPS sent to plain HTTP", ignoreCase = true) ||
                    ev.detail.contains("TLS ClientHello", ignoreCase = true))
        }
        if (recentTlsEvent != null) {
            alerts += LiveHealthAlert(
                id = ALERT_CHROME_TLS,
                severity = HealthAlertSeverity.WARNING,
                emoji = "🔒",
                title = "HTTPS sent to plain HTTP port",
                message = "A browser upgraded $localUrl to https://. Open plain http:// instead or use the public HTTPS tunnel URL.",
                primaryActionLabel = "Copy http://",
                primaryAction = HealthAlertAction.CopyLocalHttpUrl,
                secondaryActionLabel = "Error Logs",
                secondaryAction = HealthAlertAction.OpenErrorLogs,
                copyableDetail = "${recentTlsEvent.title}: ${recentTlsEvent.message} (${recentTlsEvent.detail})"
            )
        }

        // 2. Tunnel error / 502 / CONNECTION_CLOSED
        if (stats.tunnelStatus == TunnelStatus.ERROR) {
            val errText = stats.tunnelError?.takeIf { it.isNotBlank() }
                ?: stats.lastError?.takeIf { it.isNotBlank() }
                ?: "HTTPS reverse tunnel disconnected or returned 502 Bad Gateway."
            alerts += LiveHealthAlert(
                id = ALERT_TUNNEL_ERROR,
                severity = HealthAlertSeverity.CRITICAL,
                emoji = "📡",
                title = "Tunnel connection dropped",
                message = errText,
                primaryActionLabel = "Reconnect",
                primaryAction = HealthAlertAction.ReconnectTunnel,
                secondaryActionLabel = "Error Logs",
                secondaryAction = HealthAlertAction.OpenErrorLogs,
                copyableDetail = "Tunnel Error (${stats.activeRelayLabel.ifBlank { "default" }}): $errText"
            )
        }

        // 3. Tight RAM / HyperOS low-memory kill risk
        val recentRamEvent = telemetryLogs.firstOrNull { ev ->
            nowMs - ev.timestampMs <= RECENT_EVENT_WINDOW_MS &&
                ev.severity != TelemetryLogSeverity.INFO &&
                ev.title.contains("Low RAM pressure", ignoreCase = true)
        }
        val availMb = memory.availableRamMb
        val tightRamNow = memory.isLowMemory || (availMb != null && availMb in 1L..LOW_RAM_WARNING_THRESHOLD_MB)
        if (tightRamNow || recentRamEvent != null) {
            val ramLabel = availMb?.let { "~$it MB free" } ?: "tight RAM"
            alerts += LiveHealthAlert(
                id = ALERT_LOW_RAM,
                severity = if (memory.isLowMemory || (availMb != null && availMb < 750L)) {
                    HealthAlertSeverity.CRITICAL
                } else {
                    HealthAlertSeverity.WARNING
                },
                emoji = "🧠",
                title = "Low RAM pressure ($ramLabel)",
                message = "HyperOS/Android may stop Termux, Node.js, or the tunnel in the background. Apply the survival checklist.",
                primaryActionLabel = "Fix Guide",
                primaryAction = HealthAlertAction.OpenSurvivalChecklist,
                secondaryActionLabel = "Error Logs",
                secondaryAction = HealthAlertAction.OpenErrorLogs,
                copyableDetail = "Low RAM: availMb=${availMb ?: -1}, totalMb=${memory.totalRamMb ?: -1}, lowMemory=${memory.isLowMemory}, recentEvent=${recentRamEvent?.detail.orEmpty()}"
            )
        }

        // 4. Termux bridge enabled but offline
        if (config.termuxBridge.enabled && !termuxStatus.isConnected) {
            alerts += LiveHealthAlert(
                id = ALERT_TERMUX_OFFLINE,
                severity = HealthAlertSeverity.WARNING,
                emoji = "💻",
                title = "Termux bridge offline (:${config.termuxBridge.port})",
                message = "Termux may have been stopped by battery saver or low RAM. Copy the watchdog command with termux-wake-lock.",
                primaryActionLabel = "Copy Watchdog",
                primaryAction = HealthAlertAction.CopyTermuxWatchdog,
                secondaryActionLabel = "Error Logs",
                secondaryAction = HealthAlertAction.OpenErrorLogs,
                copyableDetail = "Termux Bridge offline on http://127.0.0.1:${config.termuxBridge.port}: ${termuxStatus.statusMessage}"
            )
        }

        // 5. Foreground /health self-watchdog or PARTIAL_WAKE_LOCK anomaly once watchdog telemetry is active or an error is recorded
        val wd = stats.watchdog
        val watchdogActive = wd.totalChecks > 0 || wd.foregroundActive || wd.wakeLockHeld
        val watchdogFault = !wd.lastError.isNullOrBlank() ||
            (stats.isRunning && watchdogActive && (!wd.wakeLockHeld || !wd.foregroundActive || !wd.healthy))
        if (watchdogFault) {
            val detailMsg = wd.lastError?.takeIf { it.isNotBlank() } ?: when {
                !wd.foregroundActive -> "Foreground service notification is inactive; HyperOS may freeze port ${config.port}."
                !wd.wakeLockHeld -> "PARTIAL_WAKE_LOCK is not held; CPU sleep can suspend port ${config.port}."
                else -> "/health self-watchdog on port ${wd.watchedPort} is healing (${wd.consecutiveFailures} failures)."
            }
            alerts += LiveHealthAlert(
                id = ALERT_WATCHDOG_UNHEALTHY,
                severity = if (!wd.lastError.isNullOrBlank()) HealthAlertSeverity.CRITICAL else HealthAlertSeverity.WARNING,
                emoji = "🛡️",
                title = "Port ${wd.watchedPort} HyperOS guard needs attention",
                message = detailMsg,
                primaryActionLabel = "Fix Guide",
                primaryAction = HealthAlertAction.OpenSurvivalChecklist,
                secondaryActionLabel = "Error Logs",
                secondaryAction = HealthAlertAction.OpenErrorLogs,
                copyableDetail = HealthWatchdogHelper.buildErrorReport(wd)
            )
        }

        // 6. Battery optimization still active while server/continuous mode is on
        if ((stats.isRunning || config.continuousServerEnabled) && !readiness.batteryOptimizationIgnored) {
            alerts += LiveHealthAlert(
                id = ALERT_BATTERY_RESTRICTED,
                severity = HealthAlertSeverity.INFO,
                emoji = "🔋",
                title = "Battery optimization is active",
                message = "Allow Unrestricted battery usage so the MCP server and HTTPS tunnel stay alive with the screen off.",
                primaryActionLabel = "Allow Now",
                primaryAction = HealthAlertAction.OpenBatteryUnrestricted,
                secondaryActionLabel = "Checklist",
                secondaryAction = HealthAlertAction.OpenSurvivalChecklist,
                copyableDetail = "Battery optimization is not exempted for Remote MCP. HyperOS/Android Doze can freeze sockets after ~1 minute."
            )
        }

        return alerts.sortedBy { it.severity.ordinal }
    }

    fun buildSurvivalChecklist(
        config: ServerConfig,
        stats: ServerRuntimeStats,
        readiness: DeviceReadiness,
        termuxStatus: TermuxBridgeStatus,
        memory: DeviceMemorySnapshot,
        isHyperOsDevice: Boolean
    ): List<SurvivalChecklistItem> {
        val localUrl = "http://127.0.0.1:${config.port}"
        val ramText = when {
            memory.availableRamMb != null && memory.totalRamMb != null ->
                "${memory.availableRamMb} MB free of ${memory.totalRamMb} MB"
            memory.availableRamMb != null -> "${memory.availableRamMb} MB free"
            else -> "Unable to read RAM"
        }
        val ramOk = !memory.isLowMemory && (memory.availableRamMb == null || memory.availableRamMb > LOW_RAM_WARNING_THRESHOLD_MB)

        val wd = stats.watchdog
        return listOf(
            SurvivalChecklistItem(
                id = "battery_unrestricted",
                status = if (readiness.batteryOptimizationIgnored) SurvivalItemStatus.OK else SurvivalItemStatus.NEEDS_ACTION,
                emoji = "🔋",
                title = "Unrestricted Battery (Remote MCP)",
                subtitle = if (readiness.batteryOptimizationIgnored) {
                    "Exempt from Android Doze so sockets keep running in standby."
                } else {
                    "Required: exempt Remote MCP from battery optimization to stop 60s drops."
                },
                primaryLabel = if (readiness.batteryOptimizationIgnored) "Battery Settings" else "Allow Unrestricted",
                primaryAction = SurvivalDeepLinkAction.IGNORE_BATTERY_OPTIMIZATIONS
            ),
            SurvivalChecklistItem(
                id = "hyperos_autostart",
                status = SurvivalItemStatus.RECOMMENDED,
                emoji = "🚀",
                title = if (isHyperOsDevice) "HyperOS / MIUI Autostart" else "Background Autostart",
                subtitle = if (isHyperOsDevice) {
                    "Enable Autostart for Remote MCP and Termux so HyperOS restarts them instead of killing them."
                } else {
                    "Check your manufacturer's background launch settings for Remote MCP and Termux."
                },
                primaryLabel = "Open Autostart",
                primaryAction = SurvivalDeepLinkAction.HYPEROS_AUTOSTART,
                secondaryLabel = "App Info",
                secondaryAction = SurvivalDeepLinkAction.APP_INFO_SELF
            ),
            SurvivalChecklistItem(
                id = "hyperos_power_saver",
                status = SurvivalItemStatus.RECOMMENDED,
                emoji = "🛡️",
                title = if (isHyperOsDevice) "Battery Saver: No Restrictions" else "App Battery & Background",
                subtitle = "Set Remote MCP (and Termux) to 'No restrictions' and lock them in Recents.",
                primaryLabel = "Power Settings",
                primaryAction = SurvivalDeepLinkAction.HYPEROS_BATTERY_SAVER,
                secondaryLabel = "Termux Info",
                secondaryAction = SurvivalDeepLinkAction.TERMUX_APP_INFO
            ),
            SurvivalChecklistItem(
                id = "termux_watchdog",
                status = when {
                    !config.termuxBridge.enabled -> SurvivalItemStatus.RECOMMENDED
                    termuxStatus.isConnected -> SurvivalItemStatus.OK
                    else -> SurvivalItemStatus.NEEDS_ACTION
                },
                emoji = "💻",
                title = "Termux Wake Lock & Watchdog",
                subtitle = if (termuxStatus.isConnected) {
                    "Bridge online on http://127.0.0.1:${config.termuxBridge.port}."
                } else {
                    "Paste the watchdog command in Termux to run termux-wake-lock and auto-restart on RAM kills."
                },
                primaryLabel = "Copy Watchdog",
                primaryAction = SurvivalDeepLinkAction.COPY_TERMUX_WATCHDOG,
                secondaryLabel = if (termuxStatus.isTermuxInstalled) "Open Termux" else null,
                secondaryAction = if (termuxStatus.isTermuxInstalled) SurvivalDeepLinkAction.OPEN_TERMUX else null
            ),
            SurvivalChecklistItem(
                id = "http_not_https_local",
                status = SurvivalItemStatus.RECOMMENDED,
                emoji = "🌐",
                title = "Keep Localhost on Plain http://",
                subtitle = "Disable Chrome's HTTPS-First upgrade for local ports or always open $localUrl explicitly.",
                primaryLabel = "Copy http:// URL",
                primaryAction = SurvivalDeepLinkAction.COPY_LOCAL_HTTP_URL,
                secondaryLabel = "Open Chrome",
                secondaryAction = SurvivalDeepLinkAction.OPEN_CHROME_SETTINGS
            ),
            SurvivalChecklistItem(
                id = "accessibility_guard",
                status = if (readiness.accessibilityEnabled) SurvivalItemStatus.OK else SurvivalItemStatus.NEEDS_ACTION,
                emoji = "👆",
                title = "Accessibility Control Service",
                subtitle = if (readiness.accessibilityEnabled) {
                    "Connected for taps, swipes, and screen tree reading."
                } else {
                    "Turn on Remote MCP Control in Android Accessibility settings."
                },
                primaryLabel = "Accessibility",
                primaryAction = SurvivalDeepLinkAction.ACCESSIBILITY_SETTINGS
            ),
            SurvivalChecklistItem(
                id = "ram_and_tunnel_health",
                status = if (
                    ramOk &&
                    stats.tunnelStatus != TunnelStatus.ERROR &&
                    (!stats.isRunning || (wd.totalChecks == 0 && !wd.foregroundActive && wd.lastError.isNullOrBlank()) || (wd.foregroundActive && wd.wakeLockHeld && wd.healthy))
                ) {
                    SurvivalItemStatus.OK
                } else {
                    SurvivalItemStatus.NEEDS_ACTION
                },
                emoji = "🛡️",
                title = "RAM, FGS, WakeLock & /health :${wd.watchedPort}",
                subtitle = "$ramText • Tunnel: ${stats.tunnelStatus.name} • FGS=${if (wd.foregroundActive) "ON" else "OFF"} • PARTIAL_WAKE_LOCK=${if (wd.wakeLockHeld) "HELD" else "OFF"} • /health=${if (wd.healthy) "OK" else "STANDBY"} (${wd.totalChecks} checks)",
                primaryLabel = "Reconnect Tunnel",
                primaryAction = SurvivalDeepLinkAction.RECONNECT_TUNNEL,
                secondaryLabel = "Power Settings",
                secondaryAction = SurvivalDeepLinkAction.HYPEROS_BATTERY_SAVER
            )
        )
    }

    fun buildCopyableSurvivalReport(
        config: ServerConfig,
        stats: ServerRuntimeStats,
        readiness: DeviceReadiness,
        termuxStatus: TermuxBridgeStatus,
        memory: DeviceMemorySnapshot,
        alerts: List<LiveHealthAlert>
    ): String = buildString {
        appendLine("=== HyperOS & Termux Survival Report ===")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("HyperOS/MIUI detected: ${isXiaomiOrHyperOs()}")
        appendLine("RAM: avail=${memory.availableRamMb ?: -1} MB / total=${memory.totalRamMb ?: -1} MB (lowMemory=${memory.isLowMemory})")
        appendLine("Server: running=${stats.isRunning}, port=${config.port}, tunnel=${stats.tunnelStatus.name}, relay=${stats.activeRelayLabel}")
        val wd = stats.watchdog
        appendLine("HyperOS Guard: fgs=${wd.foregroundActive}, partialWakeLock=${wd.wakeLockHeld}, wifiLock=${wd.wifiLockHeld}, /health=${wd.healthy}, watchedPort=${wd.watchedPort}, checks=${wd.totalChecks}, heals=${wd.healRestartCount}, latencyMs=${wd.lastLatencyMs ?: -1}")
        if (!wd.lastError.isNullOrBlank()) appendLine("Watchdog Error: ${wd.lastError}")
        if (!stats.tunnelError.isNullOrBlank()) appendLine("Tunnel Error: ${stats.tunnelError}")
        appendLine("Battery Unrestricted: ${readiness.batteryOptimizationIgnored}")
        appendLine("Accessibility Enabled: ${readiness.accessibilityEnabled}")
        appendLine("Termux: installed=${termuxStatus.isTermuxInstalled}, enabled=${config.termuxBridge.enabled}, connected=${termuxStatus.isConnected}, port=${config.termuxBridge.port}")
        appendLine("Active Alerts (${alerts.size}):")
        if (alerts.isEmpty()) {
            appendLine("- None (healthy)")
        } else {
            alerts.forEach { appendLine("- [${it.severity}] ${it.title}: ${it.copyableDetail}") }
        }
    }

    private fun hasSystemProperty(key: String): Boolean = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java)
        val propVal = get.invoke(null, key) as? String
        propVal != null && propVal.isNotBlank()
    }.getOrDefault(false)
}

/**
 * Vendor-aware Android Settings deep-link launcher with safe fallbacks so buttons never dead-end
 * on stock Android, Pixel, Samsung, or Xiaomi HyperOS/MIUI ROMs.
 */
object SurvivalDeepLinks {

    fun openUnrestrictedBattery(context: Context): Boolean {
        val pkgUri = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetailsIntent(context.packageName)
        )
        return launchFirstSupported(context, candidates)
    }

    fun openHyperOsAutostart(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
            ).putExtra("extra_pkgname", context.packageName),
            appDetailsIntent(context.packageName)
        )
        return launchFirstSupported(context, candidates)
    }

    fun openHyperOsBatterySaver(context: Context): Boolean {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                )
            ).apply {
                putExtra("package_name", context.packageName)
                putExtra("package_label", "Remote MCP")
            },
            Intent().setComponent(
                ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity"
                )
            ),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetailsIntent(context.packageName)
        )
        return launchFirstSupported(context, candidates)
    }

    fun openAppInfo(context: Context, packageName: String): Boolean {
        val candidates = listOf(
            appDetailsIntent(packageName),
            Intent(Settings.ACTION_APPLICATION_SETTINGS)
        )
        return launchFirstSupported(context, candidates)
    }

    fun openChrome(context: Context): Boolean {
        val chromeIntent = context.packageManager.getLaunchIntentForPackage("com.android.chrome")
        if (chromeIntent != null) {
            return runCatching {
                context.startActivity(chromeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    fun openAccessibilitySettings(context: Context): Boolean =
        launchFirstSupported(context, listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))

    fun openTermux(context: Context): Boolean = TermuxBridgeClient.openTermuxApp(context)

    private fun appDetailsIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))

    private fun launchFirstSupported(context: Context, intents: List<Intent>): Boolean {
        for (raw in intents) {
            val intent = raw.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }
}
