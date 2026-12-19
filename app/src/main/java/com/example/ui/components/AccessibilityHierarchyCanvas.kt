package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.service.GestureFeedbackEngine
import com.example.service.GestureVisualEvent
import com.example.service.GestureVisualStatus
import com.example.service.GestureVisualType
import com.example.service.IndexedUiNode
import com.example.ui.theme.MonoFontFamily

enum class AccessibilityNodeFilter(val label: String) {
    ALL("All"),
    INTERACTIVE("Interactive"),
    CLICKABLE("Clickable"),
    EDITABLE("Editable"),
    SCROLLABLE("Scrollable"),
    FOCUSED("Focused")
}

fun IndexedUiNode.matchesVisualizerFilter(filter: AccessibilityNodeFilter): Boolean = when (filter) {
    AccessibilityNodeFilter.ALL -> true
    AccessibilityNodeFilter.INTERACTIVE -> clickable || longClickable || editable || scrollable
    AccessibilityNodeFilter.CLICKABLE -> clickable || longClickable
    AccessibilityNodeFilter.EDITABLE -> editable
    AccessibilityNodeFilter.SCROLLABLE -> scrollable
    AccessibilityNodeFilter.FOCUSED -> focused
}

/**
 * Interactive spatial wireframe viewport that projects live Android AccessibilityNodeInfo
 * bounding boxes proportionally onto a glowing 3D-framed device silhouette with tap-to-inspect.
 */
