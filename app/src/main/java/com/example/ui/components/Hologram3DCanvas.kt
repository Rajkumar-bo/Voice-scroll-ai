package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.ui.theme.LocalGlassThemeStyle
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// ── Lightweight 3D Math Engine ──────────────────────────────────────────────

private data class Vec3(val x: Float, val y: Float, val z: Float)

private data class Projected2D(val x: Float, val y: Float, val z: Float, val scale: Float)

private fun rotateVec3(v: Vec3, rx: Float, ry: Float, rz: Float): Vec3 {
    // Rotate around X
    val cosX = cos(rx)
    val sinX = sin(rx)
    val y1 = v.y * cosX - v.z * sinX
    val z1 = v.y * sinX + v.z * cosX
    val x1 = v.x

    // Rotate around Y
    val cosY = cos(ry)
    val sinY = sin(ry)
    val x2 = x1 * cosY + z1 * sinY
    val z2 = -x1 * sinY + z1 * cosY
    val y2 = y1

    // Rotate around Z
    val cosZ = cos(rz)
    val sinZ = sin(rz)
    val x3 = x2 * cosZ - y2 * sinZ
    val y3 = x2 * sinZ + y2 * cosZ

    return Vec3(x3, y3, z2)
}

private fun project3D(
    v: Vec3,
    cx: Float,
    cy: Float,
    scaleFactor: Float,
    viewerDist: Float = 3.4f
): Projected2D {
    val denom = (viewerDist - v.z).coerceAtLeast(0.6f)
    val perspective = viewerDist / denom
    return Projected2D(
        x = cx + v.x * scaleFactor * perspective,
        y = cy + v.y * scaleFactor * perspective,
        z = v.z,
        scale = perspective
    )
}

private fun DrawScope.drawGlowNode(center: Offset, radius: Float, color: Color, alpha: Float) {
    val a = alpha.coerceIn(0.05f, 1f)
    drawCircle(
        color = color.copy(alpha = a * 0.24f),
        radius = radius * 2.5f,
        center = center
    )
    drawCircle(
        color = color.copy(alpha = a),
        radius = radius,
        center = center
    )
    drawCircle(
        color = Color.White.copy(alpha = a * 0.72f),
        radius = radius * 0.42f,
        center = center
    )
}

// ── 1. Full-Bleed 3D Cyber-Horizon Grid + 3D Particle Starfield Background ──

private data class Star3D(val x: Float, val y: Float, val zOffset: Float, val size: Float, val isAccent: Boolean)

