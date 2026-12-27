package com.example.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.R

/**
 * Lightweight synchronous persistence, Accessibility keep-alive alert helper, and watchdog
 * scheduler for Continuous 24/7 Server mode, Continuous Accessibility Guard, and auto-start
 * after device reboot or app upgrade.
 */
object ServerPersistenceHelper {

    private const val TAG = "ServerPersistenceHelper"
    private const val PREFS_NAME = "remote_mcp_boot_persistence"
    private const val KEY_CONTINUOUS_ENABLED = "continuous_server_enabled"
    private const val KEY_START_ON_BOOT = "start_on_boot_enabled"
    private const val KEY_CONTINUOUS_ACCESSIBILITY = "continuous_accessibility_enabled"
    private const val KEY_USER_EXPLICITLY_STOPPED = "user_explicitly_stopped"
    private const val KEY_TUNNEL_SESSION_ACTIVE = "active_tunnel_session"
    private const val KEY_SERVER_SESSION_ACTIVE = "active_server_session"
    private const val KEY_LAST_BOOT_START_MS = "last_boot_start_ms"

    const val ACTION_WATCHDOG_RESTART = "com.example.action.WATCHDOG_RESTART_MCP_SERVER"
    const val ACTION_SLEEP_HEARTBEAT = "com.example.action.TUNNEL_SLEEP_HEARTBEAT"
    private const val WATCHDOG_REQUEST_CODE = 4209
    private const val SLEEP_HEARTBEAT_REQUEST_CODE = 4212
    private const val A11Y_ALERT_CHANNEL_ID = "remote_mcp_a11y_guard_channel"
    private const val A11Y_ALERT_NOTIFICATION_ID = 4210

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun syncPreferences(
        context: Context,
        continuousServerEnabled: Boolean,
        startOnBootEnabled: Boolean,
        continuousAccessibilityEnabled: Boolean = isContinuousAccessibilityEnabled(context)
    ) {
        prefs(context).edit()
            .putBoolean(KEY_CONTINUOUS_ENABLED, continuousServerEnabled)
            .putBoolean(KEY_START_ON_BOOT, startOnBootEnabled)
            .putBoolean(KEY_CONTINUOUS_ACCESSIBILITY, continuousAccessibilityEnabled)
            .apply()
        if (!continuousServerEnabled && !continuousAccessibilityEnabled && !isServerSessionActive(context)) {
            cancelWatchdog(context)
        }
        if (!continuousAccessibilityEnabled) {
            clearAccessibilityRecoveryNotification(context)
        }
    }

