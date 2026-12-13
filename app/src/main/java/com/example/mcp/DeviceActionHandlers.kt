package com.example.mcp

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import com.example.data.AppStateRegistry
import com.example.security.PiiPrivacyEngine
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteNotificationListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Modular Android system, app intent, media, audio, hardware, notification, and feedback handlers
 * for Remote MCP tools. Uses strictly Play-Policy-compliant Android SDK APIs and standard Intents.
 */
class DeviceActionHandlers(private val context: Context) {

    private fun launchActivitySafely(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        (RemoteControlAccessibilityService.instance ?: context).startActivity(intent)
    }

    fun openSystemSettings(section: String): ToolExecutionResult {
        val action = when (section.lowercase().trim()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "screen", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "audio", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery", "power" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "location", "gps" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "notifications" -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            "security", "privacy" -> Settings.ACTION_SECURITY_SETTINGS
            "date", "time" -> Settings.ACTION_DATE_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "developer" -> Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        launchActivitySafely(Intent(action))
        return ToolExecutionResult(true, "Opened Android Settings ($section -> $action).")
    }

    fun getCurrentApp(): ToolExecutionResult {
        val pkg = RemoteControlAccessibilityService.currentForegroundPackage.ifBlank { context.packageName }
        val pm = context.packageManager
        val label = runCatching {
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg)
        val json = JSONObject().apply {
            put("package_name", pkg)
            put("app_name", label)
            put("accessibility_connected", AppStateRegistry.accessibilityConnected.value)
        }
        return ToolExecutionResult(true, json.toString(2))
    }

    fun openAppInfo(appQuery: String): ToolExecutionResult {
        val pkg = resolvePackageName(appQuery)
            ?: return ToolExecutionResult(false, "App '$appQuery' not found. Use list_installed_apps first.")
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
        }
        launchActivitySafely(intent)
        return ToolExecutionResult(true, "Opened App Info settings for $pkg.")
    }

    fun webSearch(query: String): ToolExecutionResult {
        val clean = PiiPrivacyEngine.restore(query.trim(), AppStateRegistry.config.value.privacy)
        if (clean.isEmpty()) return ToolExecutionResult(false, "Parameter 'query' is required.")
        val url = "https://www.google.com/search?q=${Uri.encode(clean)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
        launchActivitySafely(intent)
        return ToolExecutionResult(true, "Opened web search for: $clean")
    }