@Composable
fun CyberGrid3DBackground(
    isServerLive: Boolean,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val glassTheme = LocalGlassThemeStyle.current
    val bgColor = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val activeAccent = if (isServerLive) secondary else primary
    val secondaryAccent = if (isServerLive) primary else tertiary
    val auroraBoost = if (glassTheme.isDark) 1.0f else 1.45f

    val infiniteTransition = rememberInfiniteTransition(label = "cyber_grid_3d")
    val scrollZ by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isServerLive) 3200 else 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "grid_scroll_z"
    )
    val starPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "star_phase_3d"
    )

    val stars = remember {
        List(38) { i ->
            val angle = i * 2.39996f // golden angle
            val radius = 0.28f + ((i * 37) % 100) / 100f * 1.45f
            Star3D(
                x = cos(angle) * radius,
                y = sin(angle) * radius * 0.72f - 0.18f,
                zOffset = ((i * 29) % 100) / 100f,
                size = 1.4f + (i % 3) * 0.7f,
                isAccent = i % 3 == 0
            )
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = "Animated 3D holographic background" }
    ) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas
        val rollShift = tilt.roll * w * 0.06f
        val pitchShift = tilt.pitch * h * 0.04f

        // Base deep obsidian or luminous prism-light backdrop
        drawRect(color = bgColor)

        // Studio cyclorama overhead softbox lighting wash
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    (if (glassTheme.isDark) Color(0xFF1B2B4B) else Color.White).copy(alpha = if (glassTheme.isDark) 0.26f else 0.55f),
                    Color.Transparent,
                    (if (glassTheme.isDark) Color.Black else Color(0xFFCBD5E1)).copy(alpha = if (glassTheme.isDark) 0.34f else 0.18f)
                )
            )
        )

        // Dynamic ambient 3D nebula / prism aurora glow shifting with tilt
        val horizonY = h * 0.54f + pitchShift
        val vanishX = w * 0.5f + rollShift

        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    activeAccent.copy(alpha = ((if (isServerLive) 0.18f else 0.13f) * auroraBoost).coerceIn(0f, 0.34f)),
                    secondaryAccent.copy(alpha = (0.07f * auroraBoost).coerceIn(0f, 0.16f)),
                    Color.Transparent
                ),
                center = Offset(vanishX, horizonY * 0.78f),
                radius = (w.coerceAtLeast(h) * 0.72f).coerceAtLeast(1f)
            )
        )

        // Subtle secondary corner aurora
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryAccent.copy(alpha = (0.10f * auroraBoost).coerceIn(0f, 0.20f)),
                    Color.Transparent
                ),
                center = Offset(w * 0.85f - rollShift, h * 0.16f + pitchShift),
                radius = (w * 0.65f).coerceAtLeast(1f)
            )
        )

        // 3D depth-projected starfield / prism particles streaming toward camera
        for (star in stars) {
            val zNorm = ((star.zOffset - starPhase) % 1f + 1f) % 1f
            val depth = 0.18f + zNorm * 2.2f
            val projScale = 1f / depth
            val sx = vanishX + (star.x * w * 0.55f) * projScale
            val sy = horizonY * 0.88f + (star.y * h * 0.45f) * projScale
            if (sx in -20f..(w + 20f) && sy in -20f..(h + 20f)) {
                val depthAlpha = ((1f - zNorm) * (if (glassTheme.isDark) 0.55f else 0.38f)).coerceIn(0.06f, 0.55f)
                val dotColor = if (star.isAccent) activeAccent else secondaryAccent
                val dotRadius = (star.size * projScale * 0.65f).coerceIn(0.8f, 3.6f)
                drawCircle(
                    color = dotColor.copy(alpha = depthAlpha),
                    radius = dotRadius,
                    center = Offset(sx, sy)
                )
            }
        }

        // 3D Perspective Blender Viewport Floor Grid (lower half)
        val gridTopY = horizonY + h * 0.04f
        val gridHeight = (h - gridTopY).coerceAtLeast(1f)
        val numDepthLines = 11
        val numRadialLines = 12
        val gridBoost = if (glassTheme.isDark) 1.0f else 1.25f

        // Horizontal Z-depth grid lines scrolling continuously toward the camera
        for (i in 0 until numDepthLines) {
            val t = ((i.toFloat() + scrollZ) / numDepthLines.toFloat()).coerceIn(0f, 1f)
            val perspectiveT = t * t * (0.65f + 0.35f * t)
            val y = gridTopY + perspectiveT * gridHeight
            val alpha = (perspectiveT * 0.24f * gridBoost).coerceIn(0.01f, 0.30f)
            drawLine(
                color = activeAccent.copy(alpha = alpha),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = (0.7f + perspectiveT * 1.1f)
            )
        }

        // Perspective vanishing-point longitude lines
        for (i in -numRadialLines / 2..numRadialLines / 2) {
            val spread = i.toFloat() / (numRadialLines / 2f)
            val topX = vanishX + spread * w * 0.18f
            val bottomX = vanishX + spread * w * 1.65f
            val isCenterYAxis = i == 0
            drawLine(
                brush = Brush.verticalGradient(
                    colors = if (isCenterYAxis) {
                        listOf(
                            Color.Transparent,
                            Color(0xFF4ADE80).copy(alpha = 0.28f),
                            Color(0xFF4ADE80).copy(alpha = 0.42f)
                        )
                    } else {
                        listOf(
                            Color.Transparent,
                            activeAccent.copy(alpha = 0.06f * gridBoost),
                            activeAccent.copy(alpha = (0.22f * gridBoost).coerceIn(0f, 0.28f))
                        )
                    },
                    startY = gridTopY,
                    endY = h
                ),
                start = Offset(topX, gridTopY),
                end = Offset(bottomX, h),
                strokeWidth = if (isCenterYAxis) 1.6f else 1.0f
            )
        }

        // Blender X-axis origin red horizon line
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFFFB7185).copy(alpha = 0.24f),
                    activeAccent.copy(alpha = 0.34f),
                    Color(0xFFFB7185).copy(alpha = 0.24f),
                    Color.Transparent
                )
            ),
            start = Offset(0f, gridTopY),
            end = Offset(w, gridTopY),
            strokeWidth = 1.6f
        )

        // Orbiting Blender Studio 3D Props (softly drawn behind UI cards for depth without hurting legibility)
        val propPhase = starPhase * (2.0 * PI).toFloat()
        val propAlpha = if (glassTheme.isDark) 0.42f else 0.32f
        val minDim = w.coerceAtMost(h)

        // 1. Floating faceted Blender default cube (upper right)
        drawBlenderShadedCube(
            center = Offset(
                x = w * 0.84f - rollShift * 1.4f,
                y = h * 0.21f + pitchShift * 1.2f + sin(propPhase) * 14f
            ),
            halfSize = minDim * 0.065f,
            rx = propPhase * 0.9f + tilt.pitch * 0.8f,
            ry = propPhase * 1.2f + tilt.roll * 0.9f,
            rz = 0.35f,
            baseColor = activeAccent,
            rimColor = secondaryAccent,
            alpha = propAlpha
        )

        // 2. Floating glossy 3D torus ring (lower left)
        drawBlenderShadedTorus(
            center = Offset(
                x = w * 0.16f + rollShift * 1.5f,
                y = h * 0.72f - pitchShift * 1.1f + cos(propPhase) * 12f
            ),
            majorRadius = minDim * 0.095f,
            tubeRadius = minDim * 0.022f,
            rx = 1.05f + tilt.pitch * 0.5f,
            ry = propPhase * 0.85f + tilt.roll * 0.6f,
            rz = 0.4f,
            baseColor = secondaryAccent,
            highlightColor = Color.White,
            alpha = propAlpha * 0.92f
        )

        // 3. Soft clay/metallic Blender studio spheres (depth counter-balance)
        drawBlenderShadedSphere(
            center = Offset(
                x = w * 0.14f - rollShift * 0.9f,
                y = h * 0.30f + pitchShift * 0.8f + sin(propPhase + 1.8f) * 10f
            ),
            radius = minDim * 0.048f,
            baseColor = secondaryAccent,
            rimColor = activeAccent,
            alpha = propAlpha * 0.85f
        )
        drawBlenderShadedSphere(
            center = Offset(
                x = w * 0.86f + rollShift * 1.1f,
                y = h * 0.76f - pitchShift * 0.9f + cos(propPhase + 0.9f) * 10f
            ),
            radius = minDim * 0.056f,
            baseColor = activeAccent,
            rimColor = tertiary,
            alpha = propAlpha * 0.80f
        )
    }
}

