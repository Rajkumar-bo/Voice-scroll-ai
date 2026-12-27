package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Extruded multi-layer 3D animated text that tilts smoothly in perspective with the device
 * sensor and ambient holographic wave.
 *
 * Shadow extrusion layers are cleared from accessibility semantics so screen readers announce
 * the text exactly once. All motion reads happen inside [graphicsLayer] for zero recompositions.
 */
@Composable
fun Text3DAnimated(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = MaterialTheme.colorScheme.onSurface,
    depthColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
    highlightColor: Color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f),
    layers: Int = 3,
    depthStepDp: Dp = 1.2.dp,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    animateFloat: Boolean = false
) {
    val tilt = LocalTilt3D.current
    val resolvedStyle = style.merge(
        TextStyle(
            fontWeight = fontWeight ?: style.fontWeight,
            fontSize = if (fontSize != TextUnit.Unspecified) fontSize else style.fontSize,
            textAlign = textAlign ?: style.textAlign
        )
    )
    val safeLayers = layers.coerceIn(1, 5)

    Box(
        modifier = modifier.graphicsLayer {
            val phase = tilt.phase
            val bob = if (animateFloat) sin(phase.toDouble() * 1.4).toFloat() * 1.8.dp.toPx() else 0f
            cameraDistance = (14f * density).coerceAtLeast(8f)
            rotationX = (-tilt.pitch * 6.5f).coerceIn(-9f, 9f)
            rotationY = (tilt.roll * 7.5f).coerceIn(-10f, 10f)
            translationY = bob
        }
    ) {
        // Back AO-darkened Blender extrusion stack (non-semantic)
        val deepBackColor = lerp(Color(0xFF040814), depthColor, 0.42f)
        for (layerIdx in safeLayers downTo 1) {
            val frac = layerIdx.toFloat() / safeLayers.toFloat()
            val layerColor = if (layerIdx == safeLayers) {
                highlightColor.copy(alpha = 0.50f)
            } else {
                lerp(depthColor, deepBackColor, frac * 0.72f).copy(alpha = (0.86f - frac * 0.24f).coerceIn(0.32f, 0.90f))
            }
            Text(
                text = text,
                style = resolvedStyle,
                color = layerColor,
                maxLines = maxLines,
                overflow = overflow,
                modifier = Modifier
                    .clearAndSetSemantics { }
                    .graphicsLayer {
                        val stepPx = depthStepDp.toPx() * layerIdx
                        translationX = stepPx * 0.65f - tilt.roll * stepPx * 0.60f
                        translationY = stepPx * 1.15f + tilt.pitch * stepPx * 0.60f
                    }
            )
        }

        // Subtle crisp top-left studio bevel highlight rim (non-semantic)
        Text(
            text = text,
            style = resolvedStyle,
            color = Color.White.copy(alpha = 0.28f),
            maxLines = maxLines,
            overflow = overflow,
            modifier = Modifier
                .clearAndSetSemantics { }
                .graphicsLayer {
                    translationX = -0.6.dp.toPx() + tilt.roll * 0.8.dp.toPx()
                    translationY = -0.6.dp.toPx() - tilt.pitch * 0.8.dp.toPx()
                }
        )

        // Primary crisp front face
        Text(
            text = text,
            style = resolvedStyle,
            color = color,
            maxLines = maxLines,
            overflow = overflow
        )
    }
}

/**
 * Volumetric 3D animated icon badge with floating zero-gravity bob, extruded depth slab,
 * spinning neon orbital ring, specular glass highlight, and crisp perspective tilt.
 */