    fun openMaps(query: String): ToolExecutionResult {
        val clean = query.trim()
        if (clean.isEmpty()) return ToolExecutionResult(false, "Parameter 'query' (address, place, or lat,lng) is required.")
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(clean)}")
        val intent = Intent(Intent.ACTION_VIEW, uri)
        return runCatching {
            launchActivitySafely(intent)
            ToolExecutionResult(true, "Opened Maps for: $clean")
        }.getOrElse {
            val webUri = Uri.parse("https://maps.google.com/?q=${Uri.encode(clean)}")
            launchActivitySafely(Intent(Intent.ACTION_VIEW, webUri).addCategory(Intent.CATEGORY_BROWSABLE))
            ToolExecutionResult(true, "Opened Google Maps in browser for: $clean")
        }
    }

    fun dialNumber(rawPhone: String): ToolExecutionResult {
        val resolved = PiiPrivacyEngine.restore(rawPhone.trim(), AppStateRegistry.config.value.privacy)
        val sanitized = resolved.filter { it.isDigit() || it in "+*#-" }
        if (sanitized.isEmpty()) return ToolExecutionResult(false, "Provide a valid phone number.")
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$sanitized"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened phone dialer with number ready to call.")
    }

    fun composeSms(rawTo: String, rawBody: String): ToolExecutionResult {
        val privacy = AppStateRegistry.config.value.privacy
        val to = PiiPrivacyEngine.restore(rawTo.trim(), privacy)
        val body = PiiPrivacyEngine.restore(rawBody, privacy)
        if (to.isEmpty()) return ToolExecutionResult(false, "Parameter 'to' (phone number) is required.")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(to)}")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened SMS composer pre-filled for recipient (${body.length} chars).")
    }

    fun composeEmail(rawTo: String, subject: String, rawBody: String): ToolExecutionResult {
        val privacy = AppStateRegistry.config.value.privacy
        val to = PiiPrivacyEngine.restore(rawTo.trim(), privacy)
        val body = PiiPrivacyEngine.restore(rawBody, privacy)
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(to)}")).apply {
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened email composer (subject='${subject.take(40)}').")
    }

    fun shareText(rawText: String, subject: String): ToolExecutionResult {
        val text = PiiPrivacyEngine.restore(rawText, AppStateRegistry.config.value.privacy)
        if (text.isBlank()) return ToolExecutionResult(false, "Parameter 'text' is required.")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        val chooser = Intent.createChooser(send, "Share via Remote MCP")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        return ToolExecutionResult(true, "Opened Android Share sheet (${text.length} chars).")
    }

    fun setAlarmOrTimer(args: JSONObject): ToolExecutionResult {
        val kind = args.optString("type", "timer").lowercase()
        val message = args.optString("label", "Remote MCP").ifBlank { "Remote MCP" }
        val skipUi = args.optBoolean("skip_ui", false)

        return if (kind == "alarm") {
            val hour = args.optInt("hour", -1)
            val minute = args.optInt("minute", 0).coerceIn(0, 59)
            if (hour !in 0..23) {
                return ToolExecutionResult(false, "For type='alarm', provide 'hour' (0-23) and optional 'minute' (0-59).")
            }
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, message)
                putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolExecutionResult(true, "Set alarm for %02d:%02d (%s).".format(hour, minute, message))
        } else {
            val seconds = args.optInt("seconds", 60).coerceIn(1, 86400)
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, message)
                putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ToolExecutionResult(true, "Started countdown timer for ${seconds}s ($message).")
        }
    }

    fun getDeviceInfo(): ToolExecutionResult {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging ?: false
        val metrics = context.resources.displayMetrics
        val stats = AppStateRegistry.runtimeStats.value
        val config = AppStateRegistry.config.value

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val statFs = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val freeStorageMb = statFs?.let { (it.availableBlocksLong * it.blockSizeLong) / (1024 * 1024) } ?: -1L

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val networkType = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "connected"
        }

        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
            else -> "normal"
        }

        val json = JSONObject().apply {
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("android_version", Build.VERSION.RELEASE)
            put("sdk_int", Build.VERSION.SDK_INT)
            put("screen_resolution", "${metrics.widthPixels}x${metrics.heightPixels}")
            put("battery_percent", batteryPct)
            put("is_charging", charging)
            put("network_type", networkType)
            put("ringer_mode", ringerMode)
            put("available_ram_mb", memInfo.availMem / (1024 * 1024))
            put("free_storage_mb", freeStorageMb)
            put("foreground_package", RemoteControlAccessibilityService.currentForegroundPackage.ifBlank { context.packageName })
            put("accessibility_connected", AppStateRegistry.accessibilityConnected.value)
            put("notification_listener_connected", AppStateRegistry.notificationListenerConnected.value)
            put("privacy_mode_enabled", config.privacy.enabled)
            put("local_ip", stats.localIp)
            put("live_tunnel_url", stats.liveTunnelUrl)
            put("mcp_endpoint", config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl))
        }
        return ToolExecutionResult(true, json.toString(2))
    }

    fun getNotifications(args: JSONObject): ToolExecutionResult {
        val svc = RemoteNotificationListenerService.instance
            ?: return ToolExecutionResult(
                false,
                "Notification Access is not enabled. Enable Remote MCP Notifications in Android Settings."
            )
        val limit = args.optInt("limit", 15).coerceIn(1, 50)
        val items = svc.refreshActiveNotifications().take(limit)
        if (items.isEmpty()) return ToolExecutionResult(true, "No active notifications.")
        val arr = JSONArray()
        items.forEach { n ->
            arr.put(
                JSONObject().apply {
                    put("key", n.key)
                    put("app", n.appName)
                    put("package", n.packageName)
                    put("title", n.title)
                    put("text", n.text)
                }
            )
        }
        return ToolExecutionResult(true, arr.toString(2))
    }

    fun dismissNotification(args: JSONObject): ToolExecutionResult {
        val svc = RemoteNotificationListenerService.instance
            ?: return ToolExecutionResult(
                false,
                "Notification Access is not enabled. Enable Remote MCP Notifications in Android Settings."
            )
        val clearAll = args.optBoolean("all", false)
        if (clearAll) {
            val ok = svc.dismissAllNotifications()
            return ToolExecutionResult(ok, if (ok) "Dismissed all clearable notifications." else "Failed to dismiss notifications.")
        }
        val key = args.optString("key", "").trim()
        if (key.isEmpty()) {
            return ToolExecutionResult(false, "Provide notification 'key' (from get_notifications) or set all=true.")
        }
        val ok = svc.dismissNotification(key)
        return ToolExecutionResult(ok, if (ok) "Dismissed notification ($key)." else "Could not dismiss notification ($key).")
    }

    suspend fun handleClipboard(args: JSONObject): ToolExecutionResult {
        val action = args.optString("action", "get").lowercase()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return ToolExecutionResult(false, "Clipboard service unavailable.")

        return withContext(Dispatchers.Main) {
            if (action == "set") {
                val raw = args.optString("text", "")
                val restored = PiiPrivacyEngine.restore(raw, AppStateRegistry.config.value.privacy)
                cm.setPrimaryClip(ClipData.newPlainText("Remote MCP", restored))
                ToolExecutionResult(true, "Clipboard updated (${restored.length} chars).")
            } else {
                val clip = cm.primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                ToolExecutionResult(true, if (text.isEmpty()) "(Clipboard is empty)" else text)
            }
        }
    }

    fun handleVolume(args: JSONObject): ToolExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ToolExecutionResult(false, "AudioManager unavailable.")
        val action = args.optString("action", "get").lowercase()
        val streamName = args.optString("stream", "music").lowercase()
        val streamType = when (streamName) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification" -> AudioManager.STREAM_NOTIFICATION
            "call", "voice" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }

        if (args.has("ringer_mode")) {
            val mode = when (args.optString("ringer_mode").lowercase()) {
                "silent" -> AudioManager.RINGER_MODE_SILENT
                "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            return runCatching {
                am.ringerMode = mode
                ToolExecutionResult(true, "Ringer mode set to ${args.optString("ringer_mode")}.")
            }.getOrElse {
                ToolExecutionResult(false, "Could not change ringer mode (Do Not Disturb access may be required): ${it.localizedMessage}")
            }
        }

        val maxVol = am.getStreamMaxVolume(streamType).coerceAtLeast(1)
        if (action == "set" && args.has("level_percent")) {
            val pct = args.optInt("level_percent", 50).coerceIn(0, 100)
            val targetIndex = ((pct / 100.0) * maxVol).toInt().coerceIn(0, maxVol)
            am.setStreamVolume(streamType, targetIndex, 0)
            return ToolExecutionResult(true, "${streamName.replaceFirstChar { it.uppercase() }} volume set to $pct% ($targetIndex/$maxVol).")
        }
        if (action == "mute" || action == "unmute") {
            val dir = if (action == "mute") AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
            am.adjustStreamVolume(streamType, dir, 0)
            return ToolExecutionResult(true, "${action.replaceFirstChar { it.uppercase() }}d $streamName stream.")
        }

        fun pct(stream: Int): Int {
            val m = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            return (am.getStreamVolume(stream) * 100) / m
        }
        return ToolExecutionResult(
            true,
            "Music: ${pct(AudioManager.STREAM_MUSIC)}% | Ring: ${pct(AudioManager.STREAM_RING)}% | Alarm: ${pct(AudioManager.STREAM_ALARM)}% | Notification: ${pct(AudioManager.STREAM_NOTIFICATION)}%"
        )
    }

    fun handleMediaControl(command: String): ToolExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ToolExecutionResult(false, "AudioManager unavailable.")
        val keyCode = when (command.lowercase().trim()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        return ToolExecutionResult(true, "Dispatched media command: $command (playing=${am.isMusicActive}).")
    }

    fun toggleFlashlight(enabled: Boolean): ToolExecutionResult {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return ToolExecutionResult(false, "CameraManager unavailable.")
        return runCatching {
            val flashCamId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ToolExecutionResult(false, "No flashlight hardware found on this device.")

            cm.setTorchMode(flashCamId, enabled)
            ToolExecutionResult(true, "Flashlight turned ${if (enabled) "ON" else "OFF"}.")
        }.getOrElse {
            ToolExecutionResult(false, "Flashlight control failed: ${it.localizedMessage}")
        }
    }

    @Suppress("DEPRECATION")
    fun vibrateDevice(args: JSONObject): ToolExecutionResult {
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return ToolExecutionResult(false, "Vibrator hardware unavailable.")

        val pattern = args.optString("pattern", "short").lowercase()
        val durationMs = args.optLong("duration_ms", 250L).coerceIn(50L, 3000L)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val effect = when (pattern) {
                "double" -> VibrationEffect.createWaveform(longArrayOf(0, 140, 100, 140), -1)
                "sos" -> VibrationEffect.createWaveform(
                    longArrayOf(0, 120, 80, 120, 80, 120, 200, 320, 80, 320, 80, 320),
                    -1
                )
                else -> VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        } else {
            vibrator.vibrate(durationMs)
        }
        return ToolExecutionResult(true, "Vibrated device (pattern=$pattern, duration=${durationMs}ms).")
    }

    suspend fun speakText(rawText: String, speechRate: Float): ToolExecutionResult {
        val text = PiiPrivacyEngine.restore(rawText.trim(), AppStateRegistry.config.value.privacy)
        if (text.isEmpty()) return ToolExecutionResult(false, "Parameter 'text' is required.")

        val spoken = withContext(Dispatchers.Main) {
            withTimeoutOrNull(4000L) {
                suspendCancellableCoroutine { cont ->
                    var ttsRef: TextToSpeech? = null
                    ttsRef = TextToSpeech(context.applicationContext) { status ->
                        if (status == TextToSpeech.SUCCESS) {
                            ttsRef?.language = Locale.getDefault()
                            ttsRef?.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
                            ttsRef?.speak(text.take(500), TextToSpeech.QUEUE_FLUSH, null, "mcp_tts")
                            if (cont.isActive) cont.resume(true)
                        } else {
                            ttsRef?.shutdown()
                            if (cont.isActive) cont.resume(false)
                        }
                    }
                    cont.invokeOnCancellation { runCatching { ttsRef?.shutdown() } }
                }
            } ?: false
        }
        return ToolExecutionResult(
            spoken,
            if (spoken) "Speaking aloud (${text.length} chars)." else "Text-to-Speech engine failed to initialize."
        )
    }

    private fun resolvePackageName(query: String): String? {
        val clean = query.trim()
        if (clean.isEmpty()) return null
        val pm = context.packageManager
        if (pm.getLaunchIntentForPackage(clean) != null) return clean
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(mainIntent, 0)
        val match = candidates.firstOrNull {
            it.loadLabel(pm).toString().equals(clean, ignoreCase = true)
        } ?: candidates.firstOrNull {
            it.loadLabel(pm).toString().contains(clean, ignoreCase = true) ||
                it.activityInfo.packageName.contains(clean, ignoreCase = true)
        }
        return match?.activityInfo?.packageName
    }
}
