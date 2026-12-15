package com.example.service

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.data.TokenOptimizationLevel
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Stateless helper handling Android AccessibilityWindowInfo and AccessibilityNodeInfo
 * tree traversal, token-optimized formatting, hit-testing, and deep node inspection.
 */
internal object AccessibilityNodeInspector {

    private const val MAX_TRAVERSAL_DEPTH = 85
    private const val DEFAULT_MAX_INDEXED_NODES = 480

    fun extractScreenSnapshot(
        activeRoot: AccessibilityNodeInfo?,
        interactiveWindows: List<AccessibilityWindowInfo>,
        includeAllWindows: Boolean,
        level: TokenOptimizationLevel,
        screenWidth: Int,
        screenHeight: Int,
        fallbackPackage: String,
        targetCache: ConcurrentHashMap<String, IndexedUiNode>,
        maxNodes: Int = DEFAULT_MAX_INDEXED_NODES
    ): ScreenSnapshot {
        val rootsWithMeta = collectInspectionRoots(activeRoot, interactiveWindows, includeAllWindows)
        if (rootsWithMeta.isEmpty()) {
            return ScreenSnapshot(
                packageName = fallbackPackage.ifBlank { "unknown" },
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                compactText = "No active window hierarchy available. Unlock the screen or open an app.",
                nodeCount = 0,
                rawCharEstimate = 0,
                compactChars = 0,
                windowCount = 0,
                nodes = emptyList()
            )
        }

        targetCache.clear()
        val counter = AtomicInteger(0)
        val rawNodesVisited = AtomicInteger(0)
        val lines = mutableListOf<String>()
        val collectedNodes = mutableListOf<IndexedUiNode>()

        val primaryPkg = activeRoot?.packageName?.toString()
            ?: rootsWithMeta.first().root.packageName?.toString()
            ?: fallbackPackage.ifBlank { "unknown" }

        lines.add(
            "app=$primaryPkg size=${screenWidth}x${screenHeight} windows=${rootsWithMeta.size} mode=${level.name.lowercase()}"
        )

        rootsWithMeta.forEachIndexed { winIndex, entry ->
            if (includeAllWindows && rootsWithMeta.size > 1) {
                lines.add("--- window#${winIndex + 1} [${entry.typeLabel}] ${entry.title.ifBlank { entry.packageName }} ---")
            }
            traverseNode(
                node = entry.root,
                depth = 0,
                parentRefId = null,
                windowId = entry.windowId,
                level = level,
                maxNodes = maxNodes.coerceIn(100, 800),
                counter = counter,
                rawNodesVisited = rawNodesVisited,
                lines = lines,
                collectedNodes = collectedNodes,
                targetCache = targetCache
            )
        }

        val compact = lines.joinToString("\n")
        val rawEstimate = (rawNodesVisited.get() * 240).coerceAtLeast(compact.length)
        return ScreenSnapshot(
            packageName = primaryPkg,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            compactText = compact,
            nodeCount = counter.get(),
            rawCharEstimate = rawEstimate,
            compactChars = compact.length,
            windowCount = rootsWithMeta.size,
            nodes = collectedNodes
        )
    }