@Composable
fun Icon3DAnimated(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    showOrbitRing: Boolean = true,
    active: Boolean = true,
    phaseOffset: Float = 0f
) {
    val tilt = LocalTilt3D.current
    val infinite = rememberInfiniteTransition(label = "icon3d_orbit")
    val orbitDegState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (active) 4800 else 10000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "icon3d_ring_deg"
    )

    Box(
        modifier = modifier
            .size(containerSize)
            .graphicsLayer {
                val p = tilt.phase + phaseOffset
                val bobY = if (active) sin(p.toDouble() * 1.6).toFloat() * 2.2.dp.toPx() else 0f
                cameraDistance = (12f * density).coerceAtLeast(8f)
                rotationX = (-tilt.pitch * 13f).coerceIn(-18f, 18f)
                rotationY = (tilt.roll * 15f).coerceIn(-20f, 20f)
                translationY = bobY
            },
        contentAlignment = Alignment.Center
    ) {
        // Extruded backplate shadow + Blender shaded 3D sphere puck + orbital sheen ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            // Extruded darker 3D cylinder/puck edge wall
            drawCircle(
                color = lerp(Color(0xFF030712), accentColor, 0.35f).copy(alpha = 0.78f),
                radius = r * 0.86f,
                center = Offset(
                    center.x - tilt.roll * 1.8.dp.toPx(),
                    center.y + 3.0.dp.toPx() + tilt.pitch * 1.8.dp.toPx()
                )
            )

            // Ray-traced-look 3-point shaded Blender sphere badge
            drawBlenderShadedSphere(
                center = center,
                radius = r * 0.86f,
                baseColor = accentColor.copy(alpha = 0.82f),
                rimColor = lerp(secondaryColor, Color(0xFF93C5FD), 0.35f),
                alpha = 0.88f,
                castShadowOffset = Offset(-tilt.roll * 1.4.dp.toPx(), 4.2.dp.toPx())
            )

            // Crisp beveled rim catchlight
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.78f),
                        accentColor.copy(alpha = 0.55f),
                        secondaryColor.copy(alpha = 0.52f)
                    )
                ),
                radius = r * 0.84f,
                center = center,
                style = Stroke(width = 1.25.dp.toPx())
            )

            // Spinning orbital arc ring
            if (showOrbitRing) {
                rotate(degrees = orbitDegState.value, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                secondaryColor.copy(alpha = 0.90f),
                                Color.White.copy(alpha = 0.78f),
                                accentColor,
                                Color.Transparent
                            )
                        ),
                        startAngle = 0f,
                        sweepAngle = 215f,
                        useCenter = false,
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
            }
        }

        // Icon extruded shadow
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            tint = Color.Black.copy(alpha = 0.35f),
            modifier = Modifier
                .clearAndSetSemantics { }
                .size(iconSize)
                .graphicsLayer {
                    translationX = 1.dp.toPx() - tilt.roll * 1.4.dp.toPx()
                    translationY = 1.6.dp.toPx() + tilt.pitch * 1.4.dp.toPx()
                }
        )

        // Crisp front 3D Icon (white studio contrast over shaded sphere)
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    translationX = tilt.roll * 1.8.dp.toPx()
                    translationY = -tilt.pitch * 1.8.dp.toPx()
                }
        )
    }
}

/**
 * Glossy 3D animated emoji figurine badge with volumetric glass dome shading,
 * extruded bottom depth rim, zero-gravity floating motion, and a spring pop bounce on tap.
 */
