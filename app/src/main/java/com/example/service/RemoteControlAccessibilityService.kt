package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.data.AppStateRegistry
import com.example.data.TokenOptimizationLevel
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

data class IndexedUiNode(
    val refId: String,
    val centerX: Int,
    val centerY: Int,
    val bounds: Rect,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checked: Boolean?,
    val focused: Boolean
)

data class ScreenSnapshot(
    val packageName: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val compactText: String,
    val nodeCount: Int,
    val rawCharEstimate: Int,
    val compactChars: Int
) {
    val estimatedTokensSaved: Int
        get() = ((rawCharEstimate - compactChars).coerceAtLeast(0)) / 4
}

/**
 * Real Android AccessibilityService powering screen reading, token-optimized hierarchy
 * extraction, touch gestures (tap/long-press/swipe), text input, global actions, and screenshots.
 */
class RemoteControlAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "RemoteControlA11y"

        @Volatile
        var instance: RemoteControlAccessibilityService? = null
            private set

        @Volatile
        var currentForegroundPackage: String = ""
            private set
    }

    private val lastIndexedNodes = ConcurrentHashMap<String, IndexedUiNode>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        AppStateRegistry.setAccessibilityConnected(true)
        Log.i(TAG, "RemoteControlAccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            currentForegroundPackage = pkg
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "RemoteControlAccessibilityService interrupted")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        AppStateRegistry.setAccessibilityConnected(false)
    }

    fun readScreenTree(level: TokenOptimizationLevel): ScreenSnapshot {
        val metrics = resources.displayMetrics
        val root = rootInActiveWindow
            ?: return ScreenSnapshot(
                packageName = currentForegroundPackage.ifBlank { "unknown" },
                screenWidth = metrics.widthPixels,
                screenHeight = metrics.heightPixels,
                compactText = "No active window hierarchy available. Unlock the screen or open an app.",
                nodeCount = 0,
                rawCharEstimate = 0,
                compactChars = 0
            )

        lastIndexedNodes.clear()
        val counter = AtomicInteger(0)
        val rawNodesVisited = AtomicInteger(0)
        val lines = mutableListOf<String>()
        val pkg = root.packageName?.toString() ?: currentForegroundPackage.ifBlank { "unknown" }

        lines.add("app=$pkg size=${metrics.widthPixels}x${metrics.heightPixels} mode=${level.name.lowercase()}")

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || !node.isVisibleToUser) return
            rawNodesVisited.incrementAndGet()

            val rect = Rect()
            node.getBoundsInScreen(rect)
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val viewId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()
            val shortClass = simplifyClassName(node.className?.toString().orEmpty())

            val isInteractive = node.isClickable || node.isEditable || node.isCheckable || node.isScrollable
            val hasContent = text.isNotEmpty() || desc.isNotEmpty()
            val shouldInclude = when (level) {
                TokenOptimizationLevel.AGGRESSIVE -> isInteractive || hasContent
                TokenOptimizationLevel.BALANCED -> isInteractive || hasContent || (viewId.isNotEmpty() && rect.width() > 0)
                TokenOptimizationLevel.DETAILED -> isInteractive || hasContent || viewId.isNotEmpty() || depth <= 4
            }

            if (shouldInclude && rect.width() > 0 && rect.height() > 0) {
                val idNum = counter.incrementAndGet()
                val refId = "@$idNum"
                val cx = rect.centerX()
                val cy = rect.centerY()
                val indexed = IndexedUiNode(
                    refId = refId,
                    centerX = cx,
                    centerY = cy,
                    bounds = rect,
                    text = text,
                    contentDesc = desc,
                    viewId = viewId,
                    className = shortClass,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    checked = if (node.isCheckable) node.isChecked else null,
                    focused = node.isFocused
                )
                lastIndexedNodes[refId] = indexed

                val flags = buildList {
                    if (node.isClickable) add("click")
                    if (node.isEditable) add("edit")
                    if (node.isScrollable) add("scroll")
                    if (node.isCheckable) add(if (node.isChecked) "checked" else "unchecked")
                    if (node.isFocused) add("focus")
                }.joinToString(",")

                val label = when {
                    text.isNotEmpty() && desc.isNotEmpty() && text != desc -> "\"$text\" ($desc)"
                    text.isNotEmpty() -> "\"$text\""
                    desc.isNotEmpty() -> "($desc)"
                    else -> ""
                }

                val indent = if (level == TokenOptimizationLevel.DETAILED) " ".repeat((depth.coerceAtMost(6))) else ""
                val entry = buildString {
                    append(indent)
                    append(refId).append(" ")
                    append(shortClass)
                    if (label.isNotEmpty()) append(" ").append(label)
                    append(" [").append(cx).append(",").append(cy).append("]")
                    if (flags.isNotEmpty()) append(" {").append(flags).append("}")
                    if (level == TokenOptimizationLevel.DETAILED && viewId.isNotEmpty()) {
                        append(" #").append(viewId)
                    }
                }
                lines.add(entry)
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    traverse(child, depth + 1)
                }
            }
        }

        traverse(root, 0)

        val compact = lines.joinToString("\n")
        // Standard raw Android XML UI dump averages ~240 chars per node
        val rawEstimate = (rawNodesVisited.get() * 240).coerceAtLeast(compact.length)
        return ScreenSnapshot(
            packageName = pkg,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            compactText = compact,
            nodeCount = counter.get(),
            rawCharEstimate = rawEstimate,
            compactChars = compact.length
        )
    }

    fun resolveNodeCenter(target: String): Pair<Int, Int>? {
        val trimmed = target.trim()
        lastIndexedNodes[trimmed]?.let { return it.centerX to it.centerY }
        val normalized = trimmed.lowercase()
        val match = lastIndexedNodes.values.firstOrNull {
            it.text.equals(trimmed, ignoreCase = true) ||
                it.contentDesc.equals(trimmed, ignoreCase = true) ||
                it.viewId.equals(trimmed, ignoreCase = true)
        } ?: lastIndexedNodes.values.firstOrNull {
            it.text.lowercase().contains(normalized) ||
                it.contentDesc.lowercase().contains(normalized)
        }
        return match?.let { it.centerX to it.centerY }
    }

    fun findNodes(
        textQuery: String = "",
        viewIdQuery: String = "",
        classQuery: String = "",
        exact: Boolean = false
    ): List<IndexedUiNode> {
        // Refresh indexed nodes using balanced level so results are always live
        readScreenTree(TokenOptimizationLevel.BALANCED)
        val tq = textQuery.trim().lowercase()
        val idq = viewIdQuery.trim().lowercase()
        val cq = classQuery.trim().lowercase()

        return lastIndexedNodes.values.filter { node ->
            val textOk = if (tq.isEmpty()) true else if (exact) {
                node.text.equals(textQuery.trim(), ignoreCase = true) ||
                    node.contentDesc.equals(textQuery.trim(), ignoreCase = true)
            } else {
                node.text.lowercase().contains(tq) || node.contentDesc.lowercase().contains(tq)
            }
            val idOk = if (idq.isEmpty()) true else if (exact) {
                node.viewId.equals(viewIdQuery.trim(), ignoreCase = true)
            } else {
                node.viewId.lowercase().contains(idq)
            }
            val clsOk = if (cq.isEmpty()) true else node.className.lowercase().contains(cq)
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
            kotlinx.coroutines.delay(pollIntervalMs.coerceIn(150L, 1000L))
        }
        return null
    }

    suspend fun performTap(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(40L, 3000L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun performDoubleTap(x: Float, y: Float): Boolean {
        val firstOk = performTap(x, y, 60L)
        if (!firstOk) return false
        kotlinx.coroutines.delay(90L)
        return performTap(x, y, 60L)
    }

    suspend fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 2500L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun performDragAndDrop(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        holdMs: Long = 450L,
        dragMs: Long = 550L
    ): Boolean {
        val total = (holdMs + dragMs).coerceIn(300L, 4000L)
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(startX + 1f, startY + 1f)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, total)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun performPinchZoom(
        centerX: Float,
        centerY: Float,
        zoomIn: Boolean,
        spanPx: Float = 260f,
        durationMs: Long = 420L
    ): Boolean {
        val startOffset = if (zoomIn) spanPx * 0.2f else spanPx
        val endOffset = if (zoomIn) spanPx else spanPx * 0.2f
        val path1 = Path().apply {
            moveTo(centerX - startOffset, centerY)
            lineTo(centerX - endOffset, centerY)
        }
        val path2 = Path().apply {
            moveTo(centerX + startOffset, centerY)
            lineTo(centerX + endOffset, centerY)
        }
        val dur = durationMs.coerceIn(150L, 2000L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0L, dur))
            .addStroke(GestureDescription.StrokeDescription(path2, 0L, dur))
            .build()
        return dispatchGestureAwait(gesture)
    }

    fun performTextInput(text: String, target: String?, clearFirst: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val editable = resolveEditableNode(root, target) ?: return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        editable.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val finalText = if (clearFirst) {
            text
        } else {
            val existing = editable.text?.toString().orEmpty()
            if (existing.isEmpty()) text else "$existing$text"
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        return editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun performClearText(target: String?): Boolean {
        val root = rootInActiveWindow ?: return false
        val editable = resolveEditableNode(root, target) ?: return false
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        return editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun performNodeKeyAction(actionName: String, target: String?): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = resolveEditableNode(root, target)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: root
        return when (actionName.lowercase()) {
            "enter", "submit", "search", "ime_enter" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                } else {
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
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

    private fun resolveEditableNode(root: AccessibilityNodeInfo, target: String?): AccessibilityNodeInfo? {
        var targetNode: AccessibilityNodeInfo? = null
        if (!target.isNullOrBlank()) {
            val indexed = lastIndexedNodes[target.trim()]
            targetNode = findMatchingNode(root) { node ->
                if (indexed != null) {
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    r == indexed.bounds
                } else {
                    val t = node.text?.toString().orEmpty()
                    val d = node.contentDescription?.toString().orEmpty()
                    val id = node.viewIdResourceName.orEmpty()
                    t.contains(target, ignoreCase = true) ||
                        d.contains(target, ignoreCase = true) ||
                        id.contains(target, ignoreCase = true)
                }
            }
        }
        return targetNode
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findMatchingNode(root) { it.isEditable && it.isVisibleToUser }
    }

    fun performScroll(direction: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findMatchingNode(root) { it.isScrollable && it.isVisibleToUser } ?: return false
        val action = when (direction.lowercase()) {
            "up", "backward", "prev", "left" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        }
        return scrollable.performAction(action)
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
                val scrolled = performScroll(direction)
                if (!scrolled) {
                    val m = resources.displayMetrics
                    val w = m.widthPixels.toFloat()
                    val h = m.heightPixels.toFloat()
                    if (direction.lowercase() in listOf("up", "backward")) {
                        performSwipe(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.75f, 340L)
                    } else {
                        performSwipe(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.30f, 340L)
                    }
                }
                kotlinx.coroutines.delay(400L)
            }
        }
        return null
    }

    fun triggerGlobalAction(action: Int): Boolean = performGlobalAction(action)

    suspend fun captureScreenshotBase64(quality: Int = 55): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("Screenshot capture requires Android 11+ (API 30)."))
        }
        return suspendCancellableCoroutine { cont ->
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
                                // Scale down to save LLM vision tokens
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
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        return suspendCancellableCoroutine { cont ->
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
                null
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }
    }

    private fun findMatchingNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(root)) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val match = findMatchingNode(child, predicate)
            if (match != null) return match
        }
        return null
    }

    private fun simplifyClassName(full: String): String {
        val simple = full.substringAfterLast(".")
        return when {
            simple.contains("Button", ignoreCase = true) -> "btn"
            simple.contains("EditText", ignoreCase = true) -> "input"
            simple.contains("TextView", ignoreCase = true) -> "txt"
            simple.contains("Image", ignoreCase = true) -> "img"
            simple.contains("Switch", ignoreCase = true) || simple.contains("CheckBox", ignoreCase = true) -> "toggle"
            simple.contains("RecyclerView", ignoreCase = true) || simple.contains("ScrollView", ignoreCase = true) -> "list"
            simple.isBlank() -> "view"
            else -> simple.lowercase().take(10)
        }
    }
}
