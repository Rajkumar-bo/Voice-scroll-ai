package com.example.ui.components

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stable 3D tilt controller backed by Compose Snapshot FloatStates.
 * Reading [pitch] and [roll] inside graphicsLayer {} or Canvas {} happens
 * purely during the draw/layer phase with zero unnecessary recompositions.
 */
@Stable
class Tilt3DController {
    private val sensorPitchState = mutableFloatStateOf(0f)
    private val sensorRollState = mutableFloatStateOf(0f)
    private var ambientPhaseSource: androidx.compose.runtime.State<Float>? = null

    internal fun updateSensor(pitch: Float, roll: Float) {
        if (!pitch.isFinite() || !roll.isFinite()) return
        sensorPitchState.floatValue = pitch.coerceIn(-1f, 1f)
        sensorRollState.floatValue = roll.coerceIn(-1f, 1f)
    }

    internal fun bindAmbientPhase(state: androidx.compose.runtime.State<Float>) {
        ambientPhaseSource = state
    }

    /** Normalized pitch in roughly [-1, 1], combining real device tilt + gentle ambient 3D sway. */
    val pitch: Float
        get() {
            val phaseRad = ambientPhaseSource?.value ?: 0f
            val ambient = sin(phaseRad.toDouble()).toFloat() * 0.24f
            return (sensorPitchState.floatValue * 0.78f + ambient).coerceIn(-1f, 1f)
        }

    /** Normalized roll in roughly [-1, 1], combining real device tilt + gentle ambient 3D sway. */
    val roll: Float
        get() {
            val phaseRad = ambientPhaseSource?.value ?: 0f
            val ambient = cos(phaseRad.toDouble() * 0.85).toFloat() * 0.28f
            return (sensorRollState.floatValue * 0.78f + ambient).coerceIn(-1f, 1f)
        }

    /** Continuous ambient phase in radians [0, 2π) for synchronized 3D specular highlights. */
    val phase: Float
        get() = ambientPhaseSource?.value ?: 0f
}

val LocalTilt3D = compositionLocalOf { Tilt3DController() }

/**
 * Provides real-time 3D perspective tilt driven by Android's gravity/accelerometer sensor
 * (requires zero permissions) blended with a silky ambient 3D motion wave so every surface
 * remains vividly 3D-animated even on stationary devices or emulators.
 *
 * Reads the animated phase lazily inside draw/graphicsLayer scopes so the root tree never
 * recomposes at 60fps.
 */
@Composable
fun ProvideTilt3DSensor(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val controller = remember { Tilt3DController() }

    // Continuous smooth ambient 3D wave (bound as State<Float> — zero root recompositions)
    val infiniteTransition = rememberInfiniteTransition(label = "ambient_tilt_3d")
    val ambientPhaseState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ambient_phase_3d"
    )
    controller.bindAmbientPhase(ambientPhaseState)

    // Live hardware gravity / accelerometer sensor (no permissions required)
    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        var filteredPitch = 0f
        var filteredRoll = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values.getOrNull(0) ?: 0f
                val y = event.values.getOrNull(1) ?: 0f
                if (!x.isFinite() || !y.isFinite()) return
                // Normalize typical handheld tilt range (~5 m/s^2) into [-1, 1]
                val targetRoll = (-x / 5.5f).coerceIn(-1f, 1f)
                val targetPitch = ((y - 4.5f) / 5.5f).coerceIn(-1f, 1f)
                // Low-pass filter for buttery 60fps smoothness
                filteredRoll += (targetRoll - filteredRoll) * 0.10f
                filteredPitch += (targetPitch - filteredPitch) * 0.10f
                controller.updateSensor(filteredPitch, filteredRoll)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        if (sensorManager != null && sensor != null) {
            runCatching {
                sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }

        onDispose {
            runCatching { sensorManager?.unregisterListener(listener) }
        }
    }

    CompositionLocalProvider(LocalTilt3D provides controller) {
        content()
    }
}

/**
 * Gives any Card or Surface real 3D perspective depth:
 * - Dynamic perspective tilt (`cameraDistance`, `rotationX`, `rotationY`) synced to device tilt + ambient motion
 * - Live moving radial holographic specular sheen across the surface
 * - Extruded 3D bottom bevel rim and subtle holographic edge glow
 */