@Composable
fun Emoji3DAnimated(
    emoji: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    fontSize: TextUnit = 18.sp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    phaseOffset: Float = 0f,
    showOrbitGlow: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val tilt = LocalTilt3D.current
    val scope = rememberCoroutineScope()
    val popScale = remember { Animatable(1f) }
    val popSpin = remember { Animatable(0f) }

    val baseModifier = if (onClick != null) {
        modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                scope.launch {
                    popScale.snapTo(1.28f)
                    popScale.animateTo(
                        1f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                }
                scope.launch {
                    popSpin.snapTo(-18f)
                    popSpin.animateTo(
                        0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                    )
                }
                onClick()
            }
    } else {
        modifier
    }

    Box(
        modifier = baseModifier
            .size(size)
            .graphicsLayer {
                val p = tilt.phase + phaseOffset
                val bobY = sin(p.toDouble() * 1.5).toFloat() * 2.dp.toPx()
                val rockZ = cos(p.toDouble() * 1.1).toFloat() * 4.5f + popSpin.value
                cameraDistance = (12f * density).coerceAtLeast(8f)
                rotationX = (-tilt.pitch * 14f).coerceIn(-18f, 18f)
                rotationY = (tilt.roll * 16f).coerceIn(-20f, 20f)
                rotationZ = rockZ
                translationY = bobY
                scaleX = popScale.value
                scaleY = popScale.value
            }
            .drawBehind {
                val r = 11.5.dp.toPx()
                val cr = CornerRadius(r, r)

                // Soft AO contact shadow on studio floor
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.34f),
                    topLeft = Offset(
                        -tilt.roll * 1.4.dp.toPx(),
                        5.2.dp.toPx() + tilt.pitch * 1.4.dp.toPx()
                    ),
                    size = this.size,
                    cornerRadius = cr
                )

                // Solidified darker 3D squircle extrusion wall (Blender clay/glass keycap pedestal)
                drawRoundRect(
                    color = lerp(Color(0xFF040814), accentColor, 0.38f).copy(alpha = 0.88f),
                    topLeft = Offset(
                        -tilt.roll * 1.2.dp.toPx(),
                        3.2.dp.toPx() + tilt.pitch * 1.1.dp.toPx()
                    ),
                    size = this.size,
                    cornerRadius = cr
                )

                // Volumetric Principled BSDF glossy squircle dome
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.42f),
                            accentColor.copy(alpha = 0.34f),
                            lerp(Color(0xFF060B18), accentColor, 0.28f).copy(alpha = 0.72f)
                        ),
                        center = Offset(this.size.width * 0.28f, this.size.height * 0.20f),
                        radius = this.size.maxDimension * 0.95f
                    ),
                    cornerRadius = cr
                )

                // Softbox rectangular-feel catchlight highlight dot
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.72f),
                            Color.Transparent
                        ),
                        center = Offset(this.size.width * 0.28f, this.size.height * 0.22f),
                        radius = this.size.minDimension * 0.34f
                    ),
                    radius = this.size.minDimension * 0.30f,
                    center = Offset(this.size.width * 0.28f, this.size.height * 0.22f)
                )

                // Crisp studio key-to-Fresnel bevel rim
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (showOrbitGlow) 0.88f else 0.62f),
                            accentColor.copy(alpha = if (showOrbitGlow) 0.88f else 0.56f),
                            Color.Transparent,
                            lerp(accentColor, Color(0xFF93C5FD), 0.35f).copy(alpha = 0.55f)
                        )
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = if (showOrbitGlow) 1.6.dp.toPx() else 1.2.dp.toPx())
                )

                // Ambient volumetric aura halo when highlighted
                if (showOrbitGlow) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.34f),
                                Color.Transparent
                            )
                        ),
                        radius = this.size.maxDimension * 0.78f,
                        center = Offset(this.size.width / 2f, this.size.height / 2f)
                    )
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Subtle extruded shadow behind emoji character for extra depth
        Text(
            text = emoji,
            fontSize = fontSize,
            modifier = Modifier
                .clearAndSetSemantics { }
                .graphicsLayer {
                    alpha = 0.28f
                    translationX = 1.1.dp.toPx() - tilt.roll * 1.1.dp.toPx()
                    translationY = 1.8.dp.toPx() + tilt.pitch * 1.1.dp.toPx()
                }
        )
        Text(
            text = emoji,
            fontSize = fontSize,
            modifier = Modifier.graphicsLayer {
                translationX = tilt.roll * 1.5.dp.toPx()
                translationY = -tilt.pitch * 1.5.dp.toPx()
            }
        )
    }
}

/**
 * Interactive 3D animated media frame for images, rendered artwork, and animated video-like
 * looping parallax loops with sweeping holographic glass reflections, neon bevel edges,
 * and floating overlay content.
 */