// ── 2. MCP Core 3D Geodesic Orb (Dashboard Hero & Auth Centerpiece) ─────────

@Composable
fun McpCore3DOrb(
    isLive: Boolean,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val infiniteTransition = rememberInfiniteTransition(label = "mcp_core_3d")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isLive) 5500 else 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mcp_orb_spin"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isLive) 1600 else 3000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mcp_orb_pulse"
    )

    // Precompute true 3D Icosahedron (12 vertices, 30 edges) + Inner Octahedron (6 vertices, 12 edges)
    val geometry = remember {
        val phi = ((1.0 + sqrt(5.0)) / 2.0).toFloat()
        val rawVerts = listOf(
            Vec3(-1f, phi, 0f), Vec3(1f, phi, 0f), Vec3(-1f, -phi, 0f), Vec3(1f, -phi, 0f),
            Vec3(0f, -1f, phi), Vec3(0f, 1f, phi), Vec3(0f, -1f, -phi), Vec3(0f, 1f, -phi),
            Vec3(phi, 0f, -1f), Vec3(phi, 0f, 1f), Vec3(-phi, 0f, -1f), Vec3(-phi, 0f, 1f)
        )
        val icoVerts = rawVerts.map { v ->
            val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
            Vec3(v.x / len, v.y / len, v.z / len)
        }
        val icoEdges = mutableListOf<Pair<Int, Int>>()
        for (i in icoVerts.indices) {
            for (j in i + 1 until icoVerts.size) {
                val dx = icoVerts[i].x - icoVerts[j].x
                val dy = icoVerts[i].y - icoVerts[j].y
                val dz = icoVerts[i].z - icoVerts[j].z
                val dist = sqrt(dx * dx + dy * dy + dz * dz)
                if (dist < 1.15f) icoEdges.add(i to j)
            }
        }
        val octVerts = listOf(
            Vec3(0.56f, 0f, 0f), Vec3(-0.56f, 0f, 0f),
            Vec3(0f, 0.56f, 0f), Vec3(0f, -0.56f, 0f),
            Vec3(0f, 0f, 0.56f), Vec3(0f, 0f, -0.56f)
        )
        val octEdges = listOf(
            0 to 2, 0 to 3, 0 to 4, 0 to 5,
            1 to 2, 1 to 3, 1 to 4, 1 to 5,
            2 to 4, 4 to 3, 3 to 5, 5 to 2
        )
        Triple(icoVerts, icoEdges.toList(), octVerts to octEdges)
    }

    val coreColor = if (isLive) secondaryColor else primaryColor
    val ringColor = if (isLive) primaryColor else secondaryColor

    Canvas(
        modifier = modifier.semantics {
            contentDescription = if (isLive) "3D active MCP server holographic core" else "3D standby MCP server core"
        }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.34f
        if (radius <= 1f) return@Canvas
        val rx = spin * 0.65f + tilt.pitch * 0.55f
        val ry = spin + tilt.roll * 0.75f
        val rz = spin * 0.35f

        // Holographic energy aura
        val auraRadius = (radius * 1.48f * pulse).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    coreColor.copy(alpha = if (isLive) 0.36f else 0.22f),
                    ringColor.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = auraRadius
            ),
            radius = auraRadius,
            center = Offset(cx, cy)
        )

        // Draw 2 tilted 3D orbital rings with orbiting satellite telemetry nodes
        val ringSegments = 36
        for (ringIdx in 0..1) {
            val ringRadius = radius * (1.22f + ringIdx * 0.16f)
            val tiltX = if (ringIdx == 0) 1.05f + tilt.pitch * 0.35f else -0.78f - tilt.pitch * 0.25f
            val tiltY = if (ringIdx == 0) spin * 0.5f else -spin * 0.75f
            val tiltZ = if (ringIdx == 0) 0.42f else -0.55f
            val rColor = if (ringIdx == 0) coreColor else ringColor

            var prev: Projected2D? = null
            for (s in 0..ringSegments) {
                val theta = (s.toFloat() / ringSegments) * (2.0 * PI).toFloat()
                val raw = Vec3(cos(theta), sin(theta), 0f)
                val rot = rotateVec3(raw, tiltX, tiltY, tiltZ)
                val proj = project3D(rot, cx, cy, ringRadius)
                if (prev != null) {
                    val depthAlpha = ((proj.z + 1.2f) / 2.4f).coerceIn(0.12f, 0.78f)
                    drawLine(
                        color = rColor.copy(alpha = depthAlpha * 0.7f),
                        start = Offset(prev.x, prev.y),
                        end = Offset(proj.x, proj.y),
                        strokeWidth = 1.4f * proj.scale
                    )
                }
                prev = proj
            }

            // Orbiting satellite node on each ring
            val satTheta = if (ringIdx == 0) spin * 2f else -spin * 2.5f + 1.8f
            val satRot = rotateVec3(Vec3(cos(satTheta), sin(satTheta), 0f), tiltX, tiltY, tiltZ)
            val satProj = project3D(satRot, cx, cy, ringRadius)
            val satAlpha = ((satProj.z + 1.3f) / 2.3f).coerceIn(0.3f, 1f)
            drawGlowNode(Offset(satProj.x, satProj.y), 2.8f * satProj.scale, rColor, satAlpha)
        }

        // Volumetric ray-traced-style Blender shaded sphere nucleus inside wireframe cage
        drawBlenderShadedSphere(
            center = Offset(cx, cy),
            radius = radius * 0.42f * pulse,
            baseColor = coreColor,
            rimColor = ringColor,
            alpha = if (isLive) 0.88f else 0.72f
        )

        // Inner counter-rotating octahedron core
        val (octVerts, octEdges) = geometry.third
        val projOct = octVerts.map { v ->
            project3D(rotateVec3(v, -rx * 1.4f, -ry * 1.5f, rz), cx, cy, radius * pulse)
        }
        for ((a, b) in octEdges) {
            val pa = projOct[a]
            val pb = projOct[b]
            val avgZ = (pa.z + pb.z) * 0.5f
            val alpha = ((avgZ + 1.2f) / 2.2f).coerceIn(0.22f, 0.92f)
            drawLine(
                color = ringColor.copy(alpha = alpha),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = 1.6f
            )
        }

        // Outer geodesic icosahedron wireframe
        val icoVerts = geometry.first
        val icoEdges = geometry.second
        val projIco = icoVerts.map { v ->
            project3D(rotateVec3(v, rx, ry, rz), cx, cy, radius)
        }
        for ((a, b) in icoEdges) {
            val pa = projIco[a]
            val pb = projIco[b]
            val avgZ = (pa.z + pb.z) * 0.5f
            val alpha = ((avgZ + 1.25f) / 2.35f).coerceIn(0.14f, 0.95f)
            drawLine(
                color = coreColor.copy(alpha = alpha),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = (1.1f + alpha * 1.3f),
                cap = StrokeCap.Round
            )
        }
        for (p in projIco) {
            val alpha = ((p.z + 1.2f) / 2.2f).coerceIn(0.2f, 1f)
            drawGlowNode(Offset(p.x, p.y), (1.8f + alpha * 1.4f), coreColor, alpha)
        }
    }
}

