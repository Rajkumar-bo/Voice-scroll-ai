package com.example.mcp

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.TokenOptimizationLevel
import com.example.data.ToolCategory
import com.example.data.WorkflowRunStatus
import com.example.security.PiiPrivacyEngine
import com.example.service.AccessibilityNodeInspector
import com.example.service.GesturePoint
import com.example.service.GestureStrokeSpec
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
 * Executes all 66 MCP tools natively on Android with Privacy Mode redaction/restoration,
 * Read-Only safety enforcement, sandboxed project file & shell execution, embedded Firebase AI
 * (Gemini) workflows, and live Audit Log instrumentation.
 */
class McpToolExecutor(private val context: Context) {

    private val deviceHandlers = DeviceActionHandlers(context)
    private val browserControl = BrowserControlManager(context)
    private val workspaceFiles = WorkspaceFileManager(context)
    private val workspaceShell = WorkspaceShellExecutor(context, workspaceFiles)
    private val deviceSearch = DeviceSearchManager(context, workspaceFiles)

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

        val isReadOnlySubAction = ((toolName == "run_autonomous_workflow" || toolName == "start_background_workflow") &&
            args.optBoolean("dry_run", false)) ||
            (toolName == "vfs_snapshot" && args.optString("action", "list").equals("list", ignoreCase = true))
        val isWrite = (!isReadOnlySubAction && descriptor.isWriteAction) ||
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
                // Screen & Live Interaction
                "live_screen_interact" -> handleLiveScreenInteract(args)
                "click_live_node" -> handleClickLiveNode(args)
                "get_live_screen_state" -> handleGetLiveScreenState(args)
                "read_screen" -> handleReadScreen(args)
                "inspect_node" -> handleInspectNode(args)
                "list_windows" -> handleListWindows()
                "find_nodes" -> handleFindNodes(args)
                "wait_for_element" -> handleWaitForElement(args)
                "tap" -> handleTap(args, longPress = false, doubleTap = false)
                "double_tap" -> handleTap(args, longPress = false, doubleTap = true)
                "long_press" -> handleTap(args, longPress = true, doubleTap = false)
                "swipe" -> handleSwipe(args)
                "drag_and_drop" -> handleDragAndDrop(args)
                "pinch_zoom" -> handlePinchZoom(args)
                "simulate_gesture" -> handleSimulateGesture(args)
                "perform_node_action" -> handlePerformNodeAction(args)
                "scroll" -> handleScroll(args)
                "scroll_to_text" -> handleScrollToText(args)
                "type_text" -> handleTypeText(args)
                "clear_text" -> handleClearText(args)
                "press_key_action" -> handlePressKeyAction(args)
                "take_screenshot" -> handleTakeScreenshot(args)

                // Browser Control
                "browser_list_browsers" -> browserControl.listBrowsers()
                "browser_open" -> browserControl.openUrl(args)
                "browser_read_page" -> browserControl.readPage(args)
                "browser_navigate_bar" -> browserControl.navigateAddressBar(args)
                "browser_action" -> browserControl.performBrowserAction(args)
                "browser_interact" -> browserControl.interactWebElement(args)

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
                "open_url" -> browserControl.openUrl(args)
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

                // Autonomous Firebase AI (Gemini) Workflows
                "run_autonomous_workflow" -> handleRunAutonomousWorkflow(args, source)
                "start_background_workflow" -> handleStartBackgroundWorkflow(args, source)
                "get_workflow_status" -> handleGetWorkflowStatus(args)
                "cancel_workflow" -> handleCancelWorkflow(args)
                "gemini_analyze_screen" -> handleGeminiAnalyzeScreen(args)

                // Workspace Files, Sandboxed VFS & Shell
                "get_workspace_info" -> workspaceFiles.getWorkspaceInfo()
                "list_files" -> workspaceFiles.listFiles(args)
                "read_file" -> workspaceFiles.readFile(args)
                "write_file" -> workspaceFiles.writeFile(args, source)
                "patch_file" -> workspaceFiles.patchFile(args, source)
                "create_directory" -> workspaceFiles.createDirectory(args, source)
                "delete_path" -> workspaceFiles.deletePath(args, source)
                "search_files" -> workspaceFiles.searchFiles(args)
                "scaffold_project" -> workspaceFiles.scaffoldProject(args)
                "export_project_zip" -> workspaceFiles.exportProjectZip(args)
                "run_shell" -> workspaceShell.execute(args)
                "termux_status" -> handleTermuxStatus()
                "run_termux_shell" -> handleRunTermuxShell(args)
                "vfs_status" -> workspaceFiles.vfsStatus()
                "vfs_batch_write" -> workspaceFiles.vfsBatchWrite(args, source)
                "vfs_move_or_copy" -> workspaceFiles.vfsMoveOrCopy(args, source)
                "vfs_snapshot" -> workspaceFiles.vfsSnapshot(args, source)