@Composable
fun Media3DAnimatedFrame(
    drawableResId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    height: Dp = 156.dp,
    cornerRadius: Dp = 20.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    secondaryColor: Color = MaterialTheme.colorScheme.secondary,
    enableKenBurnsMotion: Boolean = true,
    onClick: (() -> Unit)? = null,
    overlayContent: @Composable () -> Unit = {}
) {
    val tilt = LocalTilt3D.current
    val infinite = rememberInfiniteTransition(label = "media3d_motion")
    val shimmerState = infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "media3d_shimmer"
    )
    val kenBurnsScale = infinite.animateFloat(
        initialValue = 1.04f,
        targetValue = 1.13f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "media3d_kenburns"
    )

    val clickMod = if (onClick != null) {
        Modifier
            .press3D(pressScale = 0.97f)
            .clickable(onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer {
                cameraDistance = (14f * density).coerceAtLeast(8f)
                rotationX = (-tilt.pitch * 5.2f).coerceIn(-8f, 8f)
                rotationY = (tilt.roll * 6.0f).coerceIn(-9f, 9f)
            }
            .drawBehind {
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                // Grounded AO contact shadow
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.42f),
                    topLeft = Offset(
                        -tilt.roll * 5.dp.toPx(),
                        10.5.dp.toPx() + tilt.pitch * 4.dp.toPx()
                    ),
                    size = this.size,
                    cornerRadius = cr
                )
                // Machined Solidify 3D frame extrusion wall
                drawRoundRect(
                    color = lerp(Color(0xFF040814), accentColor, 0.34f).copy(alpha = 0.90f),
                    topLeft = Offset(
                        -tilt.roll * 3.2.dp.toPx(),
                        6.2.dp.toPx() + tilt.pitch * 2.5.dp.toPx()
                    ),
                    size = this.size,
                    cornerRadius = cr
                )
            }
            .clip(RoundedCornerShape(cornerRadius))
            .then(clickMod)
            .drawWithContent {
                drawContent()
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())

                // Softbox top-left static glass glare for tangible lens thickness
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.18f, size.height * 0.12f),
                        radius = size.maxDimension * 0.65f
                    ),
                    cornerRadius = cr
                )

                // Sweeping holographic glass sheen across the 3D image/video plane
                val sPos = shimmerState.value * size.width
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.18f),
                            secondaryColor.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        start = Offset(sPos - size.width * 0.28f, 0f),
                        end = Offset(sPos + size.width * 0.28f, size.height)
                    ),
                    cornerRadius = cr
                )

                // Inner recessed AO shadow border
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.35f),
                    cornerRadius = cr,
                    style = Stroke(width = 3.2.dp.toPx())
                )

                // Crisp machined Blender studio rim bevel
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.72f),
                            accentColor.copy(alpha = 0.85f),
                            Color.Transparent,
                            secondaryColor.copy(alpha = 0.80f)
                        )
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
    ) {
        // Parallax 3D animated image plane (video-like looping Ken Burns motion)
        Spatial3DRasterImage(
            drawableResId = drawableResId,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = if (enableKenBurnsMotion) kenBurnsScale.value else 1.06f
                    scaleX = s
                    scaleY = s
                    translationX = tilt.roll * 12.dp.toPx()
                    translationY = -tilt.pitch * 9.dp.toPx()
                }
        )

        // Contrast scrim so floating 3D text & icons read sharply
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF040814).copy(alpha = 0.24f),
                            Color(0xFF040814).copy(alpha = 0.56f),
                            Color(0xFF040814).copy(alpha = 0.86f)
                        )
                    )
                )
        )

        overlayContent()
    }
}

/**
 * Compact 3D animated hero showcase featuring real rendered 3D artwork (`img_hero_3d_core`,
 * `img_3d_emoji_robot`, `img_3d_media_shield`), extruded 3D text, glowing animated 3D icons,
 * and interactive 3D emoji launcher pills.
 */