// ── 3. AI Neural 3D Synapse Sphere (AI Agent & Autonomous Workflow Card) ────

@Composable
fun AiNeural3DSphere(
    isActive: Boolean,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val infiniteTransition = rememberInfiniteTransition(label = "ai_neural_3d")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 3400 else 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ai_neural_spin"
    )
    val pulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 1200 else 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ai_neural_pulse"
    )

    // Precompute 28-node Fibonacci Sphere + nearest-neighbor synapse links
    val neuralGraph = remember {
        val n = 28
        val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()
        val nodes = List(n) { i ->
            val y = 1f - (i.toFloat() / (n - 1).toFloat()) * 2f
            val r = sqrt((1f - y * y).coerceAtLeast(0f))
            val theta = goldenAngle * i
            Vec3(cos(theta) * r, y, sin(theta) * r)
        }
        val edges = mutableListOf<Pair<Int, Int>>()
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val dx = nodes[i].x - nodes[j].x
                val dy = nodes[i].y - nodes[j].y
                val dz = nodes[i].z - nodes[j].z
                val d = sqrt(dx * dx + dy * dy + dz * dz)
                if (d < 0.78f) edges.add(i to j)
            }
        }
        nodes to edges.toList()
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = if (isActive) "3D active AI neural sphere" else "3D AI neural sphere"
        }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.40f
        if (radius <= 1f) return@Canvas
        val rx = spin * 0.45f + tilt.pitch * 0.6f
        val ry = spin + tilt.roll * 0.7f

        // Glowing neural core halo
        val haloRadius = (radius * 1.32f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    (if (isActive) secondaryColor else primaryColor).copy(alpha = if (isActive) 0.34f else 0.18f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = haloRadius
            ),
            radius = haloRadius,
            center = Offset(cx, cy)
        )

        val (nodes, edges) = neuralGraph
        val projected = nodes.map { v ->
            project3D(rotateVec3(v, rx, ry, 0.25f), cx, cy, radius)
        }

        // Synapse edges with traveling signal impulses
        edges.forEachIndexed { idx, (a, b) ->
            val pa = projected[a]
            val pb = projected[b]
            val avgZ = (pa.z + pb.z) * 0.5f
            val depthAlpha = ((avgZ + 1.2f) / 2.3f).coerceIn(0.08f, 0.75f)
            val edgeColor = if (idx % 3 == 0) secondaryColor else primaryColor
            drawLine(
                color = edgeColor.copy(alpha = depthAlpha * (if (isActive) 0.85f else 0.55f)),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = if (isActive) 1.4f else 1.0f
            )

            // Animated impulse spark traveling along selected synapses when active
            if (isActive && idx % 5 == 0) {
                val t = ((pulsePhase + idx * 0.17f) % 1f)
                val sx = pa.x + (pb.x - pa.x) * t
                val sy = pa.y + (pb.y - pa.y) * t
                drawCircle(
                    color = Color.White.copy(alpha = depthAlpha),
                    radius = 2.1f,
                    center = Offset(sx, sy)
                )
            }
        }

        // Neural vertex nodes
        projected.forEachIndexed { idx, p ->
            val alpha = ((p.z + 1.2f) / 2.2f).coerceIn(0.16f, 1f)
            val nodeColor = if (idx % 4 == 0) secondaryColor else primaryColor
            drawGlowNode(
                center = Offset(p.x, p.y),
                radius = (1.5f + alpha * 1.4f) * (if (isActive) 1.12f else 1f),
                color = nodeColor,
                alpha = alpha
            )
        }
    }
}

