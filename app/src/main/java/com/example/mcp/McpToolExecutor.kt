package com.example.mcp

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.TokenOptimizationLevel
import com.example.security.PiiPrivacyEngine
import com.example.service.RemoteControlAccessibilityService
import com.example.service.RemoteNotificationListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ToolExecutionResult(
    val success: Boolean,
    val text: String,
    val imageBase64: String? = null,
    val imageMimeType: String? = null,
    val piiRedactions: Int = 0,
    val estimatedTokensSaved: Int = 0,
    val durationMs: Long = 0L
)

/**
 * Executes MCP tools natively on Android with Privacy Mode redaction/restoration,
 * Read-Only safety enforcement, and live Audit Log instrumentation.
 */
class McpToolExecutor(private val context: Context) {

    suspend fun execute(
        toolName: String,
        args: JSONObject,
        source: String
    ): ToolExecutionResult {
        val start = System.currentTimeMillis()
        val config = AppStateRegistry.config.value
        val descriptor = McpToolRegistry.findByName(toolName)

        if (descriptor == null) {
            return recordAndReturn(
                source = source,
                toolName = toolName,
                args = args,
                result = ToolExecutionResult(false, "Unknown tool: $toolName"),
                startMs = start
            )
        }

        if (toolName in config.disabledTools) {
            return recordAndReturn(
                source = source,
                toolName = toolName,
                args = args,
                result = ToolExecutionResult(false, "Tool '$toolName' is currently disabled in Remote MCP settings."),
                startMs = start
            )
        }

        val isWrite = descriptor.isWriteAction ||
            (toolName == "clipboard_control" && args.optString("action") == "set") ||
            (toolName == "volume_control" && args.optString("action") == "set")

        if (config.readOnlyMode && isWrite) {
            return recordAndReturn(
                source = source,
                toolName = toolName,
                args = args,
                result = ToolExecutionResult(false, "Blocked by Read-Only Mode: '$toolName' requires interactive write permission."),
                startMs = start
            )
        }

        val rawResult = try {
            when (toolName) {
                "read_screen" -> handleReadScreen(args)
                "tap" -> handleTap(args, longPress = false)
                "long_press" -> handleTap(args, longPress = true)
                "swipe" -> handleSwipe(args)
                "scroll" -> handleScroll(args)
                "type_text" -> handleTypeText(args)
                "take_screenshot" -> handleTakeScreenshot(args)
                "press_back" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK, "Back")
                "press_home" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME, "Home")
                "press_recents" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS, "Recents")
                "open_notifications" -> {
                    val quick = args.optBoolean("quick_settings", false)
                    val action = if (quick) {
                        AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                    } else {
                        AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                    }
                    handleGlobalAction(action, if (quick) "Quick Settings" else "Notifications")
                }
                "list_installed_apps" -> handleListInstalledApps(args)
                "launch_app" -> handleLaunchApp(args)
                "open_url" -> handleOpenUrl(args)
                "get_device_info" -> handleGetDeviceInfo()
                "get_notifications" -> handleGetNotifications(args)
                "clipboard_control" -> handleClipboard(args)
                "volume_control" -> handleVolume(args)
                else -> ToolExecutionResult(false, "Unhandled tool: $toolName")
            }
        } catch (e: Exception) {
            ToolExecutionResult(false, "Error executing $toolName: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }

        // Apply outbound PII Privacy Mode redaction to all text results
        val redacted = PiiPrivacyEngine.redact(rawResult.text, config.privacy)
        val finalResult = rawResult.copy(
            text = redacted.text,
            piiRedactions = rawResult.piiRedactions + redacted.redactionCount,
            durationMs = System.currentTimeMillis() - start
        )
        return recordAndReturn(source, toolName, args, finalResult, start)
    }

    private fun requireA11y(): RemoteControlAccessibilityService? =
        RemoteControlAccessibilityService.instance

    private fun missingA11yResult(): ToolExecutionResult = ToolExecutionResult(
        success = false,
        text = "Accessibility Service is not enabled. Open Remote MCP -> Control -> Enable Accessibility Control in Android Settings."
    )

    private fun handleReadScreen(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val config = AppStateRegistry.config.value
        val overrideMode = args.optString("mode", "").uppercase()
        val level = TokenOptimizationLevel.entries.firstOrNull { it.name == overrideMode }
            ?: config.tokenOptimization
        val snapshot = svc.readScreenTree(level)
        val header = "[Screen: ${snapshot.packageName} | ${snapshot.nodeCount} nodes | ~${snapshot.estimatedTokensSaved} tokens saved]\n"
        return ToolExecutionResult(
            success = true,
            text = header + snapshot.compactText,
            estimatedTokensSaved = snapshot.estimatedTokensSaved
        )
    }

    private suspend fun handleTap(args: JSONObject, longPress: Boolean): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val target = args.optString("target", "").trim()
        val duration = if (longPress) args.optLong("duration_ms", 700L) else 80L

        val coords: Pair<Float, Float>? = when {
            target.isNotEmpty() -> svc.resolveNodeCenter(target)?.let { it.first.toFloat() to it.second.toFloat() }
            args.has("x") && args.has("y") -> args.optDouble("x").toFloat() to args.optDouble("y").toFloat()
            else -> null
        }

        if (coords == null) {
            return ToolExecutionResult(
                success = false,
                text = if (target.isNotEmpty()) {
                    "Could not find target '$target'. Call read_screen first to refresh @nodeIds."
                } else {
                    "Provide either 'target' (e.g. \"@3\" or label) or numeric 'x' and 'y' coordinates."
                }
            )
        }

        val ok = svc.performTap(coords.first, coords.second, duration)
        val label = if (longPress) "Long-pressed" else "Tapped"
        return ToolExecutionResult(
            success = ok,
            text = if (ok) {
                "$label at (${coords.first.toInt()}, ${coords.second.toInt()})" +
                    if (target.isNotEmpty()) " [$target]" else ""
            } else {
                "Gesture dispatch failed at (${coords.first.toInt()}, ${coords.second.toInt()})."
            }
        )
    }

    private suspend fun handleSwipe(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val metrics = context.resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val duration = args.optLong("duration_ms", 320L)

        val (sx, sy, ex, ey) = if (args.has("start_x") && args.has("start_y") && args.has("end_x") && args.has("end_y")) {
            listOf(
                args.optDouble("start_x").toFloat(),
                args.optDouble("start_y").toFloat(),
                args.optDouble("end_x").toFloat(),
                args.optDouble("end_y").toFloat()
            )
        } else {
            when (args.optString("direction", "up").lowercase()) {
                "down" -> listOf(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.78f)
                "left" -> listOf(w * 0.85f, h * 0.5f, w * 0.15f, h * 0.5f)
                "right" -> listOf(w * 0.15f, h * 0.5f, w * 0.85f, h * 0.5f)
                else -> listOf(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.25f)
            }
        }

        val ok = svc.performSwipe(sx, sy, ex, ey, duration)
        return ToolExecutionResult(
            success = ok,
            text = if (ok) {
                "Swiped (${sx.toInt()},${sy.toInt()}) -> (${ex.toInt()},${ey.toInt()}) in ${duration}ms"
            } else {
                "Swipe gesture cancelled or failed."
            }
        )
    }

    private fun handleScroll(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val dir = args.optString("direction", "down")
        val ok = svc.performScroll(dir)
        return ToolExecutionResult(
            success = ok,
            text = if (ok) "Scrolled $dir successfully." else "No scrollable container found on screen."
        )
    }

    private fun handleTypeText(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val rawInput = args.optString("text", "")
        if (rawInput.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'text' is required.")
        }
        val config = AppStateRegistry.config.value
        // Local PII restoration: replace [EMAIL_1] back with real value on-device
        val resolvedText = PiiPrivacyEngine.restore(rawInput, config.privacy)
        val restoredCount = if (resolvedText != rawInput) 1 else 0
        val target = args.optString("target", "").ifBlank { null }
        val clearFirst = args.optBoolean("clear_first", true)

        val ok = svc.performTextInput(resolvedText, target, clearFirst)
        return ToolExecutionResult(
            success = ok,
            text = if (ok) {
                "Entered text into ${target ?: "focused input"}" +
                    if (restoredCount > 0) " (Privacy Mode locally restored placeholder values)." else "."
            } else {
                "No editable input field found. Tap an input box first or specify 'target'."
            }
        )
    }

    private suspend fun handleTakeScreenshot(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val quality = args.optInt("quality", 55)
        val result = svc.captureScreenshotBase64(quality)
        return result.fold(
            onSuccess = { b64 ->
                ToolExecutionResult(
                    success = true,
                    text = "Captured compressed screenshot (${b64.length / 1024} KB base64 JPEG).",
                    imageBase64 = b64,
                    imageMimeType = "image/jpeg"
                )
            },
            onFailure = { err ->
                ToolExecutionResult(false, err.localizedMessage ?: "Screenshot capture failed.")
            }
        )
    }

    private fun handleGlobalAction(action: Int, label: String): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val ok = svc.triggerGlobalAction(action)
        return ToolExecutionResult(
            success = ok,
            text = if (ok) "Triggered system action: $label" else "Failed to trigger $label"
        )
    }

    private fun handleListInstalledApps(args: JSONObject): ToolExecutionResult {
        val query = args.optString("query", "").trim().lowercase()
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = pm.queryIntentActivities(intent, 0)
        val apps = activities
            .map { resolveInfo ->
                val name = resolveInfo.loadLabel(pm).toString()
                val pkg = resolveInfo.activityInfo.packageName
                name to pkg
            }
            .distinctBy { it.second }
            .filter { (name, pkg) ->
                query.isEmpty() || name.lowercase().contains(query) || pkg.lowercase().contains(query)
            }
            .sortedBy { it.first.lowercase() }
            .take(60)

        val text = if (apps.isEmpty()) {
            "No launchable apps matched '$query'."
        } else {
            "Installed Apps (${apps.size}):\n" + apps.joinToString("\n") { (name, pkg) -> "- $name ($pkg)" }
        }
        return ToolExecutionResult(true, text)
    }

    private fun handleLaunchApp(args: JSONObject): ToolExecutionResult {
        val query = args.optString("app", "").trim()
        if (query.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'app' (package name or app name) is required.")
        }
        val pm = context.packageManager
        var launchIntent = pm.getLaunchIntentForPackage(query)
        var resolvedName = query

        if (launchIntent == null) {
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val candidates = pm.queryIntentActivities(mainIntent, 0)
            val match = candidates.firstOrNull {
                it.loadLabel(pm).toString().equals(query, ignoreCase = true)
            } ?: candidates.firstOrNull {
                it.loadLabel(pm).toString().contains(query, ignoreCase = true) ||
                    it.activityInfo.packageName.contains(query, ignoreCase = true)
            }
            if (match != null) {
                resolvedName = "${match.loadLabel(pm)} (${match.activityInfo.packageName})"
                launchIntent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            }
        }

        if (launchIntent == null) {
            return ToolExecutionResult(false, "App '$query' not found. Use list_installed_apps to discover installed packages.")
        }

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        return ToolExecutionResult(true, "Launched $resolvedName")
    }

    private fun handleOpenUrl(args: JSONObject): ToolExecutionResult {
        val url = args.optString("url", "").trim()
        val parsed = runCatching { Uri.parse(url) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        if (parsed == null || (scheme != "http" && scheme != "https")) {
            return ToolExecutionResult(false, "Invalid URL. Only http:// and https:// URLs are permitted.")
        }
        val intent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ToolExecutionResult(true, "Opened URL: $url")
    }

    private fun handleGetDeviceInfo(): ToolExecutionResult {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging ?: false
        val metrics = context.resources.displayMetrics
        val stats = AppStateRegistry.runtimeStats.value
        val config = AppStateRegistry.config.value

        val json = JSONObject().apply {
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("android_version", Build.VERSION.RELEASE)
            put("sdk_int", Build.VERSION.SDK_INT)
            put("screen_resolution", "${metrics.widthPixels}x${metrics.heightPixels}")
            put("battery_percent", batteryPct)
            put("is_charging", charging)
            put("foreground_package", RemoteControlAccessibilityService.currentForegroundPackage.ifBlank { context.packageName })
            put("accessibility_connected", AppStateRegistry.accessibilityConnected.value)
            put("notification_listener_connected", AppStateRegistry.notificationListenerConnected.value)
            put("privacy_mode_enabled", config.privacy.enabled)
            put("local_ip", stats.localIp)
            put("mcp_endpoint", config.mcpEndpoint(stats.localIp))
        }
        return ToolExecutionResult(true, json.toString(2))
    }

    private fun handleGetNotifications(args: JSONObject): ToolExecutionResult {
        val svc = RemoteNotificationListenerService.instance
        if (svc == null) {
            return ToolExecutionResult(
                false,
                "Notification Access is not enabled. Enable Remote MCP Notifications in Android Settings."
            )
        }
        val limit = args.optInt("limit", 15).coerceIn(1, 50)
        val items = svc.refreshActiveNotifications().take(limit)
        if (items.isEmpty()) {
            return ToolExecutionResult(true, "No active notifications.")
        }
        val arr = JSONArray()
        items.forEach { n ->
            arr.put(
                JSONObject().apply {
                    put("app", n.appName)
                    put("package", n.packageName)
                    put("title", n.title)
                    put("text", n.text)
                }
            )
        }
        return ToolExecutionResult(true, arr.toString(2))
    }

    private suspend fun handleClipboard(args: JSONObject): ToolExecutionResult {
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

    private fun handleVolume(args: JSONObject): ToolExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return ToolExecutionResult(false, "AudioManager unavailable.")
        val action = args.optString("action", "get").lowercase()
        val maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        if (action == "set" && args.has("level_percent")) {
            val pct = args.optInt("level_percent", 50).coerceIn(0, 100)
            val targetIndex = ((pct / 100.0) * maxMusic).toInt().coerceIn(0, maxMusic)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)
            return ToolExecutionResult(true, "Media volume set to $pct% ($targetIndex/$maxMusic).")
        }

        val currentMusic = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val musicPct = (currentMusic * 100) / maxMusic
        val maxRing = am.getStreamMaxVolume(AudioManager.STREAM_RING).coerceAtLeast(1)
        val ringPct = (am.getStreamVolume(AudioManager.STREAM_RING) * 100) / maxRing
        return ToolExecutionResult(true, "Media volume: $musicPct% | Ringtone volume: $ringPct%")
    }

    private fun recordAndReturn(
        source: String,
        toolName: String,
        args: JSONObject,
        result: ToolExecutionResult,
        startMs: Long
    ): ToolExecutionResult {
        val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        AppStateRegistry.recordAuditLog(
            AuditLogEntry(
                source = source,
                method = "tools/call",
                toolName = toolName,
                requestSummary = args.toString().take(240),
                responseSummary = result.text.take(320),
                durationMs = duration,
                success = result.success,
                piiRedactions = result.piiRedactions,
                estimatedTokensSaved = result.estimatedTokensSaved
            )
        )
        return result.copy(durationMs = duration)
    }
}
