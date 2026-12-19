package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.ui.theme.LocalGlassThemeStyle
import com.example.ui.theme.glassCardContainerColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

// ── Shared 3D Projection Math (zero-allocation helper types) ────────────────

private data class VolVec3(val x: Float, val y: Float, val z: Float)
private data class VolProj(val x: Float, val y: Float, val z: Float, val scale: Float)

private fun rotVol3(v: VolVec3, rx: Float, ry: Float): VolProj {
    val cosX = cos(rx)
    val sinX = sin(rx)
    val y1 = v.y * cosX - v.z * sinX
    val z1 = v.y * sinX + v.z * cosX
    val cosY = cos(ry)
    val sinY = sin(ry)
    val x2 = v.x * cosY + z1 * sinY
    val z2 = -v.x * sinY + z1 * cosY
    val dist = 4.2f
    val p = dist / (dist - z2).coerceAtLeast(0.7f)
    return VolProj(x2, y1, z2, p)
}

private fun projToCanvas(v: VolVec3, rx: Float, ry: Float, cx: Float, cy: Float, scale: Float): VolProj {
    val r = rotVol3(v, rx, ry)
    return VolProj(
        x = cx + r.x * scale * r.scale,
        y = cy + r.y * scale * r.scale,
        z = r.z,
        scale = r.scale
    )
}

/**
 * Stereoscopic depth card with dual cyan/emerald offset parallax planes,
 * adjustable stereoscopic depth separation, crisp beveled rims, and
 * sensor-fused 3D tilt (zero recompositions during tilt or scroll).
 */
@Composable
fun Stereoscopic3DDepthCard(
    modifier: Modifier = Modifier,
    stereoDepth: Float = 1.0f,
    cornerRadius: Dp = 20.dp,
    primaryRim: Color = MaterialTheme.colorScheme.primary,
    secondaryRim: Color = MaterialTheme.colorScheme.secondary,
    containerColor: Color = glassCardContainerColor(accent = primaryRim),
    content: @Composable () -> Unit
) {
    val tilt = LocalTilt3D.current
    val glassTheme = LocalGlassThemeStyle.current
    val resolvedContainer = containerColor.copy(alpha = glassTheme.panelAlpha.coerceIn(0.32f, 1f))
    val specScale = (glassTheme.specularAlpha / 0.12f).coerceIn(0.25f, 2.2f)
    val rimScale = (glassTheme.borderGlowAlpha / 0.44f).coerceIn(0.4f, 1.85f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                cameraDistance = (13f * density).coerceAtLeast(8f)
                rotationX = (-tilt.pitch * 6.5f * stereoDepth).coerceIn(-12f, 12f)
                rotationY = (tilt.roll * 7.5f * stereoDepth).coerceIn(-12f, 12f)
            }
            .drawBehind {
                if (size.width <= 1f || size.height <= 1f) return@drawBehind
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                val sepPx = (4.5.dp.toPx() * stereoDepth).coerceIn(0f, 12.dp.toPx())
                val rollShift = tilt.roll * sepPx * 1.1f
                val pitchShift = tilt.pitch * sepPx * 0.9f

                // Left stereoscopic plane (cyan/primary ghost plane)
                drawRoundRect(
                    color = primaryRim.copy(alpha = (0.16f * stereoDepth * rimScale).coerceIn(0f, 0.30f)),
                    topLeft = Offset(-sepPx - rollShift * 0.6f, 3.dp.toPx() + pitchShift * 0.5f),
                    size = size,
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = primaryRim.copy(alpha = (0.42f * stereoDepth * rimScale).coerceIn(0f, 0.68f)),
                    topLeft = Offset(-sepPx - rollShift * 0.6f, 3.dp.toPx() + pitchShift * 0.5f),
                    size = size,
                    cornerRadius = cr,
                    style = Stroke(width = 1.2.dp.toPx())
                )

                // Right stereoscopic plane (emerald/secondary ghost plane)
                drawRoundRect(
                    color = secondaryRim.copy(alpha = (0.15f * stereoDepth * rimScale).coerceIn(0f, 0.28f)),
                    topLeft = Offset(sepPx - rollShift * 0.35f, 5.dp.toPx() + pitchShift * 0.7f),
                    size = size,
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = secondaryRim.copy(alpha = (0.38f * stereoDepth * rimScale).coerceIn(0f, 0.62f)),
                    topLeft = Offset(sepPx - rollShift * 0.35f, 5.dp.toPx() + pitchShift * 0.7f),
                    size = size,
                    cornerRadius = cr,
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    drawContent()
                    val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                    // Moving holographic specular sweep
                    val gx = size.width * (0.5f + tilt.roll * 0.45f)
                    val gy = size.height * (0.28f - tilt.pitch * 0.38f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primaryRim.copy(alpha = (0.14f * specScale).coerceIn(0.02f, 0.34f)),
                                Color.White.copy(alpha = (0.05f * specScale).coerceIn(0.01f, 0.22f)),
                                Color.Transparent
                            ),
                            center = Offset(gx, gy),
                            radius = max(size.width, size.height) * 0.85f
                        ),
                        cornerRadius = cr
                    )
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                primaryRim.copy(alpha = (0.65f * rimScale).coerceIn(0.16f, 0.90f)),
                                Color.White.copy(alpha = (0.22f * specScale).coerceIn(0.04f, 0.48f)),
                                secondaryRim.copy(alpha = (0.65f * rimScale).coerceIn(0.16f, 0.90f))
                            )
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = 1.3.dp.toPx())
                    )
                },
            shape = RoundedCornerShape(cornerRadius),
            color = resolvedContainer
        ) {
            content()
        }
    }
}

