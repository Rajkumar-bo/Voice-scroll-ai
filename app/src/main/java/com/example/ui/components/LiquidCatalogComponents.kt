package com.example.ui.components

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

val LocalLiquidBottomTabScale = compositionLocalOf<() -> Float> { { 1f } }

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalLayerBackdrop.current ?: LocalAmbientBackdrop.current,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    capsuleHeight: Dp = 64.dp,
    content: @Composable RowScope.() -> Unit
) {
    if (tabsCount <= 0) return
    val coroutineScope = rememberCoroutineScope()
    val tabsBackdrop = rememberLayerBackdrop()
    val interactiveHighlight = rememberInteractiveHighlight()
    val currentSelectedIndex by rememberUpdatedState(selectedTabIndex)
    val currentOnTabSelected by rememberUpdatedState(onTabSelected)

    val dampedDragAnimation = remember(coroutineScope, tabsCount) {
        DampedDragAnimation(
            animationScope = coroutineScope,
            initialValue = currentSelectedIndex().coerceIn(0, tabsCount - 1).toFloat(),
            valueRange = 0f..(tabsCount - 1).coerceAtLeast(0).toFloat(),
            onDragStopped = { targetIndex ->
                if (targetIndex != currentSelectedIndex()) {
                    currentOnTabSelected(targetIndex)
                }
            }
        )
    }

    LaunchedEffect(dampedDragAnimation) {
        snapshotFlow { currentSelectedIndex().coerceIn(0, tabsCount - 1) }.collect { index ->
            dampedDragAnimation.animateToValue(index.toFloat())
        }
    }

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val totalWidth = maxWidth
        val tabWidth = totalWidth / tabsCount.coerceAtLeast(1)
        val density = LocalDensity.current
        val tabWidthPx = with(density) { tabWidth.toPx() }.coerceAtLeast(1f)
        dampedDragAnimation.tabWidthProvider = { tabWidthPx }

        val rawValue = dampedDragAnimation.value
        val maxVal = (tabsCount - 1).coerceAtLeast(0).toFloat()
        val fraction = when {
            rawValue < 0f -> rawValue
            rawValue > maxVal -> rawValue - maxVal
            else -> 0f
        }
        val panelOffset = with(density) {
            4.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction).coerceAtMost(1f))
        }

        val effectiveBackdrop = backdrop ?: emptyBackdrop()
        val pillShape = RoundedCornerShape(999.dp)
        val combinedBackdrop = rememberCombinedBackdrop(effectiveBackdrop, tabsBackdrop)
        val activeProgress = lerp(0.6f, 1.0f, dampedDragAnimation.pressProgress).coerceIn(0f, 1f)
        val lensBoost = lerp(0.6f, 1.2f, dampedDragAnimation.pressProgress)

        // Layer A: Outer capsule bar (sibling)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(capsuleHeight)
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = effectiveBackdrop,
                    shape = { pillShape },
                    shadow = null,
                    effects = {
                        vibrancy()
                        val glassBlur = GlassSettingsState.blurRadiusDp()
                        if (glassBlur > 0.1f) blur(glassBlur.dp.toPx())
                        lens(
                            refractionHeight = 20.dp.toPx(),
                            refractionAmount = 40.dp.toPx(),
                            chromaticAberration = true
                        )
                    },
                    layerBlock = {
                        val progress = interactiveHighlight.pressProgress
                        val s = lerp(1f, 1f + 16.dp.toPx() / size.width.coerceAtLeast(1f), progress)
                        scaleX = s
                        scaleY = s
                    },
                    onDrawSurface = { drawRect(GlassSettingsState.surfaceTint()) }
                )
                .then(interactiveHighlight.modifier)
                .border(1.dp, Color.White.copy(alpha = 0.25f), pillShape)
                .clip(pillShape)
        )

        // Layer B: Hidden magnified accent layer (sibling)
        if (backdrop != null) {
            val progress = dampedDragAnimation.pressProgress
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(capsuleHeight)
                    .clearAndSetSemantics { }
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
            ) {
                CompositionLocalProvider(
                    LocalLiquidBottomTabScale provides { lerp(1f, 1.2f, progress) },
                    LocalContentColor provides accentColor
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) { content() }
                }
            }
        }

        // Layer C: Draggable, velocity-deforming morphing active pill (sibling)
        Box(
            modifier = Modifier
                .width(tabWidth)
                .height((capsuleHeight - 10.dp).coerceAtLeast(32.dp))
                .padding(horizontal = 4.dp)
                .graphicsLayer {
                    translationX = dampedDragAnimation.value * tabWidthPx + panelOffset
                    scaleX = dampedDragAnimation.scaleX
                    scaleY = dampedDragAnimation.scaleY
                    val velocity = dampedDragAnimation.velocity / 10f
                    scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                    scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                }
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier)
                .drawBackdrop(
                    backdrop = combinedBackdrop,
                    shape = { pillShape },
                    effects = {
                        lens(
                            refractionHeight = 10.dp.toPx() * lensBoost,
                            refractionAmount = 14.dp.toPx() * lensBoost,
                            chromaticAberration = true
                        )
                    },
                    highlight = { Highlight.Default.copy(alpha = activeProgress) },
                    shadow = { Shadow(alpha = activeProgress) },
                    innerShadow = { InnerShadow(radius = 8.dp * lensBoost, alpha = activeProgress) },
                    onDrawSurface = {
                        drawRect(GlassSettingsState.pillTint(accentColor))
                    }
                )
                .border(1.dp, Color.White.copy(alpha = 0.32f), pillShape)
        )

        // Foreground Interactive Content (sibling)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(capsuleHeight),
            verticalAlignment = Alignment.CenterVertically
        ) { content() }
    }
}

