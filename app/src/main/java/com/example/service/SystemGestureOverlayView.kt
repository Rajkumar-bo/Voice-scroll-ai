package com.example.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * System-wide transparent overlay view attached via TYPE_ACCESSIBILITY_OVERLAY.
 * Renders real-time visual touch ripples, swipe trajectories, scroll arrows,
 * and system navigation badges (Back, Home, Recents) directly on the device display
 * so the user can visibly follow automated AI actions across any foreground app.
 */
class SystemGestureOverlayView(context: Context) : View(context) {

    data class ActiveVisual(
        val id: String,
        val type: GestureVisualType,
        val label: String,
        val strokes: List<GestureStrokeSpec>,
        val startedAtMs: Long,
        val durationMs: Long,
        val holdDurationMs: Long = 0L,
        var isFailed: Boolean = false,
        val customTag: String? = null
    )

    private val activeVisuals = CopyOnWriteArrayList<ActiveVisual>()
    private val density = resources.displayMetrics.density

    private fun dp(v: Float): Float = v * density

    // Preallocated paints and objects to avoid GC churn in onDraw
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glowStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(12f)
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(dp(2f), 0f, dp(1f), Color.BLACK)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#EE0F172A")
    }
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(1.5f)
    }

    private val tempPath = Path()
    private val tempRectF = RectF()

    companion object {
        private const val FADE_TAIL_MS = 900L
        private val COLOR_CYAN = Color.parseColor("#00E5FF")
        private val COLOR_VIOLET = Color.parseColor("#A855F7")
        private val COLOR_AMBER = Color.parseColor("#FFB300")
        private val COLOR_GREEN = Color.parseColor("#10B981")
        private val COLOR_RED = Color.parseColor("#EF4444")
        private val COLOR_WHITE = Color.WHITE
    }

    fun addGesture(event: GestureVisualEvent) {
        val visual = ActiveVisual(
            id = event.id,
            type = event.type,
            label = event.label,
            strokes = event.strokes,
            startedAtMs = System.currentTimeMillis(),
            durationMs = event.durationMs.coerceAtLeast(100L),
            holdDurationMs = event.holdDurationMs,
            isFailed = event.status == GestureVisualStatus.FAILED
        )
        activeVisuals.add(visual)
        postInvalidateOnAnimation()
    }

    fun showSystemNavBadge(title: String, type: GestureVisualType = GestureVisualType.BACK) {
        val visual = ActiveVisual(
            id = "nav_${System.currentTimeMillis()}",
            type = type,
            label = title,
            strokes = emptyList(),
            startedAtMs = System.currentTimeMillis(),
            durationMs = 900L
        )
        activeVisuals.add(visual)
        postInvalidateOnAnimation()
    }

    fun completeGesture(id: String, success: Boolean) {
        for (v in activeVisuals) {
            if (v.id == id) {
                v.isFailed = !success
                break
            }
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (activeVisuals.isEmpty()) return

        val now = System.currentTimeMillis()
        var hasActiveRemaining = false
        val toRemove = mutableListOf<ActiveVisual>()

        for (visual in activeVisuals) {
            val elapsed = now - visual.startedAtMs
            val totalLifespan = visual.durationMs + FADE_TAIL_MS
            if (elapsed >= totalLifespan) {
                toRemove.add(visual)
                continue
            }

            hasActiveRemaining = true
            val motionProgress = (elapsed.toFloat() / visual.durationMs.toFloat()).coerceIn(0f, 1f)
            val fadeProgress = if (elapsed <= visual.durationMs) {
                1f
            } else {
                (1f - ((elapsed - visual.durationMs).toFloat() / FADE_TAIL_MS.toFloat())).coerceIn(0f, 1f)
            }

            val accentColor = when {
                visual.isFailed -> COLOR_RED
                visual.type == GestureVisualType.SWIPE || visual.type == GestureVisualType.SCROLL -> COLOR_CYAN
                visual.type == GestureVisualType.DRAG_DROP || visual.type == GestureVisualType.LONG_PRESS -> COLOR_AMBER
                visual.type == GestureVisualType.BACK -> COLOR_VIOLET
                visual.type == GestureVisualType.NAVIGATION -> COLOR_CYAN
                visual.type == GestureVisualType.TEXT_INPUT -> COLOR_GREEN
                else -> COLOR_CYAN
            }

            when (visual.type) {
                GestureVisualType.TAP,
                GestureVisualType.NODE_CLICK -> {
                    drawTapVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
                GestureVisualType.DOUBLE_TAP -> {
                    drawDoubleTapVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
                GestureVisualType.LONG_PRESS -> {
                    drawLongPressVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
                GestureVisualType.SWIPE -> {
                    drawSwipeVisual(canvas, visual, motionProgress, fadeProgress, accentColor, isScroll = false)
                }
                GestureVisualType.SCROLL -> {
                    drawSwipeVisual(canvas, visual, motionProgress, fadeProgress, accentColor, isScroll = true)
                }
                GestureVisualType.DRAG_DROP -> {
                    drawDragDropVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
                GestureVisualType.PINCH_IN,
                GestureVisualType.PINCH_OUT -> {
                    drawPinchVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
                GestureVisualType.MULTI_TOUCH -> {
                    drawMultiTouchVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
                GestureVisualType.BACK,
                GestureVisualType.NAVIGATION,
                GestureVisualType.TEXT_INPUT -> {
                    drawNavBadgeVisual(canvas, visual, motionProgress, fadeProgress, accentColor)
                }
            }
        }

        if (toRemove.isNotEmpty()) {
            activeVisuals.removeAll(toRemove)
        }

        if (hasActiveRemaining) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawTapVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val pt = visual.strokes.firstOrNull()?.points?.firstOrNull() ?: return
        val cx = pt.x
        val cy = pt.y

        // Shockwave Ripple Ring 1
        val maxRadius1 = dp(42f)
        val r1 = dp(8f) + (maxRadius1 - dp(8f)) * motion
        val a1 = (1f - motion) * fade * 0.85f
        if (a1 > 0f) {
            strokePaint.color = color
            strokePaint.alpha = (a1 * 255).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = dp(3.2f) * (1f - motion * 0.4f)
            canvas.drawCircle(cx, cy, r1, strokePaint)
        }

        // Delayed Shockwave Ripple Ring 2
        val motion2 = ((motion - 0.18f) / 0.82f).coerceIn(0f, 1f)
        if (motion2 > 0f) {
            val maxRadius2 = dp(62f)
            val r2 = dp(6f) + (maxRadius2 - dp(6f)) * motion2
            val a2 = (1f - motion2) * fade * 0.45f
            strokePaint.color = color
            strokePaint.alpha = (a2 * 255).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = dp(2f)
            canvas.drawCircle(cx, cy, r2, strokePaint)
        }

        // Glowing spark burst radiating outward from impact
        drawSparkBurst(canvas, cx, cy, visual.id.hashCode(), motion, fade, color, dp(56f), count = 12)

        // Glowing center core dot
        val coreRadius = dp(7f) * (1f + 0.2f * sin(motion * 3.14159f))
        fillPaint.color = color
        fillPaint.alpha = (fade * 0.95f * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, coreRadius, fillPaint)

        fillPaint.color = COLOR_WHITE
        fillPaint.alpha = (fade * 0.90f * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, coreRadius * 0.5f, fillPaint)

        // Floating indicator tag
        val tagText = if (visual.label.startsWith("Node", ignoreCase = true)) {
            "AI Click: " + visual.label.removePrefix("Node ").take(24)
        } else {
            "AI Tap (${cx.toInt()}, ${cy.toInt()})"
        }
        drawFloatingPill(canvas, tagText, cx, cy - dp(26f), fade, color)
    }

    private fun drawDoubleTapVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val pt = visual.strokes.firstOrNull()?.points?.firstOrNull() ?: return
        val cx = pt.x
        val cy = pt.y

        // Beat 1
        val m1 = (motion * 1.5f).coerceIn(0f, 1f)
        val r1 = dp(6f) + dp(38f) * m1
        val a1 = (1f - m1) * fade * 0.9f
        strokePaint.color = color
        strokePaint.alpha = (a1 * 255).toInt().coerceIn(0, 255)
        strokePaint.strokeWidth = dp(3f)
        canvas.drawCircle(cx, cy, r1, strokePaint)

        // Beat 2
        val m2 = ((motion - 0.28f) / 0.72f).coerceIn(0f, 1f)
        if (m2 > 0f) {
            val r2 = dp(6f) + dp(50f) * m2
            val a2 = (1f - m2) * fade * 0.9f
            strokePaint.color = COLOR_VIOLET
            strokePaint.alpha = (a2 * 255).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = dp(3.5f)
            canvas.drawCircle(cx, cy, r2, strokePaint)
        }

        if (m2 > 0f) {
            drawSparkBurst(canvas, cx, cy, visual.id.hashCode() + 13, m2, fade, COLOR_VIOLET, dp(64f), count = 14)
        }

        fillPaint.color = color
        fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, dp(6f), fillPaint)

        drawFloatingPill(canvas, "AI Double Tap", cx, cy - dp(26f), fade, color)
    }

    private fun drawLongPressVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val pt = visual.strokes.firstOrNull()?.points?.firstOrNull() ?: return
        val cx = pt.x
        val cy = pt.y
        val radius = dp(24f)

        // Outer progress arc
        val sweepAngle = 360f * motion
        tempRectF.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // Ambient glow circle
        fillPaint.color = color
        fillPaint.alpha = ((0.18f + 0.15f * motion) * fade * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, radius * 1.35f, fillPaint)

        // Charging arc
        strokePaint.color = color
        strokePaint.strokeWidth = dp(4f)
        strokePaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        canvas.drawArc(tempRectF, -90f, sweepAngle, false, strokePaint)

        // Center holding core
        val coreR = dp(8f) + dp(3f) * motion
        fillPaint.color = COLOR_WHITE
        fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, coreR, fillPaint)

        drawFloatingPill(canvas, "AI Long Press (${visual.durationMs}ms)", cx, cy - radius - dp(18f), fade, color)
    }

    private fun drawSwipeVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int,
        isScroll: Boolean
    ) {
        val pts = visual.strokes.firstOrNull()?.points ?: return
        if (pts.size < 2) return
        val sx = pts.first().x
        val sy = pts.first().y
        val ex = pts.last().x
        val ey = pts.last().y

        // Gradient glow path
        glowStrokePaint.color = color
        glowStrokePaint.strokeWidth = dp(8f)
        glowStrokePaint.alpha = (fade * 0.35f * 255).toInt().coerceIn(0, 255)
        canvas.drawLine(sx, sy, ex, ey, glowStrokePaint)

        // Solid path
        strokePaint.color = color
        strokePaint.strokeWidth = dp(3.5f)
        strokePaint.alpha = (fade * 0.95f * 255).toInt().coerceIn(0, 255)
        canvas.drawLine(sx, sy, ex, ey, strokePaint)

        // Animated traveling head dot & glowing ember trail
        val curX = sx + (ex - sx) * motion
        val curY = sy + (ey - sy) * motion
        drawTrailSparks(canvas, sx, sy, curX, curY, visual.id.hashCode(), fade, color, count = 12)
        fillPaint.color = color
        fillPaint.alpha = (fade * 0.45f * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(curX, curY, dp(14f), fillPaint)

        fillPaint.color = color
        fillPaint.alpha = (fade * 0.85f * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(curX, curY, dp(9.5f), fillPaint)

        fillPaint.color = COLOR_WHITE
        fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(curX, curY, dp(5.5f), fillPaint)

        // Arrowhead at destination
        drawArrowHead(canvas, sx, sy, ex, ey, color, fade)

        // If this is a scroll gesture, render stacked chevron arrows indicating scroll flow
        if (isScroll) {
            val midX = (sx + ex) * 0.5f
            val midY = (sy + ey) * 0.5f
            drawScrollChevrons(canvas, sx, sy, ex, ey, motion, fade, color)
            val dir = when {
                ey > sy + dp(40f) -> "Down ↓"
                ey < sy - dp(40f) -> "Up ↑"
                ex > sx + dp(40f) -> "Right →"
                else -> "Left ←"
            }
            drawFloatingPill(canvas, "AI Scroll $dir", midX, midY - dp(32f), fade, color)
        } else {
            val midX = (sx + ex) * 0.5f
            val midY = (sy + ey) * 0.5f
            drawFloatingPill(canvas, "AI Slide", midX, midY - dp(24f), fade, color)
        }
    }

    private fun drawScrollChevrons(
        canvas: Canvas,
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val angle = atan2(ey - sy, ex - sx)
        val midX = (sx + ex) * 0.5f
        val midY = (sy + ey) * 0.5f
        val chevronSpacing = dp(16f)

        strokePaint.color = COLOR_WHITE
        strokePaint.strokeWidth = dp(3f)

        for (i in -1..1) {
            val pulse = ((motion * 2f + i * 0.33f) % 1f).coerceIn(0f, 1f)
            val alpha = (fade * (0.3f + 0.7f * pulse) * 255).toInt().coerceIn(0, 255)
            strokePaint.alpha = alpha

            val ox = midX + cos(angle) * (i * chevronSpacing)
            val oy = midY + sin(angle) * (i * chevronSpacing)

            val backAngle1 = angle + Math.toRadians(145.0).toFloat()
            val backAngle2 = angle - Math.toRadians(145.0).toFloat()
            val armLen = dp(12f)

            tempPath.reset()
            tempPath.moveTo(ox + cos(backAngle1) * armLen, oy + sin(backAngle1) * armLen)
            tempPath.lineTo(ox, oy)
            tempPath.lineTo(ox + cos(backAngle2) * armLen, oy + sin(backAngle2) * armLen)
            canvas.drawPath(tempPath, strokePaint)
        }
    }

    private fun drawArrowHead(
        canvas: Canvas,
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        color: Int,
        fade: Float
    ) {
        val angle = atan2(ey - sy, ex - sx)
        val arrowLen = dp(16f)
        val arrowAngle = Math.toRadians(32.0).toFloat()

        val x1 = ex - arrowLen * cos(angle - arrowAngle)
        val y1 = ey - arrowLen * sin(angle - arrowAngle)
        val x2 = ex - arrowLen * cos(angle + arrowAngle)
        val y2 = ey - arrowLen * sin(angle + arrowAngle)

        tempPath.reset()
        tempPath.moveTo(ex, ey)
        tempPath.lineTo(x1, y1)
        tempPath.lineTo(x2, y2)
        tempPath.close()

        fillPaint.color = color
        fillPaint.alpha = (fade * 0.95f * 255).toInt().coerceIn(0, 255)
        canvas.drawPath(tempPath, fillPaint)
    }

    private fun drawDragDropVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val pts = visual.strokes.firstOrNull()?.points ?: return
        if (pts.size < 2) return
        val sx = pts.first().x
        val sy = pts.first().y
        val ex = pts.last().x
        val ey = pts.last().y

        // Start origin ring
        strokePaint.color = color
        strokePaint.strokeWidth = dp(3f)
        strokePaint.alpha = (fade * 0.85f * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(sx, sy, dp(14f), strokePaint)

        // Trajectory line
        canvas.drawLine(sx, sy, ex, ey, strokePaint)

        // Traveling drag object
        val curX = sx + (ex - sx) * motion
        val curY = sy + (ey - sy) * motion
        fillPaint.color = COLOR_WHITE
        fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(curX, curY, dp(10f), fillPaint)

        // Target drop circle
        strokePaint.color = COLOR_GREEN
        strokePaint.strokeWidth = dp(3f)
        strokePaint.alpha = (fade * 0.9f * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(ex, ey, dp(18f), strokePaint)

        drawFloatingPill(canvas, "AI Drag & Drop", (sx + ex) * 0.5f, (sy + ey) * 0.5f - dp(24f), fade, color)
    }

    private fun drawPinchVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        if (visual.strokes.size < 2) return
        val p1 = visual.strokes[0].points
        val p2 = visual.strokes[1].points
        if (p1.size < 2 || p2.size < 2) return

        val s1 = p1.first()
        val e1 = p1.last()
        val s2 = p2.first()
        val e2 = p2.last()

        strokePaint.color = color
        strokePaint.strokeWidth = dp(3.5f)
        strokePaint.alpha = (fade * 255).toInt().coerceIn(0, 255)

        val cur1X = s1.x + (e1.x - s1.x) * motion
        val cur1Y = s1.y + (e1.y - s1.y) * motion
        val cur2X = s2.x + (e2.x - s2.x) * motion
        val cur2Y = s2.y + (e2.y - s2.y) * motion

        canvas.drawLine(s1.x, s1.y, cur1X, cur1Y, strokePaint)
        canvas.drawLine(s2.x, s2.y, cur2X, cur2Y, strokePaint)

        fillPaint.color = COLOR_WHITE
        fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        canvas.drawCircle(cur1X, cur1Y, dp(8f), fillPaint)
        canvas.drawCircle(cur2X, cur2Y, dp(8f), fillPaint)

        val midX = (cur1X + cur2X) * 0.5f
        val midY = (cur1Y + cur2Y) * 0.5f
        val label = if (visual.type == GestureVisualType.PINCH_IN) "AI Pinch In (Zoom Out)" else "AI Pinch Out (Zoom In)"
        drawFloatingPill(canvas, label, midX, midY - dp(24f), fade, color)
    }

    private fun drawMultiTouchVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val elapsedMs = (motion * visual.durationMs.toFloat())
        val fingerColors = intArrayOf(
            color,
            COLOR_VIOLET,
            COLOR_AMBER,
            COLOR_GREEN,
            Color.parseColor("#EC4899")
        )
        var centroidXSum = 0f
        var centroidYSum = 0f
        var centroidCount = 0

        visual.strokes.forEachIndexed { idx, stroke ->
            val pts = stroke.points
            if (pts.isEmpty()) return@forEachIndexed
            val strokeColor = if (visual.isFailed) COLOR_RED else fingerColors[idx % fingerColors.size]
            val startMs = stroke.startTimeMs.toFloat().coerceAtLeast(0f)
            val durMs = stroke.durationMs.toFloat().coerceAtLeast(40f)
            val localProgress = ((elapsedMs - startMs) / durMs).coerceIn(0f, 1f)

            if (elapsedMs < startMs) {
                // Waiting ghost halo at upcoming touch point
                val first = pts.first()
                strokePaint.color = strokeColor
                strokePaint.strokeWidth = dp(2f)
                strokePaint.alpha = (fade * 0.45f * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(first.x, first.y, dp(12f), strokePaint)
                centroidXSum += first.x
                centroidYSum += first.y
                centroidCount++
                return@forEachIndexed
            }

            if (pts.size == 1) {
                val p = pts.first()
                val ringR = dp(8f) + dp(30f) * localProgress
                val ringAlpha = (1f - localProgress * 0.8f) * fade * 0.85f
                strokePaint.color = strokeColor
                strokePaint.strokeWidth = dp(2.8f)
                strokePaint.alpha = (ringAlpha * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(p.x, p.y, ringR, strokePaint)

                fillPaint.color = strokeColor
                fillPaint.alpha = (fade * 0.92f * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(p.x, p.y, dp(9f), fillPaint)
                fillPaint.color = COLOR_WHITE
                fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(p.x, p.y, dp(4f), fillPaint)

                centroidXSum += p.x
                centroidYSum += p.y
                centroidCount++
            } else {
                // Draw full trajectory softly
                tempPath.reset()
                tempPath.moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    tempPath.lineTo(pts[i].x, pts[i].y)
                }
                glowStrokePaint.color = strokeColor
                glowStrokePaint.strokeWidth = dp(8f)
                glowStrokePaint.alpha = (fade * 0.25f * 255).toInt().coerceIn(0, 255)
                canvas.drawPath(tempPath, glowStrokePaint)

                strokePaint.color = strokeColor
                strokePaint.strokeWidth = dp(3.2f)
                strokePaint.alpha = (fade * 0.85f * 255).toInt().coerceIn(0, 255)
                canvas.drawPath(tempPath, strokePaint)

                // Interpolate current finger orb along polyline
                val segFloat = localProgress * (pts.size - 1)
                val segIdx = segFloat.toInt().coerceIn(0, pts.size - 2)
                val segFrac = (segFloat - segIdx).coerceIn(0f, 1f)
                val a = pts[segIdx]
                val b = pts[segIdx + 1]
                val curX = a.x + (b.x - a.x) * segFrac
                val curY = a.y + (b.y - a.y) * segFrac

                fillPaint.color = strokeColor
                fillPaint.alpha = (fade * 0.95f * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(curX, curY, dp(10f), fillPaint)
                fillPaint.color = COLOR_WHITE
                fillPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(curX, curY, dp(4.5f), fillPaint)

                centroidXSum += curX
                centroidYSum += curY
                centroidCount++
            }
        }

        if (centroidCount > 0) {
            val tag = if (visual.strokes.size >= 2) {
                "AI Multi-Point (${visual.strokes.size}F)"
            } else {
                visual.label.take(28)
            }
            drawFloatingPill(
                canvas = canvas,
                text = tag,
                targetX = centroidXSum / centroidCount,
                targetY = (centroidYSum / centroidCount) - dp(28f),
                fade = fade,
                color = color
            )
        }
    }

    private fun drawNavBadgeVisual(
        canvas: Canvas,
        visual: ActiveVisual,
        motion: Float,
        fade: Float,
        color: Int
    ) {
        val cx = width * 0.5f
        val cy = dp(64f) // Below system status bar

        // For Back action, also render an edge ripple expanding from the left screen edge
        if (visual.type == GestureVisualType.BACK) {
            val edgeWaveRadius = dp(120f) * motion
            val edgeAlpha = (1f - motion) * fade * 0.6f
            strokePaint.color = COLOR_VIOLET
            strokePaint.strokeWidth = dp(4f)
            strokePaint.alpha = (edgeAlpha * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(0f, height * 0.5f, edgeWaveRadius, strokePaint)

            // Back chevron at left edge
            strokePaint.color = COLOR_WHITE
            strokePaint.strokeWidth = dp(3.5f)
            strokePaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
            val chevY = height * 0.5f
            val chevX = dp(24f)
            tempPath.reset()
            tempPath.moveTo(chevX + dp(10f), chevY - dp(14f))
            tempPath.lineTo(chevX, chevY)
            tempPath.lineTo(chevX + dp(10f), chevY + dp(14f))
            canvas.drawPath(tempPath, strokePaint)
        }

        // Prominent glowing top navigation pill
        val text = when (visual.type) {
            GestureVisualType.BACK -> "← AI Pressed Back"
            GestureVisualType.NAVIGATION -> {
                when {
                    visual.label.contains("Home", ignoreCase = true) -> "⌂ AI Pressed Home"
                    visual.label.contains("Recent", ignoreCase = true) -> "⧉ AI Opened App Switcher"
                    visual.label.contains("Notification", ignoreCase = true) -> "🔔 AI Opened Notifications"
                    else -> "AI Navigation: ${visual.label}"
                }
            }
            GestureVisualType.TEXT_INPUT -> {
                if (visual.label.startsWith("AI Typing:", ignoreCase = true)) {
                    visual.label
                } else {
                    "⌨ AI Typed: ${visual.label.take(28)}"
                }
            }
            else -> visual.label
        }

        val paddingH = dp(18f)
        val paddingV = dp(9f)
        val textWidth = textPaint.measureText(text)
        val pillWidth = textWidth + paddingH * 2
        val pillHeight = dp(34f)

        val left = cx - pillWidth * 0.5f
        val top = cy - pillHeight * 0.5f
        tempRectF.set(left, top, left + pillWidth, top + pillHeight)

        // Pill background
        badgeBgPaint.alpha = (fade * 0.92f * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(tempRectF, dp(17f), dp(17f), badgeBgPaint)

        // Glowing border
        badgeBorderPaint.color = color
        badgeBorderPaint.strokeWidth = dp(2f)
        badgeBorderPaint.alpha = (fade * 0.95f * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(tempRectF, dp(17f), dp(17f), badgeBorderPaint)

        // Text
        textPaint.color = COLOR_WHITE
        textPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        val textY = top + pillHeight * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
        canvas.drawText(text, cx - textWidth * 0.5f, textY, textPaint)
    }

    private fun drawFloatingPill(
        canvas: Canvas,
        text: String,
        targetX: Float,
        targetY: Float,
        fade: Float,
        color: Int
    ) {
        val paddingH = dp(10f)
        val textWidth = textPaint.measureText(text)
        val pillWidth = textWidth + paddingH * 2
        val pillHeight = dp(22f)

        val clampedX = targetX.coerceIn(pillWidth * 0.5f + dp(8f), width - pillWidth * 0.5f - dp(8f))
        val clampedY = targetY.coerceIn(pillHeight * 0.5f + dp(32f), height - pillHeight * 0.5f - dp(32f))

        val left = clampedX - pillWidth * 0.5f
        val top = clampedY - pillHeight * 0.5f
        tempRectF.set(left, top, left + pillWidth, top + pillHeight)

        badgeBgPaint.alpha = (fade * 0.88f * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(tempRectF, dp(11f), dp(11f), badgeBgPaint)

        badgeBorderPaint.color = color
        badgeBorderPaint.strokeWidth = dp(1.2f)
        badgeBorderPaint.alpha = (fade * 0.85f * 255).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(tempRectF, dp(11f), dp(11f), badgeBorderPaint)

        textPaint.color = COLOR_WHITE
        textPaint.alpha = (fade * 255).toInt().coerceIn(0, 255)
        val textY = top + pillHeight * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
        canvas.drawText(text, clampedX - textWidth * 0.5f, textY, textPaint)
    }

    private fun drawSparkBurst(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        seed: Int,
        progress: Float,
        fade: Float,
        color: Int,
        maxDist: Float,
        count: Int
    ) {
        val t = progress.coerceIn(0f, 1f)
        val golden = 2.3999632f
        for (i in 0 until count) {
            val h = ((seed * 131 + i * 7919) and 0x7FFFFFFF)
            val angle = i * golden + (h % 23) * 0.04f
            val speedMul = 0.55f + ((h % 100) / 100f) * 0.6f
            val dist = maxDist * speedMul * (1f - (1f - t) * (1f - t))
            val px = cx + cos(angle) * dist
            val py = cy + sin(angle) * dist
            val alpha = ((1f - t * 0.72f) * fade).coerceIn(0f, 1f)
            val r = dp(2.0f + (h % 3) * 0.7f) * (1f - t * 0.35f)
            fillPaint.color = if (i % 3 == 0) COLOR_WHITE else color
            fillPaint.alpha = (alpha * 0.32f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, r * 2.4f, fillPaint)
            fillPaint.alpha = (alpha * 0.92f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, r, fillPaint)
        }
    }

    private fun drawTrailSparks(
        canvas: Canvas,
        sx: Float,
        sy: Float,
        hx: Float,
        hy: Float,
        seed: Int,
        fade: Float,
        color: Int,
        count: Int
    ) {
        val dx = hx - sx
        val dy = hy - sy
        val dist = kotlin.math.hypot(dx, dy)
        if (dist < dp(4f)) return
        val perpX = -dy / dist
        val perpY = dx / dist
        for (i in 0 until count) {
            val h = ((seed * 151 + i * 2689) and 0x7FFFFFFF)
            val frac = (i + 0.4f) / count.toFloat()
            val lateral = (((h % 200) / 100f) - 1f) * dp(6f + (1f - frac) * 10f)
            val px = sx + dx * frac + perpX * lateral
            val py = sy + dy * frac + perpY * lateral
            val alpha = ((0.22f + 0.78f * frac) * fade).coerceIn(0f, 1f)
            val r = dp(1.6f + (h % 3) * 0.65f) * (0.6f + 0.4f * frac)
            fillPaint.color = if (i % 3 == 0) COLOR_WHITE else color
            fillPaint.alpha = (alpha * 0.30f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, r * 2.3f, fillPaint)
            fillPaint.alpha = (alpha * 0.90f * 255).toInt().coerceIn(0, 255)
            canvas.drawCircle(px, py, r, fillPaint)
        }
    }
}
