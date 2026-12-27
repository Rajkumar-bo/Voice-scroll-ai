package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalGlassThemeStyle
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Blender Cycles / Eevee studio rendering primitives for Jetpack Compose.
 *
 * Implements lightweight, zero-recomposition GPU draw-phase effects that evoke
 * 3D software renders:
 * - Solidify + Bevel Modifier extrusion ledges & ambient occlusion contact shadows
 * - 3-Point Studio Lighting (top-left key light, cool fill, bottom-right Fresnel rim)
 * - Principled BSDF satin/metallic sheen gradients
 * - Faceted directional-shaded 3D geometry helpers (cubes, spheres, torus rings)
 */

/**
 * Computes a darker shaded extrusion wall color for a 3D slab edge, resembling
 * the side bevel of a Blender Solidify + Bevel mesh.
 */
internal fun blenderExtrusionWallColor(
    base: Color,
    accent: Color,
    isDark: Boolean
): Color {
    return if (isDark) {
        lerp(Color(0xFF03060E), lerp(base, accent, 0.28f), 0.58f)
    } else {
        lerp(Color(0xFF64748B), lerp(base, accent, 0.25f), 0.42f)
    }
}

/**
 * Renders a real extruded 3D thickness slab, soft ambient occlusion contact shadow,
 * 3-point studio rim bevel, and satin Principled BSDF sheen on any Card, Surface, or Panel.
 *
 * Reads tilt values strictly inside [drawBehind] / [drawWithContent] for 60–120fps scrolling.
 */
fun Modifier.blenderSolidSlab(
    cornerRadius: Dp = 20.dp,
    depthDp: Dp = 4.5.dp,
    accentColor: Color? = null,
    isDarkOverride: Boolean? = null,
    enableSheen: Boolean = true
): Modifier = composed {
    val tilt = LocalTilt3D.current
    val glass = LocalGlassThemeStyle.current
    val isDark = isDarkOverride ?: glass.isDark
    val resolvedAccent = accentColor ?: MaterialTheme.colorScheme.primary
    val baseSurface = MaterialTheme.colorScheme.surface
    val wallColor = blenderExtrusionWallColor(baseSurface, resolvedAccent, isDark)
    val keyLight = if (isDark) Color(0xFFF8FAFF) else Color.White
    val rimLight = lerp(resolvedAccent, Color(0xFF93C5FD), 0.35f)

    this
        .drawBehind {
            if (size.width <= 1f || size.height <= 1f) return@drawBehind
            val crPx = cornerRadius.toPx()
            val cr = CornerRadius(crPx, crPx)
            val depthPx = depthDp.toPx()
            val shiftX = (-tilt.roll * 2.2.dp.toPx()).coerceIn(-4.dp.toPx(), 4.dp.toPx())
            val shiftY = (tilt.pitch * 1.4.dp.toPx()).coerceIn(-2.dp.toPx(), 2.dp.toPx())

            // 1. Wide soft ambient occlusion contact shadow (grounded studio floor feel)
            drawRoundRect(
                color = if (isDark) Color.Black.copy(alpha = 0.46f) else Color(0xFF0F172A).copy(alpha = 0.14f),
                topLeft = Offset(shiftX * 1.15f, depthPx + 3.2.dp.toPx() + shiftY),
                size = Size(size.width, size.height),
                cornerRadius = cr
            )
            // 2. Tighter AO crevice shadow directly under the extrusion ledge
            drawRoundRect(
                color = if (isDark) Color.Black.copy(alpha = 0.56f) else Color(0xFF1E293B).copy(alpha = 0.18f),
                topLeft = Offset(shiftX * 0.6f, depthPx + 1.1.dp.toPx()),
                size = Size(size.width, size.height),
                cornerRadius = cr
            )
            // 3. Solidified 3D extrusion side/bottom wall (gives physical mesh thickness)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        lerp(wallColor, resolvedAccent, 0.24f).copy(alpha = if (isDark) 0.92f else 0.72f),
                        wallColor.copy(alpha = if (isDark) 0.96f else 0.80f)
                    )
                ),
                topLeft = Offset(shiftX * 0.35f, depthPx),
                size = Size(size.width, size.height),
                cornerRadius = cr
            )
            // 4. Crisp specular highlight thread along bottom-front bevel edge
            drawRoundRect(
                color = resolvedAccent.copy(alpha = if (isDark) 0.26f else 0.22f),
                topLeft = Offset(shiftX * 0.35f, depthPx - 0.5.dp.toPx()),
                size = Size(size.width, size.height),
                cornerRadius = cr,
                style = Stroke(width = 0.8.dp.toPx())
            )
        }
        .drawWithContent {
            drawContent()
            if (size.width <= 1f || size.height <= 1f) return@drawWithContent
            val crPx = cornerRadius.toPx()
            val cr = CornerRadius(crPx, crPx)

            if (enableSheen) {
                // 3-Point Studio Principled BSDF face wash: bright top-left key -> neutral -> cool rim bounce
                val lightX = size.width * (0.28f + tilt.roll * 0.28f)
                val lightY = size.height * (0.14f - tilt.pitch * 0.22f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            keyLight.copy(alpha = if (isDark) 0.11f else 0.32f),
                            resolvedAccent.copy(alpha = if (isDark) 0.055f else 0.07f),
                            Color.Transparent
                        ),
                        center = Offset(lightX, lightY),
                        radius = (size.maxDimension * 0.9f).coerceAtLeast(1f)
                    ),
                    cornerRadius = cr
                )
            }

            // Crisp beveled studio edge: bright white key catchlight top-left, colored Fresnel rim bottom-right
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        keyLight.copy(alpha = if (isDark) 0.36f else 0.82f),
                        resolvedAccent.copy(alpha = if (isDark) 0.16f else 0.22f),
                        Color.Transparent,
                        rimLight.copy(alpha = if (isDark) 0.34f else 0.30f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                ),
                cornerRadius = cr,
                style = Stroke(width = 1.25.dp.toPx())
            )
        }
}