// ── 4. VFS 3D Layered Storage Cube / Tesseract (VFS Explorer Card) ──────────

@Composable
fun VfsCube3DMatrix(
    usageFraction: Float,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    tertiaryColor: Color = MaterialTheme.colorScheme.tertiary,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val infiniteTransition = rememberInfiniteTransition(label = "vfs_cube_3d")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vfs_cube_spin"
    )

    val cubeData = remember {
        val outer = listOf(
            Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f),
            Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f)
        )
        val inner = outer.map { Vec3(it.x * 0.48f, it.y * 0.48f, it.z * 0.48f) }
        val edges = listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7
        )
        Triple(outer, inner, edges)
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "3D sandboxed virtual file system storage cube"
        }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.28f
        if (radius <= 1f) return@Canvas
        val rx = 0.52f + sin(spin * 0.5f) * 0.24f + tilt.pitch * 0.45f
        val ry = spin + tilt.roll * 0.65f
        val rz = 0.14f

        val (outer, inner, edges) = cubeData
        val projOuter = outer.map { project3D(rotateVec3(it, rx, ry, rz), cx, cy, radius) }
        val projInner = inner.map { project3D(rotateVec3(it, -rx * 0.8f, -ry * 1.2f, rz), cx, cy, radius) }

        // Soft core glow
        val glowRadius = (radius * 1.8f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryColor.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(cx, cy),
                radius = glowRadius
            ),
            radius = glowRadius,
            center = Offset(cx, cy)
        )

        // 4 Horizontal mount-layer slices inside the cube (/workspace, /projects, /tmp, /shared)
        val sliceColors = listOf(primaryColor, secondaryColor, tertiaryColor, primaryColor)
        for (layer in 0 until 4) {
            val yLevel = -0.68f + layer * 0.45f
            val layerSquare = listOf(
                Vec3(-0.82f, yLevel, -0.82f),
                Vec3(0.82f, yLevel, -0.82f),
                Vec3(0.82f, yLevel, 0.82f),
                Vec3(-0.82f, yLevel, 0.82f)
            ).map { project3D(rotateVec3(it, rx, ry, rz), cx, cy, radius) }

            val isFilled = (layer.toFloat() / 4f) <= usageFraction.coerceIn(0.18f, 1f)
            val sliceColor = sliceColors[layer]
            for (i in 0 until 4) {
                val p1 = layerSquare[i]
                val p2 = layerSquare[(i + 1) % 4]
                drawLine(
                    color = sliceColor.copy(alpha = if (isFilled) 0.52f else 0.18f),
                    start = Offset(p1.x, p1.y),
                    end = Offset(p2.x, p2.y),
                    strokeWidth = if (isFilled) 1.35f else 0.8f
                )
            }
        }

        // Tesseract struts connecting inner cube to outer cube
        for (i in 0 until 8) {
            val po = projOuter[i]
            val pi = projInner[i]
            drawLine(
                color = tertiaryColor.copy(alpha = 0.26f),
                start = Offset(po.x, po.y),
                end = Offset(pi.x, pi.y),
                strokeWidth = 0.9f
            )
        }

        // Inner rotating cube
        for ((a, b) in edges) {
            val pa = projInner[a]
            val pb = projInner[b]
            drawLine(
                color = secondaryColor.copy(alpha = 0.72f),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = 1.3f
            )
        }

        // Outer cube wireframe + glowing corner vertices
        for ((a, b) in edges) {
            val pa = projOuter[a]
            val pb = projOuter[b]
            val avgZ = (pa.z + pb.z) * 0.5f
            val alpha = ((avgZ + 1.6f) / 3.0f).coerceIn(0.24f, 0.96f)
            drawLine(
                color = primaryColor.copy(alpha = alpha),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = 1.6f,
                cap = StrokeCap.Round
            )
        }
        for (p in projOuter) {
            val alpha = ((p.z + 1.5f) / 2.8f).coerceIn(0.3f, 1f)
            drawGlowNode(Offset(p.x, p.y), 2.1f, primaryColor, alpha)
        }
    }
}

