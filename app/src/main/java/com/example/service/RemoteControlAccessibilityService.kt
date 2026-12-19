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

data class NodeClickResult(
    val success: Boolean,
    val strategyUsed: String,
    val matchedNode: IndexedUiNode? = null,
    val x: Int? = null,
    val y: Int? = null,
    val scrollAttempts: Int = 0,
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val message: String
)

data class GestureDispatchResult(
    val success: Boolean,
    val gestureType: String,
    val startX: Int? = null,
    val startY: Int? = null,
    val endX: Int? = null,
    val endY: Int? = null,
    val durationMs: Long = 0L,
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val resolvedTarget: String? = null,
    val message: String
)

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
    @Volatile private var lastUiChangeAtMs: Long = 0L
    @Volatile private var lastScrollEventAtMs: Long = 0L
    @Volatile private var lastSnapshotAtMs: Long = 0L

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
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                lastScrollEventAtMs = now
                lastUiChangeAtMs = now
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                lastUiChangeAtMs = now
            }
        }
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

    /**
     * Briefly waits when active scrolling or rapid screen motion is occurring so that
     * coordinates stabilize before a tap or node lookup, capped tightly so continuously
     * animating screens (video players, tickers, live feeds) never block.
     */
    suspend fun waitForMotionToSettle(
        maxWaitMs: Long = 260L,
        quietWindowMs: Long = 65L
    ) {
        val start = System.currentTimeMillis()
        val recentScroll = (start - lastScrollEventAtMs) < 110L
        val recentShift = (start - lastUiChangeAtMs) < 60L
        if (!recentScroll && !recentShift) return

        val deadline = start + maxWaitMs.coerceIn(60L, 600L)
        while (System.currentTimeMillis() < deadline) {
            val now = System.currentTimeMillis()
            val scrollQuiet = (now - lastScrollEventAtMs) >= quietWindowMs
            val uiQuiet = (now - lastUiChangeAtMs) >= quietWindowMs
            if (scrollQuiet && uiQuiet) return
            delay(20L)
        }
    }

    /**
     * Event-driven UI settle wait: waits briefly for a UI transition event to land and go quiet,
     * returning as soon as the screen settles (~60-100ms) instead of sleeping a fixed 250-400ms.
     */
    suspend fun awaitUiSettle(
        minWaitMs: Long = 45L,
        maxWaitMs: Long = 220L,
        quietWindowMs: Long = 45L
    ) {
        val actionStart = System.currentTimeMillis()
        val deadline = actionStart + maxWaitMs.coerceIn(minWaitMs, 1500L)
        delay(minWaitMs.coerceAtLeast(15L))
        while (System.currentTimeMillis() < deadline) {
            val now = System.currentTimeMillis()
            val lastChange = maxOf(lastUiChangeAtMs, lastScrollEventAtMs)
            if (lastChange >= actionStart && (now - lastChange) >= quietWindowMs) {
                return
            }
            if (lastChange < actionStart && (now - actionStart) >= (minWaitMs + quietWindowMs)) {
                return
            }
            delay(20L)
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

        lastSnapshotAtMs = System.currentTimeMillis()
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
        val bounds = resolveNodeBounds(target) ?: return null
        return bounds.centerX() to bounds.centerY()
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
        pollIntervalMs: Long = 120L
    ): IndexedUiNode? {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(300L, 20_000L)
        while (System.currentTimeMillis() <= deadline) {
            val matches = findNodes(textQuery = textQuery, viewIdQuery = viewIdQuery)
            if (matches.isNotEmpty()) return matches.first()
            delay(pollIntervalMs.coerceIn(60L, 500L))
        }
        return null
    }

    // ==================== REMOTE TOUCH & GESTURE SIMULATION ====================

    suspend fun performTap(x: Float, y: Float, durationMs: Long = 55L): Boolean {
        return performTapInternal(x = x, y = y, durationMs = durationMs, emitVisual = true)
    }

    private suspend fun performTapInternal(
        x: Float,
        y: Float,
        durationMs: Long,
        emitVisual: Boolean
    ): Boolean {
        if (System.currentTimeMillis() - lastScrollEventAtMs < 60L) {
            waitForMotionToSettle(maxWaitMs = 110L, quietWindowMs = 35L)
        }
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
        if (System.currentTimeMillis() - lastScrollEventAtMs < 95L) {
            waitForMotionToSettle(maxWaitMs = 180L, quietWindowMs = 55L)
        }
        val cx = clampX(x)
        val cy = clampY(y)
        val label = "Double tap (${cx.toInt()},${cy.toInt()})"
        val visualId = emitLiveGestureVisual(
            type = GestureVisualType.DOUBLE_TAP,
            label = label,
            strokes = listOf(GestureStrokeSpec(listOf(GesturePoint(cx, cy)), 0L, 210L)),
            durationMs = 210L
        )
        val firstOk = performTapInternal(cx, cy, 50L, emitVisual = false)
        if (!firstOk) {
            AppStateRegistry.completeGestureVisualEvent(visualId, false)
            return false
        }
        delay(55L)
        val secondOk = performTapInternal(cx, cy, 50L, emitVisual = false)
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
            val rawClamped = spec.points.map { GesturePoint(clampX(it.x), clampY(it.y)) }
            val distinctPts = ArrayList<GesturePoint>(rawClamped.size)
            for (pt in rawClamped) {
                val prev = distinctPts.lastOrNull()
                if (prev == null ||
                    kotlin.math.abs(pt.x - prev.x) >= 0.5f ||
                    kotlin.math.abs(pt.y - prev.y) >= 0.5f
                ) {
                    distinctPts.add(pt)
                }
            }
            if (distinctPts.isEmpty()) {
                distinctPts.add(rawClamped.first())
            }

            val path = Path()
            val first = distinctPts.first()
            path.moveTo(first.x, first.y)
            for (i in 1 until distinctPts.size) {
                val pt = distinctPts[i]
                path.lineTo(pt.x, pt.y)
            }
            val startMs = spec.startTimeMs.coerceIn(0L, 15_000L)
            val durMs = spec.durationMs.coerceIn(40L, 10_000L)
            maxEndTime = maxOf(maxEndTime, startMs + durMs)
            clampedStrokes.add(GestureStrokeSpec(distinctPts, startMs, durMs))
            builder.addStroke(GestureDescription.StrokeDescription(path, startMs, durMs))
        }
        if (clampedStrokes.isEmpty() || maxEndTime <= 0L) return false

        val label = if (clampedStrokes.size >= 2) {
            "Multi-Point (${clampedStrokes.size} fingers, ${maxEndTime}ms)"
        } else {
            "Custom gesture (${clampedStrokes.first().points.size} pts, ${maxEndTime}ms)"
        }
        val visualId = emitLiveGestureVisual(
            type = GestureVisualType.MULTI_TOUCH,
            label = label,
            strokes = clampedStrokes,
            durationMs = maxEndTime
        )
        val ok = dispatchGestureSerialized(builder.build(), label, (maxEndTime + 2500L).coerceAtMost(20_000L))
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
            normalized in listOf("click", "tap", "long_click", "long_press", "scroll_forward", "scroll_backward")
        ) {
            val isLong = normalized == "long_click" || normalized == "long_press"
            val isScroll = normalized == "scroll_forward" || normalized == "scroll_backward"
            val visualType = when {
                isLong -> GestureVisualType.LONG_PRESS
                isScroll -> GestureVisualType.SCROLL
                else -> GestureVisualType.NODE_CLICK
            }
            val cx = bounds.centerX().toFloat()
            val cy = bounds.centerY().toFloat()
            val points = if (isScroll) {
                val dy = (bounds.height() * 0.25f).coerceAtLeast(36f)
                val sy = if (normalized == "scroll_forward") cy + dy else cy - dy
                val ey = if (normalized == "scroll_forward") cy - dy else cy + dy
                listOf(GesturePoint(cx, sy), GesturePoint(cx, ey))
            } else {
                listOf(GesturePoint(cx, cy))
            }
            val dur = when {
                isLong -> 500L
                isScroll -> 260L
                else -> 140L
            }
            emitLiveGestureVisual(
                type = visualType,
                label = "Node $normalized (${bounds.centerX()},${bounds.centerY()})",
                strokes = listOf(
                    GestureStrokeSpec(
                        points = points,
                        startTimeMs = 0L,
                        durationMs = dur
                    )
                ),
                durationMs = dur,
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

    fun resolveCoordinate(value: Float, maxDim: Int, normalized: Boolean): Float {
        return if (normalized) {
            value.coerceIn(0f, 1f) * maxDim.coerceAtLeast(1).toFloat()
        } else {
            value
        }
    }

    fun resolveNodeBounds(target: String): Rect? {
        val trimmed = target.trim()
        if (trimmed.isEmpty()) return null
        val (dw, dh) = getDisplayDimensions()

        // Preserve @refId identity from last snapshot if present, then re-track live bounds
        var indexed = findInCache(trimmed)
        if (indexed == null || (!trimmed.startsWith("@") && lastUiChangeAtMs > lastSnapshotAtMs)) {
            readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
            indexed = findInCache(trimmed)
        }
        if (indexed == null) return null

        val liveNode = resolveLiveNodeForIndexed(allRoots(), indexed)
        if (liveNode != null) {
            getFreshVisibleBounds(liveNode, dw, dh)?.let { return it }
        }
        return indexed.bounds.takeIf { it.width() > 0 && it.height() > 0 }?.let { raw ->
            clipRectToDisplay(raw, dw, dh) ?: Rect(raw)
        }
    }

    private fun clipRectToDisplay(raw: Rect, dw: Int, dh: Int): Rect? {
        if (raw.width() <= 0 || raw.height() <= 0) return null
        val clipped = Rect(raw)
        val screen = Rect(2, 2, (dw - 2).coerceAtLeast(3), (dh - 2).coerceAtLeast(3))
        return if (clipped.intersect(screen) && clipped.width() > 0 && clipped.height() > 0) {
            clipped
        } else {
            null
        }
    }

    private fun getFreshVisibleBounds(node: AccessibilityNodeInfo, dw: Int, dh: Int): Rect? {
        runCatching { node.refresh() }
        val raw = Rect()
        node.getBoundsInScreen(raw)
        return clipRectToDisplay(raw, dw, dh)
    }

    fun resolveNode(
        target: String? = null,
        text: String? = null,
        viewId: String? = null,
        contentDesc: String? = null,
        className: String? = null,
        occurrenceIndex: Int = 0,
        exact: Boolean = false,
        forceRefresh: Boolean = false
    ): IndexedUiNode? {
        val trimmedTarget = target?.trim().orEmpty()
        val tq = text?.trim().orEmpty()
        val idq = viewId?.trim().orEmpty()
        val dq = contentDesc?.trim().orEmpty()
        val cq = className?.trim().orEmpty()

        // Fast-path exact @refId cache hit when no secondary filters or forced refresh
        if (!forceRefresh && trimmedTarget.startsWith("@") &&
            tq.isEmpty() && idq.isEmpty() && dq.isEmpty() && cq.isEmpty()
        ) {
            lastIndexedNodes[trimmedTarget]?.let { return it }
        }

        if (forceRefresh || lastIndexedNodes.isEmpty() || !trimmedTarget.startsWith("@")) {
            readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        } else if (lastIndexedNodes[trimmedTarget] == null) {
            readScreenTree(TokenOptimizationLevel.BALANCED, includeAllWindows = true)
        }

        if (trimmedTarget.startsWith("@") && tq.isEmpty() && idq.isEmpty() && dq.isEmpty() && cq.isEmpty()) {
            return lastIndexedNodes[trimmedTarget]
        }

        val sortedNodes = lastIndexedNodes.values.sortedBy {
            it.refId.removePrefix("@").toIntOrNull() ?: Int.MAX_VALUE
        }
        val matches = sortedNodes.filter { node ->
            val targetOk = if (trimmedTarget.isEmpty()) {
                true
            } else if (trimmedTarget.startsWith("@")) {
                node.refId == trimmedTarget
            } else if (exact) {
                node.text.equals(trimmedTarget, ignoreCase = true) ||
                    node.contentDesc.equals(trimmedTarget, ignoreCase = true) ||
                    node.viewId.equals(trimmedTarget, ignoreCase = true)
            } else {
                node.text.contains(trimmedTarget, ignoreCase = true) ||
                    node.contentDesc.contains(trimmedTarget, ignoreCase = true) ||
                    node.hintText.contains(trimmedTarget, ignoreCase = true) ||
                    node.viewId.contains(trimmedTarget, ignoreCase = true)
            }

            val textOk = if (tq.isEmpty()) true else if (exact) {
                node.text.equals(tq, ignoreCase = true) || node.contentDesc.equals(tq, ignoreCase = true)
            } else {
                node.text.contains(tq, ignoreCase = true) ||
                    node.contentDesc.contains(tq, ignoreCase = true) ||
                    node.hintText.contains(tq, ignoreCase = true)
            }

            val idOk = if (idq.isEmpty()) true else if (exact) {
                node.viewId.equals(idq, ignoreCase = true)
            } else {
                node.viewId.contains(idq, ignoreCase = true)
            }

            val descOk = if (dq.isEmpty()) true else if (exact) {
                node.contentDesc.equals(dq, ignoreCase = true)
            } else {
                node.contentDesc.contains(dq, ignoreCase = true)
            }

            val clsOk = if (cq.isEmpty()) true else {
                node.className.contains(cq, ignoreCase = true) ||
                    node.fullClassName.contains(cq, ignoreCase = true)
            }

            targetOk && textOk && idOk && descOk && clsOk
        }

        if (matches.isEmpty()) return null
        val safeIdx = occurrenceIndex.coerceIn(0, matches.lastIndex)
        // Prefer exact match if occurrenceIndex == 0 and non-exact search matched both exact and partial
        if (!exact && occurrenceIndex == 0 && trimmedTarget.isNotEmpty() && !trimmedTarget.startsWith("@")) {
            matches.firstOrNull {
                it.text.equals(trimmedTarget, ignoreCase = true) ||
                    it.contentDesc.equals(trimmedTarget, ignoreCase = true) ||
                    it.viewId.equals(trimmedTarget, ignoreCase = true)
            }?.let { return it }
        }
        return matches[safeIdx]
    }

    private fun resolveLiveNodeForIndexed(
        roots: List<AccessibilityNodeInfo>,
        indexed: IndexedUiNode
    ): AccessibilityNodeInfo? {
        if (roots.isEmpty()) return null
        val targetText = indexed.text.trim()
        val targetDesc = indexed.contentDesc.trim()
        val targetLabel = targetText.ifEmpty { targetDesc }
        val targetViewId = indexed.viewId.trim()
        val hasIdentity = targetLabel.isNotEmpty() || targetViewId.isNotEmpty()
        val origCx = indexed.centerX
        val origCy = indexed.centerY

        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = Int.MIN_VALUE

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 85) return
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) {
                val nodeViewId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
                val nodeText = node.text?.toString()?.trim().orEmpty()
                val nodeDesc = node.contentDescription?.toString()?.trim().orEmpty()
                val nodeClass = node.className?.toString().orEmpty()

                val idMatch = targetViewId.isNotEmpty() && nodeViewId == targetViewId
                val exactTextMatch = targetText.isNotEmpty() && nodeText == targetText
                val exactDescMatch = targetDesc.isNotEmpty() && nodeDesc == targetDesc
                val exactLabelMatch = exactTextMatch || exactDescMatch ||
                    (targetLabel.isNotEmpty() && (nodeText.equals(targetLabel, ignoreCase = true) || nodeDesc.equals(targetLabel, ignoreCase = true)))
                val partialLabelMatch = !exactLabelMatch && targetLabel.length >= 3 && (
                    (nodeText.isNotEmpty() && (nodeText.contains(targetLabel, ignoreCase = true) || targetLabel.contains(nodeText, ignoreCase = true))) ||
                        (nodeDesc.isNotEmpty() && (nodeDesc.contains(targetLabel, ignoreCase = true) || targetLabel.contains(nodeDesc, ignoreCase = true)))
                    )
                val classMatch = indexed.fullClassName.isNotEmpty() && nodeClass == indexed.fullClassName
                val exactBoundsMatch = r == indexed.bounds

                val dx = kotlin.math.abs(r.centerX() - origCx)
                val dy = kotlin.math.abs(r.centerY() - origCy)
                val distPx = dx + dy

                var score = 0
                if (hasIdentity) {
                    // Reject nodes with zero identity match even if they scrolled into the old bounding box
                    if (idMatch || exactLabelMatch || partialLabelMatch) {
                        if (idMatch) score += 65
                        if (exactTextMatch || exactDescMatch) score += 85
                        else if (exactLabelMatch) score += 70
                        else if (partialLabelMatch) score += 35
                        if (classMatch) score += 20
                        if (exactBoundsMatch) score += 25
                        if (node.isClickable == indexed.clickable && indexed.clickable) score += 10
                        if (node.isVisibleToUser) score += 15
                        // Prefer the instance closest to the original position when duplicates exist
                        score -= (distPx / 35).coerceAtMost(40)
                    }
                } else {
                    // Unlabeled icon/container: match by exact bounds or same class + size + proximity
                    val sameSize = kotlin.math.abs(r.width() - indexed.bounds.width()) <= 16 &&
                        kotlin.math.abs(r.height() - indexed.bounds.height()) <= 16
                    if (exactBoundsMatch && (classMatch || indexed.fullClassName.isEmpty())) {
                        score = 120
                    } else if (classMatch && sameSize && distPx < 900) {
                        score = 75 - (distPx / 20).coerceAtMost(50)
                        if (node.isVisibleToUser) score += 15
                        if (node.isClickable == indexed.clickable && indexed.clickable) score += 10
                    } else if (exactBoundsMatch) {
                        score = 60
                    }
                }

                if (score > 0 && score > bestScore) {
                    bestScore = score
                    bestNode = node
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                visit(child, depth + 1)
            }
        }

        for (root in roots) {
            visit(root, 0)
        }
        return bestNode
    }

    /**
     * Re-tracks a live node's current visible on-screen center right before dispatching
     * a touch gesture so screen scrolling or animation never causes a miss.
     */
    private suspend fun retrackLiveNodeAndBounds(
        matchedNode: IndexedUiNode?,
        fallbackX: Int,
        fallbackY: Int,
        dw: Int,
        dh: Int,
        ensureOnScreen: Boolean = true
    ): Triple<AccessibilityNodeInfo?, Int, Int> {
        val roots = allRoots()
        val liveNode = when {
            matchedNode != null -> resolveLiveNodeForIndexed(roots, matchedNode)
            else -> resolveTargetNodeInRoots(roots, null, fallbackX, fallbackY)
        } ?: return Triple(null, fallbackX.coerceIn(2, (dw - 2).coerceAtLeast(2)), fallbackY.coerceIn(2, (dh - 2).coerceAtLeast(2)))

        var visible = getFreshVisibleBounds(liveNode, dw, dh)
        if (ensureOnScreen) {
            val raw = Rect()
            liveNode.getBoundsInScreen(raw)
            val needsReveal = visible == null ||
                raw.top < 0 || raw.bottom > dh || raw.left < 0 || raw.right > dw ||
                visible.width() < (raw.width() / 3).coerceAtLeast(8) ||
                visible.height() < (raw.height() / 3).coerceAtLeast(8)
            if (needsReveal) {
                val showed = runCatching {
                    liveNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                }.getOrDefault(false)
                if (showed) {
                    awaitUiSettle(minWaitMs = 55L, maxWaitMs = 200L, quietWindowMs = 50L)
                    visible = getFreshVisibleBounds(liveNode, dw, dh)
                }
            }
        }

        val cx = visible?.centerX() ?: fallbackX.coerceIn(2, (dw - 2).coerceAtLeast(2))
        val cy = visible?.centerY() ?: fallbackY.coerceIn(2, (dh - 2).coerceAtLeast(2))
        return Triple(liveNode, cx, cy)
    }

    /**
     * Unified Accessibility Node Click engine supporting:
     * - Matching by @nodeId, visible text, content_desc, view_id, widget class, occurrence index, or (x, y)
     * - Live motion-stabilization and real-time node re-tracking on scrolling/animating screens
     * - Optional auto-scroll until the target node enters the viewport
     * - Execution strategies:
     *   - "auto" (default): attempts motion-proof semantic AccessibilityNodeInfo.ACTION_CLICK / ACTION_LONG_CLICK first,
     *     then re-tracks fresh visible bounds and dispatches touch gesture with automatic cancel retry
     *   - "semantic": strictly invokes AccessibilityNodeInfo.performAction (no synthetic touch)
     *   - "gesture": re-tracks live visible coordinates and dispatches a real touch gesture via dispatchGesture
     */
    suspend fun clickAccessibilityNode(
        target: String? = null,
        text: String? = null,
        viewId: String? = null,
        contentDesc: String? = null,
        className: String? = null,
        occurrenceIndex: Int = 0,
        exact: Boolean = false,
        x: Int? = null,
        y: Int? = null,
        clickType: String = "click",
        strategy: String = "auto",
        durationMs: Long? = null,
        scrollIfNeeded: Boolean = false,
        scrollDirection: String = "down",
        maxScrolls: Int = 5
    ): NodeClickResult {
        val (dw, dh) = getDisplayDimensions()
        val hasSelector = !target.isNullOrBlank() || !text.isNullOrBlank() ||
            !viewId.isNullOrBlank() || !contentDesc.isNullOrBlank() || !className.isNullOrBlank()

        // Briefly let active scroll inertia or layout transitions calm down before locating/clicking
        waitForMotionToSettle(maxWaitMs = 240L, quietWindowMs = 60L)

        var matchedNode: IndexedUiNode? = null
        var scrollAttempts = 0

        if (hasSelector) {
            val isRefSelector = target?.trim()?.startsWith("@") == true &&
                text.isNullOrBlank() && viewId.isNullOrBlank() && contentDesc.isNullOrBlank() && className.isNullOrBlank()
            val screenMovedSinceSnapshot = lastUiChangeAtMs > lastSnapshotAtMs
            matchedNode = resolveNode(
                target = target,
                text = text,
                viewId = viewId,
                contentDesc = contentDesc,
                className = className,
                occurrenceIndex = occurrenceIndex,
                exact = exact,
                // Keep @refId identity from snapshot, but refresh tree for text/viewId queries if screen moved
                forceRefresh = !isRefSelector && screenMovedSinceSnapshot
            )
            if (matchedNode == null && scrollIfNeeded) {
                val limit = maxScrolls.coerceIn(1, 10)
                for (attempt in 1..limit) {
                    scrollAttempts = attempt
                    performScroll(scrollDirection)
                    awaitUiSettle(minWaitMs = 90L, maxWaitMs = 280L, quietWindowMs = 50L)
                    matchedNode = resolveNode(
                        target = target,
                        text = text,
                        viewId = viewId,
                        contentDesc = contentDesc,
                        className = className,
                        occurrenceIndex = occurrenceIndex,
                        exact = exact,
                        forceRefresh = true
                    )
                    if (matchedNode != null) break
                }
            }
            if (matchedNode == null) {
                val queryLabel = target ?: text ?: viewId ?: contentDesc ?: className ?: "node"
                return NodeClickResult(
                    success = false,
                    strategyUsed = "none",
                    scrollAttempts = scrollAttempts,
                    screenWidth = dw,
                    screenHeight = dh,
                    message = "No matching accessibility node found for '$queryLabel'" +
                        if (scrollAttempts > 0) " after $scrollAttempts scroll(s)." else ". Call read_screen or get_live_screen_state to inspect current @nodeIds."
                )
            }
        } else if (x == null || y == null) {
            return NodeClickResult(
                success = false,
                strategyUsed = "none",
                screenWidth = dw,
                screenHeight = dh,
                message = "Provide a node selector (target, text, view_id, content_desc) or numeric (x, y) coordinates."
            )
        }

        val initialX = matchedNode?.centerX ?: x ?: return NodeClickResult(
            success = false,
            strategyUsed = "none",
            screenWidth = dw,
            screenHeight = dh,
            message = "Unable to determine click coordinates."
        )
        val initialY = matchedNode?.centerY ?: y ?: return NodeClickResult(
            success = false,
            strategyUsed = "none",
            screenWidth = dw,
            screenHeight = dh,
            message = "Unable to determine click coordinates."
        )

        val normClick = clickType.trim().lowercase()
        val normStrategy = strategy.trim().lowercase()
        val isLongClick = normClick in setOf("long_click", "long_press", "long")
        val isDoubleTap = normClick in setOf("double_tap", "double_click", "double")
        val effectiveDuration = durationMs ?: if (isLongClick) 700L else 85L

        // Always re-track the live AccessibilityNodeInfo & fresh on-screen bounds right before clicking
        var (liveNode, liveX, liveY) = retrackLiveNodeAndBounds(
            matchedNode = matchedNode,
            fallbackX = initialX,
            fallbackY = initialY,
            dw = dw,
            dh = dh,
            ensureOnScreen = matchedNode != null
        )

        // Double tap has no native AccessibilityNodeInfo action; dispatch using live re-tracked coords with retry
        if (isDoubleTap) {
            var ok = performDoubleTap(liveX.toFloat(), liveY.toFloat())
            if (!ok) {
                waitForMotionToSettle(maxWaitMs = 180L, quietWindowMs = 55L)
                val refreshed = retrackLiveNodeAndBounds(matchedNode, liveX, liveY, dw, dh, ensureOnScreen = false)
                liveX = refreshed.second
                liveY = refreshed.third
                ok = performDoubleTap(liveX.toFloat(), liveY.toFloat())
            }
            return NodeClickResult(
                success = ok,
                strategyUsed = "gesture_double_tap",
                matchedNode = matchedNode,
                x = liveX,
                y = liveY,
                scrollAttempts = scrollAttempts,
                screenWidth = dw,
                screenHeight = dh,
                message = if (ok) "Double-tapped ${matchedNode?.refId ?: "($liveX,$liveY)"} at ($liveX, $liveY)."
                else "Double-tap gesture failed at ($liveX, $liveY)."
            )
        }

        // Pure gesture strategy uses live re-tracked coordinates and retries once on motion cancellation
        if (normStrategy == "gesture") {
            var ok = performTap(liveX.toFloat(), liveY.toFloat(), effectiveDuration)
            if (!ok) {
                waitForMotionToSettle(maxWaitMs = 180L, quietWindowMs = 55L)
                val refreshed = retrackLiveNodeAndBounds(matchedNode, liveX, liveY, dw, dh, ensureOnScreen = false)
                liveX = refreshed.second
                liveY = refreshed.third
                ok = performTap(liveX.toFloat(), liveY.toFloat(), effectiveDuration)
            }
            val used = if (isLongClick) "gesture_long_press" else "gesture_tap"
            return NodeClickResult(
                success = ok,
                strategyUsed = used,
                matchedNode = matchedNode,
                x = liveX,
                y = liveY,
                scrollAttempts = scrollAttempts,
                screenWidth = dw,
                screenHeight = dh,
                message = if (ok) {
                    "${if (isLongClick) "Long-pressed" else "Tapped"} ${matchedNode?.refId ?: "($liveX,$liveY)"} via touch gesture at ($liveX, $liveY)."
                } else {
                    "Touch gesture failed at ($liveX, $liveY)."
                }
            )
        }

        // Semantic click first (immune to screen scrolling, fling momentum, and animations!)
        var semanticOk = false
        if (liveNode != null) {
            val actionId = if (isLongClick) {
                AccessibilityNodeInfo.ACTION_LONG_CLICK
            } else {
                AccessibilityNodeInfo.ACTION_CLICK
            }
            val visualId = emitLiveGestureVisual(
                type = if (isLongClick) GestureVisualType.LONG_PRESS else GestureVisualType.NODE_CLICK,
                label = "Node ${if (isLongClick) "long_click" else "click"} ($liveX,$liveY)",
                strokes = listOf(
                    GestureStrokeSpec(
                        points = listOf(GesturePoint(liveX.toFloat(), liveY.toFloat())),
                        startTimeMs = 0L,
                        durationMs = if (isLongClick) 500L else 140L
                    )
                ),
                durationMs = if (isLongClick) 500L else 140L,
                holdDurationMs = if (isLongClick) 500L else 0L,
                targetRefId = matchedNode?.refId
            )
            semanticOk = performOnSelfOrAncestor(liveNode, actionId) { node ->
                if (isLongClick) {
                    node.isLongClickable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }
                } else {
                    node.isClickable || node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK }
                }
            }
            AppStateRegistry.completeGestureVisualEvent(visualId, semanticOk)
            recordGestureTelemetry("Node ${if (isLongClick) "long_click" else "click"}", semanticOk)

            if (semanticOk) {
                return NodeClickResult(
                    success = true,
                    strategyUsed = "semantic_node_action",
                    matchedNode = matchedNode,
                    x = liveX,
                    y = liveY,
                    scrollAttempts = scrollAttempts,
                    screenWidth = dw,
                    screenHeight = dh,
                    message = "Clicked accessibility node ${matchedNode?.refId ?: "($liveX,$liveY)"} via semantic ${if (isLongClick) "ACTION_LONG_CLICK" else "ACTION_CLICK"}."
                )
            }
        }

        if (normStrategy == "semantic") {
            return NodeClickResult(
                success = false,
                strategyUsed = "semantic_node_action",
                matchedNode = matchedNode,
                x = liveX,
                y = liveY,
                scrollAttempts = scrollAttempts,
                screenWidth = dw,
                screenHeight = dh,
                message = "Semantic ${if (isLongClick) "ACTION_LONG_CLICK" else "ACTION_CLICK"} was not supported or rejected by the target node (try strategy='auto' or 'gesture')."
            )
        }

        // Auto fallback: wait briefly if motion is active, re-track LIVE visible coordinates, and dispatch touch gesture
        waitForMotionToSettle(maxWaitMs = 180L, quietWindowMs = 55L)
        val preTapTrack = retrackLiveNodeAndBounds(matchedNode, liveX, liveY, dw, dh, ensureOnScreen = false)
        liveX = preTapTrack.second
        liveY = preTapTrack.third

        var tapOk = performTap(liveX.toFloat(), liveY.toFloat(), effectiveDuration)
        if (!tapOk) {
            // Re-track live coordinates once more in case screen shifted during cancelled gesture
            delay(75L)
            waitForMotionToSettle(maxWaitMs = 160L, quietWindowMs = 50L)
            val retryTrack = retrackLiveNodeAndBounds(matchedNode, liveX, liveY, dw, dh, ensureOnScreen = false)
            liveX = retryTrack.second
            liveY = retryTrack.third
            tapOk = performTap(liveX.toFloat(), liveY.toFloat(), effectiveDuration)
        }
        val fallbackStrategy = if (isLongClick) "gesture_long_press_fallback" else "gesture_tap_fallback"
        return NodeClickResult(
            success = tapOk,
            strategyUsed = fallbackStrategy,
            matchedNode = matchedNode,
            x = liveX,
            y = liveY,
            scrollAttempts = scrollAttempts,
            screenWidth = dw,
            screenHeight = dh,
            message = if (tapOk) {
                "Clicked ${matchedNode?.refId ?: "($liveX,$liveY)"} via live-tracked coordinate gesture fallback at ($liveX, $liveY)."
            } else {
                "Both semantic node action and live-tracked coordinate gesture fallback failed at ($liveX, $liveY)."
            }
        )
    }

    /**
     * Performs a directional swipe either across the full screen or constrained safely
     * inside a specific target element's bounding box (ideal for carousels, sliders,
     * dismissible cards, and nested horizontal/vertical containers).
     */
    suspend fun performElementSwipe(
        target: String? = null,
        direction: String = "up",
        distanceRatio: Float = 0.65f,
        durationMs: Long = 320L
    ): GestureDispatchResult {
        val (dw, dh) = getDisplayDimensions()
        val ratio = distanceRatio.coerceIn(0.15f, 0.92f)
        val dir = direction.trim().lowercase()

        val bounds: Rect = if (!target.isNullOrBlank()) {
            resolveNodeBounds(target) ?: return GestureDispatchResult(
                success = false,
                gestureType = "swipe",
                durationMs = durationMs,
                screenWidth = dw,
                screenHeight = dh,
                resolvedTarget = target,
                message = "Target element '$target' not found on screen for element-relative swipe."
            )
        } else {
            Rect(0, 0, dw, dh)
        }

        val cx = bounds.centerX().toFloat()
        val cy = bounds.centerY().toFloat()
        val halfSpanX = (bounds.width() * ratio * 0.5f).coerceAtLeast(24f)
        val halfSpanY = (bounds.height() * ratio * 0.5f).coerceAtLeast(24f)
        val minMarginX = if (target.isNullOrBlank()) dw * 0.08f else (bounds.width() * 0.08f).coerceAtMost(8f)
        val minMarginY = if (target.isNullOrBlank()) dh * 0.12f else (bounds.height() * 0.08f).coerceAtMost(8f)

        val leftX = (cx - halfSpanX).coerceAtLeast(bounds.left + minMarginX).coerceAtMost(cx)
        val rightX = (cx + halfSpanX).coerceAtMost(bounds.right - minMarginX).coerceAtLeast(cx)
        val topY = (cy - halfSpanY).coerceAtLeast(bounds.top + minMarginY).coerceAtMost(cy)
        val bottomY = (cy + halfSpanY).coerceAtMost(bounds.bottom - minMarginY).coerceAtLeast(cy)

        val (sx, sy, ex, ey) = when (dir) {
            "down" -> listOf(cx, topY, cx, bottomY)
            "left" -> listOf(rightX, cy, leftX, cy)
            "right" -> listOf(leftX, cy, rightX, cy)
            else -> listOf(cx, bottomY, cx, topY)
        }

        val ok = performSwipe(sx, sy, ex, ey, durationMs)
        return GestureDispatchResult(
            success = ok,
            gestureType = "swipe",
            startX = sx.toInt(),
            startY = sy.toInt(),
            endX = ex.toInt(),
            endY = ey.toInt(),
            durationMs = durationMs.coerceIn(80L, 2500L),
            screenWidth = dw,
            screenHeight = dh,
            resolvedTarget = target?.ifBlank { null },
            message = if (ok) {
                "Swiped $dir" + (if (!target.isNullOrBlank()) " on [$target]" else "") +
                    " (${sx.toInt()},${sy.toInt()}) -> (${ex.toInt()},${ey.toInt()}) in ${durationMs}ms."
            } else {
                "Swipe gesture $dir was cancelled or failed."
            }
        )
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
            // Prefer a smooth axis-locked touch swipe inside the container bounds so scrolling glides
            // with natural deceleration rather than jumping abruptly a full page.
            val cx = bounds.centerX().toFloat()
            val cy = bounds.centerY().toFloat()
            val padY = (bounds.height() * 0.20f).coerceAtLeast(48f)
            val padX = (bounds.width() * 0.18f).coerceAtLeast(48f)
            val swipeOk = when (dir) {
                "up", "backward" -> performSwipe(cx, bounds.top + padY, cx, bounds.bottom - padY, 290L)
                "left" -> performSwipe(bounds.right - padX, cy, bounds.left + padX, cy, 270L)
                "right" -> performSwipe(bounds.left + padX, cy, bounds.right - padX, cy, 270L)
                else -> performSwipe(cx, bounds.bottom - padY, cx, bounds.top + padY, 290L)
            }
            if (swipeOk) {
                true
            } else {
                node.performAction(action)
            }
        } else {
            // No explicit scrollable flagged (common in Chrome Custom Tabs / WebView): smooth viewport swipe
            when (dir) {
                "up", "backward" -> performSwipe(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.78f, 290L)
                "left" -> performSwipe(w * 0.84f, h * 0.5f, w * 0.16f, h * 0.5f, 270L)
                "right" -> performSwipe(w * 0.16f, h * 0.5f, w * 0.84f, h * 0.5f, 270L)
                else -> performSwipe(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.28f, 290L)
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
                awaitUiSettle(minWaitMs = 90L, maxWaitMs = 280L, quietWindowMs = 50L)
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

    private enum class GestureOutcome { COMPLETED, CANCELLED, FAILED }

    private suspend fun dispatchGestureSerialized(
        gesture: GestureDescription,
        label: String,
        timeoutMs: Long,
        maxRetriesOnCancel: Int = 2
    ): Boolean = gestureMutex.withLock {
        var attempt = 0
        var outcome = GestureOutcome.FAILED
        while (attempt <= maxRetriesOnCancel) {
            outcome = dispatchGestureAwaitOutcome(gesture, timeoutMs)
            if (outcome == GestureOutcome.COMPLETED) break
            if (outcome == GestureOutcome.CANCELLED && attempt < maxRetriesOnCancel) {
                Log.w(TAG, "Gesture '$label' cancelled during screen motion (attempt ${attempt + 1}) — retrying after settle")
                delay(70L)
                waitForMotionToSettle(maxWaitMs = 140L, quietWindowMs = 45L)
                attempt++
            } else {
                break
            }
        }
        val ok = outcome == GestureOutcome.COMPLETED
        recordGestureTelemetry(label, ok)
        ok
    }

    private suspend fun dispatchGestureAwaitInternal(
        gesture: GestureDescription,
        timeoutMs: Long
    ): Boolean = dispatchGestureAwaitOutcome(gesture, timeoutMs) == GestureOutcome.COMPLETED

    private suspend fun dispatchGestureAwaitOutcome(
        gesture: GestureDescription,
        timeoutMs: Long
    ): GestureOutcome {
        return withTimeoutOrNull(timeoutMs.coerceIn(1500L, 12_000L)) {
            suspendCancellableCoroutine { cont ->
                val dispatched = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(GestureOutcome.COMPLETED)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(GestureOutcome.CANCELLED)
                        }
                    },
                    mainHandler
                )
                if (!dispatched && cont.isActive) {
                    cont.resume(GestureOutcome.FAILED)
                }
            }
        } ?: GestureOutcome.FAILED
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
            hapticsEnabled = cfg.gestureHapticsEnabled,
            eventId = id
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
                resolveLiveNodeForIndexed(roots, indexed)?.let { return it }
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