@Composable
fun Hero3DMotionShowcaseCard(
    isServerLive: Boolean,
    onOpenPlaybook: () -> Unit,
    onOpenVisualizer: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    Media3DAnimatedFrame(
        drawableResId = R.drawable.img_hero_3d_core,
        contentDescription = "3D holographic server core showcase",
        height = 178.dp,
        cornerRadius = 22.dp,
        accentColor = if (isServerLive) secondary else primary,
        secondaryColor = tertiary,
        modifier = modifier
            .entrance3D(index = 0)
            .testTag("hero_3d_motion_showcase_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: Live 3D media status + floating 3D robot & shield mini renders
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF0A1428).copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, (if (isServerLive) secondary else primary).copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon3DAnimated(
                            imageVector = if (isServerLive) Icons.Rounded.AutoAwesome else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            containerSize = 18.dp,
                            iconSize = 12.dp,
                            accentColor = if (isServerLive) secondary else primary,
                            secondaryColor = tertiary,
                            showOrbitRing = true,
                            active = isServerLive
                        )
                        Text(
                            text = if (isServerLive) "3D ENGINE LIVE" else "3D SPATIAL ENGINE",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Mini 3D rendered Emoji Squad orb
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .clip(CircleShape)
                            .press3D(pressScale = 0.9f)
                            .clickable(onClick = onOpenVisualizer)
                            .drawWithContent {
                                drawContent()
                                drawCircle(
                                    color = tertiary.copy(alpha = 0.85f),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                            .testTag("showcase_3d_squad_orb")
                    ) {
                        Spatial3DRasterImage(
                            drawableResId = R.drawable.img_3d_emoji_squad,
                            contentDescription = "Open 3D Spatial Visualizer",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // Mini 3D rendered Robot avatar orb
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .clip(CircleShape)
                            .press3D(pressScale = 0.9f)
                            .clickable(onClick = onOpenPlaybook)
                            .drawWithContent {
                                drawContent()
                                drawCircle(
                                    color = secondary.copy(alpha = 0.85f),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                            .testTag("showcase_3d_robot_orb")
                    ) {
                        Spatial3DRasterImage(
                            drawableResId = R.drawable.img_3d_emoji_robot,
                            contentDescription = "Open 3D AI Playbook",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    // Mini 3D rendered Security Shield orb
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .clip(CircleShape)
                            .press3D(pressScale = 0.9f)
                            .clickable(onClick = onOpenUpdates)
                            .drawWithContent {
                                drawContent()
                                drawCircle(
                                    color = primary.copy(alpha = 0.85f),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                            .testTag("showcase_3d_shield_orb")
                    ) {
                        Spatial3DRasterImage(
                            drawableResId = R.drawable.img_3d_media_shield,
                            contentDescription = "Open Updates and Security",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // Bottom row: Extruded 3D Title + interactive 3D Emoji quick launchers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text3DAnimated(
                        text = "Remote MCP 3D",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        depthColor = primary.copy(alpha = 0.72f),
                        highlightColor = secondary.copy(alpha = 0.55f),
                        layers = 3,
                        depthStepDp = 1.1.dp,
                        animateFloat = true
                    )
                    Text(
                        text = "3D Icons • Emojis • Spatial Media",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Emoji3DAnimated(
                        emoji = "🤖",
                        size = 38.dp,
                        fontSize = 18.sp,
                        accentColor = secondary,
                        phaseOffset = 0.4f,
                        onClick = onOpenPlaybook,
                        modifier = Modifier.testTag("emoji3d_playbook_btn")
                    )
                    Emoji3DAnimated(
                        emoji = "📱",
                        size = 38.dp,
                        fontSize = 18.sp,
                        accentColor = primary,
                        phaseOffset = 1.3f,
                        onClick = onOpenVisualizer,
                        modifier = Modifier.testTag("emoji3d_phone_btn")
                    )
                    Emoji3DAnimated(
                        emoji = "🚀",
                        size = 38.dp,
                        fontSize = 18.sp,
                        accentColor = tertiary,
                        phaseOffset = 2.2f,
                        onClick = onOpenUpdates,
                        modifier = Modifier.testTag("emoji3d_updates_btn")
                    )
                }
            }
        }
    }
}