// ── 5. Security Shield 3D Crystal Prism (Privacy & Security Screens) ────────

@Composable
fun SecurityShield3DPrism(
    isProtected: Boolean,
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    tertiaryColor: Color = MaterialTheme.colorScheme.tertiary,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val infiniteTransition = rememberInfiniteTransition(label = "security_prism_3d")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "security_prism_spin"
    )

    val prismData = remember {
        val topApex = Vec3(0f, -1.18f, 0f)
        val bottomApex = Vec3(0f, 1.18f, 0f)
        val belt = List(6) { i ->
            val a = (i.toFloat() / 6f) * (2.0 * PI).toFloat()
            Vec3(cos(a) * 0.84f, -0.10f, sin(a) * 0.84f)
        }
        val verts = listOf(topApex, bottomApex) + belt
        val edges = mutableListOf<Pair<Int, Int>>()
        for (i in 0 until 6) {
            val idx = 2 + i
            val next = 2 + ((i + 1) % 6)
            edges.add(0 to idx)
            edges.add(1 to idx)
            edges.add(idx to next)
        }
        verts to edges.toList()
    }

    val mainColor = if (isProtected) secondaryColor else tertiaryColor
    val ringColor = if (isProtected) primaryColor else tertiaryColor

    Canvas(
        modifier = modifier.semantics {
            contentDescription = if (isProtected) "3D active security shield crystal" else "3D security shield standby"
        }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.34f
        if (radius <= 1f) return@Canvas
        val rx = 0.25f + tilt.pitch * 0.45f
        val ry = spin + tilt.roll * 0.7f

        val prismGlow = (radius * 1.45f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mainColor.copy(alpha = 0.30f), Color.Transparent),
                center = Offset(cx, cy),
                radius = prismGlow
            ),
            radius = prismGlow,
            center = Offset(cx, cy)
        )

        // Gyroscopic security halo ring
        val segments = 32
        var prev: Projected2D? = null
        for (s in 0..segments) {
            val theta = (s.toFloat() / segments) * (2.0 * PI).toFloat()
            val rot = rotateVec3(Vec3(cos(theta) * 1.24f, sin(theta) * 1.24f, 0f), 1.12f, -spin * 0.8f, 0.32f)
            val proj = project3D(rot, cx, cy, radius)
            if (prev != null) {
                val alpha = ((proj.z + 1.3f) / 2.5f).coerceIn(0.14f, 0.75f)
                drawLine(
                    color = ringColor.copy(alpha = alpha),
                    start = Offset(prev.x, prev.y),
                    end = Offset(proj.x, proj.y),
                    strokeWidth = 1.4f
                )
            }
            prev = proj
        }

        // Faceted shield crystal prism
        val (verts, edges) = prismData
        val proj = verts.map { project3D(rotateVec3(it, rx, ry, 0f), cx, cy, radius) }
        for ((a, b) in edges) {
            val pa = proj[a]
            val pb = proj[b]
            val avgZ = (pa.z + pb.z) * 0.5f
            val alpha = ((avgZ + 1.3f) / 2.4f).coerceIn(0.22f, 0.96f)
            drawLine(
                color = mainColor.copy(alpha = alpha),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = 1.7f,
                cap = StrokeCap.Round
            )
        }
        for (p in proj) {
            val alpha = ((p.z + 1.2f) / 2.2f).coerceIn(0.28f, 1f)
            drawGlowNode(Offset(p.x, p.y), 2.2f, mainColor, alpha)
        }
    }
}