    fun markExplicitUserStop(context: Context, stopped: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_USER_EXPLICITLY_STOPPED, stopped)
            .apply()
        if (stopped) {
            setServerSessionActive(context, false)
            setTunnelSessionActive(context, false)
            cancelWatchdog(context)
            cancelSleepHeartbeat(context)
        }
    }

    fun wasExplicitlyStoppedByUser(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USER_EXPLICITLY_STOPPED, false)

    fun setServerSessionActive(context: Context, active: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_SERVER_SESSION_ACTIVE, active)
            .apply()
    }

    fun isServerSessionActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SERVER_SESSION_ACTIVE, false)

    fun setTunnelSessionActive(context: Context, active: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_TUNNEL_SESSION_ACTIVE, active)
            .apply()
        if (!active && !isContinuousEnabled(context)) {
            cancelSleepHeartbeat(context)
        }
    }

    fun isTunnelSessionActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TUNNEL_SESSION_ACTIVE, false)

    fun isContinuousEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CONTINUOUS_ENABLED, true)

    fun isStartOnBootEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_START_ON_BOOT, true)

    fun isContinuousAccessibilityEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CONTINUOUS_ACCESSIBILITY, true)

    fun shouldAutoStartOnBoot(context: Context): Boolean {
        val p = prefs(context)
        if (p.getBoolean(KEY_USER_EXPLICITLY_STOPPED, false)) return false
        val serverBoot = p.getBoolean(KEY_CONTINUOUS_ENABLED, true) &&
            p.getBoolean(KEY_START_ON_BOOT, true)
        val activeSession = p.getBoolean(KEY_SERVER_SESSION_ACTIVE, false) &&
            p.getBoolean(KEY_START_ON_BOOT, true)
        val a11yGuard = p.getBoolean(KEY_CONTINUOUS_ACCESSIBILITY, true)
        return serverBoot || activeSession || a11yGuard
    }

    fun shouldKeepAlive(context: Context): Boolean {
        val p = prefs(context)
        val keepAliveRequested = p.getBoolean(KEY_CONTINUOUS_ENABLED, true) ||
            p.getBoolean(KEY_CONTINUOUS_ACCESSIBILITY, true) ||
            p.getBoolean(KEY_TUNNEL_SESSION_ACTIVE, false) ||
            p.getBoolean(KEY_SERVER_SESSION_ACTIVE, false)
        return keepAliveRequested && !p.getBoolean(KEY_USER_EXPLICITLY_STOPPED, false)
    }

    fun recordBootStart(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LAST_BOOT_START_MS, System.currentTimeMillis())
            .putBoolean(KEY_USER_EXPLICITLY_STOPPED, false)
            .apply()
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isAccessibilityEnabledInSystem(context: Context): Boolean {
        val appCtx = context.applicationContext
        val expected = ComponentName(appCtx, RemoteControlAccessibilityService::class.java)
        val expectedFlat = expected.flattenToString()
        val expectedShort = expected.flattenToShortString()
        val enabled = runCatching {
            Settings.Secure.getString(
                appCtx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull().orEmpty()
        return enabled.split(':').any { token ->
            token.equals(expectedFlat, ignoreCase = true) ||
                token.equals(expectedShort, ignoreCase = true) ||
                token.contains(RemoteControlAccessibilityService::class.java.simpleName)
        }
    }

    fun postAccessibilityRecoveryNotification(context: Context) {
        val appCtx = context.applicationContext
        val nm = appCtx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                A11Y_ALERT_CHANNEL_ID,
                appCtx.getString(R.string.continuous_a11y_alert_channel),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = appCtx.getString(R.string.continuous_a11y_alert_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }

        val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appCtx,
            4211,
            settingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appCtx, A11Y_ALERT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(appCtx.getString(R.string.continuous_a11y_alert_title))
            .setContentText(appCtx.getString(R.string.continuous_a11y_alert_body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            nm.notify(A11Y_ALERT_NOTIFICATION_ID, notification)
        }
    }

    fun clearAccessibilityRecoveryNotification(context: Context) {
        val nm = context.applicationContext.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.cancel(A11Y_ALERT_NOTIFICATION_ID)
        }
    }

    /**
     * Schedules an inexact idle-safe alarm to relaunch [McpServerService] if the OS kills
     * the task or times out the foreground service while Continuous Server or Accessibility Guard is active.
     */
    fun scheduleWatchdogRestart(context: Context, delayMs: Long = 2_000L) {
        if (!shouldKeepAlive(context)) return
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, ServerBootReceiver::class.java).apply {
            action = ACTION_WATCHDOG_RESTART
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            WATCHDOG_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(1_000L)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
            Log.i(TAG, "Scheduled Always-On MCP watchdog restart in ${delayMs}ms")
        }.onFailure { err ->
            Log.w(TAG, "Failed to schedule watchdog restart", err)
        }
    }

    fun cancelWatchdog(context: Context) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, ServerBootReceiver::class.java).apply {
            action = ACTION_WATCHDOG_RESTART
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            WATCHDOG_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    /**
     * Schedules a Doze-safe [AlarmManager.setAndAllowWhileIdle] heartbeat so an active
     * built-in `loca.lt` tunnel stays alive and auto-recovers even when the phone sleeps.
     */
    fun scheduleSleepHeartbeat(context: Context, delayMs: Long = 60_000L) {
        if (!shouldKeepAlive(context)) return
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, ServerBootReceiver::class.java).apply {
            action = ACTION_SLEEP_HEARTBEAT
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            SLEEP_HEARTBEAT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(15_000L)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } else {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to schedule sleep heartbeat", err)
        }
    }

    fun cancelSleepHeartbeat(context: Context) {
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(appCtx, ServerBootReceiver::class.java).apply {
            action = ACTION_SLEEP_HEARTBEAT
        }
        val pi = PendingIntent.getBroadcast(
            appCtx,
            SLEEP_HEARTBEAT_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }
}
