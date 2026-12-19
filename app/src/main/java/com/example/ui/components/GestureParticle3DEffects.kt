package com.example.ui.components

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.service.GesturePoint
import com.example.service.GestureVisualEvent
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

private const val GOLDEN_ANGLE_RAD = 2.3999632f

/**
 * Lightweight projected 2D point carrying 3D depth scale for zero-allocation spark rendering.
 */
data class ProjectedSpark(
    val x: Float,
    val y: Float,
    val scale: Float,
    val visible: Boolean
)

/**
 * Converts a [GesturePoint] into normalized `[0f, 1f]` screen coordinates safely,
 * handling both real screen-pixel coordinates and already-normalized edge cases.
 */
fun normalizeGestureEventPoint(
    pt: GesturePoint,
    event: GestureVisualEvent,
    fallbackW: Float,
    fallbackH: Float
): Offset {
    val sw = event.screenWidth.takeIf { it > 1 }?.toFloat() ?: fallbackW.coerceAtLeast(1f)
    val sh = event.screenHeight.takeIf { it > 1 }?.toFloat() ?: fallbackH.coerceAtLeast(1f)
    val nx = if (event.screenWidth <= 1 && pt.x in 0f..1.05f) pt.x else pt.x / sw
    val ny = if (event.screenHeight <= 1 && pt.y in 0f..1.05f) pt.y else pt.y / sh
    return Offset(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
}

/**
 * Bounded, GC-friendly particle and ripple field for live user touch/drag gestures
 * across screen mirrors. Animations run only while alive items exist (zero idle CPU).
 */
@Stable
class GestureParticleField(
    private val maxParticles: Int = 96,
    private val maxRipples: Int = 14
) {
    class TouchParticle3D(
        var x: Float,
        var y: Float,
        var z: Float,
        var vx: Float,
        var vy: Float,
        var vz: Float,
        val bornMs: Long,
        val lifeMs: Long,
        val radius: Float,
        val color: Color,
        val gravityZ: Float
    )

    class TouchRipple3D(
        val x: Float,
        val y: Float,
        val bornMs: Long,
        val lifeMs: Long,
        val maxRadius: Float,
        val color: Color,
        val ringCount: Int,
        val perspectiveAspect: Float
    )

    private val particles = ArrayList<TouchParticle3D>(maxParticles)
    private val ripples = ArrayList<TouchRipple3D>(maxRipples)
    private var seedCounter = 1

    /**
     * Incremented ONLY when transitioning from idle -> active so Compose wakes its
     * `LaunchedEffect` animation loop without recomposing on every emitted drag frame.
     */
    var wakeSignal by mutableIntStateOf(0)
        private set

    fun hasAlive(nowMs: Long): Boolean {
        return particles.any { nowMs - it.bornMs < it.lifeMs } ||
            ripples.any { nowMs - it.bornMs < it.lifeMs }
    }

    fun pruneExpired(nowMs: Long) {
        particles.removeAll { nowMs - it.bornMs >= it.lifeMs }
        ripples.removeAll { nowMs - it.bornMs >= it.lifeMs }
    }

    fun emitTapBurst(
        x: Float,
        y: Float,
        color: Color,
        secondaryColor: Color,
        nowMs: Long = System.currentTimeMillis(),
        maxRippleRadius: Float = 88f,
        sparkCount: Int = 18,
        perspectiveAspect: Float = 0.88f
    ) {
        val wasEmpty = particles.isEmpty() && ripples.isEmpty()
        if (ripples.size >= maxRipples) ripples.removeAt(0)
        ripples.add(
            TouchRipple3D(
                x = x,
                y = y,
                bornMs = nowMs,
                lifeMs = 820L,
                maxRadius = maxRippleRadius.coerceAtLeast(36f),
                color = color,
                ringCount = 3,
                perspectiveAspect = perspectiveAspect.coerceIn(0.45f, 1f)
            )
        )

        val baseSeed = seedCounter++ * 17
        for (i in 0 until sparkCount) {
            if (particles.size >= maxParticles) particles.removeAt(0)
            val hash = ((baseSeed + i * 31) and 0x7FFFFFFF)
            val angle = i * GOLDEN_ANGLE_RAD + (hash % 17) * 0.04f
            val speed = 0.09f + ((hash % 100) / 100f) * 0.17f // px per ms
            val liftZ = 0.08f + (((hash / 7) % 100) / 100f) * 0.14f
            val pColor = if (i % 3 == 0) secondaryColor else color
            particles.add(
                TouchParticle3D(
                    x = x,
                    y = y,
                    z = 4f,
                    vx = cos(angle) * speed,
                    vy = sin(angle) * speed,
                    vz = liftZ,
                    bornMs = nowMs,
                    lifeMs = 460L + (hash % 280),
                    radius = 2.6f + ((hash / 13) % 100) / 100f * 2.8f,
                    color = pColor,
                    gravityZ = 0.00032f
                )
            )
        }
        if (wasEmpty) wakeSignal++
    }

    fun emitTrailSparks(
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        color: Color,
        secondaryColor: Color,
        nowMs: Long = System.currentTimeMillis(),
        count: Int = 3
    ) {
        val wasEmpty = particles.isEmpty() && ripples.isEmpty()
        val dist = hypot(dx, dy).coerceAtLeast(1f)
        val dirX = dx / dist
        val dirY = dy / dist
        val perpX = -dirY
        val perpY = dirX

        val baseSeed = seedCounter++ * 29
        for (i in 0 until count) {
            if (particles.size >= maxParticles) particles.removeAt(0)
            val hash = ((baseSeed + i * 43) and 0x7FFFFFFF)
            val spread = (((hash % 200) / 100f) - 1f) * 0.085f
            val driftBack = -0.02f - ((hash / 11) % 60) / 1000f
            val jitterT = (hash % 100) / 100f
            val sx = x - dx * jitterT * 0.55f
            val sy = y - dy * jitterT * 0.55f
            val pColor = when (i % 3) {
                0 -> Color.White
                1 -> secondaryColor
                else -> color
            }
            particles.add(
                TouchParticle3D(
                    x = sx,
                    y = sy,
                    z = 2f + (hash % 12),
                    vx = dirX * driftBack + perpX * spread,
                    vy = dirY * driftBack + perpY * spread,
                    vz = 0.03f + ((hash / 5) % 80) / 1000f,
                    bornMs = nowMs,
                    lifeMs = 340L + (hash % 260),
                    radius = 2.0f + ((hash / 19) % 100) / 100f * 2.6f,
                    color = pColor,
                    gravityZ = 0.00018f
                )
            )
        }
        if (wasEmpty) wakeSignal++
    }

    fun emitSubtleRipple(
        x: Float,
        y: Float,
        color: Color,
        nowMs: Long = System.currentTimeMillis(),
        maxRippleRadius: Float = 52f,
        perspectiveAspect: Float = 0.88f
    ) {
        val wasEmpty = particles.isEmpty() && ripples.isEmpty()
        if (ripples.size >= maxRipples) ripples.removeAt(0)
        ripples.add(
            TouchRipple3D(
                x = x,
                y = y,
                bornMs = nowMs,
                lifeMs = 540L,
                maxRadius = maxRippleRadius.coerceAtLeast(24f),
                color = color,
                ringCount = 2,
                perspectiveAspect = perspectiveAspect.coerceIn(0.45f, 1f)
            )
        )
        if (wasEmpty) wakeSignal++
    }

    fun snapshotParticles(): List<TouchParticle3D> = particles
    fun snapshotRipples(): List<TouchRipple3D> = ripples
}

/**
 * Draws all live interactive touch ripples and depth-scaled glowing 3D particle sparks.
 */
fun DrawScope.drawInteractiveGestureField(
    field: GestureParticleField,
    nowMs: Long
) {
    // 1. Expanding volumetric ripple shockwaves
    val ripples = field.snapshotRipples()
    for (i in 0 until ripples.size) {
        val r = ripples[i]
        val elapsed = nowMs - r.bornMs
        if (elapsed < 0L || elapsed >= r.lifeMs) continue
        val t = (elapsed.toFloat() / r.lifeMs.toFloat()).coerceIn(0f, 1f)
        val fade = (1f - t).pow(1.25f)

        // Central luminous flash burst
        val flashRadius = (r.maxRadius * (0.28f + 0.55f * (1f - (1f - t) * (1f - t)))).coerceAtLeast(2f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.42f * fade * fade).coerceIn(0f, 1f)),
                    r.color.copy(alpha = (0.34f * fade).coerceIn(0f, 1f)),
                    Color.Transparent
                ),
                center = Offset(r.x, r.y),
                radius = flashRadius
            ),
            radius = flashRadius,
            center = Offset(r.x, r.y)
        )

        // Concentric perspective-foreshortened glowing rings
        for (ringIdx in 0 until r.ringCount) {
            val delay = ringIdx * 0.18f
            val rt = ((t - delay) / (1f - delay)).coerceIn(0f, 1f)
            if (rt <= 0f) continue
            val eased = 1f - (1f - rt) * (1f - rt) * (1f - rt)
            val rx = 6f + r.maxRadius * eased
            val ry = rx * r.perspectiveAspect
            val ringAlpha = ((1f - rt) * (1f - rt * 0.2f)).coerceIn(0f, 1f)
            val strokeW = (4.2f - ringIdx * 0.9f) * (1f - rt * 0.45f)

            // Outer bloom ring
            drawOval(
                color = r.color.copy(alpha = (ringAlpha * 0.34f).coerceIn(0f, 1f)),
                topLeft = Offset(r.x - rx, r.y - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = (strokeW * 2.8f).coerceAtLeast(1.6f))
            )
            // Crisp neon core ring
            drawOval(
                color = r.color.copy(alpha = (ringAlpha * 0.92f).coerceIn(0f, 1f)),
                topLeft = Offset(r.x - rx, r.y - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = strokeW.coerceAtLeast(1.1f))
            )
            if (ringIdx == 0) {
                drawOval(
                    color = Color.White.copy(alpha = (ringAlpha * 0.55f).coerceIn(0f, 1f)),
                    topLeft = Offset(r.x - rx, r.y - ry),
                    size = Size(rx * 2f, ry * 2f),
                    style = Stroke(width = (strokeW * 0.38f).coerceAtLeast(0.7f))
                )
            }
        }
    }

    // 2. Depth-scaled 3D glowing spark particles with comet velocity streaks
    val particles = field.snapshotParticles()
    for (i in 0 until particles.size) {
        val p = particles[i]
        val elapsed = nowMs - p.bornMs
        if (elapsed < 0L || elapsed >= p.lifeMs) continue
        val dt = elapsed.toFloat()
        val lifeT = (dt / p.lifeMs.toFloat()).coerceIn(0f, 1f)
        val alpha = (1f - lifeT).pow(1.35f)

        // Subtle aerodynamic drag + parabolic Z arc
        val dragFactor = (1f - lifeT * 0.45f)
        val px = p.x + p.vx * dt * dragFactor
        val py = p.y + p.vy * dt * dragFactor - (p.vz * dt * 0.25f) // subtle screen-up float
        val pz = (p.z + p.vz * dt - 0.5f * p.gravityZ * dt * dt).coerceAtLeast(0f)
        val depthScale = (1f + pz * 0.022f).coerceIn(0.85f, 1.85f)
        val r = (p.radius * depthScale * (1f - lifeT * 0.42f)).coerceAtLeast(0.9f)

        // Glowing streak tail
        val tailX = px - p.vx * 26f
        val tailY = py - p.vy * 26f + p.vz * 6f
        drawLine(
            color = p.color.copy(alpha = (alpha * 0.55f).coerceIn(0f, 1f)),
            start = Offset(tailX, tailY),
            end = Offset(px, py),
            strokeWidth = (r * 0.95f).coerceAtLeast(1f),
            cap = StrokeCap.Round
        )

        // Outer soft bloom halo
        drawCircle(
            color = p.color.copy(alpha = (alpha * 0.30f).coerceIn(0f, 1f)),
            radius = r * 2.8f,
            center = Offset(px, py)
        )
        // Saturated neon body
        drawCircle(
            color = p.color.copy(alpha = (alpha * 0.88f).coerceIn(0f, 1f)),
            radius = r * 1.15f,
            center = Offset(px, py)
        )
        // White-hot spark core
        drawCircle(
            color = Color.White.copy(alpha = (alpha * 0.95f).coerceIn(0f, 1f)),
            radius = (r * 0.52f).coerceAtLeast(0.6f),
            center = Offset(px, py)
        )
    }
}