// ── 6. Terminal 3D Undulating Wireframe Wave Grid (Playground & Connect) ────

@Composable
fun Terminal3DWaveGrid(
    primaryColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val infiniteTransition = rememberInfiniteTransition(label = "terminal_wave_3d")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "terminal_wave_phase"
    )

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "3D undulating holographic waveform mesh"
        }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height * 0.56f
        val scaleX = size.width * 0.34f
        val cols = 10
        val rows = 6

        val rx = 0.78f + tilt.pitch * 0.25f
        val ry = tilt.roll * 0.42f

        val grid = Array(rows) { r ->
            Array(cols) { c ->
                val nx = (c.toFloat() / (cols - 1) - 0.5f) * 2.4f
                val nz = (r.toFloat() / (rows - 1) - 0.5f) * 1.9f
                val waveY = (sin(nx * 2.1f + phase) * 0.22f + cos(nz * 2.5f - phase) * 0.18f)
                val rot = rotateVec3(Vec3(nx, waveY, nz), rx, ry, 0f)
                project3D(rot, cx, cy, scaleX, viewerDist = 4.2f)
            }
        }

        // Draw horizontal mesh curves
        for (r in 0 until rows) {
            val rowFactor = r.toFloat() / (rows - 1)
            val lineColor = if (r % 2 == 0) primaryColor else secondaryColor
            for (c in 0 until cols - 1) {
                val p1 = grid[r][c]
                val p2 = grid[r][c + 1]
                drawLine(
                    color = lineColor.copy(alpha = (0.18f + rowFactor * 0.48f)),
                    start = Offset(p1.x, p1.y),
                    end = Offset(p2.x, p2.y),
                    strokeWidth = 1.25f
                )
            }
        }

        // Draw vertical mesh curves + glowing crests
        for (c in 0 until cols) {
            for (r in 0 until rows - 1) {
                val p1 = grid[r][c]
                val p2 = grid[r + 1][c]
                drawLine(
                    color = primaryColor.copy(alpha = 0.26f),
                    start = Offset(p1.x, p1.y),
                    end = Offset(p2.x, p2.y),
                    strokeWidth = 1.0f
                )
            }
            val frontNode = grid[rows - 1][c]
            drawGlowNode(Offset(frontNode.x, frontNode.y), 1.8f, secondaryColor, 0.78f)
        }
    }
}