/**
 * Molded tactile 3D keycap / sculpted hardware button effect reminiscent of Blender
 * studio UI mockups. Features a thick extruded bottom shadow lip that compresses smoothly
 * when pressed, without ever consuming pointer events or breaking clicks/scrolling.
 */
fun Modifier.blenderKeycapButton(
    cornerRadius: Dp = 14.dp,
    extrusionDp: Dp = 3.5.dp,
    accentColor: Color? = null
): Modifier = composed {
    val glass = LocalGlassThemeStyle.current
    val resolvedAccent = accentColor ?: MaterialTheme.colorScheme.primary
    val pressAnim = remember { Animatable(0f) }
    val animScope = rememberCoroutineScope()

    this
        .pointerInput(Unit) {
            val slop = viewConfiguration.touchSlop
            awaitPointerEventScope {
                var trackingId: androidx.compose.ui.input.pointer.PointerId? = null
                var downPos = Offset.Zero
                var depressed = false
                var cancelled = false

                fun animateDown(isDown: Boolean) {
                    if (depressed == isDown) return
                    depressed = isDown
                    animScope.launch {
                        pressAnim.animateTo(
                            targetValue = if (isDown) 1f else 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = if (isDown) Spring.StiffnessHigh else Spring.StiffnessMedium
                            )
                        )
                    }
                }

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val active = if (trackingId == null) {
                        event.changes.firstOrNull { it.pressed && !it.isConsumed }
                    } else {
                        event.changes.firstOrNull { it.id == trackingId }
                    }
                    if (active == null || !active.pressed) {
                        trackingId = null
                        cancelled = false
                        animateDown(false)
                        continue
                    }
                    if (trackingId == null) {
                        trackingId = active.id
                        downPos = active.position
                        cancelled = false
                        animateDown(true)
                    } else if (!cancelled) {
                        val dist = hypot(active.position.x - downPos.x, active.position.y - downPos.y)
                        if (active.isConsumed || dist > slop) {
                            cancelled = true
                            animateDown(false)
                        }
                    }
                }
            }
        }
        .drawBehind {
            if (size.width <= 1f || size.height <= 1f) return@drawBehind
            val p = pressAnim.value.coerceIn(0f, 1f)
            val remain = 1f - p * 0.78f
            val lipPx = extrusionDp.toPx() * remain
            val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())

            // Ambient contact shadow
            drawRoundRect(
                color = Color.Black.copy(alpha = (if (glass.isDark) 0.42f else 0.16f) * remain),
                topLeft = Offset(0f, lipPx + 1.8.dp.toPx() * remain),
                size = size,
                cornerRadius = cr
            )
            // Solid extruded bottom keycap wall
            drawRoundRect(
                color = lerp(Color(0xFF020617), resolvedAccent, if (glass.isDark) 0.34f else 0.52f)
                    .copy(alpha = if (glass.isDark) 0.90f else 0.75f),
                topLeft = Offset(0f, lipPx),
                size = size,
                cornerRadius = cr
            )
        }
        .graphicsLayer {
            val p = pressAnim.value.coerceIn(0f, 1f)
            translationY = extrusionDp.toPx() * 0.65f * p
            val s = 1f - p * 0.025f
            scaleX = s
            scaleY = s
        }
        .drawWithContent {
            drawContent()
            if (size.width <= 1f || size.height <= 1f) return@drawWithContent
            val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
            // Crisp specular studio bevel across top half of molded keycap
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (glass.isDark) 0.24f else 0.46f),
                        Color.Transparent,
                        Color.Black.copy(alpha = if (glass.isDark) 0.18f else 0.06f)
                    )
                ),
                cornerRadius = cr
            )
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (glass.isDark) 0.38f else 0.72f),
                        resolvedAccent.copy(alpha = 0.26f),
                        Color.Transparent
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                ),
                cornerRadius = cr,
                style = Stroke(width = 1.dp.toPx())
            )
        }
}