/**
 * Deterministic, zero-allocation 3D volumetric spark fountain bursting outward and upward (+Z)
 * from a gesture point projected onto the 3D spatial phone replica.
 */
fun DrawScope.drawDeterministicParticleBurst3D(
    seed: Int,
    originNormX: Float,
    originNormY: Float,
    baseZ: Float,
    progress: Float,
    fadeTail: Float,
    primaryColor: Color,
    accentColor: Color,
    sparkCount: Int = 16,
    spreadNorm: Float = 0.22f,
    maxLiftZ: Float = 42f,
    project: (normX: Float, normY: Float, zOffset: Float) -> ProjectedSpark
) {
    val t = progress.coerceIn(0f, 1f)
    val baseAlpha = fadeTail.coerceIn(0f, 1f)
    if (baseAlpha <= 0.01f) return

    for (i in 0 until sparkCount) {
        val h = ((seed * 131 + i * 7919) and 0x7FFFFFFF)
        val angle = i * GOLDEN_ANGLE_RAD + (h % 31) * 0.05f
        val speedMul = 0.55f + ((h % 100) / 100f) * 0.65f
        val delay = (i % 4) * 0.05f
        val localT = ((t - delay) / (1f - delay)).coerceIn(0f, 1f)
        if (localT <= 0.01f) continue

        val easeOut = 1f - (1f - localT) * (1f - localT)
        val rNorm = spreadNorm * speedMul * easeOut
        val nx = originNormX + cos(angle) * rNorm
        // Account for typical phone aspect ~0.46 so bursts look circular in 3D space
        val ny = originNormY + sin(angle) * rNorm * 0.46f
        val liftZ = baseZ + maxLiftZ * (4f * localT * (1f - localT * 0.85f)) * (0.65f + 0.35f * speedMul)

        val p = project(nx, ny, liftZ)
        if (!p.visible) continue

        // Trail point slightly behind along trajectory
        val prevT = (localT - 0.14f).coerceAtLeast(0f)
        val prevEase = 1f - (1f - prevT) * (1f - prevT)
        val prevRNorm = spreadNorm * speedMul * prevEase
        val pPrev = project(
            originNormX + cos(angle) * prevRNorm,
            originNormY + sin(angle) * prevRNorm * 0.46f,
            baseZ + maxLiftZ * (4f * prevT * (1f - prevT * 0.85f)) * (0.65f + 0.35f * speedMul)
        )

        val sparkAlpha = ((1f - localT * 0.72f) * baseAlpha).coerceIn(0f, 1f)
        val sparkColor = when (i % 3) {
            0 -> Color.White
            1 -> accentColor
            else -> primaryColor
        }
        val radius = ((2.2f + (h % 3) * 0.9f) * p.scale * (1f - localT * 0.42f)).coerceAtLeast(0.8f)

        if (pPrev.visible) {
            drawLine(
                color = primaryColor.copy(alpha = (sparkAlpha * 0.52f).coerceIn(0f, 1f)),
                start = Offset(pPrev.x, pPrev.y),
                end = Offset(p.x, p.y),
                strokeWidth = (radius * 0.95f).coerceAtLeast(0.9f),
                cap = StrokeCap.Round
            )
        }
        drawCircle(
            color = sparkColor.copy(alpha = (sparkAlpha * 0.32f).coerceIn(0f, 1f)),
            radius = radius * 2.6f,
            center = Offset(p.x, p.y)
        )
        drawCircle(
            color = sparkColor.copy(alpha = (sparkAlpha * 0.92f).coerceIn(0f, 1f)),
            radius = radius,
            center = Offset(p.x, p.y)
        )
        drawCircle(
            color = Color.White.copy(alpha = (sparkAlpha * 0.92f).coerceIn(0f, 1f)),
            radius = (radius * 0.48f).coerceAtLeast(0.6f),
            center = Offset(p.x, p.y)
        )
    }
}

