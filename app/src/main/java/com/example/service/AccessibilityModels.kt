package com.example.service

import android.graphics.Rect

data class IndexedUiNode(
    val refId: String,
    val centerX: Int,
    val centerY: Int,
    val bounds: Rect,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val fullClassName: String = className,
    val packageName: String = "",
    val clickable: Boolean,
    val longClickable: Boolean = false,
    val editable: Boolean,
    val scrollable: Boolean,
    val checked: Boolean?,
    val focused: Boolean,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val hintText: String = "",
    val stateDescription: String = "",
    val windowId: Int = -1,
    val depth: Int = 0,
    val supportedActions: List<String> = emptyList(),
    val roleDescription: String = "",
    val parentRefId: String? = null,
    val childCount: Int = 0
)

data class WindowSummary(
    val windowId: Int,
    val title: String,
    val packageName: String,
    val typeLabel: String,
    val bounds: Rect,
    val isActive: Boolean,
    val isFocused: Boolean
)

data class DetailedNodeInspection(
    val node: IndexedUiNode,
    val fullViewId: String,
    val paneTitle: String,
    val errorText: String,
    val isPassword: Boolean,
    val childCount: Int,
    val parentSummary: String?,
    val childrenSummaries: List<String>
)

data class ScreenSnapshot(
    val packageName: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val compactText: String,
    val nodeCount: Int,
    val rawCharEstimate: Int,
    val compactChars: Int,
    val windowCount: Int = 1,
    val nodes: List<IndexedUiNode> = emptyList(),
    val capturedAtMs: Long = System.currentTimeMillis()
) {
    val estimatedTokensSaved: Int
        get() = ((rawCharEstimate - compactChars).coerceAtLeast(0)) / 4
}

data class GesturePoint(
    val x: Float,
    val y: Float
)

data class GestureStrokeSpec(
    val points: List<GesturePoint>,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 300L
)

data class AccessibilityTelemetry(
    val connected: Boolean = false,
    val foregroundPackage: String = "",
    val activeWindowTitle: String = "",
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val interactiveWindowCount: Int = 0,
    val cachedNodeCount: Int = 0,
    val gesturesDispatched: Int = 0,
    val gesturesFailed: Int = 0,
    val lastGestureLabel: String = "",
    val lastGestureAtMs: Long? = null,
    val lastEventAtMs: Long? = null
)

enum class GestureVisualType {
    TAP,
    DOUBLE_TAP,
    LONG_PRESS,
    SWIPE,
    DRAG_DROP,
    PINCH_IN,
    PINCH_OUT,
    MULTI_TOUCH,
    NODE_CLICK,
    SCROLL,
    BACK,
    NAVIGATION,
    TEXT_INPUT
}

enum class GestureVisualStatus {
    ACTIVE,
    COMPLETED,
    FAILED
}

data class GestureVisualEvent(
    val id: String,
    val type: GestureVisualType,
    val label: String,
    val strokes: List<GestureStrokeSpec>,
    val screenWidth: Int,
    val screenHeight: Int,
    val startedAtMs: Long = System.currentTimeMillis(),
    val durationMs: Long = 320L,
    val holdDurationMs: Long = 0L,
    val status: GestureVisualStatus = GestureVisualStatus.ACTIVE,
    val isLiveInjection: Boolean = true,
    val targetRefId: String? = null
)