fun Modifier.card3DDepth(
    tiltMultiplier: Float = 1f,
    maxTiltDeg: Float = 5.5f,
    cornerRadius: Dp = 18.dp,
    accentColor: Color? = null,
    enableSpecular: Boolean = true
): Modifier = composed {
    val tilt = LocalTilt3D.current
    val resolvedAccent = accentColor ?: MaterialTheme.colorScheme.primary

    this
        .graphicsLayer {
            cameraDistance = (14f * density).coerceAtLeast(8f)
            rotationX = (-tilt.pitch * maxTiltDeg * tiltMultiplier).coerceIn(-10f, 10f)
            rotationY = (tilt.roll * maxTiltDeg * tiltMultiplier).coerceIn(-10f, 10f)
        }
        .drawWithContent {
            drawContent()
            if (size.width <= 1f || size.height <= 1f) return@drawWithContent
            val radiusPx = cornerRadius.toPx()
            val cr = CornerRadius(radiusPx, radiusPx)

            if (enableSpecular) {
                val lightX = size.width * (0.5f + tilt.roll * 0.42f)
                val lightY = size.height * (0.28f - tilt.pitch * 0.35f)
                val gradRadius = (size.maxDimension * 0.85f).coerceAtLeast(1f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            resolvedAccent.copy(alpha = 0.11f),
                            Color.White.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(lightX, lightY),
                        radius = gradRadius
                    ),
                    cornerRadius = cr
                )
            }

            // Extruded 3D bevel highlight along top-left & subtle shadow rim along bottom-right
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        resolvedAccent.copy(alpha = 0.36f),
                        Color.White.copy(alpha = 0.08f),
                        resolvedAccent.copy(alpha = 0.20f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                ),
                cornerRadius = cr,
                style = Stroke(width = 1.1.dp.toPx())
            )
        }
}

/**
 * Per-card interactive + sensor-fused 3D perspective state.
 * Backed by Snapshot State<Float> references so child [depthLayer3D] modifiers read values
 * purely during the draw/layer phase with zero recompositions at 60fps.
 */
@Stable
class Card3DTiltState(
    private val globalTilt: Tilt3DController
) {
    private var touchPitchSource: androidx.compose.runtime.State<Float>? = null
    private var touchRollSource: androidx.compose.runtime.State<Float>? = null
    private var pressSource: androidx.compose.runtime.State<Float>? = null

    internal fun bindAnimations(
        pitch: androidx.compose.runtime.State<Float>,
        roll: androidx.compose.runtime.State<Float>,
        press: androidx.compose.runtime.State<Float>
    ) {
        touchPitchSource = pitch
        touchRollSource = roll
        pressSource = press
    }

    val combinedPitch: Float
        get() = (globalTilt.pitch * 0.72f + (touchPitchSource?.value ?: 0f) * 0.85f).coerceIn(-1.25f, 1.25f)

    val combinedRoll: Float
        get() = (globalTilt.roll * 0.72f + (touchRollSource?.value ?: 0f) * 0.85f).coerceIn(-1.25f, 1.25f)

    val pressProgress: Float
        get() = (pressSource?.value ?: 0f).coerceIn(0f, 1f)
}

val LocalCard3DTilt = compositionLocalOf<Card3DTiltState?> { null }

/**
 * Hero-grade multi-plane 3D floating card for dashboard slabs:
 * - Fuses live device gravity/accelerometer tilt + ambient 3D sway + interactive touch-point perspective tilt
 *   (observes [PointerEventPass.Initial] without consuming gestures so scrolling & inner buttons always work)
 * - Renders 2 physical floating depth backplates in a lightweight [drawBehind] pass so tall cards inside
 *   [LazyColumn] maintain silky 60fps scrolling with zero extra GPU offscreen layer pressure
 * - Sweeps an iridescent specular spotlight & beveled holographic edge rim synced to tilt
 * - Provides [LocalCard3DTilt] so inner UI elements can float on independent Z-planes via [Modifier.depthLayer3D]
 */