@Composable
fun AccessibilitySpatialWireframeCanvas(
    nodes: List<IndexedUiNode>,
    screenWidth: Int,
    screenHeight: Int,
    selectedRefId: String?,
    maxDepthLimit: Int,
    showOnlyInteractive: Boolean,
    isLiveStreaming: Boolean,
    isConnected: Boolean,
    gestureEvents: List<GestureVisualEvent>,
    onSelectNode: (IndexedUiNode) -> Unit,
    gestureAudioEnabled: Boolean = true,
    gestureHapticsEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeW = screenWidth.coerceAtLeast(360)
    val safeH = screenHeight.coerceAtLeast(640)
    val aspect = (safeW.toFloat() / safeH.toFloat()).coerceIn(0.40f, 0.72f)

    val colorPrimary = MaterialTheme.colorScheme.primary
    val colorSecondary = MaterialTheme.colorScheme.secondary
    val colorTertiary = MaterialTheme.colorScheme.tertiary
    val colorError = MaterialTheme.colorScheme.error
    val colorOutline = MaterialTheme.colorScheme.outline
    val colorBg = MaterialTheme.colorScheme.surfaceContainerLowest

    val visibleNodes = remember(nodes, maxDepthLimit, showOnlyInteractive) {
        nodes.filter { node ->
            node.depth <= maxDepthLimit &&
                (!showOnlyInteractive || node.matchesVisualizerFilter(AccessibilityNodeFilter.INTERACTIVE))
        }
    }
    val selectedNode = remember(nodes, selectedRefId) {
        nodes.firstOrNull { it.refId == selectedRefId }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "a11y_visualizer_scan")
    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scanline"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "reticle_pulse"
    )

    LaunchedEffect(gestureEvents.firstOrNull()?.id, gestureAudioEnabled, gestureHapticsEnabled) {
        val newest = gestureEvents.firstOrNull() ?: return@LaunchedEffect
        if (newest.status == GestureVisualStatus.ACTIVE) {
            GestureFeedbackEngine.playForVisualEventOnce(
                context = context,
                event = newest,
                audioEnabled = gestureAudioEnabled,
                hapticsEnabled = gestureHapticsEnabled
            )
        }
    }

    Surface(
        modifier = modifier
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(22.dp))
            .testTag("a11y_spatial_wireframe_canvas"),
        shape = RoundedCornerShape(22.dp),
        color = colorBg,
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isConnected) colorPrimary.copy(alpha = 0.55f) else colorOutline.copy(alpha = 0.5f)
        ),
        tonalElevation = 6.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(visibleNodes, safeW, safeH, gestureAudioEnabled, gestureHapticsEnabled) {
                        detectTapGestures { tapOffset ->
                            if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                            val deviceX = (tapOffset.x / size.width.toFloat()) * safeW
                            val deviceY = (tapOffset.y / size.height.toFloat()) * safeH
                            val hit = visibleNodes
                                .filter { n ->
                                    deviceX >= n.bounds.left && deviceX <= n.bounds.right &&
                                        deviceY >= n.bounds.top && deviceY <= n.bounds.bottom &&
                                        n.bounds.width() > 0 && n.bounds.height() > 0
                                }
                                .minByOrNull { n ->
                                    n.bounds.width().toLong() * n.bounds.height().toLong()
                                }
                            if (hit != null) {
                                GestureFeedbackEngine.playGestureFeedback(
                                    context = context,
                                    type = GestureVisualType.NODE_CLICK,
                                    audioEnabled = gestureAudioEnabled,
                                    hapticsEnabled = gestureHapticsEnabled
                                )
                                onSelectNode(hit)
                            } else {
                                GestureFeedbackEngine.playScreenMirrorTouchDown(
                                    context = context,
                                    audioEnabled = gestureAudioEnabled,
                                    hapticsEnabled = gestureHapticsEnabled
                                )
                            }
                        }
                    }
            ) {
                val cw = size.width
                val ch = size.height
                val scaleX = cw / safeW.toFloat()
                val scaleY = ch / safeH.toFloat()

                // Subtle blueprint background grid
                val gridStepX = cw / 6f
                val gridStepY = ch / 12f
                val gridColor = colorOutline.copy(alpha = 0.14f)
                for (i in 1..5) {
                    drawLine(gridColor, Offset(gridStepX * i, 0f), Offset(gridStepX * i, ch), strokeWidth = 1f)
                }
                for (j in 1..11) {
                    drawLine(gridColor, Offset(0f, gridStepY * j), Offset(cw, gridStepY * j), strokeWidth = 1f)
                }

                // Draw all filtered nodes sorted largest-first so smaller interactive children stay crisp on top
                val ordered = visibleNodes.sortedByDescending { it.bounds.width().toLong() * it.bounds.height().toLong() }
                ordered.forEach { node ->
                    val left = (node.bounds.left * scaleX).coerceIn(0f, cw)
                    val top = (node.bounds.top * scaleY).coerceIn(0f, ch)
                    val right = (node.bounds.right * scaleX).coerceIn(0f, cw)
                    val bottom = (node.bounds.bottom * scaleY).coerceIn(0f, ch)
                    val w = (right - left).coerceAtLeast(1f)
                    val h = (bottom - top).coerceAtLeast(1f)
                    val isSel = node.refId == selectedRefId

                    val baseColor = when {
                        isSel -> colorError
                        node.editable -> colorSecondary
                        node.clickable || node.longClickable -> colorPrimary
                        node.scrollable -> colorTertiary
                        else -> colorOutline
                    }
                    val fillAlpha = when {
                        isSel -> 0.24f
                        node.editable -> 0.11f
                        node.clickable || node.longClickable -> 0.08f
                        node.scrollable -> 0.05f
                        else -> 0.025f
                    }
                    val strokeAlpha = when {
                        isSel -> 0.98f
                        node.editable -> 0.80f
                        node.clickable || node.longClickable -> 0.68f
                        node.scrollable -> 0.55f
                        else -> 0.28f
                    }
                    val corner = CornerRadius(4f, 4f)
                    drawRoundRect(
                        color = baseColor.copy(alpha = fillAlpha),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = corner
                    )
                    drawRoundRect(
                        color = baseColor.copy(alpha = strokeAlpha),
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = corner,
                        style = Stroke(width = if (isSel) 3f else 1.15f)
                    )
                }

                // Highlight selected node with pulsing crosshair reticle & corner brackets
                selectedNode?.let { sel ->
                    val left = (sel.bounds.left * scaleX).coerceIn(0f, cw)
                    val top = (sel.bounds.top * scaleY).coerceIn(0f, ch)
                    val right = (sel.bounds.right * scaleX).coerceIn(0f, cw)
                    val bottom = (sel.bounds.bottom * scaleY).coerceIn(0f, ch)
                    val cx = (sel.centerX * scaleX).coerceIn(0f, cw)
                    val cy = (sel.centerY * scaleY).coerceIn(0f, ch)

                    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    drawLine(
                        color = colorError.copy(alpha = 0.55f * pulseAlpha),
                        start = Offset(0f, cy),
                        end = Offset(cw, cy),
                        strokeWidth = 1.4f,
                        pathEffect = dash
                    )
                    drawLine(
                        color = colorError.copy(alpha = 0.55f * pulseAlpha),
                        start = Offset(cx, 0f),
                        end = Offset(cx, ch),
                        strokeWidth = 1.4f,
                        pathEffect = dash
                    )
                    drawCircle(
                        color = colorError.copy(alpha = 0.30f * pulseAlpha),
                        radius = 16f,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = colorError,
                        radius = 5.5f,
                        center = Offset(cx, cy)
                    )

                    val brk = minOf(14f, (right - left) * 0.35f, (bottom - top) * 0.35f).coerceAtLeast(6f)
                    val brkStroke = 3.5f
                    drawLine(colorError, Offset(left, top), Offset(left + brk, top), brkStroke)
                    drawLine(colorError, Offset(left, top), Offset(left, top + brk), brkStroke)
                    drawLine(colorError, Offset(right, top), Offset(right - brk, top), brkStroke)
                    drawLine(colorError, Offset(right, top), Offset(right, top + brk), brkStroke)
                    drawLine(colorError, Offset(left, bottom), Offset(left + brk, bottom), brkStroke)
                    drawLine(colorError, Offset(left, bottom), Offset(left, bottom - brk), brkStroke)
                    drawLine(colorError, Offset(right, bottom), Offset(right - brk, bottom), brkStroke)
                    drawLine(colorError, Offset(right, bottom), Offset(right, bottom - brk), brkStroke)
                }

                // Render recent live gesture pulses
                gestureEvents.take(3).forEach { ev ->
                    ev.strokes.forEach { stroke ->
                        val pts = stroke.points
                        if (pts.size == 1) {
                            val gx = (pts[0].x / safeW.toFloat()) * cw
                            val gy = (pts[0].y / safeH.toFloat()) * ch
                            drawCircle(
                                color = colorSecondary.copy(alpha = 0.55f),
                                radius = 14f,
                                center = Offset(gx, gy),
                                style = Stroke(width = 2.2f)
                            )
                        } else if (pts.size >= 2) {
                            for (i in 0 until pts.lastIndex) {
                                val p1 = Offset((pts[i].x / safeW.toFloat()) * cw, (pts[i].y / safeH.toFloat()) * ch)
                                val p2 = Offset((pts[i + 1].x / safeW.toFloat()) * cw, (pts[i + 1].y / safeH.toFloat()) * ch)
                                drawLine(colorSecondary.copy(alpha = 0.7f), p1, p2, strokeWidth = 3f)
                            }
                        }
                    }
                }

                // Subtle animated scanline sweep while live streaming
                if (isLiveStreaming && isConnected) {
                    val scanY = scanProgress * ch
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, colorPrimary.copy(alpha = 0.16f), Color.Transparent),
                            startY = (scanY - 26f).coerceAtLeast(0f),
                            endY = (scanY + 26f).coerceAtMost(ch)
                        ),
                        topLeft = Offset(0f, (scanY - 26f).coerceAtLeast(0f)),
                        size = Size(cw, 52f)
                    )
                }
            }

            // Floating selected node badge at bottom of viewport
            if (selectedNode != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, colorError.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "${selectedNode.refId} ${selectedNode.className} • (${selectedNode.centerX},${selectedNode.centerY})",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessibilityNodeLegendRow(modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LegendDot(color = MaterialTheme.colorScheme.primary, label = "Clickable")
        LegendDot(color = MaterialTheme.colorScheme.secondary, label = "Editable")
        LegendDot(color = MaterialTheme.colorScheme.tertiary, label = "Scrollable")
        LegendDot(color = MaterialTheme.colorScheme.error, label = "Selected")
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            fontFamily = MonoFontFamily,
            fontSize = 10.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Interactive Inspector & Live Element Controls for the currently selected Accessibility node.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccessibilityNodeInspectorCard(
    selectedNode: IndexedUiNode?,
    allNodes: List<IndexedUiNode>,
    readOnlyMode: Boolean,
    isConnected: Boolean,
    actionFeedback: String?,
    onSelectRef: (String) -> Unit,
    onPerformAction: (refId: String, action: String) -> Unit,
    onTypeText: (refId: String, text: String, submit: Boolean) -> Unit,
    onCopyMcpCall: (IndexedUiNode) -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by rememberSaveable(selectedNode?.refId) { mutableStateOf("") }

    val ancestorChain = remember(selectedNode, allNodes) {
        if (selectedNode == null) return@remember emptyList()
        val byRef = allNodes.associateBy { it.refId }
        val chain = mutableListOf<IndexedUiNode>()
        var cur: IndexedUiNode? = selectedNode
        var guard = 0
        while (cur != null && guard < 12) {
            chain.add(cur)
            cur = cur.parentRefId?.let { byRef[it] }
            guard++
        }
        chain.reversed()
    }

    Floating3DDepthCard(
        modifier = modifier.testTag("a11y_node_inspector_card"),
        accentColor = if (selectedNode != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = if (selectedNode != null) 0.45f else 0.22f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.a11y_vis_inspector_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (selectedNode != null) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = "${selectedNode.refId} • depth ${selectedNode.depth}",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (!actionFeedback.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = actionFeedback,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            if (selectedNode == null) {
                Text(
                    text = stringResource(R.string.a11y_vis_select_node_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // Ancestor breadcrumb trail
                if (ancestorChain.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ancestorChain.forEachIndexed { idx, anc ->
                            val isCurrent = anc.refId == selectedNode.refId
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onSelectRef(anc.refId) }
                            ) {
                                Text(
                                    text = if (idx < ancestorChain.lastIndex) "${anc.refId} ${anc.className} ›" else "${anc.refId} ${anc.className}",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                // Key-value metadata block
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MetadataLine("Class", selectedNode.fullClassName.ifBlank { selectedNode.className })
                        if (selectedNode.text.isNotBlank()) MetadataLine("Text", selectedNode.text)
                        if (selectedNode.contentDesc.isNotBlank()) MetadataLine("Desc", selectedNode.contentDesc)
                        if (selectedNode.viewId.isNotBlank()) MetadataLine("View ID", "#${selectedNode.viewId}")
                        MetadataLine(
                            "Bounds",
                            "[${selectedNode.bounds.left},${selectedNode.bounds.top}..${selectedNode.bounds.right},${selectedNode.bounds.bottom}] " +
                                "(${selectedNode.bounds.width()}x${selectedNode.bounds.height()})"
                        )
                        MetadataLine("Center", "(${selectedNode.centerX}, ${selectedNode.centerY})")
                        if (selectedNode.supportedActions.isNotEmpty()) {
                            MetadataLine("Actions", selectedNode.supportedActions.joinToString(", "))
                        }
                    }
                }

                if (readOnlyMode) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.a11y_vis_readonly_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

                val canInteract = isConnected && !readOnlyMode
                // Primary interaction actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onPerformAction(selectedNode.refId, "click") },
                        enabled = canInteract,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("a11y_vis_action_click"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Click", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onPerformAction(selectedNode.refId, "long_click") },
                        enabled = canInteract,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("a11y_vis_action_long_click"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("Long Press", maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onPerformAction(selectedNode.refId, "focus") },
                        enabled = canInteract,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("a11y_vis_action_focus"),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Focus", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onPerformAction(selectedNode.refId, "scroll_forward") },
                        enabled = canInteract,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("a11y_vis_action_scroll_down"),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scroll", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onPerformAction(selectedNode.refId, "scroll_backward") },
                        enabled = canInteract,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("a11y_vis_action_scroll_up"),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Up", maxLines = 1)
                    }
                }

                // Text input into selected node
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        singleLine = true,
                        enabled = canInteract,
                        placeholder = { Text(stringResource(R.string.a11y_vis_type_placeholder), maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("a11y_vis_type_input")
                    )
                    Button(
                        onClick = {
                            if (inputText.isNotEmpty()) {
                                onTypeText(selectedNode.refId, inputText, false)
                                inputText = ""
                            }
                        },
                        enabled = canInteract && inputText.isNotEmpty(),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("a11y_vis_type_send_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.a11y_vis_send_text),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                OutlinedButton(
                    onClick = { onCopyMcpCall(selectedNode) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("a11y_vis_copy_mcp_call")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.a11y_vis_copy_mcp_call))
                }
            }
        }
    }
}

@Composable
private fun MetadataLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "$label:",
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = value,
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
