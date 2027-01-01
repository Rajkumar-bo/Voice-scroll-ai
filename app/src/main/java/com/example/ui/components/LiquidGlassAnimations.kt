package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Adapted from Kyant0/AndroidLiquidGlass (v2.0.2) without custom AGSL RuntimeShaders.
 */
suspend fun PointerInputScope.inspectDragGestures(
    onDragStart: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val down = awaitFirstDown(requireUnconsumed = false)
        onDragStart(down.position)
        val pointerId = down.id
        var isCancelled = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == pointerId }
            if (change == null) {
                isCancelled = true
                break
            }
            if (!change.pressed) break
            val positionChange = change.positionChange()
            if (positionChange != Offset.Zero) {
                onDrag(change, positionChange)
            }
        }
        if (isCancelled) onDragCancel() else onDragEnd()
    }
}

class DampedDragAnimation(
    val animationScope: CoroutineScope,
    initialValue: Float = 0f,
    val valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    val visibilityThreshold: Float = 0.001f,
    val initialScale: Float = 1f,
    val pressedScale: Float = 72f / 56f,
    val onDragStarted: () -> Unit = {},
    val onDragStopped: (targetIndex: Int) -> Unit = {}
) {
    val valueAnimation = Animatable(initialValue, visibilityThreshold)
    val velocityAnimation = Animatable(0f, visibilityThreshold * 10f)
    val pressProgressAnimation = Animatable(0f, 0.001f)
    val scaleXAnimation = Animatable(initialScale, 0.001f)
    val scaleYAnimation = Animatable(initialScale, 0.001f)

    var targetValue by mutableFloatStateOf(initialValue)
        private set

    val value: Float get() = valueAnimation.value
    val velocity: Float get() = velocityAnimation.value
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val span: Float get() = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)

    private val velocityTracker = VelocityTracker()
    private val mutatorMutex = MutatorMutex()

    private val valueAnimationSpec = spring<Float>(dampingRatio = 0.58f, stiffness = 340f, visibilityThreshold = visibilityThreshold)
    private val velocityAnimationSpec = spring<Float>(dampingRatio = 0.45f, stiffness = 260f, visibilityThreshold = visibilityThreshold * 10f)
    private val pressProgressAnimationSpec = spring<Float>(dampingRatio = 0.55f, stiffness = 420f, visibilityThreshold = 0.001f)
    private val scaleXAnimationSpec = spring<Float>(dampingRatio = 0.48f, stiffness = 240f, visibilityThreshold = 0.001f)
    private val scaleYAnimationSpec = spring<Float>(dampingRatio = 0.56f, stiffness = 260f, visibilityThreshold = 0.001f)

    var tabWidthProvider: () -> Float = { 1f }

    fun press() {
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        animationScope.launch {
            withFrameNanos { }
            while (abs(valueAnimation.value - targetValue) >= max(span * 0.06f, 0.02f)) {
                withFrameNanos { }
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
        }
    }

    fun animateToValue(target: Float) {
        if (abs(target - targetValue) < visibilityThreshold && abs(target - value) < visibilityThreshold) return
        val clampedTarget = target.coerceIn(valueRange)
        targetValue = clampedTarget
        animationScope.launch {
            mutatorMutex.mutate {
                press()
                var lastTime = System.currentTimeMillis()
                var lastVal = valueAnimation.value
                valueAnimation.animateTo(clampedTarget, valueAnimationSpec) {
                    val now = System.currentTimeMillis()
                    val dt = (now - lastTime) / 1000f
                    if (dt > 0.001f) {
                        val currentVelocity = (value - lastVal) / dt
                        lastVal = value
                        lastTime = now
                        launch { velocityAnimation.animateTo(currentVelocity, velocityAnimationSpec) }
                    }
                }
                velocityAnimation.snapTo(0f)
                release()
            }
        }
    }

    fun dragBy(delta: Float) {
        targetValue = (valueAnimation.value + delta).coerceIn(valueRange)
        animationScope.launch {
            mutatorMutex.mutate(MutatePriority.UserInput) {
                val nextVal = (valueAnimation.value + delta).coerceIn(
                    valueRange.start - 0.35f,
                    valueRange.endInclusive + 0.35f
                )
                velocityTracker.addPosition(System.currentTimeMillis(), Offset(nextVal, 0f))
                val prevVal = valueAnimation.value
                valueAnimation.snapTo(nextVal)
                val currentVelocity = (nextVal - prevVal) / 0.016f
                launch { velocityAnimation.animateTo(currentVelocity, velocityAnimationSpec) }
            }
        }
    }

    val modifier: Modifier
        get() = Modifier.pointerInput(Unit) {
            inspectDragGestures(
                onDragStart = {
                    onDragStarted()
                    press()
                },
                onDragEnd = {
                    val targetIndex = value.roundToInt().coerceIn(
                        valueRange.start.toInt(),
                        valueRange.endInclusive.toInt()
                    )
                    animateToValue(targetIndex.toFloat())
                    onDragStopped(targetIndex)
                },
                onDragCancel = {
                    val targetIndex = value.roundToInt().coerceIn(
                        valueRange.start.toInt(),
                        valueRange.endInclusive.toInt()
                    )
                    animateToValue(targetIndex.toFloat())
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    dragBy(dragAmount.x / tabWidthProvider().coerceAtLeast(1f))
                }
            )
        }
}

