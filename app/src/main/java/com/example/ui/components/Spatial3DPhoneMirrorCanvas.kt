package com.example.ui.components

import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.service.AccessibilityTelemetry
import com.example.service.GestureFeedbackEngine
import com.example.service.GesturePoint
import com.example.service.GestureVisualEvent
import com.example.service.GestureVisualStatus
import com.example.service.GestureVisualType
import com.example.service.IndexedUiNode
import com.example.service.ScreenSnapshot
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

// ── 3D Vector Math Core ─────────────────────────────────────────────────────

private data class SpatialPhoneVec3(val x: Float, val y: Float, val z: Float)

private data class SpatialProjectedPoint(
    val x: Float,
    val y: Float,
    val z: Float,
    val scale: Float,
    val isVisible: Boolean
)

private fun rotate3D(v: SpatialPhoneVec3, pitch: Float, roll: Float, yaw: Float = 0f): SpatialPhoneVec3 {
    // 1. Yaw around Z
    val cosZ = cos(yaw)
    val sinZ = sin(yaw)
    val x1 = v.x * cosZ - v.y * sinZ
    val y1 = v.x * sinZ + v.y * cosZ
    val z1 = v.z

    // 2. Pitch around X
    val cosX = cos(pitch)
    val sinX = sin(pitch)
    val y2 = y1 * cosX - z1 * sinX
    val z2 = y1 * sinX + z1 * cosX
    val x2 = x1

    // 3. Roll/Yaw around Y
    val cosY = cos(roll)
    val sinY = sin(roll)
    val x3 = x2 * cosY + z2 * sinY
    val z3 = -x2 * sinY + z2 * cosY
    val y3 = y2

    return SpatialPhoneVec3(x3, y3, z3)
}

private fun projectToViewport(
    v: SpatialPhoneVec3,
    cx: Float,
    cy: Float,
    viewScale: Float,
    cameraDistance: Float = 4.2f
): SpatialProjectedPoint {
    val depth = (cameraDistance - v.z).coerceAtLeast(0.4f)
    val factor = cameraDistance / depth
    return SpatialProjectedPoint(
        x = cx + v.x * viewScale * factor,
        y = cy + v.y * viewScale * factor,
        z = v.z,
        scale = factor,
        isVisible = depth > 0.3f
    )
}

/**
 * High-performance interactive 3D spatial phone replica with:
 * - Real-time perspective 3D chassis orbit (touch drag + gyro tilt)
 * - Extruded 3D UI node hierarchy layers (floating at depth according to hierarchy)
 * - Mirrored live gestures (3D tap shockwaves, swipe ribbons, pinch vectors, typing pulses)
 * - Floating 3D holographic HUD (agent thought bubbles, pulsing target reticles, telemetry)
 */