    fun summarizeWindows(windows: List<AccessibilityWindowInfo>): List<WindowSummary> {
        return windows.mapNotNull { w ->
            val rect = Rect()
            w.getBoundsInScreen(rect)
            val pkg = runCatching { w.root?.packageName?.toString().orEmpty() }.getOrDefault("")
            val title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                w.title?.toString().orEmpty()
            } else {
                ""
            }
            WindowSummary(
                windowId = w.id,
                title = title,
                packageName = pkg,
                typeLabel = windowTypeLabel(w.type),
                bounds = rect,
                isActive = w.isActive,
                isFocused = w.isFocused
            )
        }
    }

    fun inspectLiveNode(
        roots: List<AccessibilityNodeInfo>,
        indexedTarget: IndexedUiNode?,
        textQuery: String,
        viewIdQuery: String,
        x: Int?,
        y: Int?
    ): DetailedNodeInspection? {
        var matched: AccessibilityNodeInfo? = null
        var matchedDepth = 0

        if (indexedTarget != null) {
            for (root in roots) {
                findWithDepth(root, 0) { node ->
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    r == indexedTarget.bounds &&
                        (indexedTarget.viewId.isEmpty() ||
                            node.viewIdResourceName?.substringAfterLast("/") == indexedTarget.viewId)
                }?.let { (n, d) ->
                    matched = n
                    matchedDepth = d
                }
                if (matched != null) break
            }
        }

        if (matched == null && x != null && y != null) {
            var smallestArea = Long.MAX_VALUE
            for (root in roots) {
                walkAll(root, 0) { node, depth ->
                    if (!node.isVisibleToUser) return@walkAll
                    val r = Rect()
                    node.getBoundsInScreen(r)
                    if (r.width() > 0 && r.height() > 0 && r.contains(x, y)) {
                        val area = r.width().toLong() * r.height().toLong()
                        if (area <= smallestArea) {
                            smallestArea = area
                            matched = node
                            matchedDepth = depth
                        }
                    }
                }
            }
        }

        if (matched == null && (textQuery.isNotBlank() || viewIdQuery.isNotBlank())) {
            val tq = textQuery.trim()
            val idq = viewIdQuery.trim()
            for (root in roots) {
                findWithDepth(root, 0) { node ->
                    if (!node.isVisibleToUser) return@findWithDepth false
                    val t = node.text?.toString().orEmpty()
                    val desc = node.contentDescription?.toString().orEmpty()
                    val id = node.viewIdResourceName.orEmpty()
                    val textOk = tq.isEmpty() || t.contains(tq, ignoreCase = true) || desc.contains(tq, ignoreCase = true)
                    val idOk = idq.isEmpty() || id.contains(idq, ignoreCase = true)
                    textOk && idOk
                }?.let { (n, d) ->
                    matched = n
                    matchedDepth = d
                }
                if (matched != null) break
            }
        }

        val live = matched ?: return null
        val rect = Rect()
        live.getBoundsInScreen(rect)
        val fullViewId = live.viewIdResourceName.orEmpty()
        val shortViewId = fullViewId.substringAfterLast("/")
        val fullCls = live.className?.toString().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) live.hintText?.toString().orEmpty() else ""
        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) live.stateDescription?.toString().orEmpty() else ""
        val paneTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) live.paneTitle?.toString().orEmpty() else ""
        val actions = extractActionLabels(live)

        val indexed = IndexedUiNode(
            refId = indexedTarget?.refId ?: "@live",
            centerX = rect.centerX(),
            centerY = rect.centerY(),
            bounds = rect,
            text = live.text?.toString()?.trim().orEmpty(),
            contentDesc = live.contentDescription?.toString()?.trim().orEmpty(),
            viewId = shortViewId,
            className = simplifyClassName(fullCls),
            fullClassName = fullCls,
            packageName = live.packageName?.toString().orEmpty(),
            clickable = live.isClickable,
            longClickable = live.isLongClickable,
            editable = live.isEditable,
            scrollable = live.isScrollable,
            checked = if (live.isCheckable) live.isChecked else null,
            focused = live.isFocused,
            enabled = live.isEnabled,
            selected = live.isSelected,
            hintText = hint,
            stateDescription = stateDesc,
            windowId = live.windowId,
            depth = matchedDepth,
            supportedActions = actions
        )

        val parentSummary = live.parent?.let { p ->
            val pCls = simplifyClassName(p.className?.toString().orEmpty())
            val pId = p.viewIdResourceName?.substringAfterLast("/").orEmpty()
            val pText = p.text?.toString()?.trim().orEmpty()
            buildString {
                append(pCls)
                if (pId.isNotEmpty()) append("#$pId")
                if (pText.isNotEmpty()) append(" \"$pText\"")
            }
        }

        val children = mutableListOf<String>()
        val childCount = live.childCount
        for (i in 0 until minOf(childCount, 12)) {
            val child = live.getChild(i) ?: continue
            val cRect = Rect()
            child.getBoundsInScreen(cRect)
            val cCls = simplifyClassName(child.className?.toString().orEmpty())
            val cLabel = child.text?.toString()?.trim().orEmpty()
                .ifEmpty { child.contentDescription?.toString()?.trim().orEmpty() }
            children.add(
                buildString {
                    append(cCls)
                    if (cLabel.isNotEmpty()) append(" \"${cLabel.take(40)}\"")
                    append(" [${cRect.centerX()},${cRect.centerY()}]")
                }
            )
        }

        return DetailedNodeInspection(
            node = indexed,
            fullViewId = fullViewId,
            paneTitle = paneTitle,
            errorText = live.error?.toString().orEmpty(),
            isPassword = live.isPassword,
            childCount = childCount,
            parentSummary = parentSummary,
            childrenSummaries = children
        )
    }

    fun formatInspectionJson(inspection: DetailedNodeInspection): String {
        val n = inspection.node
        return JSONObject().apply {
            put("ref", n.refId)
            put("class", n.className)
            put("full_class", n.fullClassName)
            put("package", n.packageName)
            if (n.text.isNotEmpty()) put("text", n.text)
            if (n.contentDesc.isNotEmpty()) put("content_description", n.contentDesc)
            if (n.hintText.isNotEmpty()) put("hint_text", n.hintText)
            if (n.stateDescription.isNotEmpty()) put("state_description", n.stateDescription)
            if (inspection.fullViewId.isNotEmpty()) put("view_id", inspection.fullViewId)
            if (inspection.paneTitle.isNotEmpty()) put("pane_title", inspection.paneTitle)
            if (inspection.errorText.isNotEmpty()) put("error", inspection.errorText)
            put("bounds", JSONObject().apply {
                put("left", n.bounds.left)
                put("top", n.bounds.top)
                put("right", n.bounds.right)
                put("bottom", n.bounds.bottom)
                put("center_x", n.centerX)
                put("center_y", n.centerY)
                put("width", n.bounds.width())
                put("height", n.bounds.height())
            })
            put("flags", JSONObject().apply {
                put("clickable", n.clickable)
                put("long_clickable", n.longClickable)
                put("editable", n.editable)
                put("scrollable", n.scrollable)
                put("focused", n.focused)
                put("enabled", n.enabled)
                put("selected", n.selected)
                put("password", inspection.isPassword)
                if (n.checked != null) put("checked", n.checked)
            })
            put("actions", JSONArray(n.supportedActions))
            put("depth", n.depth)
            put("window_id", n.windowId)
            put("child_count", inspection.childCount)
            if (!inspection.parentSummary.isNullOrBlank()) put("parent", inspection.parentSummary)
            if (inspection.childrenSummaries.isNotEmpty()) {
                put("children_preview", JSONArray(inspection.childrenSummaries))
            }
        }.toString(2)
    }

    fun simplifyClassName(full: String): String {
        val simple = full.substringAfterLast(".")
        return when {
            simple.contains("WebView", ignoreCase = true) -> "web"
            simple.contains("AutoComplete", ignoreCase = true) || simple.contains("EditText", ignoreCase = true) -> "input"
            simple.contains("Button", ignoreCase = true) -> "btn"
            simple.contains("TextView", ignoreCase = true) -> "txt"
            simple.contains("Image", ignoreCase = true) -> "img"
            simple.contains("Switch", ignoreCase = true) || simple.contains("CheckBox", ignoreCase = true) || simple.contains("Radio", ignoreCase = true) -> "toggle"
            simple.contains("RecyclerView", ignoreCase = true) || simple.contains("ScrollView", ignoreCase = true) -> "list"
            simple.contains("Tab", ignoreCase = true) -> "tab"
            simple.contains("Dialog", ignoreCase = true) -> "dialog"
            simple.isBlank() -> "view"
            else -> simple.lowercase().take(10)
        }
    }

    fun extractActionLabels(node: AccessibilityNodeInfo): List<String> {
        return node.actionList.mapNotNull { action ->
            when (action.id) {
                AccessibilityNodeInfo.ACTION_CLICK -> "click"
                AccessibilityNodeInfo.ACTION_LONG_CLICK -> "long_click"
                AccessibilityNodeInfo.ACTION_FOCUS -> "focus"
                AccessibilityNodeInfo.ACTION_CLEAR_FOCUS -> "clear_focus"
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> "scroll_forward"
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> "scroll_backward"
                AccessibilityNodeInfo.ACTION_SET_TEXT -> "set_text"
                AccessibilityNodeInfo.ACTION_PASTE -> "paste"
                AccessibilityNodeInfo.ACTION_COPY -> "copy"
                AccessibilityNodeInfo.ACTION_CUT -> "cut"
                AccessibilityNodeInfo.ACTION_EXPAND -> "expand"
                AccessibilityNodeInfo.ACTION_COLLAPSE -> "collapse"
                AccessibilityNodeInfo.ACTION_DISMISS -> "dismiss"
                AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id -> "set_progress"
                else -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        action.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                    ) {
                        "ime_enter"
                    } else {
                        action.label?.toString()?.takeIf { it.isNotBlank() }
                    }
                }
            }
        }.distinct()
    }

    private data class RootEntry(
        val root: AccessibilityNodeInfo,
        val windowId: Int,
        val typeLabel: String,
        val title: String,
        val packageName: String
    )

    private fun collectInspectionRoots(
        activeRoot: AccessibilityNodeInfo?,
        interactiveWindows: List<AccessibilityWindowInfo>,
        includeAllWindows: Boolean
    ): List<RootEntry> {
        if (!includeAllWindows) {
            val root = activeRoot ?: interactiveWindows.firstOrNull { it.isActive }?.root
                ?: interactiveWindows.firstOrNull()?.root
                ?: return emptyList()
            return listOf(
                RootEntry(
                    root = root,
                    windowId = root.windowId,
                    typeLabel = "active",
                    title = "",
                    packageName = root.packageName?.toString().orEmpty()
                )
            )
        }

        val entries = mutableListOf<RootEntry>()
        val seenWindowIds = mutableSetOf<Int>()
        for (window in interactiveWindows) {
            if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val wRoot = runCatching { window.root }.getOrNull() ?: continue
            if (!seenWindowIds.add(window.id)) continue
            val title = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                window.title?.toString().orEmpty()
            } else {
                ""
            }
            entries.add(
                RootEntry(
                    root = wRoot,
                    windowId = window.id,
                    typeLabel = windowTypeLabel(window.type),
                    title = title,
                    packageName = wRoot.packageName?.toString().orEmpty()
                )
            )
        }
        if (entries.isEmpty() && activeRoot != null) {
            entries.add(
                RootEntry(
                    root = activeRoot,
                    windowId = activeRoot.windowId,
                    typeLabel = "active",
                    title = "",
                    packageName = activeRoot.packageName?.toString().orEmpty()
                )
            )
        }
        return entries
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo?,
        depth: Int,
        parentRefId: String?,
        windowId: Int,
        level: TokenOptimizationLevel,
        maxNodes: Int,
        counter: AtomicInteger,
        rawNodesVisited: AtomicInteger,
        lines: MutableList<String>,
        collectedNodes: MutableList<IndexedUiNode>,
        targetCache: ConcurrentHashMap<String, IndexedUiNode>
    ) {
        if (node == null || depth > MAX_TRAVERSAL_DEPTH || counter.get() >= maxNodes || !node.isVisibleToUser) return
        rawNodesVisited.incrementAndGet()

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val hasPositiveBounds = rect.width() > 0 && rect.height() > 0
        var nextParentRefId = parentRefId

        if (hasPositiveBounds) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim().orEmpty() else ""
            val viewId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()

            var hasActionClick = node.isClickable
            var hasActionSetText = node.isEditable
            val baseInteractive = hasActionClick || node.isLongClickable || hasActionSetText ||
                node.isCheckable || node.isScrollable

            if (!baseInteractive) {
                // Fast scan without allocating List<String> for layout wrapper nodes
                val actionList = node.actionList
                for (i in 0 until actionList.size) {
                    val aid = actionList[i].id
                    if (aid == AccessibilityNodeInfo.ACTION_CLICK) hasActionClick = true
                    else if (aid == AccessibilityNodeInfo.ACTION_SET_TEXT) hasActionSetText = true
                }
            }

            val isInteractive = baseInteractive || hasActionClick || hasActionSetText
            val hasContent = text.isNotEmpty() || desc.isNotEmpty() || hint.isNotEmpty()
            val shouldInclude = when (level) {
                TokenOptimizationLevel.AGGRESSIVE -> isInteractive || hasContent
                TokenOptimizationLevel.BALANCED -> isInteractive || hasContent || viewId.isNotEmpty()
                TokenOptimizationLevel.DETAILED -> isInteractive || hasContent || viewId.isNotEmpty() || depth <= 4
            }

            if (shouldInclude && counter.get() < maxNodes) {
                val idNum = counter.incrementAndGet()
                val refId = "@$idNum"
                val cx = rect.centerX()
                val cy = rect.centerY()
                val fullClass = node.className?.toString().orEmpty()
                val shortClass = simplifyClassName(fullClass)
                val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) node.stateDescription?.toString()?.trim().orEmpty() else ""
                // Only unparcel extras Bundle and build full action labels for nodes actually included in output
                val roleDesc = runCatching {
                    node.extras?.getCharSequence("AccessibilityNodeInfo.roleDescription")?.toString()?.trim().orEmpty()
                }.getOrDefault("")
                val actions = extractActionLabels(node)
                val effectiveClickable = hasActionClick || "click" in actions
                val effectiveEditable = hasActionSetText || "set_text" in actions

                val indexed = IndexedUiNode(
                    refId = refId,
                    centerX = cx,
                    centerY = cy,
                    bounds = rect,
                    text = text,
                    contentDesc = desc,
                    viewId = viewId,
                    className = shortClass,
                    fullClassName = fullClass,
                    packageName = node.packageName?.toString().orEmpty(),
                    clickable = effectiveClickable,
                    longClickable = node.isLongClickable,
                    editable = effectiveEditable,
                    scrollable = node.isScrollable,
                    checked = if (node.isCheckable) node.isChecked else null,
                    focused = node.isFocused,
                    enabled = node.isEnabled,
                    selected = node.isSelected,
                    hintText = hint,
                    stateDescription = stateDesc,
                    windowId = windowId,
                    depth = depth,
                    supportedActions = actions,
                    roleDescription = roleDesc,
                    parentRefId = parentRefId,
                    childCount = node.childCount
                )
                nextParentRefId = refId
                targetCache[refId] = indexed
                collectedNodes.add(indexed)

                val flags = buildList(4) {
                    if (effectiveClickable) add("click")
                    if (node.isLongClickable) add("long")
                    if (effectiveEditable) add("edit")
                    if (node.isScrollable) add("scroll")
                    if (node.isCheckable) add(if (node.isChecked) "checked" else "unchecked")
                    if (node.isFocused) add("focus")
                    if (!node.isEnabled) add("disabled")
                    if (node.isSelected) add("selected")
                }.joinToString(",")

                val label = when {
                    text.isNotEmpty() && desc.isNotEmpty() && text != desc -> "\"$text\" ($desc)"
                    text.isNotEmpty() -> "\"$text\""
                    desc.isNotEmpty() -> "($desc)"
                    hint.isNotEmpty() -> "<hint:$hint>"
                    else -> ""
                }

                val indent = if (level == TokenOptimizationLevel.DETAILED) " ".repeat(depth.coerceAtMost(6)) else ""
                val entry = buildString(64) {
                    append(indent)
                    append(refId).append(' ')
                    append(shortClass)
                    if (roleDesc.isNotEmpty() && !roleDesc.equals(shortClass, ignoreCase = true)) {
                        append('<').append(roleDesc.lowercase().take(14)).append('>')
                    }
                    if (label.isNotEmpty()) append(' ').append(label)
                    if (stateDesc.isNotEmpty()) append(" [state:").append(stateDesc).append(']')
                    append(" [").append(cx).append(',').append(cy).append(']')
                    if (flags.isNotEmpty()) append(" {").append(flags).append('}')
                    if (level == TokenOptimizationLevel.DETAILED && viewId.isNotEmpty()) {
                        append(" #").append(viewId)
                    }
                }
                lines.add(entry)
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (counter.get() >= maxNodes) break
            val child = node.getChild(i) ?: continue
            traverseNode(
                node = child,
                depth = depth + 1,
                parentRefId = nextParentRefId,
                windowId = windowId,
                level = level,
                maxNodes = maxNodes,
                counter = counter,
                rawNodesVisited = rawNodesVisited,
                lines = lines,
                collectedNodes = collectedNodes,
                targetCache = targetCache
            )
        }
    }

    private fun findWithDepth(
        node: AccessibilityNodeInfo,
        depth: Int,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): Pair<AccessibilityNodeInfo, Int>? {
        if (depth > MAX_TRAVERSAL_DEPTH) return null
        if (predicate(node)) return node to depth
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findWithDepth(child, depth + 1, predicate)
            if (match != null) return match
        }
        return null
    }

    private fun walkAll(
        node: AccessibilityNodeInfo,
        depth: Int,
        visitor: (AccessibilityNodeInfo, Int) -> Unit
    ) {
        if (depth > MAX_TRAVERSAL_DEPTH) return
        visitor(node, depth)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            walkAll(child, depth + 1, visitor)
        }
    }

    private fun windowTypeLabel(type: Int): String = when (type) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "app"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "ime"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "overlay"
        AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "split_divider"
        else -> "window_$type"
    }
}
