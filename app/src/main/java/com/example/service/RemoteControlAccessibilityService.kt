package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.data.AppStateRegistry
import com.example.data.TokenOptimizationLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Full-featured Android AccessibilityService powering remote touch automation,
 * multi-window screen node inspection, semantic node actions, multi-touch gesture
 * simulation, text input, system navigation, and screenshot capture for the MCP server.
 */
class RemoteControlAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "RemoteControlA11y"
        private const val MAX_CONCURRENT_STROKES = 10

        @Volatile
        var instance: RemoteControlAccessibilityService? = null
            private set

        @Volatile
        var currentForegroundPackage: String = ""
            private set
    }

    private val lastIndexedNodes = ConcurrentHashMap<String, IndexedUiNode>()
    private val gestureMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        val (w, h) = getDisplayDimensions()
        AppStateRegistry.setAccessibilityConnected(true)
        AppStateRegistry.updateAccessibilityTelemetry {
            it.copy(
                connected = true,
                screenWidth = w,
                screenHeight = h,
                interactiveWindowCount = safeWindows().size
            )
        }
        SystemGestureOverlayManager.attach(this)
        ServerPersistenceHelper.clearAccessibilityRecoveryNotification(applicationContext)
        Log.i(TAG, "RemoteControlAccessibilityService connected (${w}x${h})")

        // Secondary reboot & process-pin recovery: AccessibilityService is bound automatically by Android
        // after boot. Starting McpServerService pins the shared process in memory so OEM battery killers
        // don't terminate Accessibility or the MCP server.
        if (ServerPersistenceHelper.shouldKeepAlive(applicationContext) &&
            !AppStateRegistry.runtimeStats.value.isRunning
        ) {
            runCatching {
                Log.i(TAG, "Auto-starting Always-On MCP server from AccessibilityService bind")
                McpServerService.start(applicationContext)
            }.onFailure { err ->
                Log.w(TAG, "Accessibility auto-start of MCP server failed: ${err.localizedMessage}")
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        val now = System.currentTimeMillis()
        if (pkg.isNotBlank() && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            currentForegroundPackage = pkg
        } else if (pkg.isNotBlank() && currentForegroundPackage.isBlank()) {
            currentForegroundPackage = pkg
        }

        val windowTitle = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.text?.firstOrNull()?.toString().orEmpty()
        } else {
            ""
        }

        AppStateRegistry.updateAccessibilityTelemetry { prev ->
            prev.copy(
                connected = true,
                foregroundPackage = currentForegroundPackage.ifBlank { pkg.ifBlank { prev.foregroundPackage } },
                activeWindowTitle = windowTitle.ifBlank { prev.activeWindowTitle },
                lastEventAtMs = now
            )
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "RemoteControlAccessibilityService interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearServiceState()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        clearServiceState()
    }

    private fun clearServiceState() {
        if (instance === this) {
            instance = null
        }
        lastIndexedNodes.clear()
        AppStateRegistry.setAccessibilityConnected(false)
        SystemGestureOverlayManager.detach()
        if (ServerPersistenceHelper.isContinuousAccessibilityEnabled(applicationContext)) {
            Log.w(TAG, "Accessibility disconnected while Continuous Accessibility Guard is enabled — posting recovery alert")
            ServerPersistenceHelper.postAccessibilityRecoveryNotification(applicationContext)
        }
    }

    fun getDisplayDimensions(): Pair<Int, Int> {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val wm = getSystemService(WindowManager::class.java)
                val bounds = wm?.maximumWindowMetrics?.bounds
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    return@runCatching bounds.width() to bounds.height()
                }
            }
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }.getOrElse {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    private fun safeWindows() = runCatching { windows ?: emptyList() }.getOrDefault(emptyList())

    fun allRoots(): List<AccessibilityNodeInfo> {
        val list = mutableListOf<AccessibilityNodeInfo>()
        val seenIds = mutableSetOf<Int>()
        rootInActiveWindow?.let { root ->
            seenIds.add(root.windowId)
            list.add(root)
        }
        safeWindows().forEach { w ->
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return@forEach
            val wRoot = runCatching { w.root }.getOrNull() ?: return@forEach
            if (seenIds.add(wRoot.windowId)) {
                list.add(wRoot)
            }
        }
        return list
    }

    fun findInCachePublic(target: String): IndexedUiNode? = findInCache(target.trim())

    fun getLatestCachedNodes(): List<IndexedUiNode> =
        lastIndexedNodes.values.sortedBy { it.refId.removePrefix("@").toIntOrNull() ?: Int.MAX_VALUE }

    private fun clampX(x: Float): Float {
        val (w, _) = getDisplayDimensions()
        return x.coerceIn(1f, (w - 1).coerceAtLeast(1).toFloat())
    }

    private fun clampY(y: Float): Float {
        val (_, h) = getDisplayDimensions()
        return y.coerceIn(1f, (h - 1).coerceAtLeast(1).toFloat())
    }

    // ==================== SCREEN & NODE INSPECTION ====================

    fun readScreenTree(
        level: TokenOptimizationLevel,
        includeAllWindows: Boolean = false,
        maxNodes: Int = 480
    ): ScreenSnapshot {
        val (w, h) = getDisplayDimensions()
        val interactiveWindows = safeWindows()
        val snapshot = AccessibilityNodeInspector.extractScreenSnapshot(
            activeRoot = rootInActiveWindow,
            interactiveWindows = interactiveWindows,
            includeAllWindows = includeAllWindows,
            level = level,
            screenWidth = w,
            screenHeight = h,
            fallbackPackage = currentForegroundPackage,
            targetCache = lastIndexedNodes,
            maxNodes = maxNodes
        )

        AppStateRegistry.updateAccessibilityTelemetry {
            it.copy(
                connected = true,
                foregroundPackage = snapshot.packageName,
                screenWidth = w,
                screenHeight = h,
                interactiveWindowCount = interactiveWindows.size.coerceAtLeast(snapshot.windowCount),
                cachedNodeCount = snapshot.nodeCount
            )
        }
        AppStateRegistry.updateLatestScreenSnapshot(snapshot)
        return snapshot
    }

    fun listInteractiveWindows(): List<WindowSummary> {
        val summaries = AccessibilityNodeInspector.summarizeWindows(safeWindows())
        AppStateRegistry.updateAccessibilityTelemetry {
            it.copy(interactiveWindowCount = summaries.size)
        }
        return summaries
    }

    fun inspectNode(
        target: String = "",
        textQuery: String = "",
        viewIdQuery: String = "",
        x: Int? = null,
        y: Int? = null
    ): DetailedNodeInspection? {
        val trimmedTarget = target.trim()
        val indexed = if (trimmedTarget.isNotEmpty()) {
            lastIndexedNodes[trimmedTarget] ?: run {
                readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
                lastIndexedNodes[trimmedTarget]
            }
        } else {
            null
        }

        val roots = allRoots()
        if (roots.isEmpty()) return null

        val effectiveText = if (textQuery.isNotBlank()) textQuery else if (indexed == null && !trimmedTarget.startsWith("@")) trimmedTarget else ""
        return AccessibilityNodeInspector.inspectLiveNode(
            roots = roots,
            indexedTarget = indexed,
            textQuery = effectiveText,
            viewIdQuery = viewIdQuery,
            x = x,
            y = y
        )
    }

    fun resolveNodeCenter(target: String): Pair<Int, Int>? {
        val trimmed = target.trim()
        if (trimmed.isEmpty()) return null

        findInCache(trimmed)?.let { return it.centerX to it.centerY }

        // Lazily refresh screen tree when target wasn't found in cache
        readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        return findInCache(trimmed)?.let { it.centerX to it.centerY }
    }

    private fun findInCache(trimmed: String): IndexedUiNode? {
        lastIndexedNodes[trimmed]?.let { return it }
        val normalized = trimmed.lowercase()
        return lastIndexedNodes.values.firstOrNull {
            it.text.equals(trimmed, ignoreCase = true) ||
                it.contentDesc.equals(trimmed, ignoreCase = true) ||
                it.viewId.equals(trimmed, ignoreCase = true)
        } ?: lastIndexedNodes.values.firstOrNull {
            it.text.lowercase().contains(normalized) ||
                it.contentDesc.lowercase().contains(normalized) ||
                it.hintText.lowercase().contains(normalized)
        }
    }

    fun findNodes(
        textQuery: String = "",
        viewIdQuery: String = "",
        classQuery: String = "",
        exact: Boolean = false
    ): List<IndexedUiNode> {
        readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        val tq = textQuery.trim().lowercase()
        val idq = viewIdQuery.trim().lowercase()
        val cq = classQuery.trim().lowercase()

        return lastIndexedNodes.values.filter { node ->
            val textOk = if (tq.isEmpty()) true else if (exact) {
                node.text.equals(textQuery.trim(), ignoreCase = true) ||
                    node.contentDesc.equals(textQuery.trim(), ignoreCase = true)
            } else {
                node.text.lowercase().contains(tq) ||
                    node.contentDesc.lowercase().contains(tq) ||
                    node.hintText.lowercase().contains(tq)
            }
            val idOk = if (idq.isEmpty()) true else if (exact) {
                node.viewId.equals(viewIdQuery.trim(), ignoreCase = true)
            } else {
                node.viewId.lowercase().contains(idq)
            }
            val clsOk = if (cq.isEmpty()) true else {
                node.className.lowercase().contains(cq) || node.fullClassName.lowercase().contains(cq)
            }
            textOk && idOk && clsOk
        }.sortedBy { it.refId.removePrefix("@").toIntOrNull() ?: Int.MAX_VALUE }
    }

    suspend fun waitForElement(
        textQuery: String = "",
        viewIdQuery: String = "",
        timeoutMs: Long = 5000L,
        pollIntervalMs: Long = 350L
    ): IndexedUiNode? {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(500L, 20_000L)
        while (System.currentTimeMillis() <= deadline) {
            val matches = findNodes(textQuery = textQuery, viewIdQuery = viewIdQuery)
            if (matches.isNotEmpty()) return matches.first()
            delay(pollIntervalMs.coerceIn(150L, 1000L))
        }
        return null
    }

    // ==================== REMOTE TOUCH & GESTURE SIMULATION ====================

    suspend fun performTap(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        return performTapInternal(x = x, y = y, durationMs = durationMs, emitVisual = true)
    }

    private suspend fun performTapInternal(
        x: Float,
        y: Float,
        durationMs: Long,
        emitVisual: Boolean
    ): Boolean {
        val cx = clampX(x)
        val cy = clampY(y)
        val dur = durationMs.coerceIn(40L, 3000L)
        val path = Path().apply { moveTo(cx, cy) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val isLongPress = dur >= 400L
        val label = if (isLongPress) "Long press (${cx.toInt()},${cy.toInt()}) ${dur}ms" else "Tap (${cx.toInt()},${cy.toInt()})"
        val visualId = if (emitVisual) {
            emitLiveGestureVisual(
                type = if (isLongPress) GestureVisualType.LONG_PRESS else GestureVisualType.TAP,
                label = label,
                strokes = listOf(GestureStrokeSpec(listOf(GesturePoint(cx, cy)), 0L, dur)),
                durationMs = dur,
                holdDurationMs = if (isLongPress) dur else 0L
            )
        } else {
            null
        }
        val ok = dispatchGestureSerialized(gesture, label, dur + 2000L)
        visualId?.let { AppStateRegistry.completeGestureVisualEvent(it, ok) }
        return ok
    }

    suspend fun performDoubleTap(x: Float, y: Float): Boolean {
        val cx = clampX(x)
        val cy = clampY(y)
        val label = "Double tap (${cx.toInt()},${cy.toInt()})"
        val visualId = emitLiveGestureVisual(
            type = GestureVisualType.DOUBLE_TAP,
            label = label,
            strokes = listOf(GestureStrokeSpec(listOf(GesturePoint(cx, cy)), 0L, 220L)),
            durationMs = 220L
        )
        val firstOk = performTapInternal(cx, cy, 55L, emitVisual = false)
        if (!firstOk) {
            AppStateRegistry.completeGestureVisualEvent(visualId, false)
            return false
        }
        delay(85L)
        val secondOk = performTapInternal(cx, cy, 55L, emitVisual = false)
        AppStateRegistry.completeGestureVisualEvent(visualId, secondOk)
        return secondOk
    }

    suspend fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L
    ): Boolean {
        val sx = clampX(startX)
        val sy = clampY(startY)
        val ex = clampX(endX)
        val ey = clampY(endY)
        val dur = durationMs.coerceIn(80L, 2500L)
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val label = "Swipe (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})"
        val visualId = emitLiveGestureVisual(
            type = GestureVisualType.SWIPE,
            label = label,
            strokes = listOf(
                GestureStrokeSpec(
                    points = listOf(GesturePoint(sx, sy), GesturePoint(ex, ey)),
                    startTimeMs = 0L,
                    durationMs = dur
                )
            ),
            durationMs = dur
        )
        val ok = dispatchGestureSerialized(gesture, label, dur + 2000L)
        AppStateRegistry.completeGestureVisualEvent(visualId, ok)
        return ok
    }

    /**
     * Performs a real hold-then-drag touch gesture using API 26+ continued strokes so launchers,
     * draggable list rows, and sliders receive a genuine long-press hold before movement begins.
     */
    suspend fun performDragAndDrop(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        holdMs: Long = 450L,
        dragMs: Long = 550L
    ): Boolean = gestureMutex.withLock {
        val sx = clampX(startX)
        val sy = clampY(startY)
        val ex = clampX(endX)
        val ey = clampY(endY)
        val safeHold = holdMs.coerceIn(150L, 2000L)
        val safeDrag = dragMs.coerceIn(150L, 3000L)
        val label = "Drag (${sx.toInt()},${sy.toInt()})->(${ex.toInt()},${ey.toInt()})"
        val visualId = emitLiveGestureVisual(
            type = GestureVisualType.DRAG_DROP,
            label = label,
            strokes = listOf(
                GestureStrokeSpec(
                    points = listOf(GesturePoint(sx, sy), GesturePoint(ex, ey)),
                    startTimeMs = 0L,
                    durationMs = safeHold + safeDrag
                )
            ),
            durationMs = safeHold + safeDrag,
            holdDurationMs = safeHold
        )

        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val holdPath = Path().apply { moveTo(sx, sy) }
            val holdStroke = GestureDescription.StrokeDescription(holdPath, 0L, safeHold, true)
            val holdGesture = GestureDescription.Builder().addStroke(holdStroke).build()
            val held = dispatchGestureAwaitInternal(holdGesture, safeHold + 2000L)
            if (!held) {
                false
            } else {
                val dragPath = Path().apply {
                    moveTo(sx, sy)
                    lineTo(ex, ey)
                }
                val dragStroke = holdStroke.continueStroke(dragPath, 0L, safeDrag, false)
                val dragGesture = GestureDescription.Builder().addStroke(dragStroke).build()
                dispatchGestureAwaitInternal(dragGesture, safeDrag + 2000L)
            }
        } else {
            val path = Path().apply {
                moveTo(sx, sy)
                lineTo(ex, ey)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, safeHold + safeDrag)
            dispatchGestureAwaitInternal(GestureDescription.Builder().addStroke(stroke).build(), safeHold + safeDrag + 2000L)
        }
        AppStateRegistry.completeGestureVisualEvent(visualId, ok)
        recordGestureTelemetry(label, ok)
        ok
    }

    suspend fun performPinchZoom(
        centerX: Float,
        centerY: Float,
        zoomIn: Boolean,
        spanPx: Float = 260f,
        durationMs: Long = 420L
    ): Boolean {
        val cx = clampX(centerX)
        val cy = clampY(centerY)
        val startOffset = if (zoomIn) spanPx * 0.2f else spanPx
        val endOffset = if (zoomIn) spanPx else spanPx * 0.2f
        val p1Start = GesturePoint(clampX(cx - startOffset), cy)
        val p1End = GesturePoint(clampX(cx - endOffset), cy)
        val p2Start = GesturePoint(clampX(cx + startOffset), cy)
        val p2End = GesturePoint(clampX(cx + endOffset), cy)
        val path1 = Path().apply {
            moveTo(p1Start.x, p1Start.y)
            lineTo(p1End.x, p1End.y)
        }
        val path2 = Path().apply {
            moveTo(p2Start.x, p2Start.y)
            lineTo(p2End.x, p2End.y)
        }
        val dur = durationMs.coerceIn(150L, 2000L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0L, dur))
            .addStroke(GestureDescription.StrokeDescription(path2, 0L, dur))
            .build()
        val label = "Pinch ${if (zoomIn) "in" else "out"} (${cx.toInt()},${cy.toInt()})"
        val visualId = emitLiveGestureVisual(
            type = if (zoomIn) GestureVisualType.PINCH_IN else GestureVisualType.PINCH_OUT,
            label = label,
            strokes = listOf(
                GestureStrokeSpec(listOf(p1Start, p1End), 0L, dur),
                GestureStrokeSpec(listOf(p2Start, p2End), 0L, dur)
            ),
            durationMs = dur
        )
        val ok = dispatchGestureSerialized(gesture, label, dur + 2000L)
        AppStateRegistry.completeGestureVisualEvent(visualId, ok)
        return ok
    }

    /**
     * Simulates arbitrary single-finger polyline paths or synchronized multi-touch strokes
     * (e.g., curved swipes, pattern gestures, 2-finger/3-finger swipes, multi-point taps).
     */
    suspend fun performCustomGesture(strokes: List<GestureStrokeSpec>): Boolean {
        if (strokes.isEmpty()) return false
        val limited = strokes.take(MAX_CONCURRENT_STROKES)
        val builder = GestureDescription.Builder()
        var maxEndTime = 0L
        val clampedStrokes = mutableListOf<GestureStrokeSpec>()

        for (spec in limited) {
            if (spec.points.isEmpty()) continue
            val path = Path()
            val clampedPts = spec.points.map { GesturePoint(clampX(it.x), clampY(it.y)) }
            val first = clampedPts.first()
            path.moveTo(first.x, first.y)
            for (i in 1 until clampedPts.size) {
                val pt = clampedPts[i]
                path.lineTo(pt.x, pt.y)
            }
            val startMs = spec.startTimeMs.coerceIn(0L, 5000L)
            val durMs = spec.durationMs.coerceIn(40L, 5000L)
            maxEndTime = maxOf(maxEndTime, startMs + durMs)
            clampedStrokes.add(GestureStrokeSpec(clampedPts, startMs, durMs))
            builder.addStroke(GestureDescription.StrokeDescription(path, startMs, durMs))
        }
        if (maxEndTime == 0L) return false

        val label = "Custom gesture (${limited.size} stroke${if (limited.size == 1) "" else "s"}, ${maxEndTime}ms)"
        val visualId = emitLiveGestureVisual(
            type = GestureVisualType.MULTI_TOUCH,
            label = label,
            strokes = clampedStrokes,
            durationMs = maxEndTime
        )
        val ok = dispatchGestureSerialized(builder.build(), label, maxEndTime + 2500L)
        AppStateRegistry.completeGestureVisualEvent(visualId, ok)
        return ok
    }

    // ==================== SEMANTIC NODE ACTIONS & TEXT INPUT ====================

    fun performNodeAction(
        actionName: String,
        target: String? = null,
        x: Int? = null,
        y: Int? = null,
        progress: Float? = null
    ): Boolean {
        val roots = allRoots()
        if (roots.isEmpty()) return false
        val matched = resolveTargetNodeInRoots(roots, target, x, y) ?: return false

        val normalized = actionName.trim().lowercase()
        val bounds = Rect()
        matched.getBoundsInScreen(bounds)
        val visualId = if (bounds.width() > 0 && bounds.height() > 0 &&
            normalized in listOf("click", "tap", "long_click", "long_press")
        ) {
            val isLong = normalized == "long_click" || normalized == "long_press"
            emitLiveGestureVisual(
                type = if (isLong) GestureVisualType.LONG_PRESS else GestureVisualType.NODE_CLICK,
                label = "Node $normalized (${bounds.centerX()},${bounds.centerY()})",
                strokes = listOf(
                    GestureStrokeSpec(
                        points = listOf(GesturePoint(bounds.centerX().toFloat(), bounds.centerY().toFloat())),
                        startTimeMs = 0L,
                        durationMs = if (isLong) 500L else 140L
                    )
                ),
                durationMs = if (isLong) 500L else 140L,
                holdDurationMs = if (isLong) 500L else 0L,
                targetRefId = target?.takeIf { it.startsWith("@") }
            )
        } else {
            null
        }
        val ok = when (normalized) {
            "click", "tap" -> performOnSelfOrAncestor(matched, AccessibilityNodeInfo.ACTION_CLICK) {
                it.isClickable || it.actionList.any { a -> a.id == AccessibilityNodeInfo.ACTION_CLICK }
            }
            "long_click", "long_press" -> performOnSelfOrAncestor(matched, AccessibilityNodeInfo.ACTION_LONG_CLICK) {
                it.isLongClickable || it.actionList.any { a -> a.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }
            }
            "focus" -> matched.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            "clear_focus" -> matched.performAction(AccessibilityNodeInfo.ACTION_CLEAR_FOCUS)
            "scroll_forward" -> performOnSelfOrAncestor(matched, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { it.isScrollable }
            "scroll_backward" -> performOnSelfOrAncestor(matched, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { it.isScrollable }
            "expand" -> matched.performAction(AccessibilityNodeInfo.ACTION_EXPAND)
            "collapse" -> matched.performAction(AccessibilityNodeInfo.ACTION_COLLAPSE)
            "dismiss" -> matched.performAction(AccessibilityNodeInfo.ACTION_DISMISS)
            "show_on_screen" -> matched.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            "set_progress" -> {
                if (progress != null) {
                    val args = Bundle().apply {
                        putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, progress)
                    }
                    matched.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args)
                } else {
                    false
                }
            }
            else -> false
        }
        visualId?.let { AppStateRegistry.completeGestureVisualEvent(it, ok) }
        recordGestureTelemetry("Node action: $normalized", ok)
        return ok
    }

    private fun performOnSelfOrAncestor(
        node: AccessibilityNodeInfo,
        actionId: Int,
        capabilityCheck: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 8) {
            if (capabilityCheck(current) && current.performAction(actionId)) {
                return true
            }
            current = current.parent
            hops++
        }
        return node.performAction(actionId)
    }

    suspend fun performTextInput(
        text: String,
        target: String?,
        clearFirst: Boolean,
        submit: Boolean = false
    ): Boolean {
        var roots = allRoots()
        if (roots.isEmpty()) return false

        var candidate = resolveEditableNodeInRoots(roots, target)
        // Chrome New Tab Page search bar & collapsed Omnibox are TextViews until tapped!
        if (candidate != null && !isNodeActuallyEditable(candidate)) {
            val rect = Rect()
            candidate.getBoundsInScreen(rect)
            val clicked = candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK) ||
                candidate.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            if (!clicked && rect.width() > 0 && rect.height() > 0) {
                performTap(rect.centerX().toFloat(), rect.centerY().toFloat(), 70L)
            }
            delay(280L)
            roots = allRoots()
            candidate = findFocusedOrEditableNode(roots) ?: resolveEditableNodeInRoots(roots, target)
        } else if (candidate == null && !target.isNullOrBlank()) {
            // Try tapping the target text/label first in case it triggers an overlay input box
            resolveNodeCenter(target)?.let { (cx, cy) ->
                performTap(cx.toFloat(), cy.toFloat(), 70L)
                delay(280L)
                roots = allRoots()
                candidate = findFocusedOrEditableNode(roots)
            }
        }

        val editable = candidate ?: return false
        val rect = Rect()
        editable.getBoundsInScreen(rect)
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!editable.isFocused) {
            val clicked = editable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (!clicked && rect.width() > 0 && rect.height() > 0) {
                performTap(rect.centerX().toFloat(), rect.centerY().toFloat(), 60L)
            }
            delay(100L)
        }

        val finalText = if (clearFirst) {
            text
        } else {
            val existing = editable.text?.toString().orEmpty()
            if (existing.isEmpty()) text else "$existing$text"
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        var entered = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        // WebView / Chrome <input> / contenteditable fallback via temporary Clipboard + ACTION_PASTE
        if (!entered) {
            entered = pasteViaClipboardFallback(editable, finalText, clearFirst)
        }

        if (entered && submit) {
            delay(140L)
            performNodeKeyAction("enter", target)
        }
        return entered
    }

    private fun isNodeActuallyEditable(node: AccessibilityNodeInfo): Boolean {
        return node.isEditable ||
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT } ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
    }

    private suspend fun pasteViaClipboardFallback(
        node: AccessibilityNodeInfo,
        text: String,
        clearFirst: Boolean
    ): Boolean {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        val previousClip = withContext(Dispatchers.Main) {
            runCatching { cm.primaryClip }.getOrNull()
        }
        withContext(Dispatchers.Main) {
            cm.setPrimaryClip(ClipData.newPlainText("Remote MCP", text))
        }
        delay(40L)
        if (clearFirst) {
            val existingLen = node.text?.length ?: 0
            if (existingLen > 0) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, existingLen)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            }
        }
        val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        delay(80L)
        if (previousClip != null) {
            withContext(Dispatchers.Main) {
                runCatching { cm.setPrimaryClip(previousClip) }
            }
        }
        return pasted
    }

    fun performClearText(target: String?): Boolean {
        val roots = allRoots()
        if (roots.isEmpty()) return false
        val editable = resolveEditableNodeInRoots(roots, target) ?: return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        return editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun performNodeKeyAction(actionName: String, target: String?): Boolean {
        val roots = allRoots()
        if (roots.isEmpty()) return false
        val node = resolveEditableNodeInRoots(roots, target)
            ?: findFocusedOrEditableNode(roots)
            ?: roots.first()
        return when (actionName.lowercase()) {
            "enter", "submit", "search", "ime_enter" -> {
                var ok = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ok = node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
                if (!ok) {
                    ok = tapImeActionButtonIfVisible()
                }
                if (!ok) {
                    // Fallback: look for visible Search/Go/Submit action button in active browser/app window
                    val submitBtn = roots.firstNotNullOfOrNull { r ->
                        findMatchingNode(r) { n ->
                            if (!n.isVisibleToUser || (!n.isClickable && n.actionList.none { it.id == AccessibilityNodeInfo.ACTION_CLICK })) {
                                return@findMatchingNode false
                            }
                            val label = (n.text?.toString().orEmpty() + " " + n.contentDescription?.toString().orEmpty()).lowercase()
                            val vid = n.viewIdResourceName?.lowercase().orEmpty()
                            vid.contains("go_btn") || vid.contains("search_btn") || vid.contains("submit") ||
                                label.trim() in setOf("go", "search", "submit", "enter", "done")
                        }
                    }
                    if (submitBtn != null) {
                        val b = Rect()
                        submitBtn.getBoundsInScreen(b)
                        ok = submitBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK) ||
                            (b.width() > 0 && b.height() > 0 && performTap(b.centerX().toFloat(), b.centerY().toFloat(), 60L))
                    }
                }
                if (!ok) {
                    ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                ok
            }
            "paste" -> node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            "copy" -> node.performAction(AccessibilityNodeInfo.ACTION_COPY)
            "cut" -> node.performAction(AccessibilityNodeInfo.ACTION_CUT)
            "select_all" -> {
                val len = node.text?.length ?: 0
                val args = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
            }
            "dismiss_keyboard" -> performGlobalAction(GLOBAL_ACTION_BACK)
            else -> false
        }
    }

    private suspend fun tapImeActionButtonIfVisible(): Boolean {
        val imeRoot = safeWindows()
            .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            ?.let { runCatching { it.root }.getOrNull() }
            ?: return false

        val imeActionKeys = setOf("search", "go", "done", "enter", "send", "next", "return")
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectMatchingNodes(imeRoot, 0, candidates) { n ->
            if (!n.isVisibleToUser) return@collectMatchingNodes false
            val vid = n.viewIdResourceName?.lowercase().orEmpty()
            val t = n.text?.toString()?.trim()?.lowercase().orEmpty()
            val d = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            vid.contains("ime_action") || vid.contains("key_pos_ime") ||
                t in imeActionKeys || d in imeActionKeys ||
                d.startsWith("search") || d.startsWith("go ") || d == "enter" || d == "done"
        }
        val keyNode = candidates.lastOrNull() ?: return false
        val rect = Rect()
        keyNode.getBoundsInScreen(rect)
        if (keyNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        if (rect.width() > 0 && rect.height() > 0) {
            return performTap(rect.centerX().toFloat(), rect.centerY().toFloat(), 65L)
        }
        return false
    }

    suspend fun performScroll(direction: String): Boolean {
        val roots = allRoots()
        if (roots.isEmpty()) return false
        val dir = direction.lowercase().trim()
        val isBackward = dir in listOf("up", "backward", "prev", "left")
        val isHorizontal = dir == "left" || dir == "right"
        val action = if (isBackward) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD

        val (dw, dh) = getDisplayDimensions()
        val w = dw.toFloat()
        val h = dh.toFloat()
        val (defSx, defSy, defEx, defEy) = when (dir) {
            "up", "backward" -> listOf(w * 0.5f, h * 0.35f, w * 0.5f, h * 0.72f)
            "left" -> listOf(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f)
            "right" -> listOf(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f)
            else -> listOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.35f)
        }

        val scrollVisualId = emitLiveGestureVisual(
            type = GestureVisualType.SCROLL,
            label = "Scroll ${dir.replaceFirstChar { it.uppercase() }}",
            strokes = listOf(
                GestureStrokeSpec(
                    points = listOf(GesturePoint(defSx, defSy), GesturePoint(defEx, defEy)),
                    startTimeMs = 0L,
                    durationMs = 450L
                )
            ),
            durationMs = 450L
        )

        val scrollables = mutableListOf<AccessibilityNodeInfo>()
        for (root in roots) {
            collectMatchingNodes(root, 0, scrollables) { it.isScrollable && it.isVisibleToUser }
        }

        // Prefer WebView or largest-area scrollable matching orientation (avoids picking browser horizontal tab strip!)
        val bestScrollable = scrollables
            .mapNotNull { n ->
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.width() <= 0 || r.height() <= 0) return@mapNotNull null
                val area = r.width().toLong() * r.height().toLong()
                val cls = n.className?.toString().orEmpty()
                val isWeb = cls.contains("WebView", ignoreCase = true)
                val orientationMatch = if (isHorizontal) {
                    r.width() >= r.height() || cls.contains("Horizontal", ignoreCase = true)
                } else {
                    r.height() >= 200
                }
                val score = area + (if (isWeb) 5_000_000L else 0L) + (if (orientationMatch) 2_000_000L else 0L)
                Triple(n, r, score)
            }
            .maxByOrNull { it.third }

        val ok = if (bestScrollable != null) {
            val (node, bounds, _) = bestScrollable
            if (node.performAction(action)) {
                true
            } else {
                // Many Chrome WebViews reject ACTION_SCROLL_FORWARD; fall back to real touch swipe inside its bounds
                val cx = bounds.centerX().toFloat()
                val cy = bounds.centerY().toFloat()
                val padY = (bounds.height() * 0.22f).coerceAtLeast(40f)
                val padX = (bounds.width() * 0.22f).coerceAtLeast(40f)
                when (dir) {
                    "up", "backward" -> performSwipe(cx, bounds.top + padY, cx, bounds.bottom - padY, 340L)
                    "left" -> performSwipe(bounds.right - padX, cy, bounds.left + padX, cy, 320L)
                    "right" -> performSwipe(bounds.left + padX, cy, bounds.right - padX, cy, 320L)
                    else -> performSwipe(cx, bounds.bottom - padY, cx, bounds.top + padY, 340L)
                }
            }
        } else {
            // No explicit scrollable flagged (common in Chrome Custom Tabs / WebView): swipe the main viewport
            when (dir) {
                "up", "backward" -> performSwipe(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.78f, 340L)
                "left" -> performSwipe(w * 0.85f, h * 0.5f, w * 0.15f, h * 0.5f, 320L)
                "right" -> performSwipe(w * 0.15f, h * 0.5f, w * 0.85f, h * 0.5f, 320L)
                else -> performSwipe(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.30f, 340L)
            }
        }
        AppStateRegistry.completeGestureVisualEvent(scrollVisualId, ok)
        return ok
    }

    suspend fun performScrollToText(
        query: String,
        direction: String = "down",
        maxScrolls: Int = 6
    ): IndexedUiNode? {
        val limit = maxScrolls.coerceIn(1, 15)
        repeat(limit + 1) { attempt ->
            val found = findNodes(textQuery = query).firstOrNull()
            if (found != null) return found
            if (attempt < limit) {
                performScroll(direction)
                delay(420L)
            }
        }
        return null
    }

    fun triggerGlobalAction(action: Int): Boolean {
        val navType = when (action) {
            GLOBAL_ACTION_BACK -> GestureVisualType.BACK
            else -> GestureVisualType.NAVIGATION
        }
        val navLabel = when (action) {
            GLOBAL_ACTION_BACK -> "Back"
            GLOBAL_ACTION_HOME -> "Home"
            GLOBAL_ACTION_RECENTS -> "Recents"
            GLOBAL_ACTION_NOTIFICATIONS -> "Notifications"
            GLOBAL_ACTION_QUICK_SETTINGS -> "Quick Settings"
            GLOBAL_ACTION_POWER_DIALOG -> "Power Dialog"
            GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN -> "Split Screen"
            GLOBAL_ACTION_LOCK_SCREEN -> "Lock Screen"
            else -> "System Action"
        }
        val (w, h) = getDisplayDimensions()
        val visualId = emitLiveGestureVisual(
            type = navType,
            label = navLabel,
            strokes = listOf(
                GestureStrokeSpec(
                    points = listOf(GesturePoint(w * 0.5f, h * 0.12f)),
                    startTimeMs = 0L,
                    durationMs = 900L
                )
            ),
            durationMs = 900L
        )
        SystemGestureOverlayManager.postNavigationBadge(
            title = if (action == GLOBAL_ACTION_BACK) "← AI Pressed Back" else "AI $navLabel",
            type = navType
        )
        val ok = performGlobalAction(action)
        AppStateRegistry.completeGestureVisualEvent(visualId, ok)
        return ok
    }

    // ==================== SCREENSHOT CAPTURE ====================

    suspend fun captureScreenshotBase64(quality: Int = 55): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("Screenshot capture requires Android 11+ (API 30)."))
        }
        return withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine { cont ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                try {
                                    val hwBitmap = Bitmap.wrapHardwareBuffer(
                                        screenshot.hardwareBuffer,
                                        screenshot.colorSpace
                                    )
                                    screenshot.hardwareBuffer.close()
                                    if (hwBitmap == null) {
                                        if (cont.isActive) {
                                            cont.resume(Result.failure(IllegalStateException("Failed to decode screenshot buffer")))
                                        }
                                        return
                                    }
                                    val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    hwBitmap.recycle()
                                    val maxDim = 720
                                    val scale = minOf(
                                        maxDim.toFloat() / swBitmap.width,
                                        maxDim.toFloat() / swBitmap.height,
                                        1f
                                    )
                                    val scaled = if (scale < 1f) {
                                        Bitmap.createScaledBitmap(
                                            swBitmap,
                                            (swBitmap.width * scale).toInt().coerceAtLeast(1),
                                            (swBitmap.height * scale).toInt().coerceAtLeast(1),
                                            true
                                        ).also { swBitmap.recycle() }
                                    } else {
                                        swBitmap
                                    }
                                    val out = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(25, 90), out)
                                    scaled.recycle()
                                    val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                    if (cont.isActive) cont.resume(Result.success(b64))
                                } catch (e: Exception) {
                                    if (cont.isActive) cont.resume(Result.failure(e))
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) {
                                    cont.resume(Result.failure(IllegalStateException("Screenshot failed (code=$errorCode)")))
                                }
                            }
                        }
                    )
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(Result.failure(e))
                }
            }
        } ?: Result.failure(IllegalStateException("Screenshot timed out"))
    }

    // ==================== INTERNAL HELPERS ====================

    private suspend fun dispatchGestureSerialized(
        gesture: GestureDescription,
        label: String,
        timeoutMs: Long
    ): Boolean = gestureMutex.withLock {
        val ok = dispatchGestureAwaitInternal(gesture, timeoutMs)
        recordGestureTelemetry(label, ok)
        ok
    }

    private suspend fun dispatchGestureAwaitInternal(
        gesture: GestureDescription,
        timeoutMs: Long
    ): Boolean {
        return withTimeoutOrNull(timeoutMs.coerceIn(1500L, 12_000L)) {
            suspendCancellableCoroutine { cont ->
                val dispatched = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    mainHandler
                )
                if (!dispatched && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    private fun emitLiveGestureVisual(
        type: GestureVisualType,
        label: String,
        strokes: List<GestureStrokeSpec>,
        durationMs: Long,
        holdDurationMs: Long = 0L,
        targetRefId: String? = null
    ): String {
        val (w, h) = getDisplayDimensions()
        val id = UUID.randomUUID().toString()
        val cfg = AppStateRegistry.config.value
        GestureFeedbackEngine.playGestureFeedback(
            context = this,
            type = type,
            audioEnabled = cfg.gestureAudioEnabled,
            hapticsEnabled = cfg.gestureHapticsEnabled
        )
        val visualEvent = GestureVisualEvent(
            id = id,
            type = type,
            label = label,
            strokes = strokes,
            screenWidth = w,
            screenHeight = h,
            startedAtMs = System.currentTimeMillis(),
            durationMs = durationMs.coerceAtLeast(80L),
            holdDurationMs = holdDurationMs,
            status = GestureVisualStatus.ACTIVE,
            isLiveInjection = true,
            targetRefId = targetRefId
        )
        AppStateRegistry.emitGestureVisualEvent(visualEvent)
        SystemGestureOverlayManager.postGesture(visualEvent)
        return id
    }

    private fun recordGestureTelemetry(label: String, success: Boolean) {
        AppStateRegistry.updateAccessibilityTelemetry { prev ->
            prev.copy(
                gesturesDispatched = prev.gesturesDispatched + 1,
                gesturesFailed = prev.gesturesFailed + if (success) 0 else 1,
                lastGestureLabel = if (success) label else "$label (failed)",
                lastGestureAtMs = System.currentTimeMillis()
            )
        }
    }

    private fun resolveTargetNodeInRoots(
        roots: List<AccessibilityNodeInfo>,
        target: String?,
        x: Int?,
        y: Int?
    ): AccessibilityNodeInfo? {
        val trimmed = target?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            val indexed = findInCache(trimmed)
            if (indexed != null) {
                for (root in roots) {
                    findMatchingNode(root) { node ->
                        val r = Rect()
                        node.getBoundsInScreen(r)
                        r == indexed.bounds
                    }?.let { return it }
                }
                // Fallback if view scrolled slightly since snapshot: match by viewId + text/desc
                for (root in roots) {
                    findMatchingNode(root) { node ->
                        if (!node.isVisibleToUser) return@findMatchingNode false
                        val idMatch = indexed.viewId.isNotEmpty() &&
                            node.viewIdResourceName?.substringAfterLast("/") == indexed.viewId
                        val label = indexed.text.ifBlank { indexed.contentDesc }
                        val t = node.text?.toString().orEmpty()
                        val d = node.contentDescription?.toString().orEmpty()
                        val textMatch = label.isNotEmpty() && (t == label || d == label)
                        (idMatch && (label.isEmpty() || textMatch)) || (label.isNotEmpty() && textMatch && node.className?.toString() == indexed.fullClassName)
                    }?.let { return it }
                }
            } else {
                for (root in roots) {
                    findMatchingNode(root) { node ->
                        if (!node.isVisibleToUser) return@findMatchingNode false
                        val t = node.text?.toString().orEmpty()
                        val d = node.contentDescription?.toString().orEmpty()
                        val id = node.viewIdResourceName.orEmpty()
                        val h = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString().orEmpty() else ""
                        t.contains(trimmed, ignoreCase = true) ||
                            d.contains(trimmed, ignoreCase = true) ||
                            h.contains(trimmed, ignoreCase = true) ||
                            id.contains(trimmed, ignoreCase = true)
                    }?.let { return it }
                }
            }
        }
        if (x != null && y != null) {
            var best: AccessibilityNodeInfo? = null
            var bestArea = Long.MAX_VALUE
            fun hitTest(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 85 || !node.isVisibleToUser) return
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && r.contains(x, y)) {
                    val area = r.width().toLong() * r.height().toLong()
                    if (area <= bestArea) {
                        bestArea = area
                        best = node
                    }
                }
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    hitTest(child, depth + 1)
                }
            }
            roots.forEach { hitTest(it, 0) }
            if (best != null) return best
        }
        return findFocusedOrEditableNode(roots)
    }

    private fun resolveEditableNodeInRoots(
        roots: List<AccessibilityNodeInfo>,
        target: String?
    ): AccessibilityNodeInfo? {
        if (!target.isNullOrBlank()) {
            resolveTargetNodeInRoots(roots, target, null, null)?.let { return it }
        }
        return findFocusedOrEditableNode(roots)
    }

    private fun findFocusedOrEditableNode(roots: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        for (root in roots) {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { return it }
        }
        for (root in roots) {
            findMatchingNode(root) { isNodeActuallyEditable(it) && it.isVisibleToUser }?.let { return it }
        }
        return null
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo,
        depth: Int = 0,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (depth > 85) return null
        if (predicate(root)) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val match = findMatchingNode(child, depth + 1, predicate)
            if (match != null) return match
        }
        return null
    }

    private fun collectMatchingNodes(
        root: AccessibilityNodeInfo,
        depth: Int,
        out: MutableList<AccessibilityNodeInfo>,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ) {
        if (depth > 85) return
        if (predicate(root)) out.add(root)
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            collectMatchingNodes(child, depth + 1, out, predicate)
        }
    }
}