@Composable
fun Floating3DDepthCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    cornerRadius: Dp = 20.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    borderWidth: Dp = 1.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    tiltMultiplier: Float = 1.0f,
    maxTiltDeg: Float = 8.5f,
    content: @Composable () -> Unit
) {
    val globalTilt = LocalTilt3D.current
    val cardTilt = remember(globalTilt) { Card3DTiltState(globalTilt) }

    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var targetTouchPitch by remember { mutableFloatStateOf(0f) }
    var targetTouchRoll by remember { mutableFloatStateOf(0f) }
    var isTouched by remember { mutableStateOf(false) }

    val animTouchPitch = animateFloatAsState(
        targetValue = targetTouchPitch,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "card3d_touch_pitch"
    )
    val animTouchRoll = animateFloatAsState(
        targetValue = targetTouchRoll,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "card3d_touch_roll"
    )
    val animPress = animateFloatAsState(
        targetValue = if (isTouched) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "card3d_press"
    )
    cardTilt.bindAnimations(animTouchPitch, animTouchRoll, animPress)

    val shadowSlabColor = MaterialTheme.colorScheme.surfaceContainerLowest

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { cardSize = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val activePointer = event.changes.firstOrNull { it.pressed }
                        if (activePointer != null && cardSize.width > 0 && cardSize.height > 0) {
                            isTouched = true
                            val normX = ((activePointer.position.x / cardSize.width.toFloat()) - 0.5f) * 2f
                            val normY = ((activePointer.position.y / cardSize.height.toFloat()) - 0.5f) * 2f
                            if (normX.isFinite() && normY.isFinite()) {
                                targetTouchRoll = normX.coerceIn(-1f, 1f)
                                targetTouchPitch = (-normY).coerceIn(-1f, 1f)
                            }
                        } else if (isTouched) {
                            isTouched = false
                            targetTouchRoll = 0f
                            targetTouchPitch = 0f
                        }
                    }
                }
            }
            // Lightweight multi-plane 3D floating backplates (Plane -2 & Plane -1) drawn directly behind card
            .drawBehind {
                if (size.width <= 1f || size.height <= 1f) return@drawBehind
                val pitch = cardTilt.combinedPitch
                val roll = cardTilt.combinedRoll
                val press = cardTilt.pressProgress
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                val strokePx = 1.dp.toPx()

                // Plane -2: Deep floating ambient shadow & glowing backplate
                val p2Dx = (-roll * 8.dp.toPx() * tiltMultiplier)
                val p2Dy = (pitch * 8.dp.toPx() * tiltMultiplier) + (6.dp.toPx() * (1f - press * 0.35f))
                drawRoundRect(
                    color = shadowSlabColor.copy(alpha = 0.56f),
                    topLeft = Offset(p2Dx, p2Dy),
                    size = size,
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.22f),
                    topLeft = Offset(p2Dx, p2Dy),
                    size = size,
                    cornerRadius = cr,
                    style = Stroke(width = strokePx)
                )

                // Plane -1: Mid-extruded holographic glass stratum
                val p1Dx = (-roll * 3.8.dp.toPx() * tiltMultiplier)
                val p1Dy = (pitch * 3.8.dp.toPx() * tiltMultiplier) + (2.8.dp.toPx() * (1f - press * 0.35f))
                drawRoundRect(
                    color = containerColor.copy(alpha = 0.42f),
                    topLeft = Offset(p1Dx, p1Dy),
                    size = size,
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.30f),
                    topLeft = Offset(p1Dx, p1Dy),
                    size = size,
                    cornerRadius = cr,
                    style = Stroke(width = strokePx)
                )
            }
    ) {
        // Plane 0: Primary Interactive 3D Perspective Card Surface
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val pitch = cardTilt.combinedPitch
                    val roll = cardTilt.combinedRoll
                    val press = cardTilt.pressProgress
                    cameraDistance = (12f * density).coerceAtLeast(8f)
                    rotationX = (-pitch * maxTiltDeg * tiltMultiplier).coerceIn(-13f, 13f)
                    rotationY = (roll * maxTiltDeg * tiltMultiplier).coerceIn(-13f, 13f)
                    val s = (1f - press * 0.012f).coerceIn(0.95f, 1.05f)
                    scaleX = s
                    scaleY = s
                }
                .drawWithContent {
                    drawContent()
                    if (size.width <= 1f || size.height <= 1f) return@drawWithContent
                    val pitch = cardTilt.combinedPitch
                    val roll = cardTilt.combinedRoll
                    val press = cardTilt.pressProgress
                    val radiusPx = cornerRadius.toPx()
                    val cr = CornerRadius(radiusPx, radiusPx)

                    // Dynamic specular 3D spotlight sweeping across the card as it tilts
                    val lightX = size.width * (0.5f + roll * 0.46f)
                    val lightY = size.height * (0.30f - pitch * 0.42f)
                    val gradRadius = (size.maxDimension * 0.82f).coerceAtLeast(1f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = (0.14f + press * 0.06f).coerceIn(0f, 1f)),
                                Color.White.copy(alpha = (0.06f + press * 0.04f).coerceIn(0f, 1f)),
                                Color.Transparent
                            ),
                            center = Offset(lightX, lightY),
                            radius = gradRadius
                        ),
                        cornerRadius = cr
                    )

                    // Diagonal glass reflection glint shifting with roll
                    val sheenOffset = (0.5f + roll * 0.55f) * size.width
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = (0.055f + press * 0.035f).coerceIn(0f, 1f)),
                                accentColor.copy(alpha = 0.09f),
                                Color.Transparent
                            ),
                            start = Offset(sheenOffset - size.width * 0.35f, 0f),
                            end = Offset(sheenOffset + size.width * 0.35f, size.height)
                        ),
                        cornerRadius = cr
                    )

                    // Crisp 3D rim light bezel
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.52f),
                                Color.White.copy(alpha = 0.16f),
                                accentColor.copy(alpha = 0.28f)
                            ),
                            start = Offset(
                                x = if (roll >= 0f) 0f else size.width,
                                y = if (pitch >= 0f) 0f else size.height
                            ),
                            end = Offset(
                                x = if (roll >= 0f) size.width else 0f,
                                y = if (pitch >= 0f) size.height else 0f
                            )
                        ),
                        cornerRadius = cr,
                        style = Stroke(width = 1.25.dp.toPx())
                    )
                },
            shape = shape,
            colors = CardDefaults.cardColors(containerColor = containerColor),
            border = BorderStroke(borderWidth, borderColor)
        ) {
            CompositionLocalProvider(LocalCard3DTilt provides cardTilt) {
                content()
            }
        }
    }
}