/**
 * Deterministic, zero-allocation 3D volumetric concentric ripple rings + rising light pillar
 * projected accurately onto the 3D phone glass plane.
 */
fun DrawScope.drawVolumetricRipple3D(
    originNormX: Float,
    originNormY: Float,
    baseZ: Float,
    progress: Float,
    fadeTail: Float,
    color: Color,
    accentColor: Color,
    ringCount: Int = 3,
    maxRadiusNormX: Float = 0.24f,
    aspectRatioY: Float = 0.46f,
    project: (normX: Float, normY: Float, zOffset: Float) -> ProjectedSpark
) {
    val baseAlpha = fadeTail.coerceIn(0f, 1f)
    if (baseAlpha <= 0.01f) return
    val pCenter = project(originNormX, originNormY, baseZ)
    if (!pCenter.visible) return

    // Rising vertical holographic light beacon
    val pillarTop = project(originNormX, originNormY, baseZ + 28f * (0.35f + 0.65f * progress))
    if (pillarTop.visible) {
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.75f * baseAlpha).coerceIn(0f, 1f)),
                    color.copy(alpha = (0.45f * baseAlpha).coerceIn(0f, 1f)),
                    Color.Transparent
                ),
                start = Offset(pCenter.x, pCenter.y),
                end = Offset(pillarTop.x, pillarTop.y)
            ),
            start = Offset(pCenter.x, pCenter.y),
            end = Offset(pillarTop.x, pillarTop.y),
            strokeWidth = (3.4f * pCenter.scale).coerceAtLeast(1.4f),
            cap = StrokeCap.Round
        )
    }

    // Measure projected semi-axes from 3D phone surface so ripples tilt naturally with perspective
    val segments = 20
    for (r in 0 until ringCount) {
        val delay = r * 0.22f
        val rt = ((progress - delay) / (1f - delay).coerceAtLeast(0.2f)).coerceIn(0f, 1f)
        if (rt <= 0.01f) continue
        val eased = 1f - (1f - rt) * (1f - rt)
        val rNormX = maxRadiusNormX * eased
        val rNormY = rNormX * aspectRatioY
        val zLift = baseZ + r * 4.5f + eased * 6f
        val ringAlpha = ((1f - rt * 0.78f) * baseAlpha).coerceIn(0f, 1f)
        val ringColor = if (r % 2 == 0) color else accentColor

        val path = androidx.compose.ui.graphics.Path()
        var started = false
        for (s in 0..segments) {
            val theta = (s.toFloat() / segments.toFloat()) * (2f * PI.toFloat())
            val p = project(
                originNormX + cos(theta) * rNormX,
                originNormY + sin(theta) * rNormY,
                zLift
            )
            if (!p.visible) continue
            if (!started) {
                path.moveTo(p.x, p.y)
                started = true
            } else {
                path.lineTo(p.x, p.y)
            }
        }
        if (started) {
            path.close()
            drawPath(
                path = path,
                color = ringColor.copy(alpha = (ringAlpha * 0.30f).coerceIn(0f, 1f)),
                style = Stroke(width = (5.2f * pCenter.scale).coerceAtLeast(2f))
            )
            drawPath(
                path = path,
                color = ringColor.copy(alpha = (ringAlpha * 0.92f).coerceIn(0f, 1f)),
                style = Stroke(width = (2.1f * pCenter.scale).coerceAtLeast(1.1f))
            )
        }
    }

    // Glowing impact bloom + hot white core
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.70f * baseAlpha).coerceIn(0f, 1f)),
                color.copy(alpha = (0.45f * baseAlpha).coerceIn(0f, 1f)),
                Color.Transparent
            ),
            center = Offset(pCenter.x, pCenter.y),
            radius = (20f * pCenter.scale).coerceAtLeast(6f)
        ),
        radius = (20f * pCenter.scale).coerceAtLeast(6f),
        center = Offset(pCenter.x, pCenter.y)
    )
    drawCircle(
        color = Color.White.copy(alpha = (0.96f * baseAlpha).coerceIn(0f, 1f)),
        radius = (3.6f * pCenter.scale).coerceAtLeast(1.6f),
        center = Offset(pCenter.x, pCenter.y)
    )
}

