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
import com.example.data.SettingsRepository
import com.example.mcp.McpHttpServer
import com.example.mcp.McpJsonRpcHandler
import com.example.mcp.McpToolExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Foreground Service keeping the on-device MCP server alive reliably in the background.
 */
class McpServerService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_MCP_SERVER"
        const val ACTION_STOP = "com.example.action.STOP_MCP_SERVER"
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
    private var httpServer: McpHttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdownServer()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                ensureChannel()
                val ip = discoverLocalIpv4()
                val initialConfig = AppStateRegistry.config.value
                val notification = buildNotification(initialConfig.mcpEndpoint(ip))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                serviceScope.launch {
                    val repo = SettingsRepository(applicationContext)
                    val config = repo.ensureInitialized()
                    val currentIp = discoverLocalIpv4()
                    val executor = McpToolExecutor(applicationContext)
                    val handler = McpJsonRpcHandler(executor)
                    val server = McpHttpServer(handler)
                    httpServer?.stop()
                    httpServer = server

                    server.start(config.port, config.bindAllInterfaces).fold(
                        onSuccess = { bound ->
                            AppStateRegistry.updateRuntimeStats {
                                it.copy(
                                    isRunning = true,
                                    boundAddress = bound,
                                    localIp = currentIp,
                                    startedAtMs = System.currentTimeMillis(),
                                    lastError = null
                                )
                            }
                            val nm = getSystemService(NotificationManager::class.java)
                            nm?.notify(NOTIFICATION_ID, buildNotification(config.mcpEndpoint(currentIp)))
                        },
                        onFailure = { err ->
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
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        shutdownServer()
        serviceScope.cancel()
    }

    private fun shutdownServer() {
        httpServer?.stop()
        httpServer = null
        AppStateRegistry.updateRuntimeStats {
            it.copy(
                isRunning = false,
                boundAddress = "",
                startedAtMs = null,
                activeSseClients = 0
            )
        }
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
