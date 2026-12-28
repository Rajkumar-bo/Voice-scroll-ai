package com.example.mcp

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.ai.AutonomousWorkflowEngine
import com.example.data.AppErrorCode
import com.example.data.AppStateRegistry
import com.example.data.AuditLogEntry
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroStep
import com.example.data.GestureMacroStepType
import com.example.data.ReliabilitySanitizer
import com.example.data.SettingsRepository
import com.example.data.TokenOptimizationLevel
import com.example.data.ToolCategory
import com.example.data.WorkflowRunStatus
import com.example.security.PiiPrivacyEngine
import com.example.service.AccessibilityNodeInspector
import com.example.service.GestureMacroPlayer
import com.example.service.GesturePoint
import com.example.service.GestureStrokeSpec
import com.example.service.RemoteControlAccessibilityService
import com.example.shizuku.ShizukuAdbBridge
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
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
 * Enforces tool execution timeouts (10s) and safe retry rules:
 * - Read-only tools may retry up to 3 times with exponential backoff (1s, 2s, 4s).
 * - Write tools must NEVER auto-retry; on timeout, capture and return current screen state.
 */
object ToolExecutionPolicy {
    const val TOOL_TIMEOUT_MS: Long = 10_000L
    val READ_RETRY_DELAYS_MS: List<Long> = listOf(1_000L, 2_000L, 4_000L)

    fun isNonRetryableFailure(resultText: String): Boolean {
        val lower = resultText.lowercase(Locale.US)
        return lower.contains("accessibility service is off") ||
            lower.contains("accessibility service is not enabled") ||
            lower.contains("blocked by read-only mode") ||
            lower.contains("unknown tool:") ||
            lower.contains("unhandled tool:") ||
            lower.contains("is required") ||
            lower.contains("missing required") ||
            lower.contains("parameter '")
    }

