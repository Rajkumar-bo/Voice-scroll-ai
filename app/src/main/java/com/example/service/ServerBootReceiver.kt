package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

/**
 * BroadcastReceiver that automatically starts [McpServerService] after device reboot,
 * app update, or watchdog recovery when Continuous Always-On Server mode is enabled.
 */
class ServerBootReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ServerBootReceiver"
        private const val RECOVERY_CHANNEL_ID = "remote_mcp_boot_recovery_channel"
        private const val RECOVERY_NOTIFICATION_ID = 4204
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appCtx = context.applicationContext
        Log.i(TAG, "Received system event: $action")

        if (action == ServerPersistenceHelper.ACTION_SLEEP_HEARTBEAT) {
            if (ServerPersistenceHelper.shouldKeepAlive(appCtx)) {
                runCatching { McpServerService.triggerSleepHeartbeat(appCtx) }
                    .onFailure { err ->
                        Log.w(TAG, "Sleep heartbeat dispatch failed: ${err.localizedMessage}")
                        ServerPersistenceHelper.scheduleSleepHeartbeat(appCtx, delayMs = 60_000L)
                    }
            }
            return
        }

        val isRebootAction = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"

        if (isRebootAction) {
            val resetCount = runCatching {
                LocalPortMonitor.resetAllPausedPortsOnReboot(appCtx)
            }.getOrDefault(0)
            Log.i(TAG, "Reboot recovery check complete (pausedPortsReset=$resetCount)")
        }

        val shouldStart = when (action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON" -> {
                ServerPersistenceHelper.shouldAutoStartOnBoot(appCtx)
            }
            ServerPersistenceHelper.ACTION_WATCHDOG_RESTART -> {
                ServerPersistenceHelper.shouldKeepAlive(appCtx)
            }
            else -> false
        }

        if (!shouldStart) {
            Log.d(TAG, "Auto-start skipped for $action (continuous/boot setting disabled)")
            return
        }

        ServerPersistenceHelper.recordBootStart(appCtx)

        val started = runCatching {
            McpServerService.start(appCtx)
            true
        }.getOrElse { err ->
            Log.w(TAG, "Background FGS start blocked on $action: ${err.localizedMessage}")
            false
        }

        if (!started) {
            postTapToResumeNotification(appCtx)
        }

        if (ServerPersistenceHelper.isContinuousAccessibilityEnabled(appCtx) &&
            !ServerPersistenceHelper.isAccessibilityEnabledInSystem(appCtx)
        ) {
            ServerPersistenceHelper.postAccessibilityRecoveryNotification(appCtx)
        }
    }

    private fun postTapToResumeNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                RECOVERY_CHANNEL_ID,
                context.getString(R.string.continuous_boot_recovery_channel),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.continuous_boot_recovery_desc)
            }
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            4204,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, RECOVERY_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.continuous_boot_recovery_title))
            .setContentText(context.getString(R.string.continuous_boot_recovery_body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            nm.notify(RECOVERY_NOTIFICATION_ID, notification)
        }
    }
}
