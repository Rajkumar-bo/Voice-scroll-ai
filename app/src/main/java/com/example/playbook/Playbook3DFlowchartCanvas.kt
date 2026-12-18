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
import androidx.compose.runtime.mutableStateOf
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
import kotlin.math.PI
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
    // 1. Pitch around X
    val cosX = cos(pitch)
    val sinX = sin(pitch)
    val y1 = v.y * cosX - v.z * sinX
    val z1 = v.y * sinX + v.z * cosX
    val x1 = v.x

    // 2. Roll around Y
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
    cameraDist: Float = 4.0f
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
 * Interactive 3D Perspective Flowchart Canvas rendering automation playbooks
 * with 3D elevation, animated energy transmission pulses, and node status halos.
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
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    var userPitch by remember { mutableFloatStateOf(0.42f) }
    var userRoll by remember { mutableFloatStateOf(-0.25f) }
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
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_phase"
    )
    val orbitDrift by infiniteTransition.animateFloat(
        initialValue = -0.08f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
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

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    userRoll = (userRoll + dragAmount.x / size.width * 1.8f).coerceIn(-0.85f, 0.85f)
                    userPitch = (userPitch - dragAmount.y / size.height * 1.8f).coerceIn(-0.2f, 0.85f)
                }
            }
            .pointerInput(playbook) {
                detectTapGestures { tapOffset ->
                    val clicked = projectedNodesMap.entries.firstOrNull { (_, rect) ->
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
            val viewScale = size.width / 520f

            val effectivePitch = (smoothPitch + globalTilt.pitch * 0.25f).coerceIn(-0.25f, 0.9f)
            val effectiveRoll = (smoothRoll + globalTilt.roll * 0.25f + if (autoOrbitEnabled) orbitDrift else 0f).coerceIn(-0.95f, 0.95f)

            // 1. Draw 3D Isometric Neon Grid Floor
            val gridSpan = 280f
            val gridStep = 45f
            val gridZ = -45f
            for (gx in -gridSpan.toInt()..gridSpan.toInt() step gridStep.toInt()) {
                val p1 = projectFlowchart(rotateFlowchart3D(FlowchartVec3(gx.toFloat(), -gridSpan, gridZ), effectivePitch, effectiveRoll), cx, cy, viewScale)
                val p2 = projectFlowchart(rotateFlowchart3D(FlowchartVec3(gx.toFloat(), gridSpan, gridZ), effectivePitch, effectiveRoll), cx, cy, viewScale)
                if (p1.isVisible && p2.isVisible) {
                    drawLine(
                        color = Color(0xFF1E293B).copy(alpha = 0.45f),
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
                        color = Color(0xFF1E293B).copy(alpha = 0.45f),
                        start = Offset(p1.x, p1.y),
                        end = Offset(p2.x, p2.y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }

            // 2. Project all nodes
            val nodeProjectedMap = mutableMapOf<String, FlowchartProjected>()
            val hitRects = mutableMapOf<String, RectFSimple>()

            playbook.nodes.forEach { node ->
                val v = FlowchartVec3(node.posX, node.posY, node.posZ)
                val p = projectFlowchart(rotateFlowchart3D(v, effectivePitch, effectiveRoll), cx, cy, viewScale)
                nodeProjectedMap[node.id] = p
            }

            // 3. Draw 3D Connectors / Animated Cable Pulses between nodes
            playbook.edges.forEach { edge ->
                val fromP = nodeProjectedMap[edge.fromNodeId] ?: return@forEach
                val toP = nodeProjectedMap[edge.toNodeId] ?: return@forEach
                if (!fromP.isVisible || !toP.isVisible) return@forEach

                val fromNode = playbook.nodes.firstOrNull { it.id == edge.fromNodeId }
                val toNode = playbook.nodes.firstOrNull { it.id == edge.toNodeId }

                val cableColor = when {
                    toNode?.status == PlaybookNodeStatus.RUNNING -> secondaryColor
                    fromNode?.status == PlaybookNodeStatus.SUCCESS -> primaryColor
                    else -> Color(0xFF475569)
                }

                // Bezier arc between 3D points
                val midX = (fromP.x + toP.x) / 2f
                val midY = (fromP.y + toP.y) / 2f - 24f * fromP.scale
                val cablePath = Path().apply {
                    moveTo(fromP.x, fromP.y)
                    quadraticTo(midX, midY, toP.x, toP.y)
                }

                drawLine(
                    color = cableColor.copy(alpha = 0.65f),
                    start = Offset(fromP.x, fromP.y),
                    end = Offset(toP.x, toP.y),
                    strokeWidth = 2.dp.toPx() * fromP.scale,
                    cap = StrokeCap.Round
                )

                // Energy particle traveling along wire
                val progress = pulsePhase
                val pulseX = (1 - progress) * (1 - progress) * fromP.x + 2 * (1 - progress) * progress * midX + progress * progress * toP.x
                val pulseY = (1 - progress) * (1 - progress) * fromP.y + 2 * (1 - progress) * progress * midY + progress * progress * toP.y

                drawCircle(
                    color = Color.White,
                    radius = 3.5.dp.toPx() * fromP.scale,
                    center = Offset(pulseX, pulseY)
                )
                drawCircle(
                    color = secondaryColor.copy(alpha = 0.65f),
                    radius = 7.dp.toPx() * fromP.scale,
                    center = Offset(pulseX, pulseY)
                )
            }

            // 4. Draw Floating 3D Node Cards
            playbook.nodes.forEach { node ->
                val proj = nodeProjectedMap[node.id] ?: return@forEach
                if (!proj.isVisible) return@forEach

                val isSelected = node.id == selectedNodeId
                val isRunning = node.status == PlaybookNodeStatus.RUNNING
                val isSuccess = node.status == PlaybookNodeStatus.SUCCESS
                val isFailed = node.status == PlaybookNodeStatus.FAILED

                val nodeW = 120.dp.toPx() * proj.scale
                val nodeH = 50.dp.toPx() * proj.scale
                val nLeft = proj.x - nodeW / 2f
                val nTop = proj.y - nodeH / 2f

                hitRects[node.id] = RectFSimple(nLeft, nTop, nLeft + nodeW, nTop + nodeH)

                val nodeAccent = when {
                    isRunning -> secondaryColor
                    isSuccess -> Color(0xFF10B981)
                    isFailed -> errorColor
                    isSelected -> primaryColor
                    else -> Color(0xFF64748B)
                }

                // Shadow
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.4f),
                    topLeft = Offset(nLeft + 4.dp.toPx(), nTop + 6.dp.toPx()),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )

                // Card body
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0F172A).copy(alpha = 0.92f),
                            Color(0xFF1E293B).copy(alpha = 0.94f)
                        ),
                        startY = nTop,
                        endY = nTop + nodeH
                    ),
                    topLeft = Offset(nLeft, nTop),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )

                // Border glow
                drawRoundRect(
                    color = nodeAccent.copy(alpha = if (isRunning || isSelected) 0.95f else 0.5f),
                    topLeft = Offset(nLeft, nTop),
                    size = Size(nodeW, nodeH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = (if (isRunning || isSelected) 2.2.dp else 1.dp).toPx())
                )

                // Pulsing halo if running
                if (isRunning) {
                    val haloR = (nodeW * 0.65f) * (1f + pulsePhase * 0.25f)
                    drawCircle(
                        color = secondaryColor.copy(alpha = (1f - pulsePhase) * 0.75f),
                        radius = haloR,
                        center = Offset(proj.x, proj.y),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                // Native canvas labels (reusing Paint instances — zero GC churn!)
                drawContext.canvas.nativeCanvas.apply {
                    titlePaint.color = if (isRunning) android.graphics.Color.CYAN else android.graphics.Color.WHITE
                    titlePaint.textSize = (9.5f * proj.scale).coerceIn(8f, 13f) * density
                    subPaint.textSize = (8f * proj.scale).coerceIn(7f, 11f) * density

                    val title = if (node.title.length > 15) node.title.take(13) + "…" else node.title
                    drawText(title, nLeft + 8.dp.toPx() * proj.scale, nTop + 18.dp.toPx() * proj.scale, titlePaint)

                    val statusLabel = when (node.status) {
                        PlaybookNodeStatus.RUNNING -> "● RUNNING"
                        PlaybookNodeStatus.SUCCESS -> "✓ DONE"
                        PlaybookNodeStatus.FAILED -> "✗ ERROR"
                        PlaybookNodeStatus.PENDING -> "⏳ PENDING"
                        else -> node.type.displayName.take(14)
                    }
                    drawText(statusLabel, nLeft + 8.dp.toPx() * proj.scale, nTop + 34.dp.toPx() * proj.scale, subPaint)
                }
            }

            projectedNodesMap.clear()
            projectedNodesMap.putAll(hitRects)
        }
    }
}

private data class RectFSimple(val left: Float, val top: Float, val right: Float, val bottom: Float)
