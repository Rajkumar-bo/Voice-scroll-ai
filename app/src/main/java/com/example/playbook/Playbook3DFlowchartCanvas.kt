package com.example.playbook

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.LocalTilt3D
import kotlin.math.cos
import kotlin.math.sin

private data class FlowchartVec3(val x: Float, val y: Float, val z: Float)

private data class FlowchartProjected(
    val x: Float,
    val y: Float,
    val z: Float,
    val scale: Float,
    val isVisible: Boolean
)

private fun rotateFlowchart3D(v: FlowchartVec3, pitch: Float, roll: Float): FlowchartVec3 {
    val cosX = cos(pitch)
    val sinX = sin(pitch)
    val y1 = v.y * cosX - v.z * sinX
    val z1 = v.y * sinX + v.z * cosX
    val x1 = v.x

    val cosY = cos(roll)
    val sinY = sin(roll)
    val x2 = x1 * cosY + z1 * sinY
    val z2 = -x1 * sinY + z1 * cosY
    val y2 = y1

    return FlowchartVec3(x2, y2, z2)
}

private fun projectFlowchart(
    v: FlowchartVec3,
    cx: Float,
    cy: Float,
    viewScale: Float,
    cameraDist: Float = 4.2f
): FlowchartProjected {
    val depth = (cameraDist - v.z).coerceAtLeast(0.4f)
    val factor = cameraDist / depth
    return FlowchartProjected(
        x = cx + v.x * viewScale * factor,
        y = cy + v.y * viewScale * factor,
        z = v.z,
        scale = factor,
        isVisible = depth > 0.3f
    )
}

/**
 * Interactive 3D Perspective Flowchart Canvas rendering multi-app automation playbooks
 * with extruded 3D node slabs, curved glowing Bezier cables, racing energy pulses,
 * depth sorting, and app badge labels.
 */
