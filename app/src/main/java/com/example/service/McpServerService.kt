package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppStateRegistry
import com.example.data.ServerConfig
import com.example.data.SettingsRepository
import com.example.data.TunnelMode
import com.example.data.TunnelStatus
import com.example.mcp.BuiltInTunnelClient
import com.example.mcp.McpHttpServer
import com.example.mcp.McpJsonRpcHandler
import com.example.mcp.McpToolExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.Inet4Address
import java.net.NetworkInterface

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
        private const val CHANNEL_ID = "remote_mcp_server_channel"
        private const val NOTIFICATION_ID = 4201

        fun start(context: Context) {
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, McpServerService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun startTunnel(context: Context) {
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
    private val tunnelClient = BuiltInTunnelClient()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    serverMutex.withLock {
                        shutdownServerLocked()
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_STOP_TUNNEL -> {
                serviceScope.launch {
                    serverMutex.withLock {
                        stopBuiltInTunnel()
                    }
                }
                return START_STICKY
            }
            ACTION_START_TUNNEL -> {
                ensureForegroundStarted()
                serviceScope.launch {
                    serverMutex.withLock {
                        val repo = SettingsRepository(applicationContext)
                        val config = repo.ensureInitialized()
                        val currentIp = discoverLocalIpv4()
                        if (httpServer == null || !AppStateRegistry.runtimeStats.value.isRunning) {
                            startHttpServerAndOptionalTunnelLocked(repo, config, currentIp, forceStartTunnel = true)
                        } else {
                            launchBuiltInTunnel(config, currentIp)
                        }
                    }
                }
                return START_STICKY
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
                            forceStartTunnel = config.tunnelMode == TunnelMode.BUILT_IN_HTTPS
                        )
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        shutdownServerLocked()
        serviceScope.cancel()
    }

    private fun ensureForegroundStarted() {
        ensureChannel()
        val ip = discoverLocalIpv4()
        val initialConfig = AppStateRegistry.config.value
        val stats = AppStateRegistry.runtimeStats.value
        val notification = buildNotification(initialConfig.mcpEndpoint(ip, stats.liveTunnelUrl))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun startHttpServerAndOptionalTunnelLocked(
        repo: SettingsRepository,
        config: ServerConfig,
        currentIp: String,
        forceStartTunnel: Boolean
    ) {
        // Avoid tearing down & re-binding if the server is already live on the requested endpoint.
        val existing = httpServer
        if (existing != null &&
            existing.isRunningOn(config.port, config.bindAllInterfaces) &&
            AppStateRegistry.runtimeStats.value.isRunning
        ) {
            AppStateRegistry.updateRuntimeStats { it.copy(localIp = currentIp, lastError = null) }
            updateNotification(config.mcpEndpoint(currentIp, AppStateRegistry.runtimeStats.value.liveTunnelUrl))
            if (forceStartTunnel && AppStateRegistry.runtimeStats.value.tunnelStatus == TunnelStatus.IDLE) {
                launchBuiltInTunnel(config, currentIp)
            } else if (!forceStartTunnel) {
                stopBuiltInTunnel()
            }
            return
        }

        val executor = McpToolExecutor(applicationContext)
        val handler = McpJsonRpcHandler(executor)
        val server = McpHttpServer(handler)
        httpServer?.stop()
        httpServer = server

        server.start(config.port, config.bindAllInterfaces).fold(
            onSuccess = { bound ->
                val effectiveConfig = if (bound.usedFallbackPort) {
                    runCatching { repo.saveConfig { it.copy(port = bound.port) } }
                    config.copy(port = bound.port)
                } else {
                    config
                }
                AppStateRegistry.updateRuntimeStats {
                    it.copy(
                        isRunning = true,
                        boundAddress = bound.address,
                        localIp = currentIp,
                        startedAtMs = System.currentTimeMillis(),
                        lastError = null
                    )
                }
                updateNotification(effectiveConfig.mcpEndpoint(currentIp, AppStateRegistry.runtimeStats.value.liveTunnelUrl))
                if (forceStartTunnel) {
                    launchBuiltInTunnel(effectiveConfig, currentIp)
                } else {
                    stopBuiltInTunnel()
                }
            },
            onFailure = { err ->
                stopBuiltInTunnel()
                httpServer?.stop()
                httpServer = null
                AppStateRegistry.updateRuntimeStats {
                    it.copy(
                        isRunning = false,
                        localIp = currentIp,
                        lastError = err.localizedMessage ?: "Failed to bind port ${config.port}"
                    )
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        )
    }

    private fun launchBuiltInTunnel(config: ServerConfig, currentIp: String) {
        tunnelClient.start(
            localPort = config.port,
            preferredSubdomain = config.tunnelSubdomain,
            onStateChanged = { status, publicUrl, activeCount, err ->
                AppStateRegistry.updateRuntimeStats {
                    it.copy(
                        liveTunnelUrl = publicUrl,
                        tunnelStatus = status,
                        tunnelError = err,
                        tunnelActiveConnections = activeCount
                    )
                }
                val latestCfg = AppStateRegistry.config.value
                updateNotification(latestCfg.mcpEndpoint(currentIp, publicUrl))
            }
        )
    }

    private fun stopBuiltInTunnel() {
        tunnelClient.stop()
        AppStateRegistry.updateRuntimeStats {
            it.copy(
                liveTunnelUrl = "",
                tunnelStatus = TunnelStatus.IDLE,
                tunnelError = null,
                tunnelActiveConnections = 0
            )
        }
        val latestCfg = AppStateRegistry.config.value
        val ip = AppStateRegistry.runtimeStats.value.localIp
        if (AppStateRegistry.runtimeStats.value.isRunning) {
            updateNotification(latestCfg.mcpEndpoint(ip, ""))
        }
    }

    private fun shutdownServerLocked() {
        tunnelClient.stop()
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
                tunnelActiveConnections = 0
            )
        }
    }

    private fun updateNotification(endpoint: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(endpoint))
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

    private fun buildNotification(endpoint: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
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
            .setContentTitle("Remote MCP Server Active")
            .setContentText(endpoint)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }
}
