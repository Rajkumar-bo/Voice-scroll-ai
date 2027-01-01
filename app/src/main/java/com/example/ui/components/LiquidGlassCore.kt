package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

val LiquidGlassCapsuleShape = RoundedCornerShape(999.dp)
val BubbleTint = Color.Transparent // 100% transparent crystal-clear glass
val BubbleRim = Color.White.copy(alpha = 0.25f)

val LocalLayerBackdrop = compositionLocalOf<LayerBackdrop?> { null }
val LocalAmbientBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/**
 * Exact optical Liquid Glass material powered by `io.github.kyant0:backdrop:2.0.2`.
 * Zero-blur, fully transparent optical lens refraction (20.dp / 40.dp, chromaticAberration = true),
 * Color.Transparent surface, and full unclipped 1.dp white specular rim.
 */
@Composable
fun Modifier.liquidGlassBubble(
    backdrop: LayerBackdrop,
    shape: Shape = RoundedCornerShape(999.dp)
): Modifier = this
    .drawBackdrop(
        backdrop = backdrop,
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
        onDrawSurface = {
            drawRect(GlassSettingsState.surfaceTint())
        }
    )
    .drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val outlinePath = Path().apply {
            when (outline) {
                is Outline.Rounded -> addRoundRect(outline.roundRect)
                is Outline.Rectangle -> addRect(outline.rect)
                is Outline.Generic -> addPath(outline.path)
            }
        }
        val rimStroke = Stroke(width = 1.dp.toPx() * 2f)
        val rimBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.45f),
                0.35f to BubbleRim,
                0.75f to Color(0xFFA5F3FC).copy(alpha = 0.22f),
                1.0f to BubbleRim
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        onDrawWithContent {
            drawContent()
            clipPath(outlinePath) {
                drawPath(path = outlinePath, brush = rimBrush, style = rimStroke)
            }
        }
    }

@Composable
fun Modifier.liquidGlassBubble(
    shape: Shape = RoundedCornerShape(999.dp)
): Modifier {
    val backdrop = LocalLayerBackdrop.current ?: LocalAmbientBackdrop.current
    return if (backdrop != null) {
        this.liquidGlassBubble(backdrop = backdrop, shape = shape)
    } else {
        this
            .background(GlassSettingsState.surfaceTint(), shape)
            .border(1.dp, BubbleRim, shape)
    }
}

/**
 * Dual-layer backdrop wrapper preventing null backdrops and infinite recursion:
 * - `ambientBackdrop` captures ONLY `ambientMesh()` (safe for content() & nested containers).
 * - `backdrop` captures `ambientMesh() + scrollable content()` (safe for floatingOverlay()).
 */
@Composable
fun LiquidGlassBackground(
    modifier: Modifier = Modifier,
    ambientMesh: @Composable () -> Unit,
    content: @Composable () -> Unit,
    floatingOverlay: @Composable () -> Unit
) {
    GlassSettingsState.ensureLoaded(LocalContext.current)
    val backdrop = rememberLayerBackdrop()
    val ambientBackdrop = rememberLayerBackdrop()

    Box(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            Box(modifier = Modifier.fillMaxSize().layerBackdrop(ambientBackdrop)) {
                ambientMesh()
            }
            CompositionLocalProvider(
                LocalLayerBackdrop provides null,
                LocalAmbientBackdrop provides ambientBackdrop
            ) {
                content()
            }
        }
        CompositionLocalProvider(
            LocalLayerBackdrop provides backdrop,
            LocalAmbientBackdrop provides ambientBackdrop,
            LocalGlassOverlayMounted provides true
        ) {
            floatingOverlay()
        }
        GlassTransparencyOverlay(backdrop = backdrop)
    }
}

@Composable
fun LiquidGlassFrostedBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalLayerBackdrop provides null) {
        Box(modifier = modifier) { content() }
    }
}
