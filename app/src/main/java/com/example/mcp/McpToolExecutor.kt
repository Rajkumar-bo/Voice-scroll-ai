package com.example.mcp

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.TokenOptimizationLevel
import com.example.security.PiiPrivacyEngine
import com.example.service.RemoteControlAccessibilityService
import kotlinx.coroutines.delay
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
 * Executes all 46 MCP tools natively on Android with Privacy Mode redaction/restoration,
 * Read-Only safety enforcement, and live Audit Log instrumentation.
 */
class McpToolExecutor(private val context: Context) {

    private val deviceHandlers = DeviceActionHandlers(context)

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
            (toolName == "volume_control" && (args.optString("action") in listOf("set", "mute", "unmute") || args.has("ringer_mode")))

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
                // Screen & Gestures
                "read_screen" -> handleReadScreen(args)
                "find_nodes" -> handleFindNodes(args)
                "wait_for_element" -> handleWaitForElement(args)
                "tap" -> handleTap(args, longPress = false, doubleTap = false)
                "double_tap" -> handleTap(args, longPress = false, doubleTap = true)
                "long_press" -> handleTap(args, longPress = true, doubleTap = false)
                "swipe" -> handleSwipe(args)
                "drag_and_drop" -> handleDragAndDrop(args)
                "pinch_zoom" -> handlePinchZoom(args)
                "scroll" -> handleScroll(args)
                "scroll_to_text" -> handleScrollToText(args)
                "type_text" -> handleTypeText(args)
                "clear_text" -> handleClearText(args)
                "press_key_action" -> handlePressKeyAction(args)
                "take_screenshot" -> handleTakeScreenshot(args)

