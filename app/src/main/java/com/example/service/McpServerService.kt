package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppErrorCode
import com.example.data.AppStateRegistry
import com.example.data.AutonomousWorkflowRun
import com.example.data.DropIncidentRecord
import com.example.data.ReliabilitySanitizer
import com.example.data.ServerConfig
import com.example.data.SettingsRepository
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.data.TunnelEventKind
import com.example.data.TunnelMode
import com.example.data.TunnelReconnectEvent
import com.example.data.TunnelStatus
import com.example.data.WorkflowRunStatus
import com.example.mcp.UniversalSshTunnelClient
import com.example.mcp.PersistentRelayTunnelClient
import com.example.mcp.TunnelBackoffPolicy
import com.example.mcp.TunnelClientEvent
import com.example.mcp.TunnelProxyConfig
import com.example.mcp.McpHttpServer
import com.example.mcp.McpJsonRpcHandler
import com.example.mcp.McpToolExecutor
import com.example.mcp.TermuxBridgeClient
import com.example.security.OAuthManager
import com.example.security.OAuthTokenLifecycleHelper
import com.example.vfs.SandboxedVfsService
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Foreground Service keeping the on-device MCP server and optional built-in HTTPS reverse tunnel
 * alive reliably in the background.
 */
class McpServerService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_MCP_SERVER"
        const val ACTION_STOP = "com.example.action.STOP_MCP_SERVER"
        const val ACTION_START_TUNNEL = "com.example.action.START_MCP_TUNNEL"
        const val ACTION_STOP_TUNNEL = "com.example.action.STOP_MCP_TUNNEL"
        const val ACTION_SWITCH_TUNNEL_RELAY = "com.example.action.SWITCH_TUNNEL_RELAY"
        const val ACTION_SWITCH_BACKUP_RELAY = "com.example.action.SWITCH_BACKUP_RELAY"
        const val ACTION_RETURN_PRIMARY_RELAY = "com.example.action.RETURN_PRIMARY_RELAY"
        const val ACTION_RECONNECT_TUNNEL = "com.example.action.RECONNECT_MCP_TUNNEL"
        const val ACTION_COPY_URL = "com.example.action.COPY_MCP_URL"
        const val ACTION_RESTART_PORT = "com.example.action.RESTART_MONITORED_PORT"
        const val ACTION_EXTEND_OAUTH = "com.example.action.EXTEND_OAUTH_SESSION"
        const val ACTION_RUN_RECOVERY_CHECK = "com.example.action.RUN_RECOVERY_CHECK"
        const val ACTION_RUN_WORKFLOW = "com.example.action.RUN_AUTONOMOUS_WORKFLOW"
        const val ACTION_CANCEL_WORKFLOW = "com.example.action.CANCEL_AUTONOMOUS_WORKFLOW"
        const val ACTION_SYNC_CONTINUOUS = "com.example.action.SYNC_CONTINUOUS_MODE"
        const val ACTION_SLEEP_HEARTBEAT = "com.example.action.TUNNEL_SLEEP_HEARTBEAT"
        const val ACTION_RUN_HEALTH_SELF_CHECK = "com.example.action.RUN_HEALTH_SELF_CHECK"

        const val EXTRA_GOAL = "extra_workflow_goal"
        const val EXTRA_MAX_STEPS = "extra_workflow_max_steps"
        const val EXTRA_DRY_RUN = "extra_workflow_dry_run"
        const val EXTRA_RUN_ID = "extra_workflow_run_id"
        const val EXTRA_PORT = "extra_monitored_port"
        const val EXTRA_SESSION_ID = "extra_oauth_session_id"
        const val EXTRA_OPEN_ERROR_LOGS = "extra_open_error_logs"
        const val EXTRA_OPEN_SURVIVAL_CHECKLIST = "extra_open_survival_checklist"
        const val EXTRA_OPEN_OAUTH_SESSIONS = "extra_open_oauth_sessions"

        private const val TAG = "McpServerService"
        private const val CHANNEL_ID = "remote_mcp_server_channel"
        private const val NOTIFICATION_ID = 4201
        private const val PORT_ALERT_NOTIFICATION_ID = 4202
        private const val OAUTH_EXPIRY_NOTIFICATION_ID = 4203
        private const val RELIABILITY_ALERT_GROUP_KEY = "remote_mcp_reliability_alerts"
        private const val BACKGROUND_MONITOR_INTERVAL_MS = 45_000L
        private const val SELF_WATCHDOG_INTERVAL_MS = HealthWatchdogHelper.DEFAULT_WATCHDOG_INTERVAL_MS
        private const val SELF_WATCHDOG_FAILURE_THRESHOLD = HealthWatchdogHelper.DEFAULT_FAILURE_THRESHOLD
        private const val PORT_LOG_COOLDOWN_MS = 30 * 60_000L
        private const val OAUTH_NOTIF_COOLDOWN_MS = 10 * 60_000L

        fun start(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, false)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, true)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }

        fun syncContinuousMode(context: Context) {
            if (!AppStateRegistry.runtimeStats.value.isRunning) return
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_SYNC_CONTINUOUS)
            runCatching { context.startService(intent) }
        }

        fun startTunnel(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, false)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_START_TUNNEL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopTunnel(context: Context) {
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_STOP_TUNNEL)
            context.startService(intent)
        }

        fun switchTunnelRelay(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, false)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_SWITCH_TUNNEL_RELAY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun switchToBackupRelay(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, false)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_SWITCH_BACKUP_RELAY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun returnToPrimaryRelay(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, false)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_RETURN_PRIMARY_RELAY)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun reconnectTunnel(context: Context) {
            ServerPersistenceHelper.markExplicitUserStop(context, false)
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_RECONNECT_TUNNEL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun triggerSleepHeartbeat(context: Context) {
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_SLEEP_HEARTBEAT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun runRecoveryCheck(context: Context) {
            if (!AppStateRegistry.runtimeStats.value.isRunning) return
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_RUN_RECOVERY_CHECK)
            runCatching { context.startService(intent) }
        }

        fun runHealthSelfCheck(context: Context) {
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_RUN_HEALTH_SELF_CHECK)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun restartMonitoredPort(context: Context, port: Int) {
            if (port !in 1..65535) return
            val intent = Intent(context, McpServerService::class.java)
                .setAction(ACTION_RESTART_PORT)
                .putExtra(EXTRA_PORT, port)
            runCatching { context.startService(intent) }
        }

        fun runAutonomousWorkflow(
            context: Context,
            goal: String,
            maxSteps: Int = 8,
            dryRun: Boolean = false
        ) {
            val intent = Intent(context, McpServerService::class.java)
                .setAction(ACTION_RUN_WORKFLOW)
                .putExtra(EXTRA_GOAL, goal)
                .putExtra(EXTRA_MAX_STEPS, maxSteps.coerceIn(1, 12))
                .putExtra(EXTRA_DRY_RUN, dryRun)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun cancelAutonomousWorkflow(context: Context, runId: String? = null) {
            val intent = Intent(context, McpServerService::class.java)
                .setAction(ACTION_CANCEL_WORKFLOW)
                .apply {
                    if (!runId.isNullOrBlank()) putExtra(EXTRA_RUN_ID, runId)
                }
            runCatching { context.startService(intent) }
                .onFailure { AutonomousWorkflowEngine.cancelWorkflow(runId) }
        }

        fun discoverLocalIpv4(): String {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
                val candidates = mutableListOf<String>()
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (addr in ni.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val ip = addr.hostAddress ?: continue
                            if (ni.name.startsWith("wlan", ignoreCase = true)) return ip
                            candidates.add(ip)
                        }
                    }
                }
                candidates.firstOrNull() ?: "127.0.0.1"
            }.getOrDefault("127.0.0.1")
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serverMutex = Mutex()
    private var httpServer: McpHttpServer? = null
    private val tunnelClient = UniversalSshTunnelClient()
    private val persistentRelayClient = PersistentRelayTunnelClient()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var accessibilityWatchdogJob: Job? = null
    private var backgroundMonitorJob: Job? = null
    private var selfWatchdogJob: Job? = null
    private val lastPortRestartAttemptMs = ConcurrentHashMap<Int, Long>()
    private val lastPortOfflineLogMs = ConcurrentHashMap<Int, Long>()
    private val reportedPortOffline = ConcurrentHashMap<Int, Boolean>()
    private val portSeenOnline = ConcurrentHashMap<Int, Boolean>()
    private val lastOAuthExpiryNotifMs = ConcurrentHashMap<String, Long>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var sleepWakeReceiver: BroadcastReceiver? = null
    @Volatile
    private var networkCallbackArmed: Boolean = false
    @Volatile
    private var lastNetworkRecoveryAtMs: Long = 0L
    @Volatile
    private var lastNetworkHandle: Long? = null
    @Volatile
    private var lastHasInternet: Boolean = false
    @Volatile
    private var lastValidated: Boolean = false
    @Volatile
    private var lastLinkSignature: String = ""
    @Volatile
    private var lastLocalSelfHealAtMs: Long = 0L
    @Volatile
    private var lastAutoFailoverSwitchAtMs: Long = 0L
    @Volatile
    private var foregroundActive: Boolean = false
    @Volatile
    private var watchdogConsecutiveFailures: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        registerSleepAndNetworkMonitors()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                ServerPersistenceHelper.markExplicitUserStop(applicationContext, true)
                serviceScope.launch {
                    serverMutex.withLock {
                        shutdownServerLocked()
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_SLEEP_HEARTBEAT -> {
                ensureForegroundStarted()
                serviceScope.launch {
                    serverMutex.withLock {
                        val repo = SettingsRepository(applicationContext)
                        val config = repo.ensureInitialized()
                        val currentIp = discoverLocalIpv4()
                        syncWakeLocks(cpuWakeLock = true, lowLatencyWifi = true)
                        val targetPort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 } ?: config.port
                        val healthProbe = if (httpServer != null && AppStateRegistry.runtimeStats.value.isRunning) {
                            HealthWatchdogHelper.probeLocalHealth(targetPort)
                        } else {
                            null
                        }
                        if (httpServer == null ||
                            !AppStateRegistry.runtimeStats.value.isRunning ||
                            healthProbe?.ok == false
                        ) {
                            if (healthProbe?.ok == false) {
                                Log.w(TAG, "Sleep heartbeat /health failed on port $targetPort (${healthProbe.detail}) — recovering")
                            }
                            startHttpServerAndOptionalTunnelLocked(
                                repo = repo,
                                config = config,
                                currentIp = currentIp,
                                forceStartTunnel = config.isManagedOnDeviceTunnel(),
                                keepAliveOnBindFailure = true
                            )
                        } else {
                            if (healthProbe != null) {
                                publishWatchdogEvaluation(
                                    probe = healthProbe,
                                    watchedPort = targetPort,
                                    failureThreshold = SELF_WATCHDOG_FAILURE_THRESHOLD
                                )
                            }
                            if (config.isManagedOnDeviceTunnel()) {
                                AppStateRegistry.updateRuntimeStats { it.copy(localIp = currentIp) }
                                val portMatches = isManagedTunnelPortSynced(config)
                                if (!isManagedTunnelRunning(config) ||
                                    !portMatches ||
                                    AppStateRegistry.runtimeStats.value.tunnelStatus == TunnelStatus.IDLE
                                ) {
                                    launchManagedTunnel(config, currentIp)
                                } else {
                                    notifyManagedTunnelWake(config, "Periodic sleep heartbeat")
                                }
                                ServerPersistenceHelper.scheduleSleepHeartbeat(applicationContext, delayMs = 30_000L)
                            } else if (config.continuousServerEnabled) {
                                AppStateRegistry.updateRuntimeStats { it.copy(localIp = currentIp) }
                                ServerPersistenceHelper.scheduleSleepHeartbeat(applicationContext, delayMs = 60_000L)
                            }
                        }
                    }
                }
                return START_STICKY
            }
            ACTION_SYNC_CONTINUOUS -> {
                serviceScope.launch {
                    serverMutex.withLock {
                        val cfg = SettingsRepository(applicationContext).ensureInitialized()
                        val isServerRunning = AppStateRegistry.runtimeStats.value.isRunning
                        syncWakeLocks(
                            cpuWakeLock = isServerRunning,
                            lowLatencyWifi = isServerRunning
                        )
                        syncAccessibilityWatchdog(cfg.continuousAccessibilityEnabled)
                        val stats = AppStateRegistry.runtimeStats.value
                        if (stats.isRunning) {
                            updateNotification(
                                endpoint = cfg.mcpEndpoint(stats.localIp, stats.liveTunnelUrl),
                                title = defaultNotificationTitle(cfg)
                            )
                        }
                    }
                }
                return START_STICKY
            }
            ACTION_COPY_URL -> {
                serviceScope.launch {
                    val config = SettingsRepository(applicationContext).ensureInitialized()
                    val stats = AppStateRegistry.runtimeStats.value
                    val endpoint = config.mcpEndpoint(
                        localIp = stats.localIp.ifBlank { discoverLocalIpv4() },
                        liveTunnelUrl = stats.liveTunnelUrl
                    )
                    Handler(Looper.getMainLooper()).post {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("MCP Server URL", endpoint))
                        Toast.makeText(
                            applicationContext,
                            getString(R.string.notif_url_copied_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                return START_STICKY
            }
            ACTION_RESTART_PORT -> {
                val port = intent.getIntExtra(EXTRA_PORT, -1)
                if (port in 1..65535) {
                    serviceScope.launch {
                        restartMonitoredPortViaTermux(port, manualTrigger = true)
                    }
                }
                return START_STICKY
            }
            ACTION_EXTEND_OAUTH -> {
                val sessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
                if (sessionId.isNotBlank()) {
                    serviceScope.launch {
                        val result = OAuthManager.extendSessionById(sessionId)
                        Handler(Looper.getMainLooper()).post {
                            result.fold(
                                onSuccess = { updated ->
                                    getSystemService(NotificationManager::class.java)
                                        ?.cancel(OAUTH_EXPIRY_NOTIFICATION_ID)
                                    lastOAuthExpiryNotifMs.remove(sessionId)
                                    Toast.makeText(
                                        applicationContext,
                                        getString(R.string.notif_oauth_extended_toast, updated.clientName),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onFailure = { err ->
                                    Toast.makeText(
                                        applicationContext,
                                        err.localizedMessage ?: "Unable to extend token",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    }
                }
                return START_STICKY
            }
            ACTION_RUN_RECOVERY_CHECK -> {
                serviceScope.launch {
                    runCatching { checkMonitoredPortsTick(triggerLabel = "Manual recovery check") }
                    runCatching { checkOAuthExpiryTick() }
                }
                return START_STICKY
            }
            ACTION_RUN_HEALTH_SELF_CHECK -> {
                ensureForegroundStarted()
                serviceScope.launch {
                    runManualHealthSelfCheck()
                }
                return START_STICKY
            }
            ACTION_SWITCH_BACKUP_RELAY -> {
                ensureForegroundStarted()
                serviceScope.launch {
                    serverMutex.withLock {
                        switchToNextBackupRelayLocked(
                            reason = "Manual backup relay switch",
                            postAlert = false
                        )
                    }
                }
                return START_STICKY
            }
            ACTION_RETURN_PRIMARY_RELAY -> {
                ensureForegroundStarted()
                serviceScope.launch {
                    serverMutex.withLock {
                        val repo = SettingsRepository(applicationContext)
                        val cfg = repo.ensureInitialized()
                        val prevRelay = if (cfg.turboTunnelEnabled && cfg.turboRelayHost.isNotBlank()) {
                            cfg.turboRelayHost
                        } else {
                            UniversalSshTunnelClient.DEFAULT_RELAY_HOST
                        }
                        val updatedCfg = cfg.copy(
                            turboTunnelEnabled = false,
                            turboRelayHost = UniversalSshTunnelClient.DEFAULT_RELAY_HOST,
                            turboRelayIp = "",
                            turboRelayLabel = TunnelFailoverController.labelForRelay(UniversalSshTunnelClient.DEFAULT_RELAY_HOST)
                        )
                        repo.saveConfig {
                            it.copy(
                                turboTunnelEnabled = false,
                                turboRelayHost = UniversalSshTunnelClient.DEFAULT_RELAY_HOST,
                                turboRelayIp = "",
                                turboRelayLabel = TunnelFailoverController.labelForRelay(UniversalSshTunnelClient.DEFAULT_RELAY_HOST)
                            )
                        }
                        TunnelFailoverController.resetToPrimaryRelay(
                            context = applicationContext,
                            fromRelay = prevRelay,
                            reason = "Manual return to primary relay"
                        )
                        AppStateRegistry.recordTelemetryEvent(
                            TelemetryEventLog(
                                category = TelemetryLogCategory.WS_RECONNECT,
                                severity = TelemetryLogSeverity.INFO,
                                title = "Returned to primary relay",
                                message = "Reset failover state to Pinggy Primary (443).",
                                source = "TunnelFailoverController"
                            )
                        )
                        val currentIp = discoverLocalIpv4()
                        if (AppStateRegistry.runtimeStats.value.isRunning) {
                            launchManagedTunnel(updatedCfg, currentIp)
                        }
                    }
                }
                return START_STICKY
            }
            ACTION_STOP_TUNNEL -> {
                serviceScope.launch {
                    serverMutex.withLock {
                        stopBuiltInTunnel()
                    }
                }
                return START_STICKY
            }
            ACTION_START_TUNNEL, ACTION_SWITCH_TUNNEL_RELAY, ACTION_RECONNECT_TUNNEL -> {
                ensureForegroundStarted()
                val manualReconnect = intent.action == ACTION_RECONNECT_TUNNEL ||
                    intent.action == ACTION_SWITCH_TUNNEL_RELAY
                serviceScope.launch {
                    serverMutex.withLock {
                        val repo = SettingsRepository(applicationContext)
                        val config = repo.ensureInitialized()
                        val currentIp = discoverLocalIpv4()
                        if (manualReconnect) {
                            AppStateRegistry.recordTunnelEvent(
                                TunnelReconnectEvent(
                                    kind = TunnelEventKind.RECONNECTING,
                                    title = if (intent.action == ACTION_SWITCH_TUNNEL_RELAY) {
                                        "Switching tunnel relay"
                                    } else {
                                        "Manual tunnel reconnect requested"
                                    },
                                    detail = "Evicting socket pools and re-establishing HTTPS reverse tunnel"
                                )
                            )
                        }
                        val curStats = AppStateRegistry.runtimeStats.value
                        val alreadyLiveHttps = isManagedTunnelRunning(config) &&
                            isManagedTunnelPortSynced(config) &&
                            curStats.tunnelStatus == TunnelStatus.CONNECTED &&
                            curStats.liveTunnelUrl.startsWith("https://", ignoreCase = true)
                        if (httpServer == null || !curStats.isRunning) {
                            startHttpServerAndOptionalTunnelLocked(repo, config, currentIp, forceStartTunnel = true)
                        } else if (!manualReconnect && alreadyLiveHttps) {
                            // Never tear down and rotate a working HTTPS URL on a redundant START_TUNNEL intent.
                            Log.i(TAG, "Keeping existing live HTTPS tunnel URL active: ${curStats.liveTunnelUrl}")
                        } else {
                            launchManagedTunnel(config, currentIp)
                        }
                    }
                }
                return START_STICKY
            }
            ACTION_RUN_WORKFLOW -> {
                val goal = intent.getStringExtra(EXTRA_GOAL).orEmpty().trim()
                val maxSteps = intent.getIntExtra(EXTRA_MAX_STEPS, 8).coerceIn(1, 12)
                val dryRun = intent.getBooleanExtra(EXTRA_DRY_RUN, false)
                ensureForegroundStarted()
                if (goal.isNotEmpty()) {
                    serviceScope.launch {
                        SettingsRepository(applicationContext).ensureInitialized()
                        AutonomousWorkflowEngine.startBackgroundWorkflow(
                            context = applicationContext,
                            goal = goal,
                            source = "MCP Service",
                            maxSteps = maxSteps,
                            dryRun = dryRun,
                            scope = serviceScope,
                            onProgress = { run -> updateWorkflowNotification(run) }
                        )
                    }
                }
                return START_STICKY
            }
            ACTION_CANCEL_WORKFLOW -> {
                val runId = intent.getStringExtra(EXTRA_RUN_ID)
                AutonomousWorkflowEngine.cancelWorkflow(runId)
                refreshOrReleaseNotificationAfterWorkflow()
                return if (AppStateRegistry.runtimeStats.value.isRunning) START_STICKY else START_NOT_STICKY
            }
            else -> {
                ensureForegroundStarted()
                serviceScope.launch {
                    serverMutex.withLock {
                        val repo = SettingsRepository(applicationContext)
                        val config = repo.ensureInitialized()
                        val currentIp = discoverLocalIpv4()
                        startHttpServerAndOptionalTunnelLocked(
                            repo = repo,
                            config = config,
                            currentIp = currentIp,
                            forceStartTunnel = config.isManagedOnDeviceTunnel()
                        )
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (ServerPersistenceHelper.shouldKeepAlive(applicationContext)) {
            Log.i(TAG, "Task removed while Always-On mode active — scheduling watchdog keep-alive")
            ServerPersistenceHelper.scheduleWatchdogRestart(applicationContext, delayMs = 1_500L)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        foregroundActive = false
        Log.w(TAG, "Foreground service timeout triggered (type=$fgsType)")
        if (ServerPersistenceHelper.shouldKeepAlive(applicationContext)) {
            ServerPersistenceHelper.scheduleWatchdogRestart(applicationContext, delayMs = 2_000L)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val shouldTrim = level == TRIM_MEMORY_BACKGROUND ||
            level == TRIM_MEMORY_MODERATE ||
            level == TRIM_MEMORY_COMPLETE ||
            level == TRIM_MEMORY_RUNNING_LOW ||
            level == TRIM_MEMORY_RUNNING_CRITICAL
        if (shouldTrim) {
            persistentRelayClient.trimMemory()
            val isCritical = level == TRIM_MEMORY_RUNNING_CRITICAL || level == TRIM_MEMORY_COMPLETE
            if (isCritical) {
                logLowMemoryPressure("onTrimMemory(level=$level)")
                if (ServerPersistenceHelper.shouldKeepAlive(applicationContext)) {
                    ServerPersistenceHelper.scheduleWatchdogRestart(applicationContext, delayMs = 2_000L)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        persistentRelayClient.trimMemory()
        logLowMemoryPressure("onLowMemory()")
        if (ServerPersistenceHelper.shouldKeepAlive(applicationContext)) {
            ServerPersistenceHelper.scheduleWatchdogRestart(applicationContext, delayMs = 2_000L)
        }
    }

    private fun logLowMemoryPressure(trigger: String) {
        val availMb = runCatching {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val info = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            info.availMem / (1024L * 1024L)
        }.getOrNull()
        val ramLabel = availMb?.let { "${it} MB available" } ?: "tight RAM"
        Log.w(TAG, "Memory pressure ($trigger) — $ramLabel; trimmed socket pools and armed watchdog")
        AppStateRegistry.recordTelemetryEvent(
            TelemetryEventLog(
                category = TelemetryLogCategory.WARNING_ALERT,
                severity = TelemetryLogSeverity.WARNING,
                title = "Low RAM pressure ($ramLabel)",
                message = "HyperOS/Android may stop background processes (Node.js/Termux or MCP). Trimmed idle pools and armed auto-restart watchdog.",
                source = "McpServerService",
                detail = trigger
            )
        )
    }

    override fun onDestroy() {
        val shouldRecover = ServerPersistenceHelper.shouldKeepAlive(applicationContext) &&
            AppStateRegistry.runtimeStats.value.isRunning
        unregisterSleepAndNetworkMonitors()
        super.onDestroy()
        shutdownServerLocked()
        serviceScope.cancel()
        if (shouldRecover) {
            ServerPersistenceHelper.scheduleWatchdogRestart(applicationContext, delayMs = 2_000L)
        }
    }

    private fun registerSleepAndNetworkMonitors() {
        if (networkCallback == null) {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                networkCallbackArmed = false
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val handle = network.networkHandle
                        if (!networkCallbackArmed) {
                            networkCallbackArmed = true
                            lastNetworkHandle = handle
                            return
                        }
                        if (lastNetworkHandle == handle) return
                        lastNetworkHandle = handle
                        handleNetworkOrSleepWake("Network available (4G/5G/Wi-Fi switch)", isNetworkHandoff = true)
                    }

                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        if (!networkCallbackArmed) return
                        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        val handle = network.networkHandle
                        // Ignore noisy RSSI/bandwidth updates on the same active network so live SSH URLs stay intact,
                        // while still catching 4G <-> 5G validation/route transitions.
                        if (lastNetworkHandle == handle &&
                            lastHasInternet == hasInternet &&
                            lastValidated == isValidated
                        ) return
                        lastNetworkHandle = handle
                        lastHasInternet = hasInternet
                        lastValidated = isValidated
                        if (hasInternet) {
                            handleNetworkOrSleepWake("Network route updated (4G/5G)", isNetworkHandoff = true)
                        }
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        if (!networkCallbackArmed) return
                        val signature = computeLinkSignature(
                            interfaceName = linkProperties.interfaceName,
                            addresses = linkProperties.linkAddresses.mapNotNull { it.address?.hostAddress }
                        )
                        if (signature == lastLinkSignature) return
                        lastLinkSignature = signature
                        handleNetworkOrSleepWake("IP/link changed (4G/5G handoff)", isNetworkHandoff = true)
                    }

                    override fun onLost(network: Network) {
                        if (!networkCallbackArmed) return
                        lastLinkSignature = ""
                        lastValidated = false
                        handleNetworkOrSleepWake("Network link lost", isNetworkHandoff = true)
                    }
                }
                runCatching {
                    cm.registerDefaultNetworkCallback(callback)
                    networkCallback = callback
                }.onFailure { err ->
                    Log.w(TAG, "Unable to register default network callback", err)
                }
            }
        }

        if (sleepWakeReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val action = intent?.action ?: return
                    when (action) {
                        PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> {
                            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                            val inDoze = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                pm?.isDeviceIdleMode == true
                            } else false
                            if (!inDoze) {
                                handleNetworkOrSleepWake("Exited Doze mode")
                            }
                        }
                        Intent.ACTION_SCREEN_ON -> handleNetworkOrSleepWake("Screen woke")
                        Intent.ACTION_USER_PRESENT -> handleNetworkOrSleepWake("Device unlocked")
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
                }
            }
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                sleepWakeReceiver = receiver
            }.onFailure { err ->
                Log.w(TAG, "Unable to register sleep/wake receiver", err)
            }
        }
    }

    private fun unregisterSleepAndNetworkMonitors() {
        networkCallback?.let { cb ->
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        networkCallbackArmed = false

        sleepWakeReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        sleepWakeReceiver = null
    }

    private fun handleNetworkOrSleepWake(reason: String, isNetworkHandoff: Boolean = false) {
        val now = System.currentTimeMillis()
        val minCooldownMs = if (isNetworkHandoff) 1_500L else 2_000L
        if (now - lastNetworkRecoveryAtMs < minCooldownMs) return
        lastNetworkRecoveryAtMs = now
        serviceScope.launch {
            if (isNetworkHandoff) {
                // Brief radio settle delay so 4G <-> 5G routing & DNS converge before probing.
                delay(1_200L)
            }
            val stats = AppStateRegistry.runtimeStats.value
            if (!stats.isRunning) return@launch
            val currentIp = discoverLocalIpv4()
            if (currentIp != stats.localIp) {
                AppStateRegistry.updateRuntimeStats { it.copy(localIp = currentIp) }
            }
            val cfg = AppStateRegistry.config.value
            if (cfg.isManagedOnDeviceTunnel()) {
                if (isManagedTunnelRunning(cfg)) {
                    notifyManagedTunnelWake(cfg, reason, isNetworkHandoff = isNetworkHandoff)
                } else {
                    serverMutex.withLock {
                        if (AppStateRegistry.runtimeStats.value.isRunning && !isManagedTunnelRunning(cfg)) {
                            launchManagedTunnel(cfg, currentIp)
                        }
                    }
                }
            }
            if (isNetworkHandoff) {
                runCatching { checkMonitoredPortsTick(triggerLabel = reason) }
            }
        }
    }

    private fun defaultNotificationTitle(config: ServerConfig = AppStateRegistry.config.value): String {
        val activePort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 } ?: config.port
        return "Running: port $activePort"
    }

    private fun syncAccessibilityWatchdog(enabled: Boolean) {
        if (!enabled) {
            accessibilityWatchdogJob?.cancel()
            accessibilityWatchdogJob = null
            ServerPersistenceHelper.clearAccessibilityRecoveryNotification(applicationContext)
            return
        }
        if (accessibilityWatchdogJob?.isActive == true) return
        accessibilityWatchdogJob = serviceScope.launch {
            var alertPosted = false
            while (isActive && ServerPersistenceHelper.isContinuousAccessibilityEnabled(applicationContext)) {
                val connected = RemoteControlAccessibilityService.instance != null ||
                    ServerPersistenceHelper.isAccessibilityEnabledInSystem(applicationContext)
                AppStateRegistry.setAccessibilityConnected(connected)
                if (connected) {
                    if (alertPosted) {
                        ServerPersistenceHelper.clearAccessibilityRecoveryNotification(applicationContext)
                        alertPosted = false
                    }
                } else if (!alertPosted) {
                    ServerPersistenceHelper.postAccessibilityRecoveryNotification(applicationContext)
                    alertPosted = true
                }
                delay(15_000L)
            }
        }
    }

    private fun syncWakeLocks(cpuWakeLock: Boolean, lowLatencyWifi: Boolean = cpuWakeLock) {
        if (cpuWakeLock) {
            runCatching {
                if (wakeLock == null) {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, HealthWatchdogHelper.DEFAULT_LOCK_TAG)?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (wakeLock?.isHeld != true) {
                    wakeLock?.acquire()
                }
            }.onFailure { Log.w(TAG, "Unable to acquire partial wake lock", it) }
        } else {
            runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
            wakeLock = null
        }

        if (lowLatencyWifi) {
            runCatching {
                if (wifiLock == null) {
                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = wm?.createWifiLock(mode, "RemoteMCP::LowLatencyWifiLock")?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (wifiLock?.isHeld != true) {
                    wifiLock?.acquire()
                }
            }.onFailure { Log.w(TAG, "Unable to acquire low-latency Wi-Fi lock", it) }
        } else {
            runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
            wifiLock = null
        }

        val cpuHeld = wakeLock?.isHeld == true
        val wifiHeld = wifiLock?.isHeld == true
        val currentPort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 }
            ?: AppStateRegistry.config.value.port
        AppStateRegistry.updateRuntimeStats { stats ->
            stats.copy(
                watchdog = stats.watchdog.copy(
                    foregroundActive = foregroundActive,
                    wakeLockHeld = cpuHeld,
                    wifiLockHeld = wifiHeld,
                    watchedPort = currentPort
                )
            )
        }
    }

    private fun ensureForegroundStarted() {
        ensureChannel()
        val ip = discoverLocalIpv4()
        val initialConfig = AppStateRegistry.config.value
        val stats = AppStateRegistry.runtimeStats.value
        val notification = buildNotification(
            endpoint = initialConfig.mcpEndpoint(ip, stats.liveTunnelUrl),
            title = defaultNotificationTitle(initialConfig)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundActive = true
        AppStateRegistry.updateRuntimeStats { current ->
            current.copy(watchdog = current.watchdog.copy(foregroundActive = true))
        }
    }

    private suspend fun startHttpServerAndOptionalTunnelLocked(
        repo: SettingsRepository,
        config: ServerConfig,
        currentIp: String,
        forceStartTunnel: Boolean,
        keepAliveOnBindFailure: Boolean = false
    ) {
        // Avoid tearing down & re-binding if the server is already live on the requested endpoint.
        val existing = httpServer
        if (existing != null &&
            existing.isRunningOn(config.port, config.bindAllInterfaces) &&
            AppStateRegistry.runtimeStats.value.isRunning
        ) {
            AppStateRegistry.updateRuntimeStats { it.copy(localIp = currentIp, lastError = null) }
            updateNotification(config.mcpEndpoint(currentIp, AppStateRegistry.runtimeStats.value.liveTunnelUrl))
            if (forceStartTunnel) {
                val tStatus = AppStateRegistry.runtimeStats.value.tunnelStatus
                if (!isManagedTunnelRunning(config) ||
                    !isManagedTunnelPortSynced(config) ||
                    tStatus == TunnelStatus.IDLE ||
                    tStatus == TunnelStatus.ERROR
                ) {
                    launchManagedTunnel(config, currentIp)
                } else {
                    notifyManagedTunnelWake(config, "Service check")
                }
            } else {
                stopBuiltInTunnel()
            }
            return
        }

        SandboxedVfsService.getInstance(applicationContext).refreshTelemetry()
        val executor = McpToolExecutor(applicationContext)
        val handler = McpJsonRpcHandler(
            toolExecutor = executor,
            onExternalClientInitialized = { clientName ->
                onExternalConnectorLinked(clientName = clientName, fromInitialize = true)
            }
        )
        val server = McpHttpServer(
            rpcHandler = handler,
            appContext = applicationContext,
            workflowScope = serviceScope,
            onWorkflowProgress = { run -> updateWorkflowNotification(run) },
            onExternalClientLinked = { clientLabel ->
                onExternalConnectorLinked(clientName = clientLabel, fromInitialize = false)
            }
        )
        httpServer?.stop()
        httpServer = server

        var bindResult = server.start(config.port, config.bindAllInterfaces, strictPort = true)
        if (bindResult.isFailure && keepAliveOnBindFailure) {
            for (backoffMs in HealthWatchdogHelper.BIND_RETRY_BACKOFF_MS) {
                delay(backoffMs)
                bindResult = server.start(config.port, config.bindAllInterfaces, strictPort = true)
                if (bindResult.isSuccess) break
            }
        }

        bindResult.fold(
            onSuccess = { bound ->
                val effectiveConfig = if (bound.usedFallbackPort) {
                    runCatching { repo.saveConfig { it.copy(port = bound.port) } }
                    config.copy(port = bound.port)
                } else {
                    config
                }
                watchdogConsecutiveFailures = 0
                AppStateRegistry.updateRuntimeStats {
                    it.copy(
                        isRunning = true,
                        boundAddress = bound.address,
                        localIp = currentIp,
                        startedAtMs = System.currentTimeMillis(),
                        lastError = null,
                        watchdog = it.watchdog.copy(
                            foregroundActive = true,
                            watchedPort = bound.port,
                            healthy = true,
                            consecutiveFailures = 0,
                            lastError = null
                        )
                    )
                }
                ServerPersistenceHelper.setServerSessionActive(applicationContext, true)
                ServerPersistenceHelper.setTunnelSessionActive(applicationContext, forceStartTunnel)
                // Always hold CPU PARTIAL_WAKE_LOCK + low-latency Wi-Fi lock while the MCP server runs
                // so Android/HyperOS Doze cannot freeze sockets or drop the active server/tunnel.
                syncWakeLocks(
                    cpuWakeLock = true,
                    lowLatencyWifi = true
                )
                ServerPersistenceHelper.scheduleSleepHeartbeat(applicationContext, delayMs = 60_000L)
                syncAccessibilityWatchdog(effectiveConfig.continuousAccessibilityEnabled)
                startBackgroundMonitorIfNeeded()
                startSelfWatchdogIfNeeded()
                updateNotification(
                    endpoint = effectiveConfig.mcpEndpoint(currentIp, AppStateRegistry.runtimeStats.value.liveTunnelUrl),
                    title = defaultNotificationTitle(effectiveConfig)
                )
                if (forceStartTunnel) {
                    launchManagedTunnel(effectiveConfig, currentIp)
                } else {
                    stopBuiltInTunnel()
                }
            },
            onFailure = { err ->
                httpServer?.stop()
                httpServer = null
                val uiError = if (err is java.net.BindException ||
                    err.localizedMessage.orEmpty().contains("address already in use", ignoreCase = true)
                ) {
                    AppErrorCode.PORT_IN_USE.formatMessage(port = config.port)
                } else {
                    ReliabilitySanitizer.sanitizeUiMessage(
                        rawMessage = err.localizedMessage,
                        fallbackCode = AppErrorCode.PORT_IN_USE,
                        port = config.port
                    )
                }
                AppStateRegistry.recordDropIncident(
                    DropIncidentRecord(
                        source = "McpServerService",
                        errorCode = AppErrorCode.PORT_IN_USE,
                        cause = uiError,
                        endpoint = "127.0.0.1:${config.port}"
                    )
                )
                AppStateRegistry.recordTelemetryEvent(
                    TelemetryEventLog(
                        category = TelemetryLogCategory.WARNING_ALERT,
                        severity = TelemetryLogSeverity.ERROR,
                        title = AppErrorCode.PORT_IN_USE.code,
                        message = uiError,
                        source = "McpServerService",
                        detail = "127.0.0.1:${config.port}"
                    )
                )
                if (keepAliveOnBindFailure) {
                    // Preserve Foreground Service + PARTIAL_WAKE_LOCK + self-watchdog so the next
                    // 15s /health watchdog cycle can recover port 3080 instead of dying permanently.
                    syncWakeLocks(cpuWakeLock = true, lowLatencyWifi = true)
                    AppStateRegistry.updateRuntimeStats {
                        it.copy(
                            isRunning = true,
                            localIp = currentIp,
                            lastError = uiError,
                            watchdog = it.watchdog.copy(
                                foregroundActive = foregroundActive,
                                wakeLockHeld = wakeLock?.isHeld == true,
                                wifiLockHeld = wifiLock?.isHeld == true,
                                watchedPort = config.port,
                                healthy = false,
                                lastError = uiError
                            )
                        )
                    }
                    startSelfWatchdogIfNeeded()
                } else {
                    stopBuiltInTunnel()
                    syncWakeLocks(cpuWakeLock = false, lowLatencyWifi = false)
                    ServerPersistenceHelper.setServerSessionActive(applicationContext, false)
                    foregroundActive = false
                    AppStateRegistry.updateRuntimeStats {
                        it.copy(
                            isRunning = false,
                            localIp = currentIp,
                            lastError = uiError,
                            watchdog = it.watchdog.copy(
                                foregroundActive = false,
                                wakeLockHeld = false,
                                wifiLockHeld = false,
                                watchedPort = config.port,
                                healthy = false,
                                lastError = uiError
                            )
                        )
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        )
    }

    private fun isManagedTunnelRunning(config: ServerConfig): Boolean = when (config.tunnelMode) {
        TunnelMode.PERSISTENT_RELAY -> persistentRelayClient.isRunning()
        TunnelMode.BUILT_IN_HTTPS -> tunnelClient.isRunning()
        else -> false
    }

    private fun isManagedTunnelPortSynced(config: ServerConfig): Boolean {
        val boundPort = httpServer?.currentBoundPort() ?: -1
        if (boundPort !in 1..65535) return false
        return when (config.tunnelMode) {
            TunnelMode.BUILT_IN_HTTPS -> tunnelClient.currentLocalPort() == boundPort
            TunnelMode.PERSISTENT_RELAY -> persistentRelayClient.currentLocalPort() == boundPort
            else -> true
        }
    }

    private fun handleLocalPortUnreachable(deadPort: Int, source: String) {
        val now = System.currentTimeMillis()
        if (now - lastLocalSelfHealAtMs < 10_000L) {
            Log.d(TAG, "Skipping duplicate local self-heal from $source for port $deadPort (cooldown active)")
            return
        }
        lastLocalSelfHealAtMs = now
        Log.w(TAG, "$source reported local MCP port $deadPort unreachable — restarting HTTP server")
        val repo = SettingsRepository(applicationContext)
        serviceScope.launch {
            serverMutex.withLock {
                val latestCfg = repo.ensureInitialized()
                val ip = discoverLocalIpv4()
                val boundNow = httpServer?.currentBoundPort() ?: -1
                if (httpServer == null || boundNow != deadPort || !UniversalSshTunnelClient.isLocalPortReachable(boundNow)) {
                    httpServer?.stop()
                    httpServer = null
                    startHttpServerAndOptionalTunnelLocked(
                        repo = repo,
                        config = latestCfg,
                        currentIp = ip,
                        forceStartTunnel = latestCfg.isManagedOnDeviceTunnel()
                    )
                }
            }
        }
    }

    private fun notifyManagedTunnelWake(
        config: ServerConfig,
        reason: String,
        isNetworkHandoff: Boolean = false
    ) {
        when (config.tunnelMode) {
            TunnelMode.PERSISTENT_RELAY -> persistentRelayClient.notifyNetworkOrWakeEvent(reason)
            TunnelMode.BUILT_IN_HTTPS -> {
                if (isNetworkHandoff) {
                    tunnelClient.notifyNetworkHandoff(reason)
                } else {
                    tunnelClient.notifyNetworkOrWakeEvent(reason)
                }
            }
            else -> Unit
        }
    }

    internal fun computeLinkSignature(
        interfaceName: String?,
        addresses: Collection<String>
    ): String {
        val sortedAddrs = addresses.map { it.trim() }.filter { it.isNotEmpty() }.sorted()
        return "${interfaceName.orEmpty().trim()}|${sortedAddrs.joinToString(",")}"
    }

    private fun launchManagedTunnel(config: ServerConfig, currentIp: String) {
        when (config.tunnelMode) {
            TunnelMode.PERSISTENT_RELAY -> {
                tunnelClient.stop()
                launchPersistentRelay(config, currentIp)
            }
            TunnelMode.BUILT_IN_HTTPS -> {
                persistentRelayClient.stop()
                launchBuiltInTunnel(config, currentIp)
            }
            else -> stopBuiltInTunnel()
        }
    }

    private fun launchPersistentRelay(config: ServerConfig, currentIp: String) {
        val publicBase = config.normalizedPersistentRelayBase()
        val wsUrl = config.persistentRelayWebSocketUrl()
        val relayLabel = "Permanent Cloud Relay"

        ServerPersistenceHelper.setTunnelSessionActive(applicationContext, true)
        syncWakeLocks(cpuWakeLock = true, lowLatencyWifi = true)
        ServerPersistenceHelper.scheduleSleepHeartbeat(applicationContext, delayMs = 60_000L)

        val activeLocalPort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 } ?: config.port
        val proxyConfig = TunnelProxyConfig(
            type = config.tunnelProxyType,
            host = config.tunnelProxyHost,
            port = config.tunnelProxyPort
        )
        val backoffPolicy = TunnelBackoffPolicy(
            baseDelayMs = config.tunnelBackoffBaseMs,
            maxDelayMs = config.tunnelBackoffMaxMs,
            jitterPercent = config.tunnelBackoffJitterPct
        )
        var lastNotifiedStatus: TunnelStatus? = null
        var lastNotifiedUrl: String? = null
        val relayIncidentLogged = AtomicBoolean(false)

        persistentRelayClient.start(
            localPort = activeLocalPort,
            publicBaseUrl = publicBase,
            wsConnectUrl = wsUrl,
            relaySecret = config.persistentRelaySecret,
            proxyConfig = proxyConfig,
            backoffPolicy = backoffPolicy,
            onLocalServerUnreachable = { deadPort ->
                handleLocalPortUnreachable(deadPort, source = "PermanentRelay")
            },
            onMetricsEvent = { event ->
                val now = System.currentTimeMillis()
                when (event) {
                    is TunnelClientEvent.Connecting -> {
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = TunnelStatus.CONNECTING,
                                lockedSubdomain = event.lockedSubdomain,
                                isUrlLocked = true,
                                relayHost = event.relayHost,
                                relayLabel = relayLabel,
                                transportProfileLabel = event.transportProfileLabel,
                                proxyEndpoint = event.proxyEndpoint,
                                backoffJitterPercent = event.backoffJitterPercent,
                                currentBackoffMs = null,
                                nextRetryAtMs = null
                            )
                        }
                    }
                    is TunnelClientEvent.Connected -> {
                        relayIncidentLogged.set(false)
                        TunnelFailoverController.recordConnected(applicationContext)
                        val isRecovery = event.wasReconnect || AppStateRegistry.tunnelMetrics.value.reconnectCount > 0
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = TunnelStatus.CONNECTED,
                                activeUrl = event.publicUrl,
                                lockedSubdomain = event.resolvedRelayIp ?: cur.lockedSubdomain,
                                isUrlLocked = true,
                                relayHost = event.relayHost,
                                relayLabel = relayLabel,
                                resolvedRelayIp = event.resolvedRelayIp,
                                transportProtocol = event.transportProtocol,
                                transportProfileLabel = "Permanent WSS Relay",
                                proxyEndpoint = event.proxyEndpoint,
                                activeWorkers = event.workerCount,
                                connectedSinceMs = now,
                                lastReconnectAtMs = if (isRecovery) now else cur.lastReconnectAtMs,
                                reconnectCount = if (event.wasReconnect) cur.reconnectCount + 1 else cur.reconnectCount,
                                consecutiveFailures = 0,
                                currentRetryAttempt = 0,
                                nextRetryAtMs = null,
                                currentBackoffMs = null,
                                lastResetReason = null,
                                lastHandshakeLatencyMs = event.handshakeLatencyMs
                            )
                        }
                        AppStateRegistry.recordTunnelEvent(
                            TunnelReconnectEvent(
                                kind = TunnelEventKind.CONNECTED,
                                title = if (event.wasReconnect) "Permanent relay reconnected" else "Permanent relay connected",
                                detail = "${event.transportProtocol} • ${event.publicUrl}",
                                latencyMs = event.handshakeLatencyMs
                            )
                        )
                    }
                    is TunnelClientEvent.Reconnecting -> {
                        val sanitizedReason = ReliabilitySanitizer.sanitizeUiMessage(
                            rawMessage = event.reason,
                            fallbackCode = AppErrorCode.TUNNEL_DOWN,
                            knownSecrets = listOf(config.persistentRelaySecret, config.tunnelAuthToken, config.bearerToken)
                        )
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = if (event.isErrorState) TunnelStatus.ERROR else TunnelStatus.CONNECTING,
                                connectedSinceMs = null,
                                lastDisconnectedAtMs = now,
                                reconnectCount = cur.reconnectCount + 1,
                                consecutiveFailures = cur.consecutiveFailures + 1,
                                currentRetryAttempt = event.attempt,
                                nextRetryAtMs = event.nextRetryAtMs,
                                currentBackoffMs = event.delayMs,
                                lastResetReason = sanitizedReason
                            )
                        }
                        if (relayIncidentLogged.compareAndSet(false, true)) {
                            val dropMsg = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = sanitizedReason)
                            AppStateRegistry.recordDropIncident(
                                DropIncidentRecord(
                                    source = "PermanentRelay",
                                    errorCode = AppErrorCode.TUNNEL_DOWN,
                                    cause = dropMsg,
                                    endpoint = publicBase
                                )
                            )
                            AppStateRegistry.recordTunnelEvent(
                                TunnelReconnectEvent(
                                    kind = if (event.isErrorState) TunnelEventKind.ERROR else TunnelEventKind.RECONNECTING,
                                    title = "Permanent relay offline — reconnecting same domain",
                                    detail = sanitizedReason
                                )
                            )
                            maybePostTunnelDropGroupedAlert(relayLabel, sanitizedReason)
                        }
                    }
                    is TunnelClientEvent.Failed -> {
                        val sanitizedReason = ReliabilitySanitizer.sanitizeUiMessage(
                            rawMessage = event.reason,
                            fallbackCode = AppErrorCode.TUNNEL_DOWN,
                            knownSecrets = listOf(config.persistentRelaySecret, config.tunnelAuthToken, config.bearerToken)
                        )
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = TunnelStatus.ERROR,
                                connectedSinceMs = null,
                                lastDisconnectedAtMs = now,
                                consecutiveFailures = cur.consecutiveFailures + 1,
                                currentRetryAttempt = event.attempt,
                                nextRetryAtMs = null,
                                currentBackoffMs = null,
                                lastResetReason = sanitizedReason
                            )
                        }
                        if (relayIncidentLogged.compareAndSet(false, true)) {
                            val dropMsg = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = sanitizedReason)
                            AppStateRegistry.recordDropIncident(
                                DropIncidentRecord(
                                    source = "PermanentRelay",
                                    errorCode = AppErrorCode.TUNNEL_DOWN,
                                    cause = dropMsg,
                                    endpoint = publicBase
                                )
                            )
                            AppStateRegistry.recordTunnelEvent(
                                TunnelReconnectEvent(
                                    kind = TunnelEventKind.ERROR,
                                    title = "Permanent relay error",
                                    detail = sanitizedReason
                                )
                            )
                            maybePostTunnelDropGroupedAlert(relayLabel, sanitizedReason)
                        }
                    }
                    is TunnelClientEvent.ResetHealed -> {
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                connectionResetCount = cur.connectionResetCount + 1,
                                transportProtocol = event.transportProtocol,
                                lastResetReason = event.reason
                            )
                        }
                    }
                    is TunnelClientEvent.BridgeCountChanged -> {
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(activeBridges = event.activeBridges)
                        }
                    }
                }
            },
            onStateChanged = { status, publicUrl, activeCount, err ->
                val sanitizedErr = err?.let {
                    ReliabilitySanitizer.sanitizeUiMessage(
                        rawMessage = it,
                        fallbackCode = AppErrorCode.TUNNEL_DOWN,
                        knownSecrets = listOf(config.persistentRelaySecret, config.tunnelAuthToken, config.bearerToken)
                    )
                }
                AppStateRegistry.updateRuntimeStats {
                    it.copy(
                        liveTunnelUrl = publicUrl,
                        tunnelStatus = status,
                        tunnelError = sanitizedErr,
                        tunnelActiveConnections = activeCount,
                        activeRelayLabel = relayLabel
                    )
                }
                if (status != lastNotifiedStatus || publicUrl != lastNotifiedUrl) {
                    lastNotifiedStatus = status
                    lastNotifiedUrl = publicUrl
                    val latestCfg = AppStateRegistry.config.value
                    updateNotification(latestCfg.mcpEndpoint(currentIp, publicUrl))
                }
            }
        )
    }

    private fun launchBuiltInTunnel(config: ServerConfig, currentIp: String) {
        persistentRelayClient.stop()
        val repo = SettingsRepository(applicationContext)
        val sanitizedExisting = UniversalSshTunnelClient.sanitizeSubdomain(config.tunnelSubdomain)
        val pinnedSub = when {
            config.lockServerUrl && sanitizedExisting.isBlank() -> {
                val generated = repo.generateStableSubdomain()
                serviceScope.launch {
                    runCatching { repo.saveConfig { it.copy(tunnelSubdomain = generated, lockServerUrl = true) } }
                }
                generated
            }
            sanitizedExisting.isNotBlank() && sanitizedExisting != config.tunnelSubdomain -> {
                serviceScope.launch {
                    runCatching { repo.saveConfig { it.copy(tunnelSubdomain = sanitizedExisting) } }
                }
                sanitizedExisting
            }
            else -> sanitizedExisting
        }

        val effectiveRelayHost = if (config.turboTunnelEnabled) {
            config.turboRelayHost.trim().ifBlank { UniversalSshTunnelClient.DEFAULT_RELAY_HOST }
        } else {
            UniversalSshTunnelClient.DEFAULT_RELAY_HOST
        }
        val effectiveRelayIp = if (config.turboTunnelEnabled) {
            config.turboRelayIp.trim().takeIf { it.isNotBlank() }
        } else {
            null
        }
        val effectiveRelayLabel = if (config.turboTunnelEnabled) {
            config.turboRelayLabel.ifBlank { "Single Pinned Relay" }
        } else {
            TunnelFailoverController.labelForRelay(effectiveRelayHost)
        }

        ServerPersistenceHelper.setTunnelSessionActive(applicationContext, true)
        syncWakeLocks(cpuWakeLock = true, lowLatencyWifi = true)
        ServerPersistenceHelper.scheduleSleepHeartbeat(applicationContext, delayMs = 30_000L)

        val activeLocalPort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 } ?: config.port
        val proxyConfig = TunnelProxyConfig(
            type = config.tunnelProxyType,
            host = config.tunnelProxyHost,
            port = config.tunnelProxyPort
        )
        val backoffPolicy = TunnelBackoffPolicy(
            baseDelayMs = config.tunnelBackoffBaseMs,
            maxDelayMs = config.tunnelBackoffMaxMs,
            jitterPercent = config.tunnelBackoffJitterPct
        )
        var lastNotifiedStatus: TunnelStatus? = null
        var lastNotifiedUrl: String? = null
        var firstConnectedHost: String? = null
        val tunnelIncidentLogged = AtomicBoolean(false)

        tunnelClient.start(
            localPort = activeLocalPort,
            preferredSubdomain = pinnedSub,
            strictSubdomain = config.lockServerUrl,
            relayHost = effectiveRelayHost,
            preferredRelayIp = effectiveRelayIp,
            transportProfile = config.tunnelTransportProfile,
            proxyConfig = proxyConfig,
            backoffPolicy = backoffPolicy,
            singleProviderOnly = true,
            authToken = config.tunnelAuthToken,
            onLocalServerUnreachable = { deadPort ->
                handleLocalPortUnreachable(deadPort, source = "UniversalSshTunnel")
            },
            onMetricsEvent = { event ->
                val now = System.currentTimeMillis()
                val knownSecrets = listOf(config.tunnelAuthToken, config.persistentRelaySecret, config.bearerToken)
                when (event) {
                    is TunnelClientEvent.Connecting -> {
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = TunnelStatus.CONNECTING,
                                lockedSubdomain = event.lockedSubdomain,
                                isUrlLocked = event.isUrlLocked,
                                relayHost = event.relayHost,
                                relayLabel = effectiveRelayLabel,
                                transportProfileLabel = event.transportProfileLabel,
                                proxyEndpoint = event.proxyEndpoint,
                                backoffJitterPercent = event.backoffJitterPercent,
                                currentBackoffMs = null,
                                nextRetryAtMs = null
                            )
                        }
                    }
                    is TunnelClientEvent.ResetHealed -> {
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                connectionResetCount = cur.connectionResetCount + 1,
                                transportProtocol = event.transportProtocol,
                                resolvedRelayIp = event.resolvedRelayIp ?: cur.resolvedRelayIp,
                                lastResetReason = "Auto-healed: ${event.reason}"
                            )
                        }
                        AppStateRegistry.recordTunnelEvent(
                            TunnelReconnectEvent(
                                kind = TunnelEventKind.RESET_HEALED,
                                title = "Connection reset auto-healed",
                                detail = "${event.reason} -> ${event.transportProtocol} (${event.resolvedRelayIp ?: "edge"})"
                            )
                        )
                        AppStateRegistry.recordTelemetryEvent(
                            TelemetryEventLog(
                                category = TelemetryLogCategory.WS_RECONNECT,
                                severity = TelemetryLogSeverity.INFO,
                                title = "Tunnel connection reset healed",
                                message = "Recovered automatically using ${event.transportProtocol}.",
                                source = "UniversalSshTunnelClient",
                                detail = "${event.reason} • IP: ${event.resolvedRelayIp ?: "auto"}"
                            )
                        )
                    }
                    is TunnelClientEvent.Connected -> {
                        tunnelIncidentLogged.set(false)
                        val actualRelayHost = event.relayHost.ifBlank { effectiveRelayHost }
                        val actualRelayLabel = TunnelFailoverController.labelForRelay(actualRelayHost)
                            .ifBlank { effectiveRelayLabel }
                        TunnelFailoverController.recordConnected(applicationContext, actualRelayHost)
                        val isRecovery = event.wasReconnect || AppStateRegistry.tunnelMetrics.value.reconnectCount > 0
                        val connectedHost = runCatching { URI(event.publicUrl).host }.getOrNull()?.lowercase(Locale.US).orEmpty()
                        val expectedCustomHost = config.normalizedCustomPublicBase().takeIf { it.startsWith("https://") }?.let {
                            runCatching { URI(it).host }.getOrNull()?.lowercase(Locale.US)
                        }
                        val domainMismatch = when {
                            !expectedCustomHost.isNullOrBlank() && connectedHost.isNotBlank() && !connectedHost.equals(expectedCustomHost, ignoreCase = true) -> true
                            firstConnectedHost != null && connectedHost.isNotBlank() && !connectedHost.equals(firstConnectedHost, ignoreCase = true) -> true
                            else -> false
                        }
                        if (firstConnectedHost == null && connectedHost.isNotBlank()) {
                            firstConnectedHost = connectedHost
                        }
                        if (domainMismatch) {
                            val domainMsg = AppErrorCode.TUNNEL_DOMAIN_CHANGED.formatMessage()
                            AppStateRegistry.recordDropIncident(
                                DropIncidentRecord(
                                    source = "UniversalSshTunnelClient",
                                    errorCode = AppErrorCode.TUNNEL_DOMAIN_CHANGED,
                                    cause = domainMsg,
                                    endpoint = event.publicUrl
                                )
                            )
                            AppStateRegistry.recordTelemetryEvent(
                                TelemetryEventLog(
                                    category = TelemetryLogCategory.WARNING_ALERT,
                                    severity = TelemetryLogSeverity.WARNING,
                                    title = AppErrorCode.TUNNEL_DOMAIN_CHANGED.code,
                                    message = domainMsg,
                                    source = "UniversalSshTunnelClient",
                                    detail = "Expected ${expectedCustomHost ?: firstConnectedHost} • Got $connectedHost"
                                )
                            )
                        }
                        val connectedSub = UniversalSshTunnelClient.extractSubdomain(event.publicUrl)
                            .ifBlank { pinnedSub }
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = TunnelStatus.CONNECTED,
                                activeUrl = event.publicUrl,
                                lockedSubdomain = if (event.isTemporaryFallback) pinnedSub else connectedSub,
                                isUrlLocked = config.lockServerUrl,
                                relayHost = actualRelayHost,
                                relayLabel = actualRelayLabel,
                                resolvedRelayIp = event.resolvedRelayIp,
                                transportProtocol = event.transportProtocol,
                                transportProfileLabel = event.transportProfileLabel,
                                proxyEndpoint = event.proxyEndpoint,
                                activeWorkers = event.workerCount,
                                connectedSinceMs = now,
                                lastReconnectAtMs = if (isRecovery) now else cur.lastReconnectAtMs,
                                reconnectCount = if (event.wasReconnect) cur.reconnectCount + 1 else cur.reconnectCount,
                                consecutiveFailures = 0,
                                currentRetryAttempt = 0,
                                nextRetryAtMs = null,
                                currentBackoffMs = null,
                                lastResetReason = if (domainMismatch) AppErrorCode.TUNNEL_DOMAIN_CHANGED.formatMessage() else null,
                                lastHandshakeLatencyMs = event.handshakeLatencyMs
                            )
                        }
                        AppStateRegistry.recordTunnelEvent(
                            TunnelReconnectEvent(
                                kind = TunnelEventKind.CONNECTED,
                                title = if (event.wasReconnect) "Tunnel reconnected" else "Tunnel connected",
                                detail = "${event.transportProtocol} • $actualRelayLabel • ${event.resolvedRelayIp ?: "anycast"} • ${event.workerCount} stream",
                                latencyMs = event.handshakeLatencyMs
                            )
                        )
                        if (event.wasReconnect) {
                            AppStateRegistry.recordTelemetryEvent(
                                TelemetryEventLog(
                                    category = TelemetryLogCategory.WS_RECONNECT,
                                    severity = TelemetryLogSeverity.INFO,
                                    title = "HTTPS tunnel reconnected",
                                    message = "Restored ${event.publicUrl} in ${event.handshakeLatencyMs}ms.",
                                    source = "UniversalSshTunnelClient",
                                    detail = "Route: $actualRelayLabel (${event.transportProtocol}) • IP: ${event.resolvedRelayIp ?: "auto"}"
                                )
                            )
                        }
                    }
                    is TunnelClientEvent.Reconnecting -> {
                        val sanitizedReason = ReliabilitySanitizer.sanitizeUiMessage(
                            rawMessage = event.reason,
                            fallbackCode = AppErrorCode.TUNNEL_DOWN,
                            knownSecrets = knownSecrets
                        )
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = if (event.isErrorState) TunnelStatus.ERROR else TunnelStatus.CONNECTING,
                                activeUrl = "",
                                connectedSinceMs = null,
                                lastDisconnectedAtMs = now,
                                reconnectCount = cur.reconnectCount + 1,
                                consecutiveFailures = cur.consecutiveFailures + 1,
                                currentRetryAttempt = event.attempt,
                                nextRetryAtMs = event.nextRetryAtMs,
                                currentBackoffMs = event.delayMs,
                                lastResetReason = sanitizedReason
                            )
                        }
                        if (tunnelIncidentLogged.compareAndSet(false, true)) {
                            val dropMsg = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = sanitizedReason)
                            AppStateRegistry.recordDropIncident(
                                DropIncidentRecord(
                                    source = "UniversalSshTunnelClient",
                                    errorCode = AppErrorCode.TUNNEL_DOWN,
                                    cause = dropMsg,
                                    endpoint = firstConnectedHost ?: effectiveRelayHost
                                )
                            )
                            AppStateRegistry.recordTunnelEvent(
                                TunnelReconnectEvent(
                                    kind = if (event.isErrorState) TunnelEventKind.ERROR else TunnelEventKind.RECONNECTING,
                                    title = "Tunnel offline — restarting same provider",
                                    detail = sanitizedReason
                                )
                            )
                            AppStateRegistry.recordTelemetryEvent(
                                TelemetryEventLog(
                                    category = TelemetryLogCategory.WS_RECONNECT,
                                    severity = if (event.isErrorState) TelemetryLogSeverity.ERROR else TelemetryLogSeverity.WARNING,
                                    title = AppErrorCode.TUNNEL_DOWN.formatMessage(),
                                    message = sanitizedReason,
                                    source = "UniversalSshTunnelClient",
                                    detail = "Route: $effectiveRelayLabel"
                                )
                            )
                            handleTunnelDropForAutoFailover(sanitizedReason, effectiveRelayLabel)
                        }
                    }
                    is TunnelClientEvent.Failed -> {
                        val sanitizedReason = ReliabilitySanitizer.sanitizeUiMessage(
                            rawMessage = event.reason,
                            fallbackCode = AppErrorCode.TUNNEL_DOWN,
                            knownSecrets = knownSecrets
                        )
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(
                                status = TunnelStatus.ERROR,
                                activeUrl = "",
                                connectedSinceMs = null,
                                lastDisconnectedAtMs = now,
                                consecutiveFailures = cur.consecutiveFailures + 1,
                                currentRetryAttempt = event.attempt,
                                nextRetryAtMs = null,
                                currentBackoffMs = null,
                                lastResetReason = sanitizedReason
                            )
                        }
                        if (tunnelIncidentLogged.compareAndSet(false, true)) {
                            val dropMsg = AppErrorCode.TUNNEL_DOWN.formatMessage(detail = sanitizedReason)
                            AppStateRegistry.recordDropIncident(
                                DropIncidentRecord(
                                    source = "UniversalSshTunnelClient",
                                    errorCode = AppErrorCode.TUNNEL_DOWN,
                                    cause = dropMsg,
                                    endpoint = firstConnectedHost ?: effectiveRelayHost
                                )
                            )
                            AppStateRegistry.recordTunnelEvent(
                                TunnelReconnectEvent(
                                    kind = TunnelEventKind.ERROR,
                                    title = "Tunnel connection failed",
                                    detail = sanitizedReason
                                )
                            )
                            AppStateRegistry.recordTelemetryEvent(
                                TelemetryEventLog(
                                    category = TelemetryLogCategory.WARNING_ALERT,
                                    severity = TelemetryLogSeverity.ERROR,
                                    title = AppErrorCode.TUNNEL_DOWN.formatMessage(),
                                    message = sanitizedReason,
                                    source = "UniversalSshTunnelClient",
                                    detail = "Attempt #${event.attempt} • Relay: $effectiveRelayLabel"
                                )
                            )
                            handleTunnelDropForAutoFailover(sanitizedReason, effectiveRelayLabel)
                        }
                    }
                    is TunnelClientEvent.BridgeCountChanged -> {
                        AppStateRegistry.updateTunnelMetrics { cur ->
                            cur.copy(activeBridges = event.activeBridges)
                        }
                    }
                }
            },
            onStateChanged = { status, publicUrl, activeCount, err ->
                if (status == TunnelStatus.CONNECTED && publicUrl.startsWith("https://")) {
                    val assignedSub = UniversalSshTunnelClient.extractSubdomain(publicUrl)
                    val curCfg = AppStateRegistry.config.value
                    val isTempFallback = tunnelClient.isOnTemporaryFallback()
                    val shouldPersistSub = assignedSub.isNotBlank() && !isTempFallback && (
                        curCfg.tunnelSubdomain.isBlank() ||
                            (curCfg.lockServerUrl && !assignedSub.equals(curCfg.tunnelSubdomain, ignoreCase = true))
                        )
                    if (shouldPersistSub) {
                        serviceScope.launch {
                            runCatching { repo.saveConfig { it.copy(tunnelSubdomain = assignedSub) } }
                        }
                    }
                }
                val sanitizedErr = err?.let {
                    ReliabilitySanitizer.sanitizeUiMessage(
                        rawMessage = it,
                        fallbackCode = AppErrorCode.TUNNEL_DOWN,
                        knownSecrets = listOf(config.tunnelAuthToken, config.persistentRelaySecret, config.bearerToken)
                    )
                }
                AppStateRegistry.updateRuntimeStats {
                    it.copy(
                        liveTunnelUrl = publicUrl,
                        tunnelStatus = status,
                        tunnelError = sanitizedErr,
                        tunnelActiveConnections = activeCount,
                        activeRelayLabel = effectiveRelayLabel
                    )
                }
                // Only hit NotificationManager Binder IPC when status or public URL actually changes,
                // avoiding 2x notification rebuilds on every proxied MCP tool call!
                if (status != lastNotifiedStatus || publicUrl != lastNotifiedUrl) {
                    lastNotifiedStatus = status
                    lastNotifiedUrl = publicUrl
                    val latestCfg = AppStateRegistry.config.value
                    updateNotification(latestCfg.mcpEndpoint(currentIp, publicUrl))
                }
            }
        )
    }

    private fun stopBuiltInTunnel() {
        ServerPersistenceHelper.setTunnelSessionActive(applicationContext, false)
        tunnelClient.stop()
        persistentRelayClient.stop()
        val serverStillRunning = AppStateRegistry.runtimeStats.value.isRunning
        syncWakeLocks(
            cpuWakeLock = serverStillRunning,
            lowLatencyWifi = serverStillRunning
        )
        AppStateRegistry.updateRuntimeStats {
            it.copy(
                liveTunnelUrl = "",
                tunnelStatus = TunnelStatus.IDLE,
                tunnelError = null,
                tunnelActiveConnections = 0,
                activeRelayLabel = ""
            )
        }
        AppStateRegistry.updateTunnelMetrics { cur ->
            cur.copy(
                status = TunnelStatus.IDLE,
                activeUrl = "",
                activeWorkers = 0,
                activeBridges = 0,
                connectedSinceMs = null,
                nextRetryAtMs = null
            )
        }
        AppStateRegistry.recordTunnelEvent(
            TunnelReconnectEvent(
                kind = TunnelEventKind.STOPPED,
                title = "Tunnel stopped",
                detail = "Closed worker pool and evicted relay sockets"
            )
        )
        val latestCfg = AppStateRegistry.config.value
        val ip = AppStateRegistry.runtimeStats.value.localIp
        if (AppStateRegistry.runtimeStats.value.isRunning) {
            updateNotification(latestCfg.mcpEndpoint(ip, ""))
        }
    }

    private fun shutdownServerLocked() {
        accessibilityWatchdogJob?.cancel()
        accessibilityWatchdogJob = null
        backgroundMonitorJob?.cancel()
        backgroundMonitorJob = null
        selfWatchdogJob?.cancel()
        selfWatchdogJob = null
        foregroundActive = false
        watchdogConsecutiveFailures = 0
        getSystemService(NotificationManager::class.java)?.apply {
            cancel(PORT_ALERT_NOTIFICATION_ID)
            cancel(OAUTH_EXPIRY_NOTIFICATION_ID)
        }
        syncWakeLocks(cpuWakeLock = false, lowLatencyWifi = false)
        AutonomousWorkflowEngine.cancelWorkflow(null)
        tunnelClient.stop()
        persistentRelayClient.stop()
        ServerPersistenceHelper.setServerSessionActive(applicationContext, false)
        httpServer?.stop()
        httpServer = null
        AppStateRegistry.updateRuntimeStats {
            it.copy(
                isRunning = false,
                boundAddress = "",
                startedAtMs = null,
                activeSseClients = 0,
                liveTunnelUrl = "",
                tunnelStatus = TunnelStatus.IDLE,
                tunnelError = null,
                tunnelActiveConnections = 0,
                watchdog = it.watchdog.copy(
                    foregroundActive = false,
                    wakeLockHeld = false,
                    wifiLockHeld = false,
                    healthy = false,
                    consecutiveFailures = 0
                )
            )
        }
        AppStateRegistry.updateTunnelMetrics { cur ->
            cur.copy(
                status = TunnelStatus.IDLE,
                activeUrl = "",
                activeWorkers = 0,
                activeBridges = 0,
                connectedSinceMs = null,
                nextRetryAtMs = null
            )
        }
    }

    private fun onExternalConnectorLinked(clientName: String, fromInitialize: Boolean) {
        val now = System.currentTimeMillis()
        val cleanName = clientName.trim().ifBlank { "External AI Client" }
        AppStateRegistry.updateRuntimeStats { current ->
            val shouldReplaceLabel = fromInitialize || current.lastLinkedClientName.isBlank() ||
                (current.lastLinkedAtMs == null || now - current.lastLinkedAtMs > 3_500L)
            current.copy(
                lastLinkedClientName = if (shouldReplaceLabel) cleanName else current.lastLinkedClientName,
                lastLinkedAtMs = now
            )
        }
        val cfg = AppStateRegistry.config.value
        GestureFeedbackEngine.playConnectorLinkedFeedback(
            context = applicationContext,
            audioEnabled = cfg.connectorLinkAudioEnabled,
            hapticsEnabled = cfg.connectorLinkHapticsEnabled
        )
    }

    private fun updateWorkflowNotification(run: AutonomousWorkflowRun) {
        when (run.status) {
            WorkflowRunStatus.QUEUED, WorkflowRunStatus.RUNNING -> {
                val label = "Gemini Agent: ${run.activeStepSummary}"
                updateNotification(label, title = "Autonomous MCP Workflow Running")
            }
            WorkflowRunStatus.COMPLETED, WorkflowRunStatus.FAILED, WorkflowRunStatus.CANCELLED -> {
                refreshOrReleaseNotificationAfterWorkflow()
            }
        }
    }

    private fun refreshOrReleaseNotificationAfterWorkflow() {
        val activeRuns = AutonomousWorkflowEngine.listWorkflows().any {
            it.status == WorkflowRunStatus.QUEUED || it.status == WorkflowRunStatus.RUNNING
        }
        if (activeRuns) return

        val stats = AppStateRegistry.runtimeStats.value
        if (stats.isRunning) {
            val cfg = AppStateRegistry.config.value
            updateNotification(cfg.mcpEndpoint(stats.localIp, stats.liveTunnelUrl), defaultNotificationTitle(cfg))
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateNotification(endpoint: String, title: String = defaultNotificationTitle()) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(endpoint, title))
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.server_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.server_notification_channel_desc)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun startBackgroundMonitorIfNeeded() {
        if (backgroundMonitorJob?.isActive == true) return
        backgroundMonitorJob = serviceScope.launch {
            // Brief startup delay so local HTTP socket binds first, then probe monitored ports right away.
            delay(2_000L)
            while (isActive && AppStateRegistry.runtimeStats.value.isRunning) {
                runCatching { checkMonitoredPortsTick() }
                runCatching { checkOAuthExpiryTick() }
                val intervalMs = LocalPortMonitor.loadMonitorIntervalMs(applicationContext)
                delay(intervalMs)
            }
        }
    }

    private fun startSelfWatchdogIfNeeded() {
        if (selfWatchdogJob?.isActive == true) return
        selfWatchdogJob = serviceScope.launch {
            // Run first /health verification promptly so live guard metrics appear right away.
            delay(2_000L)
            while (isActive) {
                val stats = AppStateRegistry.runtimeStats.value
                if (!stats.isRunning) {
                    watchdogConsecutiveFailures = 0
                    delay(SELF_WATCHDOG_INTERVAL_MS)
                    continue
                }
                // Re-assert Foreground Service & PARTIAL_WAKE_LOCK so HyperOS cannot silently strip locks.
                ensureForegroundStarted()
                syncWakeLocks(cpuWakeLock = true, lowLatencyWifi = true)

                val cfg = AppStateRegistry.config.value
                val targetPort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 } ?: cfg.port
                val probe = HealthWatchdogHelper.probeLocalHealth(targetPort)
                val shouldHeal = publishWatchdogEvaluation(
                    probe = probe,
                    watchedPort = targetPort,
                    failureThreshold = SELF_WATCHDOG_FAILURE_THRESHOLD
                )
                if (!probe.ok) {
                    Log.w(
                        TAG,
                        "Self-watchdog /health check failed ($watchdogConsecutiveFailures/$SELF_WATCHDOG_FAILURE_THRESHOLD) on 127.0.0.1:$targetPort: ${probe.detail}"
                    )
                    if (shouldHeal) {
                        restartHttpSocketInProcess(targetPort)
                    }
                }
                delay(SELF_WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private suspend fun runManualHealthSelfCheck() {
        val cfg = SettingsRepository(applicationContext).ensureInitialized()
        val stats = AppStateRegistry.runtimeStats.value
        val targetPort = httpServer?.currentBoundPort()?.takeIf { it in 1..65535 } ?: cfg.port
        if (!stats.isRunning || httpServer == null) {
            serverMutex.withLock {
                val ip = discoverLocalIpv4()
                startHttpServerAndOptionalTunnelLocked(
                    repo = SettingsRepository(applicationContext),
                    config = cfg.copy(port = targetPort),
                    currentIp = ip,
                    forceStartTunnel = cfg.isManagedOnDeviceTunnel(),
                    keepAliveOnBindFailure = true
                )
            }
        } else {
            syncWakeLocks(cpuWakeLock = true, lowLatencyWifi = true)
        }
        val probe = HealthWatchdogHelper.probeLocalHealth(targetPort)
        val shouldHeal = publishWatchdogEvaluation(
            probe = probe,
            watchedPort = targetPort,
            failureThreshold = 1
        )
        if (!probe.ok && shouldHeal) {
            restartHttpSocketInProcess(targetPort)
        }
    }

    private fun publishWatchdogEvaluation(
        probe: LocalHealthProbeResult,
        watchedPort: Int,
        failureThreshold: Int
    ): Boolean {
        var healTriggered = false
        AppStateRegistry.updateRuntimeStats { current ->
            val currentWd = current.watchdog.copy(
                consecutiveFailures = watchdogConsecutiveFailures
            )
            val (nextWd, shouldHeal) = HealthWatchdogHelper.evaluateTick(
                current = currentWd,
                probe = probe,
                watchedPort = watchedPort,
                foregroundActive = foregroundActive,
                wakeLockHeld = wakeLock?.isHeld == true,
                wifiLockHeld = wifiLock?.isHeld == true,
                nowMs = System.currentTimeMillis(),
                failureThreshold = failureThreshold
            )
            watchdogConsecutiveFailures = nextWd.consecutiveFailures
            healTriggered = shouldHeal
            current.copy(watchdog = nextWd)
        }
        return healTriggered
    }

    private suspend fun restartHttpSocketInProcess(targetPort: Int) {
        val repo = SettingsRepository(applicationContext)
        serverMutex.withLock {
            val cfg = repo.ensureInitialized()
            val ip = discoverLocalIpv4()
            httpServer?.stop()
            httpServer = null
            val msg = AppErrorCode.SERVER_KILLED.formatMessage(port = targetPort)
            AppStateRegistry.recordDropIncident(
                DropIncidentRecord(
                    source = "SelfWatchdog",
                    errorCode = AppErrorCode.SERVER_KILLED,
                    cause = msg,
                    endpoint = "127.0.0.1:$targetPort"
                )
            )
            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.WARNING_ALERT,
                    severity = TelemetryLogSeverity.WARNING,
                    title = AppErrorCode.SERVER_KILLED.code,
                    message = msg,
                    source = "McpServerWatchdog",
                    detail = "127.0.0.1:$targetPort"
                )
            )
            startHttpServerAndOptionalTunnelLocked(
                repo = repo,
                config = cfg.copy(port = targetPort),
                currentIp = ip,
                forceStartTunnel = cfg.isManagedOnDeviceTunnel(),
                keepAliveOnBindFailure = true
            )
        }
    }

    private suspend fun checkMonitoredPortsTick(triggerLabel: String? = null) {
        val ports = LocalPortMonitor.loadPorts(applicationContext)
        val intervalMs = LocalPortMonitor.loadMonitorIntervalMs(applicationContext)
        val stats = AppStateRegistry.runtimeStats.value
        if (ports.isEmpty()) {
            AppStateRegistry.updateMonitoredPortsSummary(
                com.example.data.MonitoredPortsLiveSummary(
                    totalPorts = 0,
                    onlinePorts = 0,
                    offlinePorts = 0,
                    pausedPorts = 0,
                    intervalMs = intervalMs,
                    lastCheckedAtMs = System.currentTimeMillis()
                )
            )
            val statusText = LocalPortMonitor.formatNotificationStatusText(
                tunnelStatus = stats.tunnelStatus,
                totalPorts = 0,
                onlinePorts = 0,
                fallbackEndpoint = stats.liveTunnelUrl.ifBlank { "http://${stats.localIp}" }
            )
            updateNotification(endpoint = statusText)
            if (!triggerLabel.isNullOrBlank()) {
                LocalPortMonitor.recordNetworkRecoveryCheck(applicationContext, "$triggerLabel • no ports")
            }
            return
        }
        val results = LocalPortMonitor.probeAll(ports, connectTimeoutMs = 900, readTimeoutMs = 1100)
        LocalPortMonitor.recordProbeStats(applicationContext, results)
        results.filter { it.state != PortProbeState.OFFLINE }.forEach { online ->
            val p = online.entry.port
            LocalPortMonitor.markPortOnline(applicationContext, p)
            portSeenOnline[p] = true
            if (reportedPortOffline.remove(p) == true) {
                lastPortOfflineLogMs.remove(p)
                AppStateRegistry.recordTelemetryEvent(
                    TelemetryEventLog(
                        category = TelemetryLogCategory.WARNING_ALERT,
                        severity = TelemetryLogSeverity.INFO,
                        title = "Monitored port :$p online",
                        message = "127.0.0.1:$p is reachable again (${online.detail}).",
                        source = "LocalPortMonitor",
                        detail = if (online.entry.label.isNotBlank()) online.entry.label else "127.0.0.1:$p"
                    )
                )
            }
        }
        val failureStates = LocalPortMonitor.loadFailureStates(applicationContext)
        val onlineCount = results.count { it.state != PortProbeState.OFFLINE }
        val pausedCount = ports.count { failureStates[it.port]?.isPaused == true }
        val offlineCount = (ports.size - onlineCount).coerceAtLeast(0)
        AppStateRegistry.updateMonitoredPortsSummary(
            com.example.data.MonitoredPortsLiveSummary(
                totalPorts = ports.size,
                onlinePorts = onlineCount,
                offlinePorts = offlineCount,
                pausedPorts = pausedCount,
                intervalMs = intervalMs,
                lastCheckedAtMs = System.currentTimeMillis()
            )
        )
        val statusText = LocalPortMonitor.formatNotificationStatusText(
            tunnelStatus = stats.tunnelStatus,
            totalPorts = ports.size,
            onlinePorts = onlineCount,
            pausedPorts = pausedCount
        )
        updateNotification(endpoint = statusText)
        if (!triggerLabel.isNullOrBlank()) {
            val pausedNote = if (pausedCount > 0) ", $pausedCount paused" else ""
            LocalPortMonitor.recordNetworkRecoveryCheck(
                applicationContext,
                "$onlineCount/${ports.size} online$pausedNote"
            )
        }

        val offline = results.filter { it.state == PortProbeState.OFFLINE }
        val nm = getSystemService(NotificationManager::class.java)
        if (offline.isEmpty()) {
            nm?.cancel(PORT_ALERT_NOTIFICATION_ID)
            return
        }
        val firstOffline = offline.first()
        val now = System.currentTimeMillis()
        val offlinePort = firstOffline.entry.port
        val lastLogAt = lastPortOfflineLogMs[offlinePort] ?: 0L
        val alreadyReported = reportedPortOffline[offlinePort] == true
        val shouldEmitOfflineLog = !alreadyReported || (now - lastLogAt >= PORT_LOG_COOLDOWN_MS)
        if (shouldEmitOfflineLog) {
            lastPortOfflineLogMs[offlinePort] = now
            reportedPortOffline[offlinePort] = true
            val wasPreviouslyOnline = portSeenOnline[offlinePort] == true
            val diagnosticMessage = if (!wasPreviouslyOnline && firstOffline.entry.restartCommand.isBlank()) {
                "Nothing listening on 127.0.0.1:$offlinePort yet — start it in Termux or remove unused port from Control monitor."
            } else {
                firstOffline.detail.ifBlank { "127.0.0.1:$offlinePort is closed." }
            }
            AppStateRegistry.recordTelemetryEvent(
                TelemetryEventLog(
                    category = TelemetryLogCategory.WARNING_ALERT,
                    severity = TelemetryLogSeverity.WARNING,
                    title = "Monitored port :$offlinePort offline",
                    message = diagnosticMessage,
                    source = "LocalPortMonitor",
                    detail = if (firstOffline.entry.label.isNotBlank()) firstOffline.entry.label else "127.0.0.1:$offlinePort"
                )
            )
        }
        val portFailure = failureStates[firstOffline.entry.port]
        val shouldAutoHeal = LocalPortMonitor.shouldAttemptAutoRestart(
            entry = firstOffline.entry,
            failureState = portFailure,
            nowMs = now
        )
        var restartingFirst = false
        var pausedFailures = portFailure?.consecutiveFailures ?: 0
        if (portFailure?.isPaused != true && shouldAutoHeal) {
            val nextState = restartMonitoredPortViaTermux(firstOffline.entry.port, manualTrigger = false)
            if (nextState?.isPaused == true) {
                pausedFailures = nextState.consecutiveFailures
            } else {
                restartingFirst = true
            }
        }
        if (TunnelFailoverController.shouldSendAlertNow(applicationContext, now)) {
            TunnelFailoverController.markAlertSent(applicationContext, now)
            val tunnelDropped = stats.tunnelStatus == TunnelStatus.ERROR
            showGroupedReliabilityAlertNotification(
                offlinePorts = offline.map { it.entry },
                restartingFirst = restartingFirst,
                pausedFailuresFirst = pausedFailures,
                tunnelDropped = tunnelDropped,
                activeRelayLabel = stats.activeRelayLabel
            )
        }
    }

    private fun handleTunnelDropForAutoFailover(reason: String, relayLabel: String) {
        // Keep the single configured domain/provider pinned; never rotate to random free providers on drop.
        maybePostTunnelDropGroupedAlert(relayLabel, reason)
    }

    private suspend fun switchToNextBackupRelayLocked(reason: String, postAlert: Boolean) {
        val repo = SettingsRepository(applicationContext)
        val cfg = repo.ensureInitialized()
        val currentRelayHost = if (cfg.turboTunnelEnabled && cfg.turboRelayHost.isNotBlank()) {
            cfg.turboRelayHost
        } else {
            UniversalSshTunnelClient.DEFAULT_RELAY_HOST
        }
        val failoverState = TunnelFailoverController.loadState(applicationContext)
        val nextRelay = TunnelFailoverController.nextBackupRelay(
            currentRelayHost = currentRelayHost,
            failedRelaysInCycle = failoverState.failedRelaysInCycle
        )
        val nextLabel = TunnelFailoverController.labelForRelay(nextRelay)
        val updatedCfg = cfg.copy(
            turboTunnelEnabled = true,
            turboRelayHost = nextRelay,
            turboRelayIp = "",
            turboRelayLabel = nextLabel
        )
        repo.saveConfig {
            it.copy(
                turboTunnelEnabled = true,
                turboRelayHost = nextRelay,
                turboRelayIp = "",
                turboRelayLabel = nextLabel
            )
        }
        TunnelFailoverController.recordSwitch(
            context = applicationContext,
            fromRelay = currentRelayHost,
            toRelay = nextRelay,
            reason = reason
        )
        AppStateRegistry.recordTelemetryEvent(
            TelemetryEventLog(
                category = TelemetryLogCategory.WS_RECONNECT,
                severity = TelemetryLogSeverity.WARNING,
                title = "Switched to backup relay: $nextLabel",
                message = reason,
                source = "TunnelFailoverController",
                detail = "${TunnelFailoverController.labelForRelay(currentRelayHost)} -> $nextLabel"
            )
        )
        if (postAlert) {
            maybePostTunnelDropGroupedAlert(nextLabel, reason)
        }
        val currentIp = discoverLocalIpv4()
        if (AppStateRegistry.runtimeStats.value.isRunning) {
            launchManagedTunnel(updatedCfg, currentIp)
        }
    }

    private fun maybePostTunnelDropGroupedAlert(activeRelayLabel: String, reason: String) {
        val now = System.currentTimeMillis()
        if (!TunnelFailoverController.shouldSendAlertNow(applicationContext, now)) return
        TunnelFailoverController.markAlertSent(applicationContext, now)
        showGroupedReliabilityAlertNotification(
            offlinePorts = emptyList(),
            restartingFirst = false,
            pausedFailuresFirst = 0,
            tunnelDropped = true,
            activeRelayLabel = activeRelayLabel.ifBlank { reason.take(40) }
        )
    }

    private suspend fun restartMonitoredPortViaTermux(port: Int, manualTrigger: Boolean): PortFailureState? {
        val entry = LocalPortMonitor.loadPorts(applicationContext).firstOrNull { it.port == port } ?: return null
        val cmd = entry.restartCommand.trim()
        if (cmd.isEmpty()) {
            if (manualTrigger) {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(
                        applicationContext,
                        getString(R.string.notif_port_restart_missing_cmd),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return null
        }
        if (manualTrigger) {
            LocalPortMonitor.resumeAutoRestart(applicationContext, port)
        }
        val cfg = SettingsRepository(applicationContext).ensureInitialized()
        if (!cfg.termuxBridge.enabled) {
            val disabledMsg = "Enable Termux Bridge to restart port :$port"
            if (manualTrigger) {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(applicationContext, disabledMsg, Toast.LENGTH_SHORT).show()
                }
            }
            return LocalPortMonitor.recordRestartOutcome(
                context = applicationContext,
                entry = entry,
                success = false,
                manual = manualTrigger,
                detail = disabledMsg
            )
        }
        lastPortRestartAttemptMs[port] = System.currentTimeMillis()
        if (manualTrigger) {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    applicationContext,
                    getString(R.string.notif_port_restart_toast, port),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        val execResult = TermuxBridgeClient.executeCommand(
            config = cfg.termuxBridge,
            command = cmd,
            timeoutMs = 15_000L,
            readOnlyMode = cfg.readOnlyMode
        )
        val outcomeState = LocalPortMonitor.recordRestartOutcome(
            context = applicationContext,
            entry = entry,
            success = execResult.success,
            manual = manualTrigger,
            detail = execResult.text.ifBlank { if (execResult.success) "Restart command succeeded" else "Restart command failed" }
        )
        val telemetryTitle = when {
            execResult.success -> "Auto-restarted port :$port via Termux"
            outcomeState.isPaused -> "Auto-restart paused for :$port (${outcomeState.consecutiveFailures}/${LocalPortMonitor.MAX_CONSECUTIVE_FAILURES} failed)"
            else -> "Failed to restart port :$port (${outcomeState.consecutiveFailures}/${LocalPortMonitor.MAX_CONSECUTIVE_FAILURES})"
        }
        AppStateRegistry.recordTelemetryEvent(
            TelemetryEventLog(
                category = TelemetryLogCategory.WARNING_ALERT,
                severity = if (execResult.success) TelemetryLogSeverity.INFO else TelemetryLogSeverity.WARNING,
                title = telemetryTitle,
                message = execResult.text.take(160),
                source = "LocalPortMonitor",
                detail = "cmd=${cmd.take(80)} • manual=$manualTrigger • paused=${outcomeState.isPaused}"
            )
        )
        return outcomeState
    }

    private fun checkOAuthExpiryTick() {
        val sessions = OAuthManager.getActiveSessions()
        if (sessions.isEmpty()) {
            getSystemService(NotificationManager::class.java)?.cancel(OAUTH_EXPIRY_NOTIFICATION_ID)
            return
        }
        val now = System.currentTimeMillis()
        val urgent = sessions
            .mapNotNull { session ->
                val totalTtl = (session.expiresAtMs - session.grantedAtMs).coerceAtLeast(60_000L)
                val remaining = session.expiresAtMs - now
                val window = OAuthTokenLifecycleHelper.preExpiryPromptWindowMs(totalTtl)
                if (remaining in 1L..window) Triple(session, remaining, totalTtl) else null
            }
            .minByOrNull { it.second }
        if (urgent == null) {
            getSystemService(NotificationManager::class.java)?.cancel(OAUTH_EXPIRY_NOTIFICATION_ID)
            return
        }
        val (session, remainingMs) = urgent
        val lastNotif = lastOAuthExpiryNotifMs[session.sessionId] ?: 0L
        if (now - lastNotif >= OAUTH_NOTIF_COOLDOWN_MS) {
            lastOAuthExpiryNotifMs[session.sessionId] = now
            showOAuthExpiringNotification(session.sessionId, session.clientName, remainingMs)
        }
    }

    private fun showGroupedReliabilityAlertNotification(
        offlinePorts: List<MonitoredPortEntry>,
        restartingFirst: Boolean,
        pausedFailuresFirst: Int = 0,
        tunnelDropped: Boolean = false,
        activeRelayLabel: String = ""
    ) {
        ensureChannel()
        val openChecklistIntent = buildOpenScreenPendingIntent(10, EXTRA_OPEN_SURVIVAL_CHECKLIST)
        val openLogsIntent = buildOpenScreenPendingIntent(11, EXTRA_OPEN_ERROR_LOGS)
        val firstEntry = offlinePorts.firstOrNull()
        val isSinglePaused = offlinePorts.size == 1 &&
            !tunnelDropped &&
            pausedFailuresFirst >= LocalPortMonitor.MAX_CONSECUTIVE_FAILURES
        val (title, body) = when {
            isSinglePaused && firstEntry != null -> {
                val label = firstEntry.label.ifBlank { "127.0.0.1:${firstEntry.port}" }
                getString(R.string.notif_port_paused_title, firstEntry.port) to
                    getString(R.string.notif_port_paused_body, label, pausedFailuresFirst)
            }
            offlinePorts.size == 1 && !tunnelDropped && restartingFirst && firstEntry != null -> {
                val label = firstEntry.label.ifBlank { "127.0.0.1:${firstEntry.port}" }
                getString(R.string.notif_port_offline_title, firstEntry.port) to
                    getString(R.string.notif_port_restarting_body, label)
            }
            else -> TunnelFailoverController.formatGroupedAlertSummary(
                offlinePorts = offlinePorts,
                tunnelDropped = tunnelDropped,
                activeRelayLabel = activeRelayLabel
            )
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setGroup(RELIABILITY_ALERT_GROUP_KEY)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openChecklistIntent)
        if (firstEntry != null && firstEntry.restartCommand.isNotBlank()) {
            val restartIntent = PendingIntent.getService(
                this,
                12,
                Intent(this, McpServerService::class.java)
                    .setAction(ACTION_RESTART_PORT)
                    .putExtra(EXTRA_PORT, firstEntry.port),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, getString(R.string.notif_action_restart_port), restartIntent)
        }
        builder.addAction(0, getString(R.string.notif_action_error_logs), openLogsIntent)
        getSystemService(NotificationManager::class.java)?.notify(PORT_ALERT_NOTIFICATION_ID, builder.build())
    }

    private fun showOAuthExpiringNotification(sessionId: String, clientName: String, remainingMs: Long) {
        ensureChannel()
        val eta = OAuthTokenLifecycleHelper.formatDetailedCountdown(remainingMs)
        val openSessionsIntent = buildOpenScreenPendingIntent(20, EXTRA_OPEN_OAUTH_SESSIONS)
        val extendIntent = PendingIntent.getService(
            this,
            21,
            Intent(this, McpServerService::class.java)
                .setAction(ACTION_EXTEND_OAUTH)
                .putExtra(EXTRA_SESSION_ID, sessionId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_oauth_expiring_title, eta))
            .setContentText(getString(R.string.notif_oauth_expiring_body, clientName, eta))
            .setAutoCancel(true)
            .setContentIntent(openSessionsIntent)
            .addAction(0, getString(R.string.notif_action_extend_token), extendIntent)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(OAUTH_EXPIRY_NOTIFICATION_ID, notif)
    }

    private fun buildOpenScreenPendingIntent(requestCode: Int, extraFlagKey: String): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(extraFlagKey, true)
        }
        return PendingIntent.getActivity(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun buildNotification(endpoint: String, title: String = "Remote MCP Server Active"): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val reconnectIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, McpServerService::class.java).setAction(ACTION_RECONNECT_TUNNEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val copyUrlIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, McpServerService::class.java).setAction(ACTION_COPY_URL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, McpServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(endpoint)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.notif_action_reconnect), reconnectIntent)
            .addAction(0, getString(R.string.notif_action_copy_url), copyUrlIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }
}