/**
 * Styles global top header bars and bottom navigation docks like machined
 * Blender 3D studio hardware decks with beveled top/bottom specular edges and
 * grounded depth shadow.
 */
fun Modifier.blenderStudioChromeBar(
    isTopBar: Boolean = true,
    accentColor: Color? = null
): Modifier = composed {
    val glass = LocalGlassThemeStyle.current
    val accent = accentColor ?: MaterialTheme.colorScheme.primary
    val isDark = glass.isDark

    this.drawWithContent {
        drawContent()
        if (size.width <= 1f || size.height <= 1f) return@drawWithContent
        val strokePx = 1.2.dp.toPx()

        // Subtle studio metallic top-to-bottom sheen wash
        drawRect(
            brush = Brush.verticalGradient(
                colors = if (isTopBar) {
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.09f else 0.38f),
                        Color.Transparent,
                        Color.Black.copy(alpha = if (isDark) 0.24f else 0.05f)
                    )
                } else {
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.11f else 0.44f),
                        accent.copy(alpha = if (isDark) 0.04f else 0.05f),
                        Color.Black.copy(alpha = if (isDark) 0.22f else 0.06f)
                    )
                }
            )
        )

        // Beveled specular rim lip
        val edgeY = if (isTopBar) size.height - strokePx * 0.5f else strokePx * 0.5f
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    accent.copy(alpha = if (isDark) 0.52f else 0.38f),
                    Color.White.copy(alpha = if (isDark) 0.55f else 0.85f),
                    accent.copy(alpha = if (isDark) 0.52f else 0.38f),
                    Color.Transparent
                )
            ),
            start = Offset(0f, edgeY),
            end = Offset(size.width, edgeY),
            strokeWidth = strokePx
        )

        // Contact shadow line outside the bevel
        val shadowY = if (isTopBar) size.height - 2.dp.toPx() else 2.dp.toPx()
        drawLine(
            color = Color.Black.copy(alpha = if (isDark) 0.32f else 0.08f),
            start = Offset(0f, shadowY),
            end = Offset(size.width, shadowY),
            strokeWidth = 1.dp.toPx()
        )
    }
}

/**
 * Draws a ray-traced-look shaded 3D sphere using Phong/Blinn-style 3-point studio lighting:
 * softbox key highlight, subsurface terminator falloff, Fresnel rim bounce, and optional AO shadow.
 */
internal fun DrawScope.drawBlenderShadedSphere(
    center: Offset,
    radius: Float,
    baseColor: Color,
    rimColor: Color = Color(0xFF93C5FD),
    alpha: Float = 1f,
    castShadowOffset: Offset? = null
) {
    if (radius <= 0.5f) return
    val a = alpha.coerceIn(0f, 1f)

    // Contact / ambient occlusion shadow
    if (castShadowOffset != null) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.34f * a),
                    Color.Transparent
                ),
                center = center + castShadowOffset,
                radius = radius * 1.18f
            ),
            radius = radius * 1.18f,
            center = center + castShadowOffset
        )
    }

    // Core diffuse + subsurface shading (top-left studio key light)
    val litColor = lerp(baseColor, Color.White, 0.52f)
    val darkCore = lerp(baseColor, Color(0xFF040814), 0.72f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                litColor.copy(alpha = a),
                baseColor.copy(alpha = a),
                darkCore.copy(alpha = a)
            ),
            center = Offset(center.x - radius * 0.34f, center.y - radius * 0.36f),
            radius = radius * 1.48f
        ),
        radius = radius,
        center = center
    )

    // Fresnel bounce rim light on lower-right limb
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.Transparent,
                Color.Transparent,
                rimColor.copy(alpha = 0.52f * a)
            ),
            center = Offset(center.x - radius * 0.14f, center.y - radius * 0.18f),
            radius = radius * 1.04f
        ),
        radius = radius,
        center = center
    )

    // Crisp rectangular/elliptical softbox specular catchlight
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.88f * a),
                Color.White.copy(alpha = 0.18f * a),
                Color.Transparent
            ),
            center = Offset(center.x - radius * 0.32f, center.y - radius * 0.34f),
            radius = radius * 0.42f
        ),
        radius = radius * 0.38f,
        center = Offset(center.x - radius * 0.32f, center.y - radius * 0.34f)
    )
}