/**
 * Deterministic glowing ember wake drifting along a projected 3D trajectory path
 * (swipes, scrolls, drags, multi-touch strokes).
 */
fun DrawScope.drawDeterministicTrailSparks3D(
    seed: Int,
    projectedPath: List<ProjectedSpark>,
    motionProgress: Float,
    fadeTail: Float,
    primaryColor: Color,
    accentColor: Color,
    sparkCount: Int = 18
) {
    if (projectedPath.size < 2 || fadeTail <= 0.01f) return
    val maxIdx = projectedPath.size - 1
    val headFrac = motionProgress.coerceIn(0f, 1f)

    for (i in 0 until sparkCount) {
        val h = ((seed * 197 + i * 3571) and 0x7FFFFFFF)
        val fracAlong = (headFrac * ((i + 0.5f) / sparkCount.toFloat())).coerceIn(0f, headFrac)
        val distBehind = (headFrac - fracAlong).coerceIn(0f, 1f)
        val ageAlpha = (1f - distBehind * 1.15f).coerceIn(0.08f, 1f) * fadeTail

        val fIdx = fracAlong * maxIdx
        val idx0 = fIdx.toInt().coerceIn(0, maxIdx)
        val idx1 = (idx0 + 1).coerceIn(0, maxIdx)
        val localT = fIdx - idx0
        val p0 = projectedPath[idx0]
        val p1 = projectedPath[idx1]
        if (!p0.visible || !p1.visible) continue

        val bx = p0.x + (p1.x - p0.x) * localT
        val by = p0.y + (p1.y - p0.y) * localT
        val bScale = (p0.scale + (p1.scale - p0.scale) * localT)

        // Drift perpendicular/outward with gentle upward shimmer
        val driftPhase = (h % 628) / 100f
        val driftRadius = (4f + (h % 14)) * (0.25f + distBehind * 0.9f) * bScale
        val px = bx + cos(driftPhase) * driftRadius
        val py = by + sin(driftPhase) * driftRadius - distBehind * 14f * bScale

        val sparkColor = when (i % 3) {
            0 -> Color.White
            1 -> accentColor
            else -> primaryColor
        }
        val r = ((2.0f + (h % 3) * 0.85f) * bScale * (1f - distBehind * 0.45f)).coerceAtLeast(0.8f)

        drawCircle(
            color = sparkColor.copy(alpha = (ageAlpha * 0.30f).coerceIn(0f, 1f)),
            radius = r * 2.5f,
            center = Offset(px, py)
        )
        drawCircle(
            color = sparkColor.copy(alpha = (ageAlpha * 0.90f).coerceIn(0f, 1f)),
            radius = r,
            center = Offset(px, py)
        )
    }
}