    suspend fun executeWithPolicy(
        isWriteAction: Boolean,
        timeoutMs: Long = TOOL_TIMEOUT_MS,
        delayFn: suspend (Long) -> Unit = { delay(it) },
        captureScreenStateOnTimeout: () -> String = { "" },
        block: suspend () -> ToolExecutionResult
    ): ToolExecutionResult {
        val retryDelays = if (isWriteAction) emptyList() else READ_RETRY_DELAYS_MS
        val maxAttempts = 1 + retryDelays.size
        var lastResult = ToolExecutionResult(false, "Tool execution did not complete.")

        for (attemptIdx in 0 until maxAttempts) {
            val result = try {
                withTimeout(timeoutMs) {
                    block()
                }
            } catch (_: TimeoutCancellationException) {
                val timeoutMsg = AppErrorCode.TIMEOUT.formatMessage()
                val text = if (isWriteAction) {
                    val snapshot = runCatching { captureScreenStateOnTimeout() }.getOrNull().orEmpty().trim()
                    if (snapshot.isNotEmpty()) {
                        "$timeoutMsg\n\n[Current Screen State After Write Timeout]\n$snapshot"
                    } else {
                        timeoutMsg
                    }
                } else {
                    timeoutMsg
                }
                ToolExecutionResult(false, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ToolExecutionResult(
                    false,
                    ReliabilitySanitizer.sanitizeUiMessage(
                        rawMessage = e.localizedMessage ?: e.javaClass.simpleName,
                        fallbackCode = null
                    )
                )
            }

            if (result.success) return result
            lastResult = result
            if (isWriteAction || isNonRetryableFailure(result.text)) {
                return result
            }
            if (attemptIdx < retryDelays.size) {
                delayFn(retryDelays[attemptIdx])
            }
        }
        return lastResult
    }
}

/**
 * Executes all MCP tools natively on Android with Privacy Mode redaction/restoration,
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
            (toolName == "vfs_snapshot" && args.optString("action", "list").equals("list", ignoreCase = true)) ||
            (toolName == "shizuku_package_manager" && args.optString("action", "list").equals("list", ignoreCase = true)) ||
            (toolName == "shizuku_settings_control" && args.optString("action", "get").equals("get", ignoreCase = true))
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

        val rawResult = ToolExecutionPolicy.executeWithPolicy(
            isWriteAction = isWrite,
            timeoutMs = ToolExecutionPolicy.TOOL_TIMEOUT_MS,
            captureScreenStateOnTimeout = {
                val svc = RemoteControlAccessibilityService.instance
                if (svc != null) {
                    val snapshot = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
                    "[Screen: ${snapshot.packageName} | ${snapshot.nodeCount} nodes]\n${snapshot.compactText}"
                } else {
                    AppErrorCode.ACCESSIBILITY_DISABLED.formatMessage()
                }
            }
        ) {
            when (toolName) {
                // Screen & Live Interaction
                "batch_actions" -> handleBatchActions(args)
                "accessibility_node_click" -> handleAccessibilityNodeClick(args)
                "inject_gesture" -> handleInjectGesture(args)
                "live_screen_interact" -> handleLiveScreenInteract(args)
                "click_live_node" -> handleClickLiveNode(args)
                "get_live_screen_state" -> handleGetLiveScreenState(args)
                "get_accessibility_visualizer" -> handleGetAccessibilityVisualizer(args)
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
                "gemini_auto_connect_web" -> {
                    val config = AppStateRegistry.config.value
                    val stats = AppStateRegistry.runtimeStats.value
                    val res = com.example.automation.GeminiWebConnectorAutomator.executeAutoConnect(
                        context = context,
                        config = config,
                        stats = stats,
                        waitForAccessibilityMs = 0L
                    )
                    ToolExecutionResult(res.success, JSONObject().put("success", res.success).put("message", res.message).put("deleted_previous", res.deletedPrevious).put("url", res.url).toString())
                }
                "claude_auto_connect_web" -> {
                    val config = AppStateRegistry.config.value
                    val stats = AppStateRegistry.runtimeStats.value
                    val res = com.example.automation.ClaudeWebConnectorAutomator.executeAutoConnect(
                        context = context,
                        config = config,
                        stats = stats,
                        waitForAccessibilityMs = 0L
                    )
                    ToolExecutionResult(res.success, JSONObject().put("success", res.success).put("message", res.message).put("deleted_previous", res.deletedPrevious).put("url", res.url).toString())
                }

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

                // Shizuku ADB-Level Privileged Tools
                "shizuku_status" -> handleShizukuStatus()
                "shizuku_input" -> handleShizukuInput(args)
                "shizuku_package_manager" -> handleShizukuPackageManager(args)
                "shizuku_settings_control" -> handleShizukuSettingsControl(args)
                "shizuku_system_inspect" -> handleShizukuSystemInspect(args)
                "shizuku_shell" -> handleShizukuShell(args)

                // Recorded Multi-Tap Gesture Macro Tools
                "list_gesture_macros" -> handleListGestureMacros(args)
                "play_gesture_macro" -> handlePlayGestureMacro(args)
                "save_gesture_macro" -> handleSaveGestureMacro(args)
                "delete_gesture_macro" -> handleDeleteGestureMacro(args)

                else -> ToolExecutionResult(false, "Unhandled tool: $toolName")
            }
        }

        // Keep workspace source code, APK inspection, and shell output verbatim so paths/JSON/code aren't mangled
        val skipPiiRedaction = descriptor.category == ToolCategory.FILES_SHELL ||
            toolName in setOf(
                "search_apks", "inspect_apk",
                "shizuku_status", "shizuku_package_manager", "shizuku_settings_control", "shizuku_system_inspect", "shizuku_shell",
                "list_gesture_macros", "play_gesture_macro", "save_gesture_macro", "delete_gesture_macro"
            )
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
        text = AppErrorCode.ACCESSIBILITY_DISABLED.formatMessage()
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

    private fun handleGetAccessibilityVisualizer(args: JSONObject): ToolExecutionResult {
        val cfg = AppStateRegistry.config.value
        val stats = AppStateRegistry.runtimeStats.value
        val baseUrl = cfg.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl).trimEnd('/')
        val modeRaw = args.optString("mode", "detailed").uppercase()
        val level = TokenOptimizationLevel.entries.firstOrNull { it.name == modeRaw }
            ?: TokenOptimizationLevel.DETAILED
        val allWindows = args.optBoolean("all_windows", true)
        val maxNodes = args.optInt("max_nodes", 360).coerceIn(100, 800)
        val payload = AccessibilityVisualizerExporter.captureLiveHierarchyJson(
            baseUrl = baseUrl,
            level = level,
            includeAllWindows = allWindows,
            maxNodes = maxNodes
        )
        payload.put("stream_url", "$baseUrl/api/accessibility/stream")
        payload.put("action_url", "$baseUrl/api/accessibility/action")
        val connected = payload.optBoolean("connected", false)
        return ToolExecutionResult(
            success = connected,
            text = payload.toString(2)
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

    private suspend fun handleAccessibilityNodeClick(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val (dw, dh) = svc.getDisplayDimensions()
        val normalized = args.optBoolean("normalized", false)

        val target = args.optString("target", "").trim().ifBlank { null }
        val text = args.optString("text", "").trim().ifBlank { null }
        val viewId = args.optString("view_id", "").trim().ifBlank { null }
        val contentDesc = args.optString("content_desc", "").trim().ifBlank { null }
        val className = args.optString("class_name", "").trim().ifBlank { null }
        val occurrenceIndex = args.optInt("index", 0)
        val exact = args.optBoolean("exact", false)
        val x = if (args.has("x")) svc.resolveCoordinate(args.optDouble("x").toFloat(), dw, normalized).toInt() else null
        val y = if (args.has("y")) svc.resolveCoordinate(args.optDouble("y").toFloat(), dh, normalized).toInt() else null
        val clickType = args.optString("click_type", "click").trim().lowercase()
        val strategy = args.optString("strategy", "auto").trim().lowercase()
        val durationMs = if (args.has("duration_ms")) args.optLong("duration_ms") else null
        val scrollIfNeeded = args.optBoolean("scroll_if_needed", false)
        val scrollDirection = args.optString("scroll_direction", "down")
        val maxScrolls = args.optInt("max_scrolls", 5)
        val returnScreenState = args.optBoolean("return_screen_state", false)

        val clickResult = svc.clickAccessibilityNode(
            target = target,
            text = text,
            viewId = viewId,
            contentDesc = contentDesc,
            className = className,
            occurrenceIndex = occurrenceIndex,
            exact = exact,
            x = x,
            y = y,
            clickType = clickType,
            strategy = strategy,
            durationMs = durationMs,
            scrollIfNeeded = scrollIfNeeded,
            scrollDirection = scrollDirection,
            maxScrolls = maxScrolls
        )

        val payload = JSONObject().apply {
            put("success", clickResult.success)
            put("strategy_used", clickResult.strategyUsed)
            put("click_type", clickType)
            put("message", clickResult.message)
            clickResult.x?.let { put("x", it) }
            clickResult.y?.let { put("y", it) }
            put("screen_dimensions", "${clickResult.screenWidth}x${clickResult.screenHeight}")
            if (clickResult.scrollAttempts > 0) put("scroll_attempts", clickResult.scrollAttempts)
            clickResult.matchedNode?.let { node ->
                put(
                    "matched_node",
                    JSONObject().apply {
                        put("ref", node.refId)
                        put("class", node.className)
                        if (node.text.isNotEmpty()) put("text", node.text)
                        if (node.contentDesc.isNotEmpty()) put("content_desc", node.contentDesc)
                        if (node.viewId.isNotEmpty()) put("view_id", node.viewId)
                        put("center", JSONArray().put(node.centerX).put(node.centerY))
                        put("bounds", "${node.bounds.left},${node.bounds.top},${node.bounds.right},${node.bounds.bottom}")
                        put("clickable", node.clickable)
                        put("long_clickable", node.longClickable)
                    }
                )
            }
        }

        if (returnScreenState) {
            appendPostActionScreenState(svc, payload)
        }

        return ToolExecutionResult(clickResult.success, payload.toString())
    }

    private suspend fun handleBatchActions(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val stepsArr = args.optJSONArray("steps")
            ?: return ToolExecutionResult(false, "Parameter 'steps' (non-empty array of actions) is required.")
        if (stepsArr.length() == 0) {
            return ToolExecutionResult(false, "Parameter 'steps' must contain at least one action.")
        }

        val stopOnError = args.optBoolean("stop_on_error", true)
        val settleMaxMs = args.optLong("settle_ms", 160L).coerceIn(30L, 1200L)
        val returnScreenState = args.optBoolean("return_screen_state", true)
        val (dw, dh) = svc.getDisplayDimensions()
        val batchStartMs = System.currentTimeMillis()
        val stepLimit = stepsArr.length().coerceAtMost(12)
        val stepResults = JSONArray()
        var allSucceeded = true

        for (i in 0 until stepLimit) {
            val step = stepsArr.optJSONObject(i) ?: continue
            val action = step.optString("action", "").trim().lowercase()
            val target = step.optString("target", "").trim().ifBlank { null }
            val text = step.optString("text", "").trim().ifBlank { null }
            val viewId = step.optString("view_id", "").trim().ifBlank { null }
            val normalized = step.optBoolean("normalized", false)
            val strategy = step.optString("strategy", "auto").trim().lowercase()
            val x = if (step.has("x")) svc.resolveCoordinate(step.optDouble("x").toFloat(), dw, normalized).toInt() else null
            val y = if (step.has("y")) svc.resolveCoordinate(step.optDouble("y").toFloat(), dh, normalized).toInt() else null
            val stepStart = System.currentTimeMillis()

            val (stepOk, stepMsg) = when (action) {
                "click", "tap", "double_tap", "long_press" -> {
                    val clickType = when (action) {
                        "double_tap" -> "double_tap"
                        "long_press" -> "long_click"
                        else -> "click"
                    }
                    val res = svc.clickAccessibilityNode(
                        target = target,
                        text = text,
                        viewId = viewId,
                        x = x,
                        y = y,
                        clickType = clickType,
                        strategy = strategy,
                        durationMs = if (step.has("duration_ms")) step.optLong("duration_ms") else null,
                        scrollIfNeeded = step.optBoolean("scroll_if_needed", false)
                    )
                    res.success to res.message
                }
                "swipe", "fling" -> {
                    val dur = if (step.has("duration_ms")) step.optLong("duration_ms") else if (action == "fling") 120L else 280L
                    if (step.has("start_x") && step.has("start_y") && step.has("end_x") && step.has("end_y")) {
                        val sx = svc.resolveCoordinate(step.optDouble("start_x").toFloat(), dw, normalized)
                        val sy = svc.resolveCoordinate(step.optDouble("start_y").toFloat(), dh, normalized)
                        val ex = svc.resolveCoordinate(step.optDouble("end_x").toFloat(), dw, normalized)
                        val ey = svc.resolveCoordinate(step.optDouble("end_y").toFloat(), dh, normalized)
                        val ok = svc.performSwipe(sx, sy, ex, ey, dur)
                        ok to (if (ok) "Swiped (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})" else "Swipe failed")
                    } else {
                        val res = svc.performElementSwipe(
                            target = target,
                            direction = step.optString("direction", "up"),
                            distanceRatio = step.optDouble("distance_ratio", 0.65).toFloat(),
                            durationMs = dur
                        )
                        res.success to res.message
                    }
                }
                "type" -> {
                    val rawText = step.optString("text", "")
                    if (rawText.isEmpty()) {
                        false to "Step 'type' requires non-empty 'text'"
                    } else {
                        val restored = PiiPrivacyEngine.restore(rawText, AppStateRegistry.config.value.privacy)
                        val ok = svc.performTextInput(
                            text = restored,
                            target = target,
                            clearFirst = step.optBoolean("clear_first", true),
                            submit = step.optBoolean("submit", false)
                        )
                        ok to (if (ok) "Typed text into ${target ?: "focused input"}" else "Failed to type into ${target ?: "focused input"}")
                    }
                }
                "clear_text" -> {
                    val ok = svc.performClearText(target)
                    ok to (if (ok) "Cleared text field" else "No editable field found")
                }
                "key" -> {
                    val keyName = step.optString("key", "enter")
                    val ok = svc.performNodeKeyAction(keyName, target)
                    ok to (if (ok) "Executed key '$keyName'" else "Key '$keyName' rejected")
                }
                "scroll" -> {
                    val dir = step.optString("direction", "down")
                    val ok = svc.performScroll(dir)
                    ok to (if (ok) "Scrolled $dir" else "Scroll $dir failed")
                }
                "back" -> {
                    val ok = svc.triggerGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    ok to (if (ok) "Pressed Back" else "Back action failed")
                }
                "home" -> {
                    val ok = svc.triggerGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    ok to (if (ok) "Pressed Home" else "Home action failed")
                }
                "launch_app" -> {
                    val appName = step.optString("app", target.orEmpty())
                    val r = handleLaunchApp(JSONObject().put("app", appName))
                    r.success to r.text
                }
                "wait" -> {
                    val ms = step.optLong("duration_ms", 300L).coerceIn(30L, 10_000L)
                    delay(ms)
                    true to "Waited ${ms}ms"
                }
                "wait_for" -> {
                    val query = text ?: target.orEmpty()
                    val timeout = step.optLong("timeout_ms", 4000L)
                    val found = svc.waitForElement(textQuery = query, viewIdQuery = viewId.orEmpty(), timeoutMs = timeout)
                    if (found != null) true to "Found ${found.refId} (${found.text.ifBlank { found.contentDesc }})"
                    else false to "Timed out waiting for '${query.ifBlank { viewId.orEmpty() }}'"
                }
                else -> false to "Unknown batch action '$action'"
            }

            stepResults.put(
                JSONObject().apply {
                    put("step", i + 1)
                    put("action", action)
                    put("success", stepOk)
                    put("ms", (System.currentTimeMillis() - stepStart).coerceAtLeast(1L))
                    put("message", stepMsg)
                }
            )

            if (!stepOk) {
                allSucceeded = false
                if (stopOnError) break
            } else if (i < stepLimit - 1 && action != "wait" && action != "wait_for") {
                svc.awaitUiSettle(minWaitMs = 45L, maxWaitMs = settleMaxMs, quietWindowMs = 45L)
            }
        }

        val payload = JSONObject().apply {
            put("success", allSucceeded)
            put("steps_executed", stepResults.length())
            put("total_ms", (System.currentTimeMillis() - batchStartMs).coerceAtLeast(1L))
            put("results", stepResults)
        }
        if (returnScreenState) {
            appendPostActionScreenState(svc, payload, maxWaitMs = settleMaxMs)
        }
        return ToolExecutionResult(allSucceeded, payload.toString())
    }

    private suspend fun handleInjectGesture(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val (dw, dh) = svc.getDisplayDimensions()
        val gestureType = args.optString("gesture_type", "").trim().lowercase()
        if (gestureType.isEmpty()) {
            return ToolExecutionResult(
                false,
                "Parameter 'gesture_type' is required (tap, double_tap, long_press, swipe, fling, drag, pinch_in, pinch_out, custom_path)."
            )
        }
        val normalized = args.optBoolean("normalized", false)
        val target = args.optString("target", "").trim().ifBlank { null }
        val fromTarget = args.optString("from_target", "").trim().ifBlank { null }
        val toTarget = args.optString("to_target", "").trim().ifBlank { null }
        val returnScreenState = args.optBoolean("return_screen_state", false)

        fun resolvePoint(targetRef: String?, xKey: String, yKey: String): Pair<Float, Float>? {
            if (!targetRef.isNullOrBlank()) {
                return svc.resolveNodeCenter(targetRef)?.let { it.first.toFloat() to it.second.toFloat() }
            }
            if (args.has(xKey) && args.has(yKey)) {
                val px = svc.resolveCoordinate(args.optDouble(xKey).toFloat(), dw, normalized)
                val py = svc.resolveCoordinate(args.optDouble(yKey).toFloat(), dh, normalized)
                return px to py
            }
            return null
        }

        val payload = JSONObject().apply {
            put("gesture_type", gestureType)
            put("normalized_input", normalized)
            put("screen_dimensions", "${dw}x${dh}")
        }

        val ok: Boolean = when (gestureType) {
            "tap", "long_press", "double_tap" -> {
                val defaultDur = if (gestureType == "long_press") 700L else 85L
                val dur = if (args.has("duration_ms")) args.optLong("duration_ms") else defaultDur
                if (target != null) {
                    val clickType = when (gestureType) {
                        "double_tap" -> "double_tap"
                        "long_press" -> "long_click"
                        else -> "click"
                    }
                    val res = svc.clickAccessibilityNode(
                        target = target,
                        clickType = clickType,
                        strategy = "gesture",
                        durationMs = dur
                    )
                    res.x?.let { payload.put("x", it) }
                    res.y?.let { payload.put("y", it) }
                    payload.put("duration_ms", dur)
                    payload.put("target", target)
                    payload.put("message", res.message)
                    res.success
                } else {
                    val pt = resolvePoint(null, "x", "y")
                        ?: return ToolExecutionResult(
                            false,
                            "Provide 'target' (@nodeId/text/view_id) or numeric 'x' and 'y' for $gestureType."
                        )
                    val dispatched = when (gestureType) {
                        "double_tap" -> svc.performDoubleTap(pt.first, pt.second)
                        else -> svc.performTap(pt.first, pt.second, dur)
                    }
                    payload.put("x", pt.first.toInt())
                    payload.put("y", pt.second.toInt())
                    payload.put("duration_ms", dur)
                    payload.put(
                        "message",
                        if (dispatched) "Injected $gestureType at (${pt.first.toInt()}, ${pt.second.toInt()})"
                        else "Gesture $gestureType failed at (${pt.first.toInt()}, ${pt.second.toInt()})."
                    )
                    dispatched
                }
            }

            "swipe", "fling" -> {
                val defaultDur = if (gestureType == "fling") 120L else 320L
                val dur = if (args.has("duration_ms")) args.optLong("duration_ms") else defaultDur
                val hasExplicitFromTo = (fromTarget != null || (args.has("start_x") && args.has("start_y"))) &&
                    (toTarget != null || (args.has("end_x") && args.has("end_y")))

                if (hasExplicitFromTo) {
                    val startPt = resolvePoint(fromTarget, "start_x", "start_y")
                        ?: return ToolExecutionResult(false, "Could not resolve start point for $gestureType.")
                    val endPt = resolvePoint(toTarget, "end_x", "end_y")
                        ?: return ToolExecutionResult(false, "Could not resolve end point for $gestureType.")
                    val dispatched = svc.performSwipe(startPt.first, startPt.second, endPt.first, endPt.second, dur)
                    payload.put("start_x", startPt.first.toInt())
                    payload.put("start_y", startPt.second.toInt())
                    payload.put("end_x", endPt.first.toInt())
                    payload.put("end_y", endPt.second.toInt())
                    payload.put("duration_ms", dur)
                    if (fromTarget != null) payload.put("from_target", fromTarget)
                    if (toTarget != null) payload.put("to_target", toTarget)
                    payload.put(
                        "message",
                        if (dispatched) "Injected $gestureType (${startPt.first.toInt()},${startPt.second.toInt()}) -> (${endPt.first.toInt()},${endPt.second.toInt()}) in ${dur}ms."
                        else "Gesture $gestureType was cancelled or failed."
                    )
                    dispatched
                } else {
                    val direction = args.optString("direction", "up").trim().lowercase()
                    val ratio = args.optDouble("distance_ratio", 0.65).toFloat()
                    val res = svc.performElementSwipe(
                        target = target,
                        direction = direction,
                        distanceRatio = ratio,
                        durationMs = dur
                    )
                    payload.put("direction", direction)
                    payload.put("distance_ratio", ratio.toDouble())
                    res.startX?.let { payload.put("start_x", it) }
                    res.startY?.let { payload.put("start_y", it) }
                    res.endX?.let { payload.put("end_x", it) }
                    res.endY?.let { payload.put("end_y", it) }
                    payload.put("duration_ms", res.durationMs)
                    res.resolvedTarget?.let { payload.put("target", it) }
                    payload.put("message", res.message)
                    res.success
                }
            }

            "drag" -> {
                val startPt = resolvePoint(fromTarget ?: target, "start_x", "start_y")
                    ?: return ToolExecutionResult(false, "Provide from_target (or start_x/start_y) for drag gesture.")
                val endPt = resolvePoint(toTarget, "end_x", "end_y")
                    ?: return ToolExecutionResult(false, "Provide to_target (or end_x/end_y) for drag gesture.")
                val totalMs = args.optLong("duration_ms", 900L)
                val holdMs = args.optLong("hold_ms", (totalMs * 0.4).toLong().coerceIn(150L, 1500L))
                val dragMs = (totalMs - holdMs).coerceAtLeast(200L)
                val dispatched = svc.performDragAndDrop(
                    startPt.first, startPt.second,
                    endPt.first, endPt.second,
                    holdMs = holdMs,
                    dragMs = dragMs
                )
                payload.put("start_x", startPt.first.toInt())
                payload.put("start_y", startPt.second.toInt())
                payload.put("end_x", endPt.first.toInt())
                payload.put("end_y", endPt.second.toInt())
                payload.put("hold_ms", holdMs)
                payload.put("drag_ms", dragMs)
                payload.put(
                    "message",
                    if (dispatched) "Injected drag (${startPt.first.toInt()},${startPt.second.toInt()}) -> (${endPt.first.toInt()},${endPt.second.toInt()})."
                    else "Drag gesture failed."
                )
                dispatched
            }

            "pinch_in", "pinch_out" -> {
                val center = resolvePoint(target, "x", "y") ?: (dw * 0.5f to dh * 0.5f)
                val zoomIn = gestureType == "pinch_in"
                val span = args.optDouble("span_px", 260.0).toFloat().coerceIn(80f, 600f)
                val dur = args.optLong("duration_ms", 420L)
                val dispatched = svc.performPinchZoom(center.first, center.second, zoomIn, span, dur)
                payload.put("x", center.first.toInt())
                payload.put("y", center.second.toInt())
                payload.put("span_px", span.toDouble())
                payload.put("duration_ms", dur)
                payload.put(
                    "message",
                    if (dispatched) "Injected $gestureType at (${center.first.toInt()}, ${center.second.toInt()})."
                    else "Pinch gesture $gestureType failed."
                )
                dispatched
            }

            "custom_path" -> {
                val strokesJson = args.optJSONArray("strokes")
                    ?: return ToolExecutionResult(false, "Parameter 'strokes' is required when gesture_type='custom_path'.")
                val specs = mutableListOf<GestureStrokeSpec>()
                for (i in 0 until strokesJson.length()) {
                    val sObj = strokesJson.optJSONObject(i) ?: continue
                    val ptsArr = sObj.optJSONArray("points") ?: continue
                    val points = mutableListOf<GesturePoint>()
                    for (j in 0 until ptsArr.length()) {
                        val pObj = ptsArr.optJSONObject(j) ?: continue
                        if (pObj.has("x") && pObj.has("y")) {
                            val px = svc.resolveCoordinate(pObj.optDouble("x").toFloat(), dw, normalized)
                            val py = svc.resolveCoordinate(pObj.optDouble("y").toFloat(), dh, normalized)
                            points.add(GesturePoint(px, py))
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
                val dispatched = svc.performCustomGesture(specs)
                payload.put("stroke_count", specs.size)
                payload.put(
                    "message",
                    if (dispatched) "Injected custom multi-stroke gesture with ${specs.size} stroke(s)."
                    else "Custom gesture injection was cancelled or failed."
                )
                dispatched
            }

            else -> return ToolExecutionResult(false, "Unsupported gesture_type '$gestureType'.")
        }

        payload.put("success", ok)
        if (returnScreenState) {
            appendPostActionScreenState(svc, payload)
        }
        return ToolExecutionResult(ok, payload.toString())
    }

    private suspend fun appendPostActionScreenState(
        svc: RemoteControlAccessibilityService,
        payload: JSONObject,
        maxWaitMs: Long = 180L
    ) {
        svc.awaitUiSettle(minWaitMs = 45L, maxWaitMs = maxWaitMs, quietWindowMs = 45L)
        val snapshot = svc.readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        payload.put("foreground_app", snapshot.packageName)
        payload.put("compact_screen_tree", snapshot.compactText)
    }

    private suspend fun handleTap(args: JSONObject, longPress: Boolean, doubleTap: Boolean): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val (dw, dh) = svc.getDisplayDimensions()
        val target = args.optString("target", "").trim().ifBlank { null }
        val viewId = args.optString("view_id", "").trim().ifBlank { null }
        val normalized = args.optBoolean("normalized", false)
        val strategy = args.optString("strategy", "auto").trim().lowercase()
        val x = if (args.has("x")) svc.resolveCoordinate(args.optDouble("x").toFloat(), dw, normalized).toInt() else null
        val y = if (args.has("y")) svc.resolveCoordinate(args.optDouble("y").toFloat(), dh, normalized).toInt() else null
        val duration = if (longPress) args.optLong("duration_ms", 700L) else 85L

        val clickType = when {
            doubleTap -> "double_tap"
            longPress -> "long_click"
            else -> "click"
        }
        val res = svc.clickAccessibilityNode(
            target = target,
            viewId = viewId,
            x = x,
            y = y,
            clickType = clickType,
            strategy = strategy,
            durationMs = duration
        )
        return ToolExecutionResult(
            success = res.success,
            text = res.message
        )
    }

    private suspend fun handleSwipe(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val (dw, dh) = svc.getDisplayDimensions()
        val duration = args.optLong("duration_ms", 320L)
        val normalized = args.optBoolean("normalized", false)
        val target = args.optString("target", "").trim().ifBlank { null }
        val fromTarget = args.optString("from_target", "").trim().ifBlank { null }
        val toTarget = args.optString("to_target", "").trim().ifBlank { null }

        val hasExplicitCoords = args.has("start_x") && args.has("start_y") && args.has("end_x") && args.has("end_y")
        if (hasExplicitCoords || (fromTarget != null && toTarget != null)) {
            val startPt = if (fromTarget != null) {
                svc.resolveNodeCenter(fromTarget)?.let { it.first.toFloat() to it.second.toFloat() }
                    ?: return ToolExecutionResult(false, "Could not resolve from_target '$fromTarget'.")
            } else {
                svc.resolveCoordinate(args.optDouble("start_x").toFloat(), dw, normalized) to
                    svc.resolveCoordinate(args.optDouble("start_y").toFloat(), dh, normalized)
            }
            val endPt = if (toTarget != null) {
                svc.resolveNodeCenter(toTarget)?.let { it.first.toFloat() to it.second.toFloat() }
                    ?: return ToolExecutionResult(false, "Could not resolve to_target '$toTarget'.")
            } else {
                svc.resolveCoordinate(args.optDouble("end_x").toFloat(), dw, normalized) to
                    svc.resolveCoordinate(args.optDouble("end_y").toFloat(), dh, normalized)
            }
            val ok = svc.performSwipe(startPt.first, startPt.second, endPt.first, endPt.second, duration)
            return ToolExecutionResult(
                success = ok,
                text = if (ok) "Swiped (${startPt.first.toInt()},${startPt.second.toInt()}) -> (${endPt.first.toInt()},${endPt.second.toInt()}) in ${duration}ms"
                else "Swipe gesture cancelled or failed."
            )
        }

        val direction = args.optString("direction", "up")
        val distanceRatio = args.optDouble("distance_ratio", 0.65).toFloat()
        val res = svc.performElementSwipe(
            target = target,
            direction = direction,
            distanceRatio = distanceRatio,
            durationMs = duration
        )
        return ToolExecutionResult(
            success = res.success,
            text = res.message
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
                val res = svc.clickAccessibilityNode(
                    target = target,
                    x = x?.toInt(),
                    y = y?.toInt(),
                    clickType = "click",
                    strategy = args.optString("strategy", "auto")
                )
                if (res.success) "Live clicked ${target ?: "(${res.x}, ${res.y})"} (${res.strategyUsed})" else res.message
            }
            "double_tap" -> {
                val res = svc.clickAccessibilityNode(
                    target = target,
                    x = x?.toInt(),
                    y = y?.toInt(),
                    clickType = "double_tap",
                    strategy = "gesture"
                )
                if (res.success) "Live double-tapped ${target ?: "(${res.x}, ${res.y})"}" else res.message
            }
            "long_press" -> {
                val dur = args.optLong("duration_ms", 700L)
                val res = svc.clickAccessibilityNode(
                    target = target,
                    x = x?.toInt(),
                    y = y?.toInt(),
                    clickType = "long_click",
                    strategy = args.optString("strategy", "auto"),
                    durationMs = dur
                )
                if (res.success) "Live long-pressed ${target ?: "(${res.x}, ${res.y})"} (${res.strategyUsed})" else res.message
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
                    val res = svc.clickAccessibilityNode(
                        target = found.refId,
                        clickType = "click",
                        strategy = "auto"
                    )
                    if (res.success) "Waited and live-clicked '${found.refId}' (${found.text}, ${res.strategyUsed})" else "Found '${found.refId}' but click failed: ${res.message}"
                } else {
                    "Timed out waiting for '$query'"
                }
            }
            else -> "Unknown live action: $action"
        }

        if (action != "inspect" && action != "read") {
            svc.awaitUiSettle(minWaitMs = 45L, maxWaitMs = 180L, quietWindowMs = 45L)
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
            put("tip", "Use batch_actions to run multiple steps in 1 round-trip, or accessibility_node_click/live_screen_interact with @nodeId.")
        }

        return ToolExecutionResult(true, jsonResult.toString())
    }

    private suspend fun handleClickLiveNode(args: JSONObject): ToolExecutionResult {
        val svc = requireA11y() ?: return missingA11yResult()
        val ref = args.optString("ref", args.optString("target", "")).trim()
        if (ref.isEmpty()) return ToolExecutionResult(false, "Parameter 'ref' or 'target' is required (e.g. '@3').")
        val clickType = args.optString("click_type", "tap").lowercase()
        val strategy = args.optString("strategy", "auto").lowercase()
        val res = svc.clickAccessibilityNode(
            target = ref,
            clickType = clickType,
            strategy = strategy
        )
        return ToolExecutionResult(
            res.success,
            if (res.success) {
                "Live clicked $ref ($clickType, strategy=${res.strategyUsed}) at [${res.x ?: "?"}, ${res.y ?: "?"}] in real time with 0 vision credits."
            } else {
                res.message
            }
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
        return ToolExecutionResult(true, out.toString())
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

    private fun handleShizukuStatus(): ToolExecutionResult {
        val st = ShizukuAdbBridge.refreshStatus(context, autoBindIfAuthorized = true)
        val json = JSONObject().apply {
            put("shizuku_installed", st.isShizukuInstalled)
            put("shizuku_running", st.isBinderAlive)
            put("authorized", st.isPermissionGranted)
            put("adb_service_bound", st.isServiceBound)
            put("shizuku_version", st.shizukuVersion)
            put("privileged_uid", st.privilegedUid)
            put("privilege_level", st.privilegeLabel)
            put("ready_for_adb_tools", st.isReadyForAdb)
            put("message", st.statusMessage)
        }
        return ToolExecutionResult(true, json.toString(2))
    }

    private suspend fun handleShizukuInput(args: JSONObject): ToolExecutionResult {
        val action = args.optString("action", "").trim().lowercase()
        val res = when (action) {
            "tap" -> ShizukuAdbBridge.injectInputTap(args.optInt("x", -1), args.optInt("y", -1))
            "swipe" -> ShizukuAdbBridge.injectInputSwipe(
                x1 = args.optInt("start_x", 0),
                y1 = args.optInt("start_y", 0),
                x2 = args.optInt("end_x", 0),
                y2 = args.optInt("end_y", 0),
                durationMs = args.optInt("duration_ms", 300)
            )
            "text" -> ShizukuAdbBridge.injectInputText(args.optString("text", ""))
            "keyevent" -> ShizukuAdbBridge.injectKeyEvent(
                rawKey = args.optString("keycode", ""),
                longPress = args.optBoolean("long_press", false)
            )
            else -> return ToolExecutionResult(false, "Unknown shizuku_input action '$action'. Use tap, swipe, text, or keyevent.")
        }
        return ToolExecutionResult(res.success, res.formattedOutput())
    }

    private suspend fun handleShizukuPackageManager(args: JSONObject): ToolExecutionResult {
        val action = args.optString("action", "list").trim().lowercase()
        val res = when (action) {
            "list" -> ShizukuAdbBridge.listPackages(
                filter = args.optString("filter", "third_party"),
                query = args.optString("query", "")
            )
            "grant_permission" -> ShizukuAdbBridge.grantOrRevokePermission(
                packageName = args.optString("package_name", ""),
                permission = args.optString("permission", ""),
                grant = true
            )
            "revoke_permission" -> ShizukuAdbBridge.grantOrRevokePermission(
                packageName = args.optString("package_name", ""),
                permission = args.optString("permission", ""),
                grant = false
            )
            "force_stop" -> ShizukuAdbBridge.forceStopPackage(args.optString("package_name", ""))
            else -> return ToolExecutionResult(false, "Unknown shizuku_package_manager action '$action'.")
        }
        return ToolExecutionResult(res.success, res.formattedOutput())
    }

    private suspend fun handleShizukuSettingsControl(args: JSONObject): ToolExecutionResult {
        val action = args.optString("action", "get").trim().lowercase()
        val ns = args.optString("namespace", "global")
        val key = args.optString("key", "")
        val res = when (action) {
            "get" -> ShizukuAdbBridge.getSetting(ns, key)
            "put" -> ShizukuAdbBridge.putSetting(ns, key, args.optString("value", ""))
            else -> return ToolExecutionResult(false, "Unknown shizuku_settings_control action '$action'. Use get or put.")
        }
        return ToolExecutionResult(res.success, res.formattedOutput())
    }

    private suspend fun handleShizukuSystemInspect(args: JSONObject): ToolExecutionResult {
        val target = args.optString("target", "top_activity")
        val filter = args.optString("filter", "")
        val res = ShizukuAdbBridge.inspectSystem(target, filter)
        return ToolExecutionResult(res.success, res.formattedOutput())
    }

    private suspend fun handleShizukuShell(args: JSONObject): ToolExecutionResult {
        val command = args.optString("command", "")
        val timeoutMs = args.optLong("timeout_ms", 12_000L)
        val res = ShizukuAdbBridge.execValidatedShell(command, timeoutMs)
        val payload = JSONObject().apply {
            put("success", res.success)
            put("exit_code", res.exitCode)
            put("timed_out", res.timedOut)
            put("duration_ms", res.durationMs)
            put("output", res.formattedOutput())
        }
        return ToolExecutionResult(res.success, payload.toString(2))
    }

    // ==================== RECORDED MULTI-TAP GESTURE MACROS ====================

    private suspend fun ensureGestureMacrosLoaded(): List<GestureMacro> {
        val cached = AppStateRegistry.gestureMacros.value
        if (cached.isNotEmpty()) return cached
        val loaded = SettingsRepository(context).loadGestureMacros()
        if (loaded.isNotEmpty()) AppStateRegistry.setGestureMacros(loaded)
        return AppStateRegistry.gestureMacros.value
    }

    private fun resolveGestureMacro(macros: List<GestureMacro>, query: String): GestureMacro? {
        val clean = query.trim()
        if (clean.isEmpty()) return null
        return macros.firstOrNull { it.id.equals(clean, ignoreCase = true) }
            ?: macros.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?: macros.firstOrNull { it.name.contains(clean, ignoreCase = true) }
    }

    private suspend fun handleListGestureMacros(args: JSONObject): ToolExecutionResult {
        val query = args.optString("query", "").trim()
        val all = ensureGestureMacrosLoaded()
        val matched = if (query.isBlank()) {
            all
        } else {
            all.filter {
                it.name.contains(query, ignoreCase = true) ||
                    it.description.contains(query, ignoreCase = true) ||
                    it.targetPackage.contains(query, ignoreCase = true)
            }
        }
        val arr = JSONArray()
        matched.forEach { arr.put(GestureMacroCodec.toMcpJson(it)) }
        val payload = JSONObject().apply {
            put("count", matched.size)
            put("macros", arr)
            if (matched.isEmpty()) {
                put("hint", "No saved gesture macros found. Record one in the Gesture Macro Studio on the Control Dashboard or save one using save_gesture_macro.")
            }
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    private suspend fun handlePlayGestureMacro(args: JSONObject): ToolExecutionResult {
        val macroRef = args.optString("macro", "").trim()
        if (macroRef.isEmpty()) {
            return ToolExecutionResult(false, "Missing required 'macro' parameter (macro name or ID).")
        }
        val macros = ensureGestureMacrosLoaded()
        val macro = resolveGestureMacro(macros, macroRef)
            ?: return ToolExecutionResult(
                false,
                "Gesture macro '$macroRef' not found. Available macros: ${macros.joinToString { it.name }.ifBlank { "(none saved)" }}"
            )
        val repeatOverride = if (args.has("repeat_count")) args.optInt("repeat_count", macro.repeatCount) else null
        val speedOverride = if (args.has("speed_multiplier")) args.optDouble("speed_multiplier", macro.speedMultiplier.toDouble()).toFloat() else null
        val launchTarget = args.optBoolean("launch_target_app", false)

        val result = GestureMacroPlayer.play(
            context = context,
            macro = macro,
            repeatOverride = repeatOverride,
            speedOverride = speedOverride,
            launchTargetApp = launchTarget
        )
        val payload = JSONObject().apply {
            put("success", result.success)
            put("macro_id", result.macroId)
            put("macro_name", result.macroName)
            put("executed_steps", result.executedSteps)
            put("total_steps", result.totalSteps)
            put("repeats_completed", result.repeatsCompleted)
            put("backend", result.backendUsed)
            put("duration_ms", result.durationMs)
            put("retry_count", result.retryCount)
            if (result.retryReason.isNotBlank()) put("retry_reason", result.retryReason)
            put("message", result.message)
        }
        return ToolExecutionResult(result.success, payload.toString(2))
    }

    private suspend fun handleSaveGestureMacro(args: JSONObject): ToolExecutionResult {
        val name = args.optString("name", "").trim().take(80)
        if (name.isEmpty()) {
            return ToolExecutionResult(false, "Missing required 'name' for gesture macro.")
        }
        val stepsArr = args.optJSONArray("steps")
            ?: return ToolExecutionResult(false, "Missing required 'steps' array.")
        val parsedSteps = buildList {
            for (i in 0 until stepsArr.length().coerceAtMost(GestureMacroCodec.MAX_STEPS)) {
                val obj = stepsArr.optJSONObject(i) ?: continue
                val type = GestureMacroStepType.fromId(obj.optString("type", "tap"))
                val strokesArr = obj.optJSONArray("strokes")
                val parsedStrokes = if (strokesArr != null) {
                    buildList {
                        for (sIdx in 0 until strokesArr.length().coerceAtMost(GestureMacroCodec.MAX_STROKES_PER_STEP)) {
                            val sObj = strokesArr.optJSONObject(sIdx) ?: continue
                            val ptsArr = sObj.optJSONArray("points") ?: continue
                            val sPts = buildList {
                                for (pIdx in 0 until ptsArr.length().coerceAtMost(GestureMacroCodec.MAX_POINTS_PER_STEP)) {
                                    val pObj = ptsArr.optJSONObject(pIdx)
                                    if (pObj != null && pObj.has("x") && pObj.has("y")) {
                                        add(
                                            com.example.data.NormalizedTouchPoint(
                                                x = pObj.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
                                                y = pObj.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f)
                                            )
                                        )
                                    } else {
                                        val pair = ptsArr.optJSONArray(pIdx)
                                        if (pair != null && pair.length() >= 2) {
                                            add(
                                                com.example.data.NormalizedTouchPoint(
                                                    x = pair.optDouble(0, 0.5).toFloat().coerceIn(0f, 1f),
                                                    y = pair.optDouble(1, 0.5).toFloat().coerceIn(0f, 1f)
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            if (sPts.isNotEmpty()) {
                                add(
                                    com.example.data.NormalizedGestureStroke(
                                        points = sPts,
                                        startTimeOffsetMs = sObj.optLong("start_time_ms", 0L).coerceIn(0L, 15_000L),
                                        durationMs = sObj.optLong("duration_ms", 280L).coerceIn(40L, 10_000L),
                                        pointerLabel = sObj.optString("pointer_label", "").trim().take(24)
                                    )
                                )
                            }
                        }
                    }
                } else {
                    emptyList()
                }
                val firstPt = parsedStrokes.firstOrNull()?.points?.firstOrNull()
                val lastPt = parsedStrokes.firstOrNull()?.points?.lastOrNull()
                val sxRaw = obj.optDouble("x", firstPt?.x?.toDouble() ?: Double.NaN)
                val syRaw = obj.optDouble("y", firstPt?.y?.toDouble() ?: Double.NaN)
                if (sxRaw.isNaN() || syRaw.isNaN()) continue
                val sx = sxRaw.toFloat().coerceIn(0f, 1f)
                val sy = syRaw.toFloat().coerceIn(0f, 1f)
                val ex = obj.optDouble("end_x", lastPt?.x?.toDouble() ?: sx.toDouble()).toFloat().coerceIn(0f, 1f)
                val ey = obj.optDouble("end_y", lastPt?.y?.toDouble() ?: sy.toDouble()).toFloat().coerceIn(0f, 1f)
                val resolvedType = if (parsedStrokes.size >= 2) GestureMacroStepType.MULTI_TOUCH else type
                val defaultDur = when (resolvedType) {
                    GestureMacroStepType.LONG_PRESS -> 650L
                    GestureMacroStepType.SWIPE -> 280L
                    GestureMacroStepType.MULTI_TOUCH -> parsedStrokes.maxOfOrNull { it.effectiveEndOffsetMs() } ?: 360L
                    else -> 85L
                }
                add(
                    GestureMacroStep(
                        index = size + 1,
                        type = resolvedType,
                        delayBeforeMs = obj.optLong("delay_before_ms", if (size == 0) 0L else 180L).coerceIn(0L, 30_000L),
                        durationMs = obj.optLong("duration_ms", defaultDur).coerceIn(40L, 10_000L),
                        startXNorm = sx,
                        startYNorm = sy,
                        endXNorm = ex,
                        endYNorm = ey,
                        strokes = parsedStrokes,
                        label = obj.optString("label", "").trim().take(60)
                    )
                )
            }
        }
        if (parsedSteps.isEmpty()) {
            return ToolExecutionResult(false, "No valid gesture steps provided. Provide normalized x/y or strokes with points between 0.0 and 1.0.")
        }
        val existing = ensureGestureMacrosLoaded().firstOrNull { it.name.equals(name, ignoreCase = true) }
        val now = System.currentTimeMillis()
        val macro = GestureMacro(
            id = existing?.id ?: GestureMacroCodec.sanitizeMacroId(null),
            name = name,
            description = args.optString("description", "").trim().take(300),
            targetPackage = args.optString("target_package", "").trim().take(120),
            steps = parsedSteps,
            repeatCount = args.optInt("repeat_count", 1).coerceIn(1, 10),
            speedMultiplier = args.optDouble("speed_multiplier", 1.0).toFloat().coerceIn(0.25f, 3.0f),
            syncedToCloud = false,
            createdAtMs = existing?.createdAtMs ?: now,
            updatedAtMs = now
        )
        val updated = AppStateRegistry.upsertGestureMacro(macro)
        SettingsRepository(context).saveGestureMacros(updated)
        return ToolExecutionResult(
            true,
            JSONObject().apply {
                put("saved", true)
                put("macro", GestureMacroCodec.toMcpJson(macro))
            }.toString(2)
        )
    }

    private suspend fun handleDeleteGestureMacro(args: JSONObject): ToolExecutionResult {
        val macroRef = args.optString("macro", "").trim()
        if (macroRef.isEmpty()) {
            return ToolExecutionResult(false, "Missing required 'macro' parameter (ID or name).")
        }
        val macros = ensureGestureMacrosLoaded()
        val matched = resolveGestureMacro(macros, macroRef)
            ?: return ToolExecutionResult(false, "Gesture macro '$macroRef' not found.")
        val updated = AppStateRegistry.removeGestureMacro(matched.id)
        SettingsRepository(context).saveGestureMacros(updated)
        return ToolExecutionResult(true, "Deleted gesture macro '${matched.name}' (${matched.id}).")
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