                // System & Navigation
                "press_back" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK, "Back")
                "press_home" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME, "Home")
                "press_recents" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS, "Recents")
                "open_notifications" -> {
                    val quick = args.optBoolean("quick_settings", false)
                    val action = if (quick) AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                    else AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                    handleGlobalAction(action, if (quick) "Quick Settings" else "Notifications")
                }
                "dismiss_notification_shade" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        handleGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE, "Dismiss Notification Shade")
                    } else {
                        handleGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK, "Dismiss Shade (Back fallback)")
                    }
                }
                "lock_screen" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        handleGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "Lock Screen")
                    } else {
                        ToolExecutionResult(false, "lock_screen requires Android 9+ (API 28).")
                    }
                }
                "open_power_dialog" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG, "Power Dialog")
                "toggle_split_screen" -> handleGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, "Split Screen")
                "open_system_settings" -> deviceHandlers.openSystemSettings(args.optString("section", "main"))
                "wait_delay" -> {
                    val ms = args.optLong("duration_ms", 1000L).coerceIn(100L, 15_000L)
                    delay(ms)
                    ToolExecutionResult(true, "Waited ${ms}ms.")
                }

                // Apps, Intents & Actions
                "list_installed_apps" -> handleListInstalledApps(args)
                "launch_app" -> handleLaunchApp(args)
                "get_current_app" -> deviceHandlers.getCurrentApp()
                "open_app_info" -> deviceHandlers.openAppInfo(args.optString("app", ""))
                "open_url" -> handleOpenUrl(args)
                "web_search" -> deviceHandlers.webSearch(args.optString("query", ""))
                "open_maps" -> deviceHandlers.openMaps(args.optString("query", ""))
                "dial_number" -> deviceHandlers.dialNumber(args.optString("phone", ""))
                "compose_sms" -> deviceHandlers.composeSms(args.optString("to", ""), args.optString("body", ""))
                "compose_email" -> deviceHandlers.composeEmail(
                    args.optString("to", ""),
                    args.optString("subject", ""),
                    args.optString("body", "")
                )
                "share_text" -> deviceHandlers.shareText(args.optString("text", ""), args.optString("subject", ""))
                "set_alarm_or_timer" -> deviceHandlers.setAlarmOrTimer(args)

                // Device, Media & Hardware
                "get_device_info" -> deviceHandlers.getDeviceInfo()
                "get_notifications" -> deviceHandlers.getNotifications(args)
                "dismiss_notification" -> deviceHandlers.dismissNotification(args)
                "clipboard_control" -> deviceHandlers.handleClipboard(args)
                "volume_control" -> deviceHandlers.handleVolume(args)
                "media_control" -> deviceHandlers.handleMediaControl(args.optString("command", "play_pause"))
                "toggle_flashlight" -> deviceHandlers.toggleFlashlight(args.optBoolean("enabled", true))
                "vibrate_device" -> deviceHandlers.vibrateDevice(args)
                "speak_text" -> deviceHandlers.speakText(
                    args.optString("text", ""),
                    args.optDouble("speech_rate", 1.0).toFloat()
                )

                else -> ToolExecutionResult(false, "Unhandled tool: $toolName")
            }
        } catch (e: Exception) {
            ToolExecutionResult(false, "Error executing $toolName: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }

        val redacted = PiiPrivacyEngine.redact(rawResult.text, config.privacy)
        val finalResult = rawResult.copy(
            text = redacted.text,
            piiRedactions = rawResult.piiRedactions + redacted.redactionCount,
            durationMs = System.currentTimeMillis() - start
        )
        return recordAndReturn(source, toolName, args, finalResult, start)
    }

    private fun requireA11y(): RemoteControlAccessibilityService? = RemoteControlAccessibilityService.instance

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

    private fun handleFindNodes(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val textQ = args.optString("text", "")
        val idQ = args.optString("view_id", "")
        val clsQ = args.optString("class_name", "")
        val exact = args.optBoolean("exact", false)
        val matches = svc.findNodes(textQ, idQ, clsQ, exact).take(25)
        if (matches.isEmpty()) {
            return ToolExecutionResult(true, "No matching UI elements found.")
        }
        val arr = JSONArray()
        matches.forEach { n ->
            arr.put(
                JSONObject().apply {
                    put("ref", n.refId)
                    put("class", n.className)
                    if (n.text.isNotEmpty()) put("text", n.text)
                    if (n.contentDesc.isNotEmpty()) put("desc", n.contentDesc)
                    if (n.viewId.isNotEmpty()) put("view_id", n.viewId)
                    put("x", n.centerX)
                    put("y", n.centerY)
                    put("clickable", n.clickable)
                    put("editable", n.editable)
                }
            )
        }
        return ToolExecutionResult(true, "Found ${matches.size} element(s):\n${arr.toString(2)}")
    }

    private suspend fun handleWaitForElement(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val textQ = args.optString("text", "")
        val idQ = args.optString("view_id", "")
        if (textQ.isBlank() && idQ.isBlank()) {
            return ToolExecutionResult(false, "Provide 'text' or 'view_id' to wait for.")
        }
        val timeout = args.optLong("timeout_ms", 5000L)
        val found = svc.waitForElement(textQ, idQ, timeout)
            ?: return ToolExecutionResult(false, "Timed out after ${timeout}ms waiting for '${textQ.ifBlank { idQ }}'.")
        return ToolExecutionResult(
            true,
            "Element appeared: ${found.refId} \"${found.text.ifBlank { found.contentDesc }}\" at [${found.centerX},${found.centerY}]"
        )
    }

    private suspend fun handleTap(args: JSONObject, longPress: Boolean, doubleTap: Boolean): ToolExecutionResult {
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
                    "Could not find target '$target'. Call read_screen or find_nodes first to refresh @nodeIds."
                } else {
                    "Provide either 'target' (e.g. \"@3\" or label) or numeric 'x' and 'y' coordinates."
                }
            )
        }

        val ok = when {
            doubleTap -> svc.performDoubleTap(coords.first, coords.second)
            else -> svc.performTap(coords.first, coords.second, duration)
        }
        val label = when {
            doubleTap -> "Double-tapped"
            longPress -> "Long-pressed"
            else -> "Tapped"
        }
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
            text = if (ok) "Swiped (${sx.toInt()},${sy.toInt()}) -> (${ex.toInt()},${ey.toInt()}) in ${duration}ms"
            else "Swipe gesture cancelled or failed."
        )
    }

    private suspend fun handleDragAndDrop(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val fromTarget = args.optString("from_target", "").trim()
        val toTarget = args.optString("to_target", "").trim()
        val startCoords = when {
            fromTarget.isNotEmpty() -> svc.resolveNodeCenter(fromTarget)?.let { it.first.toFloat() to it.second.toFloat() }
            args.has("start_x") && args.has("start_y") -> args.optDouble("start_x").toFloat() to args.optDouble("start_y").toFloat()
            else -> null
        }
        val endCoords = when {
            toTarget.isNotEmpty() -> svc.resolveNodeCenter(toTarget)?.let { it.first.toFloat() to it.second.toFloat() }
            args.has("end_x") && args.has("end_y") -> args.optDouble("end_x").toFloat() to args.optDouble("end_y").toFloat()
            else -> null
        }
        if (startCoords == null || endCoords == null) {
            return ToolExecutionResult(false, "Provide from_target/to_target or start_x/start_y/end_x/end_y coordinates.")
        }
        val totalMs = args.optLong("duration_ms", 900L)
        val ok = svc.performDragAndDrop(
            startCoords.first, startCoords.second,
            endCoords.first, endCoords.second,
            holdMs = (totalMs * 0.4).toLong(),
            dragMs = (totalMs * 0.6).toLong()
        )
        return ToolExecutionResult(
            ok,
            if (ok) "Dragged (${startCoords.first.toInt()},${startCoords.second.toInt()}) -> (${endCoords.first.toInt()},${endCoords.second.toInt()})."
            else "Drag-and-drop gesture failed."
        )
    }

    private suspend fun handlePinchZoom(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val m = context.resources.displayMetrics
        val cx = if (args.has("x")) args.optDouble("x").toFloat() else m.widthPixels * 0.5f
        val cy = if (args.has("y")) args.optDouble("y").toFloat() else m.heightPixels * 0.5f
        val zoomIn = !args.optString("mode", "in").equals("out", ignoreCase = true)
        val span = args.optDouble("span_px", 260.0).toFloat().coerceIn(80f, 600f)
        val ok = svc.performPinchZoom(cx, cy, zoomIn, span)
        return ToolExecutionResult(
            ok,
            if (ok) "Pinch-zoomed ${if (zoomIn) "in" else "out"} at (${cx.toInt()},${cy.toInt()})."
            else "Pinch gesture failed."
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

    private suspend fun handleScrollToText(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val query = args.optString("text", "").trim()
        if (query.isEmpty()) return ToolExecutionResult(false, "Parameter 'text' is required.")
        val dir = args.optString("direction", "down")
        val maxScrolls = args.optInt("max_scrolls", 6)
        val found = svc.performScrollToText(query, dir, maxScrolls)
            ?: return ToolExecutionResult(false, "Text '$query' was not found after $maxScrolls scrolls.")
        return ToolExecutionResult(
            true,
            "Scrolled to ${found.refId} \"${found.text.ifBlank { found.contentDesc }}\" at [${found.centerX},${found.centerY}]"
        )
    }

    private fun handleTypeText(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val rawInput = args.optString("text", "")
        if (rawInput.isEmpty()) return ToolExecutionResult(false, "Parameter 'text' is required.")
        val config = AppStateRegistry.config.value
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

    private fun handleClearText(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val target = args.optString("target", "").ifBlank { null }
        val ok = svc.performClearText(target)
        return ToolExecutionResult(ok, if (ok) "Cleared text field." else "No editable text field found to clear.")
    }

    private fun handlePressKeyAction(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val action = args.optString("action", "enter")
        val target = args.optString("target", "").ifBlank { null }
        val ok = svc.performNodeKeyAction(action, target)
        return ToolExecutionResult(ok, if (ok) "Executed key action '$action'." else "Key action '$action' was not accepted by the focused node.")
    }

    private suspend fun handleTakeScreenshot(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val quality = args.optInt("quality", 55)
        return svc.captureScreenshotBase64(quality).fold(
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
        return ToolExecutionResult(ok, if (ok) "Triggered system action: $label" else "Failed to trigger $label")
    }

    private fun handleListInstalledApps(args: JSONObject): ToolExecutionResult {
        val query = args.optString("query", "").trim().lowercase()
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = pm.queryIntentActivities(intent, 0)
        val apps = activities
            .map { resolveInfo -> resolveInfo.loadLabel(pm).toString() to resolveInfo.activityInfo.packageName }
            .distinctBy { it.second }
            .filter { (name, pkg) -> query.isEmpty() || name.lowercase().contains(query) || pkg.lowercase().contains(query) }
            .sortedBy { it.first.lowercase() }
            .take(80)

        val text = if (apps.isEmpty()) "No launchable apps matched '$query'."
        else "Installed Apps (${apps.size}):\n" + apps.joinToString("\n") { (name, pkg) -> "- $name ($pkg)" }
        return ToolExecutionResult(true, text)
    }

    private fun handleLaunchApp(args: JSONObject): ToolExecutionResult {
        val query = args.optString("app", "").trim()
        if (query.isEmpty()) return ToolExecutionResult(false, "Parameter 'app' (package name or app name) is required.")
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