/**
 * Floating 3D MCP status indicator satellite node with dual spinning gimbal rings,
 * pulsing volumetric aura, and crisp telemetry label.
 */
@Composable
fun Floating3DServerStatusNode(
    label: String,
    valueText: String,
    active: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    phaseOffset: Float = 0f,
    onClick: (() -> Unit)? = null
) {
    val tilt = LocalTilt3D.current
    val infinite = rememberInfiniteTransition(label = "server_node_3d")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (active) 3800 else 7600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "server_node_spin"
    )

    val clickModifier = if (onClick != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(clickModifier)
            .graphicsLayer {
                val p = tilt.phase + phaseOffset
                translationY = sin(p.toDouble() * 1.4).toFloat() * 3.dp.toPx()
                cameraDistance = (12f * density).coerceAtLeast(8f)
                rotationX = (-tilt.pitch * 8f).coerceIn(-12f, 12f)
                rotationY = (tilt.roll * 9f).coerceIn(-14f, 14f)
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "$label: $valueText"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier.size(56.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = size.minDimension * 0.36f
                if (r <= 1f) return@Canvas

                // Volumetric glow aura
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (active) 0.36f else 0.14f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = r * 1.6f
                    ),
                    radius = r * 1.5f,
                    center = Offset(cx, cy)
                )

                // Outer orbital gimbal rings in 3D space
                for (ring in 0..1) {
                    val rx = (if (ring == 0) spin else -spin * 0.7f) + tilt.pitch * 0.45f
                    val ry = (if (ring == 0) spin * 0.85f else spin * 1.1f) + tilt.roll * 0.55f
                    var prev: VolProj? = null
                    val steps = 20
                    for (i in 0..steps) {
                        val t = (i.toFloat() / steps) * (2.0 * PI).toFloat()
                        val pt = projToCanvas(
                            v = VolVec3(cos(t) * 1.15f, sin(t) * 1.15f, 0f),
                            rx = rx,
                            ry = ry,
                            cx = cx,
                            cy = cy,
                            scale = r
                        )
                        if (prev != null) {
                            val a = ((pt.z + 1.3f) / 2.5f).coerceIn(0.18f, if (active) 0.92f else 0.45f)
                            drawLine(
                                color = accentColor.copy(alpha = a),
                                start = Offset(prev.x, prev.y),
                                end = Offset(pt.x, pt.y),
                                strokeWidth = 1.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        prev = pt
                    }
                }

                // Core 3D node sphere with specular glint
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.85f),
                            accentColor,
                            accentColor.copy(alpha = 0.45f)
                        ),
                        center = Offset(cx - r * 0.16f, cy - r * 0.18f),
                        radius = r * 0.55f
                    ),
                    radius = r * 0.42f,
                    center = Offset(cx, cy)
                )
            }
        }
        Text(
            text = valueText,
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

data class VolumetricBarMetric(
    val label: String,
    val rawValue: Float,
    val displayValue: String,
    val color: Color
)

/**
 * Interactive rotating 3D volumetric bar chart rendered directly on GPU Canvas.
 * Drag horizontally or vertically to spin the 3D prism columns 360° around the stage.
 */
@Composable
fun Volumetric3DBarChart(
    metrics: List<VolumetricBarMetric>,
    modifier: Modifier = Modifier,
    height: Dp = 210.dp
) {
    val tilt = LocalTilt3D.current
    val infinite = rememberInfiniteTransition(label = "vol_bar_3d")
    val autoYaw by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "vol_bar_yaw"
    )
    var dragYaw by remember { mutableFloatStateOf(0.28f) }
    var dragPitch by remember { mutableFloatStateOf(0.42f) }

    val gridColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    val maxVal = remember(metrics) {
        (metrics.maxOfOrNull { it.rawValue } ?: 1f).coerceAtLeast(1f)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        dragYaw = (dragYaw + dragAmount.x * 0.008f).coerceIn(-1.4f, 1.4f)
                        dragPitch = (dragPitch + dragAmount.y * 0.006f).coerceIn(0.18f, 0.95f)
                    }
                }
                .semantics {
                    contentDescription = "Interactive rotating 3D volumetric bar chart showing live server telemetry"
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height * 0.62f
                val scale = size.minDimension * 0.42f
                if (scale <= 1f) return@Canvas

                val ry = dragYaw + autoYaw * 0.65f + tilt.roll * 0.28f
                val rx = dragPitch + tilt.pitch * 0.22f

                // Draw perspective 3D floor grid plane
                val floorY = 0.62f
                for (i in -3..3) {
                    val f = i / 3f
                    val a = projToCanvas(VolVec3(-1.35f, floorY, f * 0.72f), rx, ry, cx, cy, scale)
                    val b = projToCanvas(VolVec3(1.35f, floorY, f * 0.72f), rx, ry, cx, cy, scale)
                    drawLine(gridColor, Offset(a.x, a.y), Offset(b.x, b.y), strokeWidth = 1.dp.toPx())

                    val c = projToCanvas(VolVec3(f * 1.35f, floorY, -0.72f), rx, ry, cx, cy, scale)
                    val d = projToCanvas(VolVec3(f * 1.35f, floorY, 0.72f), rx, ry, cx, cy, scale)
                    drawLine(gridColor, Offset(c.x, c.y), Offset(d.x, d.y), strokeWidth = 1.dp.toPx())
                }

                if (metrics.isEmpty()) return@Canvas
                val count = metrics.size
                val span = 2.1f
                val step = if (count > 1) span / (count - 1) else 0f
                val halfW = (0.16f).coerceAtMost(1.2f / count.coerceAtLeast(1))
                val halfD = 0.16f

                // Sort bars back-to-front by center projected Z (painter's algorithm)
                val barEntries = metrics.mapIndexed { idx, m ->
                    val bx = if (count > 1) -span / 2f + idx * step else 0f
                    val normH = (m.rawValue / maxVal).coerceIn(0.08f, 1.0f)
                    val centerProj = projToCanvas(VolVec3(bx, floorY, 0f), rx, ry, cx, cy, scale)
                    Triple(bx, normH, m) to centerProj.z
                }.sortedBy { it.second }

                for ((data, _) in barEntries) {
                    val (bx, normH, metric) = data
                    val h = normH * 1.25f
                    val topY = floorY - h

                    drawExtruded3DBar(
                        bx = bx,
                        bottomY = floorY,
                        topY = topY,
                        halfW = halfW,
                        halfD = halfD,
                        color = metric.color,
                        rx = rx,
                        ry = ry,
                        cx = cx,
                        cy = cy,
                        scale = scale
                    )
                }
            }
        }

        // Crisp legend strip underneath the rotating 3D stage
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            metrics.forEach { m ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = m.displayValue,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = m.color,
                        maxLines = 1
                    )
                    Text(
                        text = m.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawExtruded3DBar(
    bx: Float,
    bottomY: Float,
    topY: Float,
    halfW: Float,
    halfD: Float,
    color: Color,
    rx: Float,
    ry: Float,
    cx: Float,
    cy: Float,
    scale: Float
) {
    val corners = arrayOf(
        // Bottom 0..3
        VolVec3(bx - halfW, bottomY, -halfD),
        VolVec3(bx + halfW, bottomY, -halfD),
        VolVec3(bx + halfW, bottomY, halfD),
        VolVec3(bx - halfW, bottomY, halfD),
        // Top 4..7
        VolVec3(bx - halfW, topY, -halfD),
        VolVec3(bx + halfW, topY, -halfD),
        VolVec3(bx + halfW, topY, halfD),
        VolVec3(bx - halfW, topY, halfD)
    ).map { projToCanvas(it, rx, ry, cx, cy, scale) }

    val faces = listOf(
        Triple(listOf(0, 1, 5, 4), color.copy(alpha = 0.56f), "back"),
        Triple(listOf(1, 2, 6, 5), color.copy(alpha = 0.68f), "right"),
        Triple(listOf(2, 3, 7, 6), color.copy(alpha = 0.88f), "front"),
        Triple(listOf(3, 0, 4, 7), color.copy(alpha = 0.62f), "left"),
        Triple(listOf(4, 5, 6, 7), Color.White.copy(alpha = 0.32f), "top")
    )

    val sortedFaces = faces.sortedBy { (indices, _, _) ->
        indices.map { corners[it].z }.average()
    }

    for ((indices, shadeColor, name) in sortedFaces) {
        val path = Path().apply {
            moveTo(corners[indices[0]].x, corners[indices[0]].y)
            lineTo(corners[indices[1]].x, corners[indices[1]].y)
            lineTo(corners[indices[2]].x, corners[indices[2]].y)
            lineTo(corners[indices[3]].x, corners[indices[3]].y)
            close()
        }
        if (name == "top") {
            drawPath(path = path, color = color.copy(alpha = 0.96f))
            drawPath(path = path, color = shadeColor)
        } else {
            drawPath(path = path, color = shadeColor)
        }
        drawPath(
            path = path,
            color = Color.White.copy(alpha = if (name == "top") 0.55f else 0.18f),
            style = Stroke(width = 0.85.dp.toPx())
        )
    }
}

/**
 * Rotating 3D volumetric telemetry torus / donut ring chart displaying proportional
 * live system breakdown (Requests, Gestures, Redactions, Reconnects).
 */
@Composable
fun Volumetric3DDonutChart(
    segments: List<Pair<String, Pair<Float, Color>>>,
    centerTitle: String,
    centerSubtitle: String,
    modifier: Modifier = Modifier,
    size: Dp = 188.dp
) {
    val tilt = LocalTilt3D.current
    val infinite = rememberInfiniteTransition(label = "vol_donut_3d")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vol_donut_spin"
    )

    val total = remember(segments) {
        segments.sumOf { it.second.first.toDouble() }.toFloat().coerceAtLeast(1f)
    }
    val hasData = remember(segments) { segments.any { it.second.first > 0f } }
    val emptyRingColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .size(size)
            .semantics {
                contentDescription = "Rotating 3D volumetric telemetry ring: $centerTitle $centerSubtitle"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val radius = this.size.minDimension * 0.36f
            if (radius <= 2f) return@Canvas

            val rx = 0.82f + tilt.pitch * 0.30f
            val ry = tilt.roll * 0.38f + sin(spin.toDouble()).toFloat() * 0.25f

            val steps = 48
            val slabThickness = 0.24f

            // Draw lower extruded ring layer + top illuminated ring layer
            for (layer in listOf(0, 1)) {
                val yOffset = if (layer == 0) slabThickness else 0f
                val alphaFactor = if (layer == 0) 0.42f else 0.96f
                var runningFrac = 0f

                if (!hasData) {
                    var prev: VolProj? = null
                    for (i in 0..steps) {
                        val theta = (i.toFloat() / steps) * (2.0 * PI).toFloat()
                        val pt = projToCanvas(
                            VolVec3(cos(theta), yOffset, sin(theta)),
                            rx, ry, cx, cy, radius
                        )
                        if (prev != null) {
                            drawLine(
                                color = emptyRingColor.copy(alpha = alphaFactor * 0.7f),
                                start = Offset(prev.x, prev.y),
                                end = Offset(pt.x, pt.y),
                                strokeWidth = 10.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        prev = pt
                    }
                } else {
                    segments.forEach { (_, valueColor) ->
                        val (value, segColor) = valueColor
                        if (value <= 0f) return@forEach
                        val segFrac = (value / total).coerceIn(0f, 1f)
                        val startAngle = (runningFrac * 2f * PI.toFloat()) + spin * 0.35f
                        val endAngle = ((runningFrac + segFrac) * 2f * PI.toFloat()) + spin * 0.35f
                        val segSteps = max(4, (steps * segFrac).toInt())

                        var prev: VolProj? = null
                        for (i in 0..segSteps) {
                            val theta = startAngle + (endAngle - startAngle) * (i.toFloat() / segSteps)
                            val pt = projToCanvas(
                                VolVec3(cos(theta), yOffset, sin(theta)),
                                rx, ry, cx, cy, radius
                            )
                            if (prev != null) {
                                drawLine(
                                    color = segColor.copy(alpha = alphaFactor),
                                    start = Offset(prev.x, prev.y),
                                    end = Offset(pt.x, pt.y),
                                    strokeWidth = if (layer == 0) 11.dp.toPx() else 10.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                            prev = pt
                        }
                        runningFrac += segFrac
                    }
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text3DAnimated(
                text = centerTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                layers = 2,
                depthStepDp = 0.8.dp
            )
            Text(
                text = centerSubtitle,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