// ── 7. Compact 3D Signal Beacon (Header Bar & Compact Telemetry Badges) ─────

@Composable
fun SignalBeacon3D(
    color: Color,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "signal_beacon_3d")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (active) 2400 else 5800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "signal_beacon_spin"
    )

    Canvas(
        modifier = modifier.semantics {
            contentDescription = if (active) "3D active signal beacon" else "3D standby signal beacon"
        }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = size.minDimension * 0.40f
        if (radius <= 0.5f) return@Canvas

        // Dual spinning 3D gimbal rings
        for (ring in 0..1) {
            val rx = if (ring == 0) spin else -spin * 0.75f
            val ry = if (ring == 0) spin * 0.8f else spin * 1.15f
            val steps = 20
            var prev: Projected2D? = null
            for (s in 0..steps) {
                val t = (s.toFloat() / steps) * (2.0 * PI).toFloat()
                val rot = rotateVec3(Vec3(cos(t), sin(t), 0f), rx, ry, 0f)
                val proj = project3D(rot, cx, cy, radius)
                if (prev != null) {
                    val alpha = ((proj.z + 1.2f) / 2.2f).coerceIn(0.2f, 0.9f)
                    drawLine(
                        color = color.copy(alpha = alpha),
                        start = Offset(prev.x, prev.y),
                        end = Offset(proj.x, proj.y),
                        strokeWidth = 1.5f
                    )
                }
                prev = proj
            }
        }

        // Core glowing beacon dot
        drawGlowNode(Offset(cx, cy), radius * 0.28f, color, if (active) 1f else 0.7f)
    }
}