/**
 * Zero-allocation glowing spark fountain for the flat screen preview canvas.
 */
fun DrawScope.draw2DGlowingParticleBurst(
    seed: Int,
    center: Offset,
    progress: Float,
    fadeAlpha: Float,
    color: Color,
    coreColor: Color,
    maxRadius: Float,
    sparkCount: Int = 14
) {
    if (fadeAlpha <= 0.01f || maxRadius <= 2f) return
    val t = progress.coerceIn(0f, 1f)
    for (i in 0 until sparkCount) {
        val h = ((seed * 97 + i * 4099) and 0x7FFFFFFF)
        val angle = i * GOLDEN_ANGLE_RAD + (h % 23) * 0.05f
        val speedMul = 0.55f + ((h % 100) / 100f) * 0.65f
        val delay = (i % 3) * 0.06f
        val localT = ((t - delay) / (1f - delay)).coerceIn(0f, 1f)
        if (localT <= 0.01f) continue

        val easeOut = 1f - (1f - localT) * (1f - localT)
        val r = maxRadius * 1.15f * speedMul * easeOut
        val prevR = maxRadius * 1.15f * speedMul * (1f - (1f - (localT - 0.14f).coerceAtLeast(0f)).let { it * it })
        val px = center.x + cos(angle) * r
        val py = center.y + sin(angle) * r
        val tx = center.x + cos(angle) * prevR
        val ty = center.y + sin(angle) * prevR
        val alpha = ((1f - localT * 0.72f) * fadeAlpha).coerceIn(0f, 1f)
        val pColor = if (i % 3 == 0) coreColor else color
        val dotR = (2.1f + (h % 3) * 0.8f) * (1f - localT * 0.35f)

        drawLine(
            color = color.copy(alpha = (alpha * 0.50f).coerceIn(0f, 1f)),
            start = Offset(tx, ty),
            end = Offset(px, py),
            strokeWidth = (dotR * 0.9f).coerceAtLeast(0.8f),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = pColor.copy(alpha = (alpha * 0.30f).coerceIn(0f, 1f)),
            radius = dotR * 2.4f,
            center = Offset(px, py)
        )
        drawCircle(
            color = pColor.copy(alpha = (alpha * 0.94f).coerceIn(0f, 1f)),
            radius = dotR,
            center = Offset(px, py)
        )
    }
}