private data class BlenderVec3(val x: Float, val y: Float, val z: Float)

private fun BlenderVec3.rotate(rx: Float, ry: Float, rz: Float): BlenderVec3 {
    val cx = cos(rx); val sx = sin(rx)
    val y1 = y * cx - z * sx
    val z1 = y * sx + z * cx
    val cy = cos(ry); val sy = sin(ry)
    val x2 = x * cy + z1 * sy
    val z2 = -x * sy + z1 * cy
    val cz = cos(rz); val sz = sin(rz)
    return BlenderVec3(x2 * cz - y1 * sz, x2 * sz + y1 * cz, z2)
}

private fun BlenderVec3.cross(other: BlenderVec3): BlenderVec3 = BlenderVec3(
    x = y * other.z - z * other.y,
    y = z * other.x - x * other.z,
    z = x * other.y - y * other.x
)

private fun BlenderVec3.dot(other: BlenderVec3): Float = x * other.x + y * other.y + z * other.z

private fun BlenderVec3.normalized(): BlenderVec3 {
    val len = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-5f)
    return BlenderVec3(x / len, y / len, z / len)
}

private val CUBE_VERTS = listOf(
    BlenderVec3(-1f, -1f, -1f), BlenderVec3(1f, -1f, -1f),
    BlenderVec3(1f, 1f, -1f), BlenderVec3(-1f, 1f, -1f),
    BlenderVec3(-1f, -1f, 1f), BlenderVec3(1f, -1f, 1f),
    BlenderVec3(1f, 1f, 1f), BlenderVec3(-1f, 1f, 1f)
)

private val CUBE_FACES = listOf(
    intArrayOf(0, 3, 2, 1), // back
    intArrayOf(4, 5, 6, 7), // front
    intArrayOf(0, 1, 5, 4), // top
    intArrayOf(2, 3, 7, 6), // bottom
    intArrayOf(0, 4, 7, 3), // left
    intArrayOf(1, 2, 6, 5)  // right
)

private val STUDIO_KEY_LIGHT = BlenderVec3(-0.48f, -0.62f, 0.62f).normalized()
private val STUDIO_RIM_LIGHT = BlenderVec3(0.55f, 0.42f, -0.72f).normalized()

/**
 * Draws a true solid flat-shaded 3D cube (Blender default cube homage!) with
 * backface culling, Lambert directional shading, rim bounce, and crisp beveled wireframe edges.
 */