class InteractiveHighlight(val coroutineScope: CoroutineScope) {
    val pressProgressAnimation = Animatable(0f, 0.001f)
    val positionAnimation = Animatable(Offset.Zero, Offset.VectorConverter, Offset(0.5f, 0.5f))

    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = positionAnimation.value
    var startPosition by mutableStateOf(Offset.Zero)

    private val pressProgressAnimationSpec = spring<Float>(dampingRatio = 0.45f, stiffness = 280f, visibilityThreshold = 0.001f)
    private val positionAnimationSpec = spring<Offset>(dampingRatio = 0.48f, stiffness = 260f, visibilityThreshold = Offset(0.5f, 0.5f))

    val gestureModifier: Modifier = Modifier.pointerInput(Unit) {
        inspectDragGestures(
            onDragStart = { pos ->
                startPosition = pos
                coroutineScope.launch { positionAnimation.snapTo(Offset.Zero) }
                coroutineScope.launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            },
            onDrag = { _, dragAmount ->
                coroutineScope.launch {
                    positionAnimation.animateTo(positionAnimation.value + dragAmount, positionAnimationSpec)
                }
            },
            onDragEnd = {
                coroutineScope.launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                coroutineScope.launch { positionAnimation.animateTo(Offset.Zero, positionAnimationSpec) }
            },
            onDragCancel = {
                coroutineScope.launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                coroutineScope.launch { positionAnimation.animateTo(Offset.Zero, positionAnimationSpec) }
            }
        )
    }

    val modifier: Modifier = Modifier.drawWithContent {
        drawContent()
        val progress = pressProgress
        if (progress > 0.001f && size.minDimension > 0f) {
            drawRect(color = Color.White.copy(alpha = 0.08f * progress), blendMode = BlendMode.Plus)
            val touchCenter = startPosition + offset
            val radius = (size.minDimension * 1.5f).coerceAtLeast(1f)
            drawRect(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.16f * progress),
                        0.5f to Color.White.copy(alpha = 0.12f * progress),
                        1.0f to Color.Transparent
                    ),
                    center = touchCenter,
                    radius = radius
                ),
                blendMode = BlendMode.Plus
            )
        }
    }
}

@Composable
fun rememberInteractiveHighlight(): InteractiveHighlight {
    val coroutineScope = rememberCoroutineScope()
    return remember(coroutineScope) { InteractiveHighlight(coroutineScope) }
}