/**
 * Elevates an inner component onto an independent floating 3D parallax depth layer inside a
 * [Floating3DDepthCard] (or falls back to [LocalTilt3D]).
 *
 * Suggested elevation levels:
 * - `1.0f`: Mid-float panels (endpoint boxes, quota bars, readiness rows, toggles)
 * - `2.0f`: High-float elements (hero titles, KPI numbers, status badges, primary CTA buttons)
 * - `3.0f`: Orbital foreground centerpieces (3D holographic orbs, neural spheres, storage cubes)
 */
fun Modifier.depthLayer3D(
    elevationLevel: Float = 1f,
    castShadowColor: Color? = null,
    cornerRadius: Dp = 14.dp
): Modifier = composed {
    val cardTilt = LocalCard3DTilt.current
    val globalTilt = LocalTilt3D.current

    val shadowModifier = if (castShadowColor != null) {
        this.drawBehind {
            if (size.width <= 1f || size.height <= 1f) return@drawBehind
            val pitch = cardTilt?.combinedPitch ?: globalTilt.pitch
            val roll = cardTilt?.combinedRoll ?: globalTilt.roll
            val offsetX = -roll * (elevationLevel * 3.5f).dp.toPx()
            val offsetY = (pitch * (elevationLevel * 3.5f).dp.toPx()) + (elevationLevel * 2.5f).dp.toPx()
            drawRoundRect(
                color = castShadowColor.copy(alpha = (0.14f * elevationLevel).coerceIn(0f, 0.30f)),
                topLeft = Offset(offsetX, offsetY),
                size = size,
                cornerRadius = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
            )
        }
    } else {
        this
    }

    shadowModifier.graphicsLayer {
        val pitch = cardTilt?.combinedPitch ?: globalTilt.pitch
        val roll = cardTilt?.combinedRoll ?: globalTilt.roll
        val press = cardTilt?.pressProgress ?: 0f
        val parallaxPx = (elevationLevel * 4.5f).dp.toPx()

        cameraDistance = (12f * density).coerceAtLeast(8f)
        translationX = roll * parallaxPx
        translationY = -pitch * parallaxPx
        val popScale = (1f + (elevationLevel * 0.006f) + (press * elevationLevel * 0.005f)).coerceIn(0.95f, 1.08f)
        scaleX = popScale
        scaleY = popScale
    }
}

/**
 * Staggered 3D spring entrance animation: flips gently forward in 3D space (rotationX),
 * rises from below, and scales into crisp focus.
 */
fun Modifier.entrance3D(
    index: Int = 0,
    initialRotationX: Float = 18f,
    initialOffsetY: Float = 36f
): Modifier = composed {
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val staggerDelay = (index.coerceIn(0, 8) * 32L)
        if (staggerDelay > 0L) delay(staggerDelay)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    this.graphicsLayer {
        val p = progress.value.coerceIn(0f, 1.15f)
        cameraDistance = (14f * density).coerceAtLeast(8f)
        alpha = p.coerceIn(0f, 1f)
        rotationX = (1f - p) * initialRotationX
        translationY = (1f - p) * initialOffsetY
        val scale = (0.94f + 0.06f * p).coerceIn(0.9f, 1.05f)
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0.5f, 0.25f)
    }
}