internal fun DrawScope.drawBlenderShadedCube(
    center: Offset,
    halfSize: Float,
    rx: Float,
    ry: Float,
    rz: Float,
    baseColor: Color,
    rimColor: Color,
    alpha: Float = 0.85f
) {
    if (halfSize <= 1f) return
    val a = alpha.coerceIn(0f, 1f)
    val viewerDist = 4.2f

    val transformed = CUBE_VERTS.map { it.rotate(rx, ry, rz) }
    val projected = transformed.map { v ->
        val p = viewerDist / (viewerDist - v.z).coerceAtLeast(0.8f)
        Offset(center.x + v.x * halfSize * p, center.y + v.y * halfSize * p)
    }

    // Sort visible faces back-to-front (painter's algorithm)
    val visibleFaces = CUBE_FACES.mapNotNull { face ->
        val v0 = transformed[face[0]]
        val v1 = transformed[face[1]]
        val v2 = transformed[face[2]]
        val e1 = BlenderVec3(v1.x - v0.x, v1.y - v0.y, v1.z - v0.z)
        val e2 = BlenderVec3(v2.x - v0.x, v2.y - v0.y, v2.z - v0.z)
        val normal = e1.cross(e2).normalized()
        // Keep faces oriented toward viewer (+Z in right-handed projected view)
        if (normal.z <= -0.05f) return@mapNotNull null
        val avgZ = face.sumOf { transformed[it].z.toDouble() }.toFloat() / 4f
        Triple(face, normal, avgZ)
    }.sortedBy { it.third }

    for ((face, normal, _) in visibleFaces) {
        val diff = max(0f, normal.dot(STUDIO_KEY_LIGHT))
        val rim = max(0f, normal.dot(STUDIO_RIM_LIGHT))
        val spec = max(0f, normal.dot(BlenderVec3(-0.32f, -0.45f, 0.83f).normalized()))
        val specTight = spec * spec * spec * spec

        val shadeBase = lerp(
            lerp(Color(0xFF060B18), baseColor, 0.36f),
            lerp(baseColor, Color.White, 0.42f),
            (0.22f + diff * 0.78f).coerceIn(0f, 1f)
        )
        val withRim = lerp(shadeBase, rimColor, (rim * 0.40f).coerceIn(0f, 0.45f))
        val finalColor = lerp(withRim, Color.White, (specTight * 0.45f).coerceIn(0f, 0.50f))

        val path = Path().apply {
            val p0 = projected[face[0]]
            moveTo(p0.x, p0.y)
            for (i in 1..3) {
                val pi = projected[face[i]]
                lineTo(pi.x, pi.y)
            }
            close()
        }

        drawPath(path = path, color = finalColor.copy(alpha = a))
        // Crisp Blender bevel edge catchlight
        drawPath(
            path = path,
            color = lerp(rimColor, Color.White, diff * 0.7f).copy(alpha = (0.48f * a).coerceIn(0f, 0.9f)),
            style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

/**
 * Draws a tilted 3D glossy shaded torus ring using depth-sorted ribbon segments.
 */
internal fun DrawScope.drawBlenderShadedTorus(
    center: Offset,
    majorRadius: Float,
    tubeRadius: Float,
    rx: Float,
    ry: Float,
    rz: Float,
    baseColor: Color,
    highlightColor: Color = Color.White,
    alpha: Float = 0.72f
) {
    if (majorRadius <= 2f) return
    val a = alpha.coerceIn(0f, 1f)
    val segs = 32
    val viewerDist = 4.2f

    data class TorusSeg(val p0: Offset, val p1: Offset, val z: Float, val light: Float)
    val segments = ArrayList<TorusSeg>(segs)
    for (i in 0 until segs) {
        val t0 = (i.toFloat() / segs) * (2.0 * PI).toFloat()
        val t1 = ((i + 1).toFloat() / segs) * (2.0 * PI).toFloat()
        val v0 = BlenderVec3(cos(t0), sin(t0), 0f).rotate(rx, ry, rz)
        val v1 = BlenderVec3(cos(t1), sin(t1), 0f).rotate(rx, ry, rz)
        val s0 = viewerDist / (viewerDist - v0.z * 0.7f).coerceAtLeast(1f)
        val s1 = viewerDist / (viewerDist - v1.z * 0.7f).coerceAtLeast(1f)
        val p0 = Offset(center.x + v0.x * majorRadius * s0, center.y + v0.y * majorRadius * s0)
        val p1 = Offset(center.x + v1.x * majorRadius * s1, center.y + v1.y * majorRadius * s1)
        val mid = BlenderVec3((v0.x + v1.x) * 0.5f, (v0.y + v1.y) * 0.5f, (v0.z + v1.z) * 0.5f).normalized()
        val l = (0.35f + max(0f, mid.dot(STUDIO_KEY_LIGHT)) * 0.65f).coerceIn(0.1f, 1f)
        segments.add(TorusSeg(p0, p1, (v0.z + v1.z) * 0.5f, l))
    }

    segments.sortBy { it.z }
    for (seg in segments) {
        val bodyCol = lerp(Color(0xFF0A1224), baseColor, seg.light)
        val depthAlpha = (a * (0.45f + (seg.z + 1f) * 0.28f)).coerceIn(0.12f, a)
        // Outer shaded tube
        drawLine(
            color = bodyCol.copy(alpha = depthAlpha),
            start = seg.p0,
            end = seg.p1,
            strokeWidth = tubeRadius * 2f,
            cap = StrokeCap.Round
        )
        // Top specular sheen thread running along the tube
        if (seg.light > 0.45f) {
            drawLine(
                color = highlightColor.copy(alpha = (depthAlpha * (seg.light - 0.3f) * 0.85f).coerceIn(0f, 0.75f)),
                start = Offset(seg.p0.x - tubeRadius * 0.24f, seg.p0.y - tubeRadius * 0.24f),
                end = Offset(seg.p1.x - tubeRadius * 0.24f, seg.p1.y - tubeRadius * 0.24f),
                strokeWidth = (tubeRadius * 0.62f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
        }
    }
}