@Composable
fun RowScope.LiquidBottomTab(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val dynamicScale = LocalLiquidBottomTabScale.current()
    val isSelectedScale by animateFloatAsState(
        targetValue = if (selected) 1.06f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 300f),
        label = "tab_selected_scale"
    )
    Box(
        modifier = modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                onClick = onClick,
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                val s = dynamicScale * isSelectedScale
                scaleX = s
                scaleY = s
            }
        ) {
            CompositionLocalProvider(
                LocalContentColor provides if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                icon()
                Spacer(Modifier.height(2.dp))
                label()
            }
        }
    }
}

@Composable
fun LiquidButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalLayerBackdrop.current ?: LocalAmbientBackdrop.current,
    shape: Shape = RoundedCornerShape(999.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interactiveHighlight = rememberInteractiveHighlight()
    val effectiveBackdrop = backdrop ?: emptyBackdrop()
    Box(
        modifier = modifier
            .then(interactiveHighlight.gestureModifier)
            .drawBackdrop(
                backdrop = effectiveBackdrop,
                shape = { shape },
                shadow = null,
                effects = {
                    vibrancy()
                    val glassBlur = GlassSettingsState.blurRadiusDp()
                    if (glassBlur > 0.1f) blur(glassBlur.dp.toPx())
                    lens(
                        refractionHeight = 20.dp.toPx(),
                        refractionAmount = 40.dp.toPx(),
                        chromaticAberration = true
                    )
                },
                layerBlock = {
                    val width = size.width.coerceAtLeast(1f)
                    val heightPx = size.height.coerceAtLeast(1f)
                    val progress = interactiveHighlight.pressProgress
                    val scale = lerp(1f, 1.09f, progress)
                    val maxOffset = size.minDimension.coerceAtLeast(1f)
                    val offset = interactiveHighlight.offset
                    translationX = maxOffset * tanh(0.08f * offset.x / maxOffset)
                    translationY = maxOffset * tanh(0.08f * offset.y / maxOffset)
                    val maxDragScale = 6f.dp.toPx() / heightPx
                    val offsetAngle = atan2(offset.y, offset.x)
                    scaleX = scale + maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension.coerceAtLeast(1f)) * (width / heightPx).fastCoerceAtMost(1f)
                    scaleY = scale + maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension.coerceAtLeast(1f)) * (heightPx / width).fastCoerceAtMost(1f)
                },
                onDrawSurface = { drawRect(GlassSettingsState.surfaceTint()) }
            )
            .then(interactiveHighlight.modifier)
            .border(1.dp, Color.White.copy(alpha = 0.25f), shape)
            .clip(shape)
            .clickable(
                onClick = onClick,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            content()
        }
    }
}

@Composable
fun LiquidIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalLayerBackdrop.current ?: LocalAmbientBackdrop.current,
    size: Dp = 48.dp,
    content: @Composable () -> Unit
) {
    LiquidButton(
        onClick = onClick,
        modifier = modifier.size(size),
        backdrop = backdrop,
        shape = RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(0.dp)
    ) { content() }
}