@Composable
fun Playbook3DFlowchartCanvas(
    playbook: Playbook,
    selectedNodeId: String?,
    onSelectNode: (PlaybookNode) -> Unit,
    modifier: Modifier = Modifier,
    autoOrbitEnabled: Boolean = true
) {
    val globalTilt = LocalTilt3D.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val errorColor = MaterialTheme.colorScheme.error
    val playbookAccent = remember(playbook.accentColorHex) { Color(playbook.accentColorHex) }

    var userPitch by remember { mutableFloatStateOf(0.40f) }
    var userRoll by remember { mutableFloatStateOf(-0.18f) }
    val smoothPitch by androidx.compose.animation.core.animateFloatAsState(
        targetValue = userPitch,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "flowchart_orbit_pitch_spring"
    )
    val smoothRoll by androidx.compose.animation.core.animateFloatAsState(
        targetValue = userRoll,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "flowchart_orbit_roll_spring"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "flowchart_3d")
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_phase"
    )
    val orbitDrift by infiniteTransition.animateFloat(
        initialValue = -0.10f,
        targetValue = 0.10f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbit_drift"
    )

    // Non-observable projected nodes cache for hit-testing (zero recompositions inside Canvas draw!)
    val projectedNodesMap = remember { mutableMapOf<String, RectFSimple>() }
    val titlePaint = remember {
        android.graphics.Paint().apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            isAntiAlias = true
        }
    }
    val subPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#94A3B8")
            typeface = android.graphics.Typeface.MONOSPACE
            isAntiAlias = true
        }
    }
    val appBadgePaint = remember {
        android.graphics.Paint().apply {
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            isAntiAlias = true
        }
    }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val w = size.width.coerceAtLeast(1)
                    val h = size.height.coerceAtLeast(1)
                    userRoll = (userRoll + dragAmount.x / w * 1.8f).coerceIn(-0.85f, 0.85f)
                    userPitch = (userPitch - dragAmount.y / h * 1.8f).coerceIn(-0.2f, 0.85f)
                }
            }
            .pointerInput(playbook) {
                detectTapGestures { tapOffset ->
                    // Reverse order matches front-to-back hit priority
                    val clicked = projectedNodesMap.entries.toList().asReversed().firstOrNull { (_, rect) ->
                        tapOffset.x in rect.left..rect.right && tapOffset.y in rect.top..rect.bottom
                    }
                    if (clicked != null) {
                        playbook.nodes.firstOrNull { it.id == clicked.key }?.let(onSelectNode)
                    }
                }
            }
            .testTag("playbook_3d_flowchart_canvas")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 10f || size.height <= 10f) return@Canvas

            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxNodeSpan = if (playbook.nodes.size >= 6) 560f else 510f
            val viewScale = minOf(size.width / maxNodeSpan, size.height / 470f).coerceAtLeast(0.45f)

            val effectivePitch = (smoothPitch + globalTilt.pitch * 0.25f).coerceIn(-0.25f, 0.9f)
            val effectiveRoll = (smoothRoll + globalTilt.roll * 0.25f + if (autoOrbitEnabled) orbitDrift else 0f).coerceIn(-0.95f, 0.95f)

            // 1. Draw 3D Isometric Neon Grid Floor
            val gridSpan = 260f
            val gridStep = 52f
            val gridZ = -48f
            val gridColor = playbookAccent.copy(alpha = 0.14f)
            for (gx in -gridSpan.toInt()..gridSpan.toInt() step gridStep.toInt()) {
                val p1 = projectFlowchart(rotateFlowchart3D(FlowchartVec3(gx.toFloat(), -gridSpan, gridZ), effectivePitch, effectiveRoll), cx, cy, viewScale)
                val p2 = projectFlowchart(rotateFlowchart3D(FlowchartVec3(gx.toFloat(), gridSpan, gridZ), effectivePitch, effectiveRoll), cx, cy, viewScale)
                if (p1.isVisible && p2.isVisible) {
                    drawLine(
                        color = gridColor,
                        start = Offset(p1.x, p1.y),
                        end = Offset(p2.x, p2.y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            for (gy in -gridSpan.toInt()..gridSpan.toInt() step gridStep.toInt()) {
                val p1 = projectFlowchart(rotateFlowchart3D(FlowchartVec3(-gridSpan, gy.toFloat(), gridZ), effectivePitch, effectiveRoll), cx, cy, viewScale)
                val p2 = projectFlowchart(rotateFlowchart3D(FlowchartVec3(gridSpan, gy.toFloat(), gridZ), effectivePitch, effectiveRoll), cx, cy, viewScale)
                if (p1.isVisible && p2.isVisible) {
                    drawLine(
                        color = gridColor,
                        start = Offset(p1.x, p1.y),
                        end = Offset(p2.x, p2.y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }

            // 2. Project all nodes
            val nodeProjectedMap = mutableMapOf<String, FlowchartProjected>()
            val hitRects = linkedMapOf<String, RectFSimple>()

            playbook.nodes.forEach { node ->
                val v = FlowchartVec3(node.posX, node.posY, node.posZ)
                val p = projectFlowchart(rotateFlowchart3D(v, effectivePitch, effectiveRoll), cx, cy, viewScale)
                nodeProjectedMap[node.id] = p
            }

            // 3. Draw vertical grounding laser pins from each 3D node down to the grid floor
            playbook.nodes.forEach { node ->
                val topP = nodeProjectedMap[node.id] ?: return@forEach
                val floorP = projectFlowchart(
                    rotateFlowchart3D(FlowchartVec3(node.posX, node.posY, gridZ), effectivePitch, effectiveRoll),
                    cx, cy, viewScale
                )
                if (topP.isVisible && floorP.isVisible) {
                    drawLine(
                        color = playbookAccent.copy(alpha = 0.22f),
                        start = Offset(topP.x, topP.y),
                        end = Offset(floorP.x, floorP.y),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawCircle(
                        color = playbookAccent.copy(alpha = 0.42f),
                        radius = 2.6.dp.toPx() * floorP.scale,
                        center = Offset(floorP.x, floorP.y)
                    )
                }
            }

            // 4. Draw Curved 3D Bezier Connectors + Dual Racing Energy Pulses
            playbook.edges.forEachIndexed { edgeIdx, edge ->
                val fromP = nodeProjectedMap[edge.fromNodeId] ?: return@forEachIndexed
                val toP = nodeProjectedMap[edge.toNodeId] ?: return@forEachIndexed
                if (!fromP.isVisible || !toP.isVisible) return@forEachIndexed

                val fromNode = playbook.nodes.firstOrNull { it.id == edge.fromNodeId }
                val toNode = playbook.nodes.firstOrNull { it.id == edge.toNodeId }

                val cableColor = when {
                    toNode?.status == PlaybookNodeStatus.RUNNING -> secondaryColor
                    fromNode?.status == PlaybookNodeStatus.SUCCESS -> Color(0xFF10B981)
                    else -> playbookAccent
                }

                // Curved Bezier arc arched upward in viewport space for volumetric look
                val midX = (fromP.x + toP.x) / 2f
                val midY = (fromP.y + toP.y) / 2f - 28f * ((fromP.scale + toP.scale) * 0.5f)
                val cablePath = Path().apply {
                    moveTo(fromP.x, fromP.y)
                    quadraticTo(midX, midY, toP.x, toP.y)
                }

                // Outer glow bloom cable
                drawPath(
                    path = cablePath,
                    color = cableColor.copy(alpha = if (toNode?.status == PlaybookNodeStatus.RUNNING) 0.40f else 0.22f),
                    style = Stroke(width = 6.dp.toPx() * fromP.scale, cap = StrokeCap.Round)
                )
                // Crisp inner cable core
                drawPath(
                    path = cablePath,
                    color = cableColor.copy(alpha = 0.85f),
                    style = Stroke(width = 2.dp.toPx() * fromP.scale, cap = StrokeCap.Round)
                )

                // Dual staggered energy particles racing along curved Bezier edge
                for (bead in 0..1) {
                    val t = (pulsePhase + edgeIdx * 0.17f + bead * 0.5f) % 1f
                    val inv = 1f - t
                    val px = inv * inv * fromP.x + 2f * inv * t * midX + t * t * toP.x
                    val py = inv * inv * fromP.y + 2f * inv * t * midY + t * t * toP.y
                    val pScale = fromP.scale + (toP.scale - fromP.scale) * t

                    drawCircle(
                        color = cableColor.copy(alpha = 0.48f),
                        radius = (if (bead == 0) 7.5.dp else 5.dp).toPx() * pScale,
                        center = Offset(px, py)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = if (bead == 0) 0.96f else 0.72f),
                        radius = (if (bead == 0) 3.dp else 2.dp).toPx() * pScale,
                        center = Offset(px, py)
                    )
                }
            }

            // 5. Depth-sorted Floating Extruded 3D Node Cards (back to front)
            val sortedNodes = playbook.nodes
                .mapNotNull { node -> nodeProjectedMap[node.id]?.takeIf { it.isVisible }?.let { node to it } }
                .sortedBy { it.second.z }

            sortedNodes.forEach { (node, proj) ->
                val isSelected = node.id == selectedNodeId
                val isRunning = node.status == PlaybookNodeStatus.RUNNING
                val isSuccess = node.status == PlaybookNodeStatus.SUCCESS
                val isFailed = node.status == PlaybookNodeStatus.FAILED

                val nodeW = 122.dp.toPx() * proj.scale
                val nodeH = 54.dp.toPx() * proj.scale
                val nLeft = proj.x - nodeW / 2f
                val nTop = proj.y - nodeH / 2f
                val cornerPx = 10.dp.toPx() * proj.scale

                hitRects[node.id] = RectFSimple(nLeft, nTop, nLeft + nodeW, nTop + nodeH)

                val nodeAccent = when {
                    isRunning -> secondaryColor
                    isSuccess -> Color(0xFF10B981)
                    isFailed -> errorColor
                    isSelected -> primaryColor
                    else -> playbookAccent
                }

                // Soft grounded shadow
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.44f),
                    topLeft = Offset(nLeft + 4.dp.toPx(), nTop + 8.dp.toPx()),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                )

                // Extruded 3D slab underside thickness
                val slabDepth = 4.5.dp.toPx() * proj.scale
                drawRoundRect(
                    color = nodeAccent.copy(alpha = 0.34f),
                    topLeft = Offset(nLeft, nTop + slabDepth),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                )

                // Main glassy 3D card body
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0F172A).copy(alpha = 0.94f),
                            Color(0xFF1E293B).copy(alpha = 0.96f)
                        ),
                        startY = nTop,
                        endY = nTop + nodeH
                    ),
                    topLeft = Offset(nLeft, nTop),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                )

                // Accent rim glow
                drawRoundRect(
                    color = nodeAccent.copy(alpha = if (isRunning || isSelected || isSuccess) 0.96f else 0.58f),
                    topLeft = Offset(nLeft, nTop),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = (if (isRunning || isSelected) 2.2.dp else 1.1.dp).toPx())
                )

                // Expanding concentric halo rings when running
                if (isRunning) {
                    for (rIdx in 0..1) {
                        val rp = (pulsePhase + rIdx * 0.42f) % 1f
                        val haloR = (nodeW * 0.52f) * (1f + rp * 0.45f)
                        drawCircle(
                            color = secondaryColor.copy(alpha = (1f - rp) * 0.72f),
                            radius = haloR,
                            center = Offset(proj.x, proj.y),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                }

                // Native canvas labels (reusing Paint instances — zero GC churn!)
                drawContext.canvas.nativeCanvas.apply {
                    val badgeLabel = node.targetAppLabel.ifBlank { node.type.displayName }.take(12).uppercase()
                    val padX = 8.dp.toPx() * proj.scale

                    appBadgePaint.color = android.graphics.Color.rgb(
                        (nodeAccent.red * 255).toInt(),
                        (nodeAccent.green * 255).toInt(),
                        (nodeAccent.blue * 255).toInt()
                    )
                    appBadgePaint.textSize = (7.2f * proj.scale).coerceIn(6.5f, 10f) * density
                    drawText(badgeLabel, nLeft + padX, nTop + 13.dp.toPx() * proj.scale, appBadgePaint)

                    titlePaint.color = if (isRunning) android.graphics.Color.CYAN else android.graphics.Color.WHITE
                    titlePaint.textSize = (9.2f * proj.scale).coerceIn(7.8f, 12.5f) * density
                    val title = if (node.title.length > 16) node.title.take(14) + "…" else node.title
                    drawText(title, nLeft + padX, nTop + 28.dp.toPx() * proj.scale, titlePaint)

                    subPaint.textSize = (7.6f * proj.scale).coerceIn(6.8f, 10.5f) * density
                    val statusLabel = when (node.status) {
                        PlaybookNodeStatus.RUNNING -> "● RUNNING"
                        PlaybookNodeStatus.SUCCESS -> "✓ DONE"
                        PlaybookNodeStatus.FAILED -> "✗ ERROR"
                        PlaybookNodeStatus.PENDING -> "⏳ PENDING"
                        else -> node.type.displayName.take(15)
                    }
                    drawText(statusLabel, nLeft + padX, nTop + 43.dp.toPx() * proj.scale, subPaint)
                }
            }

            projectedNodesMap.clear()
            projectedNodesMap.putAll(hitRects)
        }
    }
}

private data class RectFSimple(val left: Float, val top: Float, val right: Float, val bottom: Float)