                // Phone-Wide & APK Search
                "search" -> deviceSearch.mcpConnectorSearch(args)
                "fetch" -> deviceSearch.mcpConnectorFetch(args)
                "search_phone" -> deviceSearch.searchPhone(args)
                "search_apks" -> deviceSearch.searchApks(args)
                "inspect_apk" -> deviceSearch.inspectApk(args)
                "list_phone_folders" -> deviceSearch.listPhoneFolders()
                "search_phone_storage" -> deviceSearch.searchPhoneStorage(args)
                "read_phone_file" -> deviceSearch.readPhoneFile(args)

                else -> ToolExecutionResult(false, "Unhandled tool: $toolName")
            }
        } catch (e: Exception) {
            ToolExecutionResult(false, "Error executing $toolName: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }

        // Keep workspace source code, APK inspection, and shell output verbatim so paths/JSON/code aren't mangled
        val skipPiiRedaction = descriptor.category == ToolCategory.FILES_SHELL ||
            toolName in setOf("search_apks", "inspect_apk")
        val finalResult = if (skipPiiRedaction) {
            rawResult.copy(durationMs = System.currentTimeMillis() - start)
        } else {
            val redacted = PiiPrivacyEngine.redact(rawResult.text, config.privacy)
            rawResult.copy(
                text = redacted.text,
                piiRedactions = rawResult.piiRedactions + redacted.redactionCount,
                durationMs = System.currentTimeMillis() - start
            )
        }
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
        val allWindows = args.optBoolean("all_windows", false)
        val level = TokenOptimizationLevel.entries.firstOrNull { it.name == overrideMode }
            ?: config.tokenOptimization
        val snapshot = svc.readScreenTree(level, includeAllWindows = allWindows)
        val header = "[Screen: ${snapshot.packageName} | ${snapshot.windowCount} window(s) | ${snapshot.nodeCount} nodes | ~${snapshot.estimatedTokensSaved} tokens saved]\n"
        return ToolExecutionResult(
            success = true,
            text = header + snapshot.compactText,
            estimatedTokensSaved = snapshot.estimatedTokensSaved
        )
    }

    private fun handleInspectNode(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val target = args.optString("target", "").trim()
        val textQ = args.optString("text", "").trim()
        val idQ = args.optString("view_id", "").trim()
        val x = if (args.has("x")) args.optInt("x") else null
        val y = if (args.has("y")) args.optInt("y") else null
        if (target.isEmpty() && textQ.isEmpty() && idQ.isEmpty() && (x == null || y == null)) {
            return ToolExecutionResult(false, "Provide 'target', 'text', 'view_id', or both 'x' and 'y' coordinates.")
        }
        val inspection = svc.inspectNode(target, textQ, idQ, x, y)
            ?: return ToolExecutionResult(false, "No matching live UI node found on screen.")
        return ToolExecutionResult(
            success = true,
            text = AccessibilityNodeInspector.formatInspectionJson(inspection)
        )
    }

    private fun handleListWindows(): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val windows = svc.listInteractiveWindows()
        if (windows.isEmpty()) {
            return ToolExecutionResult(true, "No interactive windows reported.")
        }
        val arr = JSONArray()
        windows.forEach { w ->
            arr.put(
                JSONObject().apply {
                    put("window_id", w.windowId)
                    put("type", w.typeLabel)
                    if (w.packageName.isNotEmpty()) put("package", w.packageName)
                    if (w.title.isNotEmpty()) put("title", w.title)
                    put("active", w.isActive)
                    put("focused", w.isFocused)
                    put("bounds", "${w.bounds.left},${w.bounds.top},${w.bounds.right},${w.bounds.bottom}")
                }
            )
        }
        return ToolExecutionResult(true, "Interactive windows (${windows.size}):\n${arr.toString(2)}")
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
        val (dw, dh) = svc.getDisplayDimensions()
        val w = dw.toFloat()
        val h = dh.toFloat()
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
        val (dw, dh) = svc.getDisplayDimensions()
        val cx = if (args.has("x")) args.optDouble("x").toFloat() else dw * 0.5f
        val cy = if (args.has("y")) args.optDouble("y").toFloat() else dh * 0.5f
        val zoomIn = !args.optString("mode", "in").equals("out", ignoreCase = true)
        val span = args.optDouble("span_px", 260.0).toFloat().coerceIn(80f, 600f)
        val ok = svc.performPinchZoom(cx, cy, zoomIn, span)
        return ToolExecutionResult(
            ok,
            if (ok) "Pinch-zoomed ${if (zoomIn) "in" else "out"} at (${cx.toInt()},${cy.toInt()})."
            else "Pinch gesture failed."
        )
    }

    private suspend fun handleSimulateGesture(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val strokesJson = args.optJSONArray("strokes")
            ?: return ToolExecutionResult(false, "Parameter 'strokes' (non-empty array of touch paths) is required.")
        val specs = mutableListOf<GestureStrokeSpec>()
        for (i in 0 until strokesJson.length()) {
            val sObj = strokesJson.optJSONObject(i) ?: continue
            val ptsArr = sObj.optJSONArray("points") ?: continue
            val points = mutableListOf<GesturePoint>()
            for (j in 0 until ptsArr.length()) {
                val pObj = ptsArr.optJSONObject(j) ?: continue
                if (pObj.has("x") && pObj.has("y")) {
                    points.add(GesturePoint(pObj.optDouble("x").toFloat(), pObj.optDouble("y").toFloat()))
                }
            }
            if (points.isNotEmpty()) {
                specs.add(
                    GestureStrokeSpec(
                        points = points,
                        startTimeMs = sObj.optLong("start_time_ms", 0L),
                        durationMs = sObj.optLong("duration_ms", 300L)
                    )
                )
            }
        }
        if (specs.isEmpty()) {
            return ToolExecutionResult(false, "Each stroke in 'strokes' must include at least one {x, y} point.")
        }
        val ok = svc.performCustomGesture(specs)
        return ToolExecutionResult(
            success = ok,
            text = if (ok) "Dispatched custom gesture with ${specs.size} stroke(s)."
            else "Custom gesture simulation was cancelled or failed."
        )
    }

    private suspend fun handlePerformNodeAction(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val action = args.optString("action", "").trim()
        if (action.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'action' is required (e.g. click, long_click, focus, scroll_forward).")
        }
        val target = args.optString("target", "").ifBlank { null }
        val x = if (args.has("x")) args.optInt("x") else null
        val y = if (args.has("y")) args.optInt("y") else null
        val progress = if (args.has("progress")) args.optDouble("progress").toFloat() else null
        var ok = svc.performNodeAction(action, target, x, y, progress)
        if (!ok && (action.equals("click", ignoreCase = true) || action.equals("tap", ignoreCase = true))) {
            val coords = when {
                target != null -> svc.resolveNodeCenter(target)
                x != null && y != null -> x to y
                else -> null
            }
            if (coords != null) {
                ok = svc.performTap(coords.first.toFloat(), coords.second.toFloat(), 75L)
            }
        }
        return ToolExecutionResult(
            success = ok,
            text = if (ok) {
                "Executed accessibility action '$action'" + (if (target != null) " on $target" else "") + "."
            } else {
                "Accessibility action '$action' failed or target node does not support it."
            }
        )
    }

    private suspend fun handleScroll(args: JSONObject): ToolExecutionResult {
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

    private suspend fun handleTypeText(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val rawInput = args.optString("text", "")
        if (rawInput.isEmpty()) return ToolExecutionResult(false, "Parameter 'text' is required.")
        val config = AppStateRegistry.config.value
        val resolvedText = PiiPrivacyEngine.restore(rawInput, config.privacy)
        val restoredCount = if (resolvedText != rawInput) 1 else 0
        val target = args.optString("target", "").ifBlank { null }
        val clearFirst = args.optBoolean("clear_first", true)
        val submit = args.optBoolean("submit", false)

        val ok = svc.performTextInput(resolvedText, target, clearFirst, submit)
        if (ok) {
            val preview = if (resolvedText.length > 20) resolvedText.take(18) + "…" else resolvedText
            com.example.service.SystemGestureOverlayManager.postNavigationBadge(
                "AI Typed: \"$preview\"",
                com.example.service.GestureVisualType.TEXT_INPUT
            )
        }
        return ToolExecutionResult(
            success = ok,
            text = if (ok) {
                "Entered text into ${target ?: "focused input"}" +
                    (if (submit) " and submitted" else "") +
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

    private suspend fun handlePressKeyAction(args: JSONObject): ToolExecutionResult {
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

    private suspend fun handleLiveScreenInteract(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val action = args.optString("action", "inspect").trim().lowercase()
        val target = args.optString("target", "").trim().ifBlank { null }
        val textToType = args.optString("text", "")
        val direction = args.optString("direction", "down")
        val x = if (args.has("x")) args.optDouble("x").toFloat() else null
        val y = if (args.has("y")) args.optDouble("y").toFloat() else null
        val startMs = System.currentTimeMillis()

        val actionSummary = when (action) {
            "inspect", "read" -> "Inspected live screen tree"
            "tap", "click" -> {
                val ok = when {
                    target != null -> {
                        val coords = svc.resolveNodeCenter(target)
                        if (coords != null) {
                            svc.performTap(coords.first.toFloat(), coords.second.toFloat(), 75L)
                        } else {
                            svc.performNodeAction("click", target)
                        }
                    }
                    x != null && y != null -> svc.performTap(x, y, 75L)
                    else -> false
                }
                if (ok) "Live tapped ${target ?: "($x, $y)"}" else "Live tap failed on ${target ?: "($x, $y)"}"
            }
            "double_tap" -> {
                val ok = when {
                    target != null -> {
                        val coords = svc.resolveNodeCenter(target)
                        if (coords != null) svc.performDoubleTap(coords.first.toFloat(), coords.second.toFloat()) else false
                    }
                    x != null && y != null -> svc.performDoubleTap(x, y)
                    else -> false
                }
                if (ok) "Live double-tapped ${target ?: "($x, $y)"}" else "Live double-tap failed"
            }
            "long_press" -> {
                val dur = args.optLong("duration_ms", 700L)
                val ok = when {
                    target != null -> {
                        val coords = svc.resolveNodeCenter(target)
                        if (coords != null) svc.performTap(coords.first.toFloat(), coords.second.toFloat(), dur) else false
                    }
                    x != null && y != null -> svc.performTap(x, y, dur)
                    else -> false
                }
                if (ok) "Live long-pressed ${target ?: "($x, $y)"} for ${dur}ms" else "Live long-press failed"
            }
            "type" -> {
                if (textToType.isEmpty()) {
                    "Type action failed: 'text' parameter is required"
                } else {
                    val config = AppStateRegistry.config.value
                    val resolvedText = PiiPrivacyEngine.restore(textToType, config.privacy)
                    val submit = args.optBoolean("submit", false)
                    val ok = svc.performTextInput(resolvedText, target, clearFirst = true, submit = submit)
                    if (ok) "Live typed '$resolvedText' into ${target ?: "focused field"}" else "Live type failed"
                }
            }
            "scroll" -> {
                val ok = svc.performScroll(direction)
                if (ok) "Live scrolled $direction" else "Live scroll $direction failed"
            }
            "back" -> {
                val ok = svc.triggerGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                if (ok) "Live pressed back button" else "Live back action failed"
            }
            "wait_and_tap" -> {
                val query = args.optString("text", target.orEmpty())
                val timeout = args.optLong("timeout_ms", 4000L)
                val found = svc.waitForElement(textQuery = query, timeoutMs = timeout)
                if (found != null) {
                    val ok = svc.performTap(found.centerX.toFloat(), found.centerY.toFloat(), 75L)
                    if (ok) "Waited and live-tapped '${found.refId}' (${found.text})" else "Found '${found.refId}' but live tap failed"
                } else {
                    "Timed out waiting for '$query'"
                }
            }
            else -> "Unknown live action: $action"
        }

        if (action != "inspect" && action != "read") {
            delay(220L)
        }

        val snapshot = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        val latencyMs = System.currentTimeMillis() - startMs

        val interactiveNodes = snapshot.nodes
            .filter { it.clickable || it.editable || it.scrollable || it.longClickable || it.text.isNotBlank() }
            .take(65)
            .map { node ->
                JSONObject().apply {
                    put("ref", node.refId)
                    put("text", node.text.ifBlank { node.contentDesc }.ifBlank { node.viewId.substringAfterLast('/') })
                    put("type", node.className.substringAfterLast('.'))
                    put("center", JSONArray().put(node.centerX).put(node.centerY))
                    put("clickable", node.clickable)
                    put("editable", node.editable)
                    put("scrollable", node.scrollable)
                }
            }

        val jsonResult = JSONObject().apply {
            put("status", "success")
            put("action_executed", actionSummary)
            put("foreground_app", snapshot.packageName)
            put("window_title", AppStateRegistry.accessibilityTelemetry.value.activeWindowTitle)
            put("screen_dimensions", "${snapshot.screenWidth}x${snapshot.screenHeight}")
            put("interactive_element_count", interactiveNodes.size)
            put("interactive_elements", JSONArray(interactiveNodes))
            put("compact_screen_tree", snapshot.compactText)
            put("vision_credits_used", 0)
            put("latency_ms", latencyMs)
            put("mode", "LIVE_ACCESSIBILITY_INTERACTION")
            put("tip", "To click any element, call live_screen_interact with action='tap' and target='@nodeId' (e.g. '@4'). No screenshots needed!")
        }

        return ToolExecutionResult(true, jsonResult.toString(2))
    }

    private suspend fun handleClickLiveNode(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val ref = args.optString("ref", args.optString("target", "")).trim()
        if (ref.isEmpty()) return ToolExecutionResult(false, "Parameter 'ref' or 'target' is required (e.g. '@3').")
        val clickType = args.optString("click_type", "tap").lowercase()
        val coords = svc.resolveNodeCenter(ref)
        val ok = if (coords != null) {
            when (clickType) {
                "double_tap" -> svc.performDoubleTap(coords.first.toFloat(), coords.second.toFloat())
                "long_press" -> svc.performTap(coords.first.toFloat(), coords.second.toFloat(), 700L)
                else -> svc.performTap(coords.first.toFloat(), coords.second.toFloat(), 75L)
            }
        } else {
            svc.performNodeAction("click", ref)
        }
        return ToolExecutionResult(
            ok,
            if (ok) "Live clicked $ref ($clickType) at [${coords?.first ?: "?"}, ${coords?.second ?: "?"}] in real time with 0 vision credits."
            else "Failed to live click $ref: element not found or not interactable."
        )
    }

    private fun handleGetLiveScreenState(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val snapshot = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        val interactiveOnly = args.optBoolean("interactive_only", true)
        val candidates = if (interactiveOnly) {
            snapshot.nodes.filter { it.clickable || it.editable || it.scrollable || it.longClickable || it.text.isNotBlank() }
        } else {
            snapshot.nodes
        }
        val elements = JSONArray()
        candidates.take(80).forEach { n ->
            elements.put(
                JSONObject().apply {
                    put("ref", n.refId)
                    put("label", n.text.ifBlank { n.contentDesc }.ifBlank { n.viewId.substringAfterLast('/') })
                    put("type", n.className.substringAfterLast('.'))
                    put("center", JSONArray().put(n.centerX).put(n.centerY))
                    put("clickable", n.clickable)
                    put("editable", n.editable)
                    put("scrollable", n.scrollable)
                }
            )
        }
        val out = JSONObject().apply {
            put("foreground_app", snapshot.packageName)
            put("window_title", AppStateRegistry.accessibilityTelemetry.value.activeWindowTitle)
            put("element_count", elements.length())
            put("elements", elements)
            put("compact_tree", snapshot.compactText)
            put("vision_credits_used", 0)
            put("mode", "LIVE_SCREEN_MAP")
        }
        return ToolExecutionResult(true, out.toString(2))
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
        (RemoteControlAccessibilityService.instance ?: context).startActivity(launchIntent)
        return ToolExecutionResult(true, "Launched $resolvedName")
    }

    private suspend fun handleRunAutonomousWorkflow(args: JSONObject, source: String): ToolExecutionResult {
        val goal = args.optString("goal", "").trim()
        if (goal.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'goal' is required.")
        }
        val maxSteps = args.optInt("max_steps", 8).coerceIn(1, 12)
        val dryRun = args.optBoolean("dry_run", false)
        val run = AutonomousWorkflowEngine.executeWorkflowSync(
            context = context.applicationContext,
            goal = goal,
            source = source,
            maxSteps = maxSteps,
            dryRun = dryRun
        )
        return ToolExecutionResult(
            success = run.status == WorkflowRunStatus.COMPLETED,
            text = AutonomousWorkflowEngine.formatRunAsJson(run).toString(2)
        )
    }

    private fun handleStartBackgroundWorkflow(args: JSONObject, source: String): ToolExecutionResult {
        val goal = args.optString("goal", "").trim()
        if (goal.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'goal' is required.")
        }
        val maxSteps = args.optInt("max_steps", 8).coerceIn(1, 12)
        val dryRun = args.optBoolean("dry_run", false)
        val run = AutonomousWorkflowEngine.startBackgroundWorkflow(
            context = context.applicationContext,
            goal = goal,
            source = source,
            maxSteps = maxSteps,
            dryRun = dryRun
        )
        return ToolExecutionResult(
            success = true,
            text = AutonomousWorkflowEngine.formatRunAsJson(run).toString(2)
        )
    }

    private fun handleGetWorkflowStatus(args: JSONObject): ToolExecutionResult {
        val runId = args.optString("run_id", "").trim()
        return if (runId.isNotEmpty()) {
            val run = AutonomousWorkflowEngine.getWorkflow(runId)
                ?: return ToolExecutionResult(false, "Workflow run '$runId' not found.")
            ToolExecutionResult(true, AutonomousWorkflowEngine.formatRunAsJson(run).toString(2))
        } else {
            val runs = AutonomousWorkflowEngine.listWorkflows()
            val payload = JSONObject().apply {
                put("count", runs.size)
                put("workflows", JSONArray().apply {
                    runs.forEach { put(AutonomousWorkflowEngine.formatRunAsJson(it)) }
                })
            }
            ToolExecutionResult(true, payload.toString(2))
        }
    }

    private fun handleCancelWorkflow(args: JSONObject): ToolExecutionResult {
        val runId = args.optString("run_id", "").trim().ifBlank { null }
        val cancelled = AutonomousWorkflowEngine.cancelWorkflow(runId)
        val payload = JSONObject().apply {
            put("cancelled", cancelled)
            if (runId != null) put("run_id", runId)
        }
        return ToolExecutionResult(
            success = true,
            text = payload.toString(2)
        )
    }

    private suspend fun handleGeminiAnalyzeScreen(args: JSONObject): ToolExecutionResult {
        val question = args.optString("question", "").trim()
        val includeScreenshot = args.optBoolean("include_screenshot", false)
        return AutonomousWorkflowEngine.analyzeScreenWithGemini(
            context = context.applicationContext,
            question = question,
            includeScreenshot = includeScreenshot
        ).fold(
            onSuccess = { json -> ToolExecutionResult(true, json) },
            onFailure = { err -> ToolExecutionResult(false, err.localizedMessage ?: "Gemini screen analysis failed.") }
        )
    }

    private suspend fun handleTermuxStatus(): ToolExecutionResult {
        val cfg = AppStateRegistry.config.value
        val status = TermuxBridgeClient.checkHealth(context, cfg.termuxBridge)
        val payload = JSONObject().apply {
            put("bridge_enabled", cfg.termuxBridge.enabled)
            put("loopback_endpoint", "http://127.0.0.1:${cfg.termuxBridge.port}")
            put("termux_installed", status.isTermuxInstalled)
            put("connected", status.isConnected)
            status.latencyMs?.let { put("latency_ms", it) }
            if (status.termuxHome.isNotBlank()) put("termux_home", status.termuxHome)
            put("storage_downloads_ready", status.storageReady)
            put("read_only_mode", cfg.readOnlyMode)
            put("message", status.statusMessage)
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    private suspend fun handleRunTermuxShell(args: JSONObject): ToolExecutionResult {
        val cfg = AppStateRegistry.config.value
        val command = args.optString("command", "").trim()
        val cwd = args.optString("cwd", "").trim()
        val timeoutMs = args.optLong("timeout_ms", 20_000L)
        return TermuxBridgeClient.executeCommand(
            config = cfg.termuxBridge,
            command = command,
            cwd = cwd,
            timeoutMs = timeoutMs,
            readOnlyMode = cfg.readOnlyMode
        )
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