@Composable
fun Spatial3DPhoneMirrorCanvas(
    telemetry: AccessibilityTelemetry,
    snapshot: ScreenSnapshot?,
    gestureEvents: List<GestureVisualEvent>,
    modifier: Modifier = Modifier,
    activeThoughtText: String? = null,
    targetNodeRefId: String? = null,
    showNodeLayers: Boolean = true,
    depthExtrusionMultiplier: Float = 1.6f,
    autoOrbitEnabled: Boolean = false,
    gestureAudioEnabled: Boolean = true,
    gestureHapticsEnabled: Boolean = true,
    onTapScreenNormalized: ((Float, Float) -> Unit)? = null,
    onSwipeScreenNormalized: ((Float, Float, Float, Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val globalTilt = LocalTilt3D.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val errorColor = MaterialTheme.colorScheme.error

    // Manual orbit angles via touch drag
    var userOrbitPitch by remember { mutableFloatStateOf(0.18f) }
    var userOrbitRoll by remember { mutableFloatStateOf(-0.16f) }
    val smoothOrbitPitch by androidx.compose.animation.core.animateFloatAsState(
        targetValue = userOrbitPitch,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "spatial_orbit_pitch_spring"
    )
    val smoothOrbitRoll by androidx.compose.animation.core.animateFloatAsState(
        targetValue = userOrbitRoll,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "spatial_orbit_roll_spring"
    )

    // Auto-orbit animation clock
    val infiniteTransition = rememberInfiniteTransition(label = "spatial_3d_phone")
    val autoOrbitAngle by infiniteTransition.animateFloat(
        initialValue = -0.32f,
        targetValue = 0.32f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auto_orbit_angle"
    )
    val hudPulsePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hud_pulse_phase"
    )

    // Live interactive touch/drag particle & ripple field
    val particleField = remember { GestureParticleField(maxParticles = 104, maxRipples = 16) }

    // Remember native Paints outside Canvas draw scope to avoid per-frame allocations
    val titlePaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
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

    // Gesture & interactive particle animation frame ticker (zero idle CPU when inactive)
    var frameClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val particleWake = particleField.wakeSignal
    LaunchedEffect(gestureEvents, particleWake) {
        while (true) {
            val now = System.currentTimeMillis()
            frameClockMs = now
            particleField.pruneExpired(now)
            val hasActiveGesture = gestureEvents.any {
                it.status == GestureVisualStatus.ACTIVE ||
                    (now - it.startedAtMs) < (it.durationMs + 2400L)
            }
            val hasActiveParticles = particleField.hasAlive(now)
            if (!hasActiveGesture && !hasActiveParticles) break
            withFrameNanos { }
        }
    }

    val nodes = snapshot?.nodes.orEmpty()
    val screenW = remember(snapshot, telemetry, gestureEvents) {
        (snapshot?.screenWidth?.takeIf { it > 0 }
            ?: telemetry.screenWidth.takeIf { it > 0 }
            ?: gestureEvents.firstOrNull()?.screenWidth?.takeIf { it > 0 }
            ?: 1080).toFloat()
    }
    val screenH = remember(snapshot, telemetry, gestureEvents) {
        (snapshot?.screenHeight?.takeIf { it > 0 }
            ?: telemetry.screenHeight.takeIf { it > 0 }
            ?: gestureEvents.firstOrNull()?.screenHeight?.takeIf { it > 0 }
            ?: 2400).toFloat()
    }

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

    // Interactive Drag Orbit & Normalized Screen Tap/Swipe
    var dragStartNormalized by remember { mutableStateOf<Offset?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(autoOrbitEnabled, gestureAudioEnabled, gestureHapticsEnabled, primaryColor, secondaryColor, tertiaryColor) {
                detectDragGestures(
                    onDragStart = { offset ->
                        dragStartNormalized = offset
                        GestureFeedbackEngine.playScreenMirrorTouchDown(
                            context = context,
                            audioEnabled = gestureAudioEnabled,
                            hapticsEnabled = gestureHapticsEnabled
                        )
                        particleField.emitSubtleRipple(
                            x = offset.x,
                            y = offset.y,
                            color = primaryColor,
                            maxRippleRadius = 56f,
                            perspectiveAspect = 0.78f
                        )
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        // Sensitivity: Dragging tilts the 3D phone in yaw & pitch
                        val dx = dragAmount.x / size.width.coerceAtLeast(1)
                        val dy = dragAmount.y / size.height.coerceAtLeast(1)
                        userOrbitRoll = (userOrbitRoll + dx * 2.2f).coerceIn(-0.85f, 0.85f)
                        userOrbitPitch = (userOrbitPitch - dy * 2.2f).coerceIn(-0.65f, 0.65f)
                        particleField.emitTrailSparks(
                            x = change.position.x,
                            y = change.position.y,
                            dx = dragAmount.x,
                            dy = dragAmount.y,
                            color = primaryColor,
                            secondaryColor = secondaryColor,
                            count = 3
                        )
                        if (hypot(dragAmount.x, dragAmount.y) > 2.5f) {
                            GestureFeedbackEngine.playScreenMirrorDragTick(
                                context = context,
                                audioEnabled = gestureAudioEnabled,
                                hapticsEnabled = gestureHapticsEnabled
                            )
                        }
                    },
                    onDragEnd = {
                        dragStartNormalized = null
                    },
                    onDragCancel = {
                        dragStartNormalized = null
                    }
                )
            }
            .pointerInput(gestureAudioEnabled, gestureHapticsEnabled, onTapScreenNormalized, primaryColor, secondaryColor, tertiaryColor) {
                detectTapGestures(
                    onPress = {
                        GestureFeedbackEngine.playScreenMirrorTouchDown(
                            context = context,
                            audioEnabled = gestureAudioEnabled,
                            hapticsEnabled = gestureHapticsEnabled
                        )
                    },
                    onTap = { tapOffset ->
                        particleField.emitTapBurst(
                            x = tapOffset.x,
                            y = tapOffset.y,
                            color = primaryColor,
                            secondaryColor = tertiaryColor,
                            maxRippleRadius = (minOf(size.width, size.height).toFloat() * 0.24f).coerceIn(58f, 128f),
                            sparkCount = 20,
                            perspectiveAspect = 0.82f
                        )
                        val normX = (tapOffset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val normY = (tapOffset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        if (onTapScreenNormalized != null) {
                            onTapScreenNormalized.invoke(normX, normY)
                        } else {
                            GestureFeedbackEngine.playGestureFeedback(
                                context = context,
                                type = GestureVisualType.TAP,
                                audioEnabled = gestureAudioEnabled,
                                hapticsEnabled = gestureHapticsEnabled
                            )
                        }
                    }
                )
            }
            .testTag("spatial_3d_phone_canvas")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 10f || size.height <= 10f) return@Canvas
            val nowMs = frameClockMs

            // 1. Compute effective 3D viewing angles (User Drag + Gyro Tilt + optional Auto-Orbit)
            val gyroPitch = globalTilt.pitch * 0.42f
            val gyroRoll = globalTilt.roll * 0.46f
            val effectivePitch = (smoothOrbitPitch + gyroPitch).coerceIn(-0.75f, 0.75f)
            val effectiveRoll = (smoothOrbitRoll + gyroRoll + if (autoOrbitEnabled) autoOrbitAngle * 0.45f else 0f).coerceIn(-0.85f, 0.85f)

            val cx = size.width / 2f
            val cy = size.height / 2f
            // Phone aspect ratio ~ 9:19.5
            val phoneAspect = 9f / 19.5f
            val maxPhoneH = size.height * 0.82f
            val maxPhoneW = size.width * 0.82f
            val phoneH = minOf(maxPhoneH, maxPhoneW / phoneAspect)
            val phoneW = phoneH * phoneAspect
            val halfW = phoneW / 2f
            val halfH = phoneH / 2f
            val halfThickness = phoneW * 0.048f
            val viewScale = 1f

            // 2. Render 3D Shadow slab on ground plane
            val groundY = halfH + phoneW * 0.12f
            val groundZ = -halfThickness * 2.2f
            val shadowCenter = rotate3D(SpatialPhoneVec3(0f, groundY, groundZ), effectivePitch, effectiveRoll)
            val projectedShadow = projectToViewport(shadowCenter, cx, cy, viewScale)
            if (projectedShadow.isVisible) {
                val sW = phoneW * 0.94f * projectedShadow.scale
                val sH = phoneW * 0.32f * projectedShadow.scale
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.45f),
                            Color.Black.copy(alpha = 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(projectedShadow.x, projectedShadow.y),
                        radius = sW * 0.65f
                    ),
                    topLeft = Offset(projectedShadow.x - sW / 2f, projectedShadow.y - sH / 2f),
                    size = Size(sW, sH)
                )
            }

            // 3. Render 3D Chassis Vertices (Backplate, Rim Extrusion, Bezel, Front Glass)
            val backCorners = listOf(
                SpatialPhoneVec3(-halfW, -halfH, -halfThickness),
                SpatialPhoneVec3(halfW, -halfH, -halfThickness),
                SpatialPhoneVec3(halfW, halfH, -halfThickness),
                SpatialPhoneVec3(-halfW, halfH, -halfThickness)
            ).map { projectToViewport(rotate3D(it, effectivePitch, effectiveRoll), cx, cy, viewScale) }

            val frontCorners = listOf(
                SpatialPhoneVec3(-halfW, -halfH, halfThickness),
                SpatialPhoneVec3(halfW, -halfH, halfThickness),
                SpatialPhoneVec3(halfW, halfH, halfThickness),
                SpatialPhoneVec3(-halfW, halfH, halfThickness)
            ).map { projectToViewport(rotate3D(it, effectivePitch, effectiveRoll), cx, cy, viewScale) }

            // Draw Extruded Chassis Metal Edges
            val chassisColor = Color(0xFF1E293B)
            val metalRimColor = Color(0xFF475569)
            val accentBezel = primaryColor.copy(alpha = 0.55f)

            if (backCorners.all { it.isVisible } && frontCorners.all { it.isVisible }) {
                // Backplate
                val backPath = Path().apply {
                    moveTo(backCorners[0].x, backCorners[0].y)
                    for (i in 1 until backCorners.size) lineTo(backCorners[i].x, backCorners[i].y)
                    close()
                }
                drawPath(backPath, color = chassisColor)

                // 4 Side walls (Extrusion)
                for (i in 0..3) {
                    val next = (i + 1) % 4
                    val sidePath = Path().apply {
                        moveTo(backCorners[i].x, backCorners[i].y)
                        lineTo(backCorners[next].x, backCorners[next].y)
                        lineTo(frontCorners[next].x, frontCorners[next].y)
                        lineTo(frontCorners[i].x, frontCorners[i].y)
                        close()
                    }
                    drawPath(
                        sidePath,
                        brush = Brush.linearGradient(
                            colors = listOf(metalRimColor, chassisColor, metalRimColor),
                            start = Offset(backCorners[i].x, backCorners[i].y),
                            end = Offset(frontCorners[next].x, frontCorners[next].y)
                        )
                    )
                    drawPath(
                        sidePath,
                        color = accentBezel.copy(alpha = 0.28f),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                // Front Screen Glass Face
                val frontPath = Path().apply {
                    moveTo(frontCorners[0].x, frontCorners[0].y)
                    for (i in 1 until frontCorners.size) lineTo(frontCorners[i].x, frontCorners[i].y)
                    close()
                }
                val screenGlassColor = Color(0xFF0F172A)
                drawPath(frontPath, color = screenGlassColor)

                // Front Rim Glow
                drawPath(
                    frontPath,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.85f),
                            secondaryColor.copy(alpha = 0.65f),
                            primaryColor.copy(alpha = 0.35f)
                        ),
                        start = Offset(frontCorners[0].x, frontCorners[0].y),
                        end = Offset(frontCorners[2].x, frontCorners[2].y)
                    ),
                    style = Stroke(width = 1.75.dp.toPx())
                )

                // Dynamic specular sheen reflection sweeping across glass
                val sheenX = (frontCorners[0].x + frontCorners[1].x) / 2f + effectiveRoll * (phoneW * 0.4f)
                val sheenY = (frontCorners[0].y + frontCorners[3].y) / 2f - effectivePitch * (phoneH * 0.4f)
                drawPath(
                    frontPath,
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.14f),
                            primaryColor.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(sheenX, sheenY),
                        radius = phoneW * 0.75f
                    )
                )

                // Camera Punch Hole on Top of Screen
                val cameraPunchVec = rotate3D(SpatialPhoneVec3(0f, -halfH + phoneH * 0.05f, halfThickness + 0.5f), effectivePitch, effectiveRoll)
                val projCamera = projectToViewport(cameraPunchVec, cx, cy, viewScale)
                if (projCamera.isVisible) {
                    drawCircle(
                        color = Color(0xFF020617),
                        radius = 4.5.dp.toPx() * projCamera.scale,
                        center = Offset(projCamera.x, projCamera.y)
                    )
                    drawCircle(
                        color = primaryColor.copy(alpha = 0.45f),
                        radius = 5.2.dp.toPx() * projCamera.scale,
                        center = Offset(projCamera.x, projCamera.y),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                // Speaker Grille on Top
                val spkVec1 = rotate3D(SpatialPhoneVec3(-phoneW * 0.08f, -halfH + phoneH * 0.024f, halfThickness + 0.5f), effectivePitch, effectiveRoll)
                val spkVec2 = rotate3D(SpatialPhoneVec3(phoneW * 0.08f, -halfH + phoneH * 0.024f, halfThickness + 0.5f), effectivePitch, effectiveRoll)
                val pSpk1 = projectToViewport(spkVec1, cx, cy, viewScale)
                val pSpk2 = projectToViewport(spkVec2, cx, cy, viewScale)
                if (pSpk1.isVisible && pSpk2.isVisible) {
                    drawLine(
                        color = Color(0xFF64748B),
                        start = Offset(pSpk1.x, pSpk1.y),
                        end = Offset(pSpk2.x, pSpk2.y),
                        strokeWidth = 2.dp.toPx() * pSpk1.scale,
                        cap = StrokeCap.Round
                    )
                }
            }

            // 4. Transform normalized screen coords (0..1, 0..1) to 3D local phone space
            val nodes = snapshot?.nodes.orEmpty()
            val screenW = (snapshot?.screenWidth ?: telemetry.screenWidth).coerceAtLeast(1)
            val screenH = (snapshot?.screenHeight ?: telemetry.screenHeight).coerceAtLeast(1)

            fun screenNormTo3D(normX: Float, normY: Float, zOffset: Float = halfThickness + 1.2f): SpatialPhoneVec3 {
                val lx = (normX - 0.5f) * phoneW * 0.92f
                val ly = (normY - 0.5f) * phoneH * 0.90f
                return rotate3D(SpatialPhoneVec3(lx, ly, zOffset), effectivePitch, effectiveRoll)
            }

            // 5. Render Extruded 3D UI Hierarchy Layers
            if (showNodeLayers && nodes.isNotEmpty()) {
                val maxDepth = (nodes.maxOfOrNull { it.depth } ?: 6).coerceAtLeast(1)
                // Filter meaningful clickable, editable or interactive nodes (max 24 to keep 60fps)
                val renderNodes = nodes.filter { it.clickable || it.editable || it.focused || it.depth <= 2 }
                    .take(24)

                renderNodes.forEach { node ->
                    val bounds = node.bounds
                    val normL = (bounds.left.toFloat() / screenW).coerceIn(0f, 1f)
                    val normT = (bounds.top.toFloat() / screenH).coerceIn(0f, 1f)
                    val normR = (bounds.right.toFloat() / screenW).coerceIn(0f, 1f)
                    val normB = (bounds.bottom.toFloat() / screenH).coerceIn(0f, 1f)
                    if (normR <= normL || normB <= normT) return@forEach

                    // Depth extrusion: deeper nodes hover slightly forward
                    val depthFraction = (node.depth.toFloat() / maxDepth).coerceIn(0f, 1f)
                    val zExtrude = halfThickness + 2f + (depthFraction * 14f * depthExtrusionMultiplier)

                    val pTL = projectToViewport(screenNormTo3D(normL, normT, zExtrude), cx, cy, viewScale)
                    val pTR = projectToViewport(screenNormTo3D(normR, normT, zExtrude), cx, cy, viewScale)
                    val pBR = projectToViewport(screenNormTo3D(normR, normB, zExtrude), cx, cy, viewScale)
                    val pBL = projectToViewport(screenNormTo3D(normL, normB, zExtrude), cx, cy, viewScale)

                    if (pTL.isVisible && pTR.isVisible && pBR.isVisible && pBL.isVisible) {
                        val nodePath = Path().apply {
                            moveTo(pTL.x, pTL.y)
                            lineTo(pTR.x, pTR.y)
                            lineTo(pBR.x, pBR.y)
                            lineTo(pBL.x, pBL.y)
                            close()
                        }

                        val isTargeted = targetNodeRefId != null && node.refId == targetNodeRefId
                        val nodeColor = when {
                            isTargeted -> secondaryColor
                            node.clickable -> primaryColor
                            node.editable -> tertiaryColor
                            else -> Color(0xFF94A3B8)
                        }

                        // Fill glass plane
                        drawPath(
                            nodePath,
                            color = nodeColor.copy(alpha = if (isTargeted) 0.32f else 0.08f)
                        )
                        // Glowing perimeter
                        drawPath(
                            nodePath,
                            color = nodeColor.copy(alpha = if (isTargeted) 0.95f else 0.45f),
                            style = Stroke(width = (if (isTargeted) 2.2.dp else 1.dp).toPx())
                        )
                    }
                }
            }

            // Helper projecting normalized screen coordinate + zOffset into ProjectedSpark
            fun projectNorm(normX: Float, normY: Float, zOffset: Float): ProjectedSpark {
                val p = projectToViewport(screenNormTo3D(normX, normY, zOffset), cx, cy, viewScale)
                return ProjectedSpark(p.x, p.y, p.scale, p.isVisible)
            }

            // 6. Mirrored Live Gestures in Real 3D Space (properly normalized coordinates + 3D particles & ripples)
            gestureEvents.forEach { event ->
                val elapsed = nowMs - event.startedAtMs
                if (elapsed < 0L || elapsed > (event.durationMs + 2400L)) return@forEach

                val animProgress = (elapsed.toFloat() / maxOf(1L, event.durationMs)).coerceIn(0f, 1f)
                val fadeTail = if (elapsed > event.durationMs) {
                    (1f - (elapsed - event.durationMs).toFloat() / 2400L).coerceIn(0f, 1f)
                } else 1f

                val isSuccess = event.status == GestureVisualStatus.COMPLETED
                val isFail = event.status == GestureVisualStatus.FAILED
                val gestureColor = when {
                    isFail -> errorColor
                    event.type == GestureVisualType.SWIPE || event.type == GestureVisualType.DRAG_DROP || event.type == GestureVisualType.SCROLL -> secondaryColor
                    event.type == GestureVisualType.LONG_PRESS || event.type == GestureVisualType.PINCH_IN || event.type == GestureVisualType.PINCH_OUT -> tertiaryColor
                    isSuccess -> secondaryColor
                    else -> primaryColor
                }
                val accentSparkColor = when {
                    isFail -> errorColor
                    gestureColor == primaryColor -> secondaryColor
                    else -> tertiaryColor
                }
                val eventSeed = event.id.hashCode()
                val baseZ = halfThickness + 6f
                val allPoints = event.strokes.flatMap { it.points }

                when (event.type) {
                    GestureVisualType.TAP,
                    GestureVisualType.DOUBLE_TAP,
                    GestureVisualType.LONG_PRESS,
                    GestureVisualType.NODE_CLICK -> {
                        val normPt = allPoints.firstOrNull()?.let {
                            normalizeGestureEventPoint(it, event, screenW.toFloat(), screenH.toFloat())
                        } ?: Offset(0.5f, 0.5f)
                        val isDouble = event.type == GestureVisualType.DOUBLE_TAP
                        val isLong = event.type == GestureVisualType.LONG_PRESS

                        drawVolumetricRipple3D(
                            originNormX = normPt.x,
                            originNormY = normPt.y,
                            baseZ = baseZ,
                            progress = animProgress,
                            fadeTail = fadeTail,
                            color = gestureColor,
                            accentColor = accentSparkColor,
                            ringCount = if (isDouble) 4 else 3,
                            maxRadiusNormX = if (isLong) 0.30f else 0.25f,
                            project = ::projectNorm
                        )

                        if (isLong) {
                            // Charging halo arc projected around long-press center
                            val pTap = projectNorm(normPt.x, normPt.y, baseZ + 3f)
                            if (pTap.visible) {
                                val arcR = 16.dp.toPx() * pTap.scale
                                drawArc(
                                    color = gestureColor.copy(alpha = (0.95f * fadeTail).coerceIn(0f, 1f)),
                                    startAngle = -90f,
                                    sweepAngle = 360f * animProgress,
                                    useCenter = false,
                                    topLeft = Offset(pTap.x - arcR, pTap.y - arcR),
                                    size = Size(arcR * 2f, arcR * 2f),
                                    style = Stroke(width = 3.2.dp.toPx() * pTap.scale, cap = StrokeCap.Round)
                                )
                            }
                        }

                        drawDeterministicParticleBurst3D(
                            seed = eventSeed,
                            originNormX = normPt.x,
                            originNormY = normPt.y,
                            baseZ = baseZ,
                            progress = animProgress,
                            fadeTail = fadeTail,
                            primaryColor = gestureColor,
                            accentColor = accentSparkColor,
                            sparkCount = if (isDouble) 22 else 16,
                            spreadNorm = if (isLong) 0.28f else 0.24f,
                            maxLiftZ = 44f,
                            project = ::projectNorm
                        )
                    }

                    GestureVisualType.SWIPE,
                    GestureVisualType.DRAG_DROP,
                    GestureVisualType.SCROLL -> {
                        if (allPoints.size >= 2) {
                            val normPoints = allPoints.map { pt ->
                                normalizeGestureEventPoint(pt, event, screenW.toFloat(), screenH.toFloat())
                            }
                            val projectedPoints = normPoints.mapIndexed { idx, np ->
                                // Subtle 3D arc lifting off the glass midway through the swipe
                                val frac = idx.toFloat() / (normPoints.size - 1).coerceAtLeast(1)
                                val arcZ = baseZ + sin(frac * PI.toFloat()) * 14f
                                projectNorm(np.x, np.y, arcZ)
                            }.filter { it.visible }

                            if (projectedPoints.size >= 2) {
                                val swipePath = Path().apply {
                                    moveTo(projectedPoints[0].x, projectedPoints[0].y)
                                    for (i in 1 until projectedPoints.size) {
                                        lineTo(projectedPoints[i].x, projectedPoints[i].y)
                                    }
                                }

                                // Soft volumetric glow ribbon trajectory
                                drawPath(
                                    swipePath,
                                    color = gestureColor.copy(alpha = 0.28f * fadeTail),
                                    style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                                drawPath(
                                    swipePath,
                                    color = gestureColor.copy(alpha = 0.88f * fadeTail),
                                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                                drawPath(
                                    swipePath,
                                    color = Color.White.copy(alpha = 0.92f * fadeTail),
                                    style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
                                )

                                // Drifting 3D glowing ember wake along trajectory
                                drawDeterministicTrailSparks3D(
                                    seed = eventSeed,
                                    projectedPath = projectedPoints,
                                    motionProgress = animProgress,
                                    fadeTail = fadeTail,
                                    primaryColor = gestureColor,
                                    accentColor = accentSparkColor,
                                    sparkCount = 20
                                )

                                // Start origin ripple
                                val startNorm = normPoints.first()
                                drawVolumetricRipple3D(
                                    originNormX = startNorm.x,
                                    originNormY = startNorm.y,
                                    baseZ = baseZ,
                                    progress = (animProgress * 1.4f).coerceIn(0f, 1f),
                                    fadeTail = fadeTail * 0.72f,
                                    color = gestureColor,
                                    accentColor = accentSparkColor,
                                    ringCount = 2,
                                    maxRadiusNormX = 0.14f,
                                    project = ::projectNorm
                                )

                                // Traveling comet head + burst at arrival
                                val fIdx = (projectedPoints.size - 1) * animProgress
                                val i0 = fIdx.toInt().coerceIn(0, projectedPoints.size - 1)
                                val i1 = (i0 + 1).coerceIn(0, projectedPoints.size - 1)
                                val segT = fIdx - i0
                                val headX = projectedPoints[i0].x + (projectedPoints[i1].x - projectedPoints[i0].x) * segT
                                val headY = projectedPoints[i0].y + (projectedPoints[i1].y - projectedPoints[i0].y) * segT
                                val headScale = projectedPoints[i0].scale
                                drawCircle(
                                    color = gestureColor.copy(alpha = 0.42f * fadeTail),
                                    radius = 15.dp.toPx() * headScale,
                                    center = Offset(headX, headY)
                                )
                                drawCircle(
                                    color = gestureColor.copy(alpha = 0.85f * fadeTail),
                                    radius = 8.dp.toPx() * headScale,
                                    center = Offset(headX, headY)
                                )
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.98f * fadeTail),
                                    radius = 4.2.dp.toPx() * headScale,
                                    center = Offset(headX, headY)
                                )

                                if (animProgress >= 0.85f) {
                                    val endNorm = normPoints.last()
                                    val endProg = ((animProgress - 0.85f) / 0.15f).coerceIn(0f, 1f)
                                    drawDeterministicParticleBurst3D(
                                        seed = eventSeed + 17,
                                        originNormX = endNorm.x,
                                        originNormY = endNorm.y,
                                        baseZ = baseZ,
                                        progress = endProg.coerceAtLeast(0.15f),
                                        fadeTail = fadeTail,
                                        primaryColor = gestureColor,
                                        accentColor = accentSparkColor,
                                        sparkCount = 10,
                                        spreadNorm = 0.16f,
                                        maxLiftZ = 28f,
                                        project = ::projectNorm
                                    )
                                }
                            }
                        }
                    }

                    GestureVisualType.PINCH_IN,
                    GestureVisualType.PINCH_OUT,
                    GestureVisualType.MULTI_TOUCH -> {
                        if (event.strokes.size >= 2) {
                            event.strokes.take(4).forEachIndexed { strokeIdx, stroke ->
                                val pts = stroke.points
                                if (pts.isEmpty()) return@forEachIndexed
                                if (pts.size == 1) {
                                    val np = normalizeGestureEventPoint(pts[0], event, screenW.toFloat(), screenH.toFloat())
                                    drawVolumetricRipple3D(
                                        originNormX = np.x,
                                        originNormY = np.y,
                                        baseZ = baseZ,
                                        progress = animProgress,
                                        fadeTail = fadeTail,
                                        color = gestureColor,
                                        accentColor = accentSparkColor,
                                        ringCount = 2,
                                        maxRadiusNormX = 0.18f,
                                        project = ::projectNorm
                                    )
                                } else {
                                    val projectedStroke = pts.map { pt ->
                                        val np = normalizeGestureEventPoint(pt, event, screenW.toFloat(), screenH.toFloat())
                                        projectNorm(np.x, np.y, baseZ + 6f)
                                    }.filter { it.visible }
                                    if (projectedStroke.size >= 2) {
                                        val path = Path().apply {
                                            moveTo(projectedStroke[0].x, projectedStroke[0].y)
                                            for (i in 1 until projectedStroke.size) lineTo(projectedStroke[i].x, projectedStroke[i].y)
                                        }
                                        drawPath(
                                            path,
                                            color = gestureColor.copy(alpha = 0.30f * fadeTail),
                                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                        drawPath(
                                            path,
                                            color = gestureColor.copy(alpha = 0.90f * fadeTail),
                                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                        drawDeterministicTrailSparks3D(
                                            seed = eventSeed + strokeIdx * 41,
                                            projectedPath = projectedStroke,
                                            motionProgress = animProgress,
                                            fadeTail = fadeTail,
                                            primaryColor = gestureColor,
                                            accentColor = accentSparkColor,
                                            sparkCount = 12
                                        )
                                    }
                                }
                            }
                        } else {
                            val centerNorm = allPoints.firstOrNull()?.let {
                                normalizeGestureEventPoint(it, event, screenW.toFloat(), screenH.toFloat())
                            } ?: Offset(0.5f, 0.5f)
                            drawVolumetricRipple3D(
                                originNormX = centerNorm.x,
                                originNormY = centerNorm.y,
                                baseZ = baseZ,
                                progress = animProgress,
                                fadeTail = fadeTail,
                                color = gestureColor,
                                accentColor = accentSparkColor,
                                ringCount = 3,
                                maxRadiusNormX = 0.28f,
                                project = ::projectNorm
                            )
                            drawDeterministicParticleBurst3D(
                                seed = eventSeed,
                                originNormX = centerNorm.x,
                                originNormY = centerNorm.y,
                                baseZ = baseZ,
                                progress = animProgress,
                                fadeTail = fadeTail,
                                primaryColor = gestureColor,
                                accentColor = accentSparkColor,
                                sparkCount = 14,
                                spreadNorm = 0.26f,
                                project = ::projectNorm
                            )
                        }
                    }

                    GestureVisualType.TEXT_INPUT -> {
                        val centerNorm = allPoints.firstOrNull()?.let {
                            normalizeGestureEventPoint(it, event, screenW.toFloat(), screenH.toFloat())
                        } ?: Offset(0.5f, 0.80f)
                        val pInput = projectNorm(centerNorm.x, centerNorm.y, baseZ + 2f)
                        if (pInput.visible) {
                            val glowW = phoneW * 0.48f * pInput.scale
                            val glowH = 18.dp.toPx() * pInput.scale
                            drawRoundRect(
                                color = gestureColor.copy(alpha = 0.24f * fadeTail),
                                topLeft = Offset(pInput.x - glowW / 2f, pInput.y - glowH / 2f),
                                size = Size(glowW, glowH),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                            )
                            drawRoundRect(
                                color = gestureColor.copy(alpha = 0.88f * fadeTail),
                                topLeft = Offset(pInput.x - glowW / 2f, pInput.y - glowH / 2f),
                                size = Size(glowW, glowH),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                                style = Stroke(width = 1.4.dp.toPx())
                            )
                        }
                        drawDeterministicParticleBurst3D(
                            seed = eventSeed,
                            originNormX = centerNorm.x,
                            originNormY = centerNorm.y,
                            baseZ = baseZ + 2f,
                            progress = animProgress,
                            fadeTail = fadeTail * 0.85f,
                            primaryColor = gestureColor,
                            accentColor = accentSparkColor,
                            sparkCount = 12,
                            spreadNorm = 0.22f,
                            maxLiftZ = 34f,
                            project = ::projectNorm
                        )
                    }

                    GestureVisualType.BACK,
                    GestureVisualType.NAVIGATION -> {
                        val originNorm = if (event.type == GestureVisualType.BACK) {
                            Offset(0.06f, 0.50f)
                        } else {
                            Offset(0.50f, 0.92f)
                        }
                        drawVolumetricRipple3D(
                            originNormX = originNorm.x,
                            originNormY = originNorm.y,
                            baseZ = baseZ,
                            progress = animProgress,
                            fadeTail = fadeTail,
                            color = gestureColor,
                            accentColor = accentSparkColor,
                            ringCount = 3,
                            maxRadiusNormX = 0.26f,
                            project = ::projectNorm
                        )
                        drawDeterministicParticleBurst3D(
                            seed = eventSeed,
                            originNormX = originNorm.x,
                            originNormY = originNorm.y,
                            baseZ = baseZ,
                            progress = animProgress,
                            fadeTail = fadeTail * 0.85f,
                            primaryColor = gestureColor,
                            accentColor = accentSparkColor,
                            sparkCount = 12,
                            spreadNorm = 0.22f,
                            maxLiftZ = 32f,
                            project = ::projectNorm
                        )
                    }
                }
            }

            // 7. Floating 3D Holographic HUD: Pulsing Target Reticle over Active Node
            if (!targetNodeRefId.isNullOrBlank()) {
                val targetNode = nodes.firstOrNull { it.refId == targetNodeRefId }
                if (targetNode != null) {
                    val bounds = targetNode.bounds
                    val normL = (bounds.left.toFloat() / screenW).coerceIn(0f, 1f)
                    val normT = (bounds.top.toFloat() / screenH).coerceIn(0f, 1f)
                    val normR = (bounds.right.toFloat() / screenW).coerceIn(0f, 1f)
                    val normB = (bounds.bottom.toFloat() / screenH).coerceIn(0f, 1f)

                    val pTL = projectToViewport(screenNormTo3D(normL, normT, halfThickness + 22f), cx, cy, viewScale)
                    val pTR = projectToViewport(screenNormTo3D(normR, normT, halfThickness + 22f), cx, cy, viewScale)
                    val pBR = projectToViewport(screenNormTo3D(normR, normB, halfThickness + 22f), cx, cy, viewScale)
                    val pBL = projectToViewport(screenNormTo3D(normL, normB, halfThickness + 22f), cx, cy, viewScale)

                    if (pTL.isVisible && pTR.isVisible && pBR.isVisible && pBL.isVisible) {
                        val pulseAlpha = 0.7f + 0.3f * sin(hudPulsePhase)
                        val reticleColor = secondaryColor.copy(alpha = pulseAlpha)
                        val cornerLen = 10.dp.toPx() * pTL.scale

                        // Top-Left bracket
                        drawLine(reticleColor, Offset(pTL.x, pTL.y), Offset(pTL.x + cornerLen, pTL.y), 2.5.dp.toPx())
                        drawLine(reticleColor, Offset(pTL.x, pTL.y), Offset(pTL.x, pTL.y + cornerLen), 2.5.dp.toPx())
                        // Top-Right bracket
                        drawLine(reticleColor, Offset(pTR.x, pTR.y), Offset(pTR.x - cornerLen, pTR.y), 2.5.dp.toPx())
                        drawLine(reticleColor, Offset(pTR.x, pTR.y), Offset(pTR.x, pTR.y + cornerLen), 2.5.dp.toPx())
                        // Bottom-Right bracket
                        drawLine(reticleColor, Offset(pBR.x, pBR.y), Offset(pBR.x - cornerLen, pBR.y), 2.5.dp.toPx())
                        drawLine(reticleColor, Offset(pBR.x, pBR.y), Offset(pBR.x, pBR.y - cornerLen), 2.5.dp.toPx())
                        // Bottom-Left bracket
                        drawLine(reticleColor, Offset(pBL.x, pBL.y), Offset(pBL.x + cornerLen, pBL.y), 2.5.dp.toPx())
                        drawLine(reticleColor, Offset(pBL.x, pBL.y), Offset(pBL.x, pBL.y - cornerLen), 2.5.dp.toPx())

                        // Center Target Reticle Crosshair
                        val centerTargetX = (pTL.x + pBR.x) / 2f
                        val centerTargetY = (pTL.y + pBR.y) / 2f
                        drawCircle(
                            color = reticleColor,
                            radius = 4.dp.toPx() * pTL.scale,
                            center = Offset(centerTargetX, centerTargetY),
                            style = Stroke(width = 1.25.dp.toPx())
                        )
                    }
                }
            }

            // 8. Floating 3D Holographic Thought Bubble / Agent Reasoning Panel
            val hudThought = activeThoughtText?.takeIf { it.isNotBlank() }
                ?: gestureEvents.firstOrNull()?.label?.takeIf { it.isNotBlank() }
                ?: if (telemetry.connected) "AI Agent Ready • Touch or run MCP automation" else "3D Spatial Phone Replica • Standby"

            val bubbleAnchor3D = rotate3D(SpatialPhoneVec3(0f, -halfH * 0.88f, halfThickness + 38f), effectivePitch, effectiveRoll)
            val pBubble = projectToViewport(bubbleAnchor3D, cx, cy, viewScale)
            if (pBubble.isVisible) {
                val boxW = (phoneW * 0.95f * pBubble.scale).coerceIn(160.dp.toPx(), 320.dp.toPx())
                val boxH = 40.dp.toPx() * pBubble.scale
                val bLeft = pBubble.x - boxW / 2f
                val bTop = pBubble.y - boxH / 2f

                // Holographic HUD Slab
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0F172A).copy(alpha = 0.88f),
                            Color(0xFF1E293B).copy(alpha = 0.92f)
                        ),
                        startY = bTop,
                        endY = bTop + boxH
                    ),
                    topLeft = Offset(bLeft, bTop),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.85f),
                            secondaryColor.copy(alpha = 0.85f),
                            primaryColor.copy(alpha = 0.85f)
                        ),
                        startX = bLeft,
                        endX = bLeft + boxW
                    ),
                    topLeft = Offset(bLeft, bTop),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = 1.25.dp.toPx())
                )

                // Laser connection lead line from thought bubble down to phone surface
                val phoneSurfacePt = projectToViewport(rotate3D(SpatialPhoneVec3(0f, -halfH * 0.88f, halfThickness), effectivePitch, effectiveRoll), cx, cy, viewScale)
                if (phoneSurfacePt.isVisible) {
                    drawLine(
                        color = primaryColor.copy(alpha = 0.55f),
                        start = Offset(pBubble.x, bTop + boxH),
                        end = Offset(phoneSurfacePt.x, phoneSurfacePt.y),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    )
                }

                // Render Native Canvas Text for 3D Parallax Thought (reusing remembered Paints)
                drawContext.canvas.nativeCanvas.apply {
                    titlePaint.textSize = (11.5f * pBubble.scale).coerceIn(10f, 14f) * density
                    subPaint.textSize = (9.5f * pBubble.scale).coerceIn(8.5f, 12f) * density

                    val prefix = if (activeThoughtText != null) "AGENT THOUGHT" else "SPATIAL MIRROR"
                    drawText(
                        prefix,
                        bLeft + 12.dp.toPx() * pBubble.scale,
                        bTop + 14.dp.toPx() * pBubble.scale,
                        titlePaint
                    )
                    val truncatedSub = if (hudThought.length > 34) hudThought.take(32) + "…" else hudThought
                    drawText(
                        truncatedSub,
                        bLeft + 12.dp.toPx() * pBubble.scale,
                        bTop + 28.dp.toPx() * pBubble.scale,
                        subPaint
                    )
                }
            }

            // 9. Live Interactive User Touch/Drag 3D Particle Trails & Volumetric Ripples
            drawInteractiveGestureField(
                field = particleField,
                nowMs = nowMs
            )
        }
    }
}