/**
 * Zero-allocation glowing ember trail shed behind a moving swipe/scroll/drag head
 * on the flat screen preview canvas.
 */
fun DrawScope.draw2DGlowingTrailSparks(
    seed: Int,
    start: Offset,
    head: Offset,
    fadeAlpha: Float,
    color: Color,
    coreColor: Color,
    sparkCount: Int = 14
) {
    if (fadeAlpha <= 0.01f) return
    val dx = head.x - start.x
    val dy = head.y - start.y
    val dist = hypot(dx, dy)
    if (dist < 6f) return
    val perpX = -dy / dist
    val perpY = dx / dist

    for (i in 0 until sparkCount) {
        val h = ((seed * 151 + i * 2689) and 0x7FFFFFFF)
        val frac = (i + 0.4f) / sparkCount.toFloat()
        val ageAlpha = (0.18f + 0.82f * frac) * fadeAlpha
        val lateral = (((h % 200) / 100f) - 1f) * (5f + (1f - frac) * 11f)
        val px = start.x + dx * frac + perpX * lateral
        val py = start.y + dy * frac + perpY * lateral
        val pColor = if (i % 3 == 0) coreColor else color
        val dotR = (1.6f + (h % 3) * 0.75f) * (0.55f + 0.45f * frac)

        drawCircle(
            color = pColor.copy(alpha = (ageAlpha * 0.28f).coerceIn(0f, 1f)),
            radius = dotR * 2.5f,
            center = Offset(px, py)
        )
        drawCircle(
            color = pColor.copy(alpha = (ageAlpha * 0.90f).coerceIn(0f, 1f)),
            radius = dotR,
            center = Offset(px, py)
        )
    }
}