/**
 * Tactile 3D button/tile press physics.
 * Uses [PointerEventPass.Initial] without consuming pointer events so underlying
 * Button / IconButton / clickable onClick callbacks always fire normally.
 */
fun Modifier.press3D(
    pressScale: Float = 0.95f,
    pressRotationX: Float = -7f,
    pressTranslationY: Float = 4f
): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = if (isPressed) pressScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "press3d_scale"
    )
    val rotXState = animateFloatAsState(
        targetValue = if (isPressed) pressRotationX else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "press3d_rotX"
    )
    val transYState = animateFloatAsState(
        targetValue = if (isPressed) pressTranslationY else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "press3d_transY"
    )

    this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressedNow = event.changes.any { it.pressed }
                    if (pressedNow != isPressed) {
                        isPressed = pressedNow
                    }
                }
            }
        }
        .graphicsLayer {
            cameraDistance = (12f * density).coerceAtLeast(8f)
            val s = scaleState.value.coerceIn(0.85f, 1.15f)
            scaleX = s
            scaleY = s
            rotationX = rotXState.value
            translationY = transYState.value
        }
}

/**
 * Continuous zero-gravity 3D floating motion for hero emblems, badges, and status orbs.
 */
fun Modifier.floating3D(
    phaseOffset: Float = 0f,
    amplitudeDp: Dp = 4.dp,
    maxRotationDeg: Float = 5f,
    durationMillis: Int = 3600
): Modifier = composed {
    val infiniteTransition = rememberInfiniteTransition(label = "floating_3d")
    val angleState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "floating_3d_angle"
    )

    this.graphicsLayer {
        val rad = angleState.value + phaseOffset
        cameraDistance = (12f * density).coerceAtLeast(8f)
        translationY = sin(rad.toDouble()).toFloat() * amplitudeDp.toPx()
        rotationY = cos(rad.toDouble()).toFloat() * maxRotationDeg
        rotationX = sin(rad.toDouble() * 0.7).toFloat() * (maxRotationDeg * 0.6f)
    }
}

/**
 * 3D active icon animation for NavigationBar / NavigationRail destinations.
 * Pops forward in Z-space and spins cleanly into focus when selected.
 */
fun Modifier.selected3DNavIcon(selected: Boolean): Modifier = composed {
    val scaleState = animateFloatAsState(
        targetValue = if (selected) 1.18f else 0.96f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "nav3d_scale"
    )
    val rotYState = animateFloatAsState(
        targetValue = if (selected) 360f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "nav3d_rotY"
    )
    val liftYState = animateFloatAsState(
        targetValue = if (selected) -3f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "nav3d_liftY"
    )

    this.graphicsLayer {
        cameraDistance = (10f * density).coerceAtLeast(8f)
        val s = scaleState.value.coerceIn(0.85f, 1.3f)
        scaleX = s
        scaleY = s
        rotationY = rotYState.value
        translationY = liftYState.value
    }
}

/**
 * 3D perspective carousel / cube-turn screen & tab switcher.
 * Smoothly swings incoming and outgoing destinations through 3D depth with camera perspective.
 */
@Composable
fun <T> AnimatedContent3D(
    targetState: T,
    modifier: Modifier = Modifier,
    directionOf: (initial: T, target: T) -> Int = { _, _ -> 1 },
    label: String = "animated_content_3d",
    content: @Composable (T) -> Unit
) {
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        transitionSpec = {
            val dir = directionOf(initialState, targetState).let { if (it == 0) 1 else it }
            val enter = fadeIn(animationSpec = tween(280, easing = FastOutSlowInEasing)) +
                scaleIn(
                    initialScale = 0.92f,
                    animationSpec = tween(320, easing = FastOutSlowInEasing)
                ) +
                slideInHorizontally(
                    initialOffsetX = { fullWidth -> (fullWidth * 0.16f * dir).toInt() },
                    animationSpec = tween(320, easing = FastOutSlowInEasing)
                )
            val exit = fadeOut(animationSpec = tween(200, easing = FastOutSlowInEasing)) +
                scaleOut(
                    targetScale = 0.94f,
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                ) +
                slideOutHorizontally(
                    targetOffsetX = { fullWidth -> (-fullWidth * 0.14f * dir).toInt() },
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                )
            ContentTransform(enter, exit)
        },
        label = label
    ) { state ->
        val swing = remember(state) { Animatable(14f) }
        LaunchedEffect(state) {
            swing.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        Box(
            modifier = Modifier.graphicsLayer {
                cameraDistance = (16f * density).coerceAtLeast(8f)
                rotationY = swing.value
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
        ) {
            content(state)
        }
    }
}
