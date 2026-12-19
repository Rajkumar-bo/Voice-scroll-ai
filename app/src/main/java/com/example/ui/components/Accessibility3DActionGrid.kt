package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Pinch
import androidx.compose.material.icons.rounded.ScreenSearchDesktop
import androidx.compose.material.icons.rounded.SettingsAccessibility
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch
import kotlin.math.hypot

data class Accessibility3DActionSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val emoji: String,
    val icon: ImageVector,
    val accentColor: Color,
    val isActive: Boolean = false,
    val badgeText: String? = null,
    val onClick: () -> Unit
)

/**
 * Adaptive 3D perspective grid of extruded tactile buttons for live Accessibility
 * automation actions. Each keycap renders multi-layer depth walls, dynamic directional
 * shadows, specular touch lighting, and smooth tilt-parallax animations on touch without
 * blocking parent scrolling.
 */
@Composable
fun Accessibility3DActionGrid(
    accessibilityConnected: Boolean,
    cachedNodeCount: Int,
    gestureCount: Int,
    floatingHudActive: Boolean,
    onScanLiveScreen: () -> Unit,
    onOpenVisualizer: () -> Unit,
    onTapCenter: () -> Unit,
    onScrollDown: () -> Unit,
    onScrollUp: () -> Unit,
    onTriggerBack: () -> Unit,
    onSwipeRight: () -> Unit,
    onPinchZoom: () -> Unit,
    onToggleFloatingHud: () -> Unit,
    onOpenInspector: () -> Unit,
    onClearTrails: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    val actions = remember(
        accessibilityConnected,
        cachedNodeCount,
        gestureCount,
        floatingHudActive,
        primary,
        secondary,
        tertiary,
        errorColor
    ) {
        listOf(
            Accessibility3DActionSpec(
                id = "scan_screen",
                title = "Scan Screen",
                subtitle = "$cachedNodeCount nodes",
                emoji = "🔍",
                icon = Icons.Rounded.DocumentScanner,
                accentColor = primary,
                isActive = cachedNodeCount > 0,
                badgeText = if (accessibilityConnected) "LIVE" else "OFF",
                onClick = onScanLiveScreen
            ),
            Accessibility3DActionSpec(
                id = "mirror_3d",
                title = "3D Mirror",
                subtitle = "Spatial view",
                emoji = "📱",
                icon = Icons.Rounded.Layers,
                accentColor = secondary,
                isActive = accessibilityConnected,
                onClick = onOpenVisualizer
            ),
            Accessibility3DActionSpec(
                id = "tap_center",
                title = "Tap Center",
                subtitle = "(50%, 50%)",
                emoji = "👆",
                icon = Icons.Rounded.TouchApp,
                accentColor = secondary,
                onClick = onTapCenter
            ),
            Accessibility3DActionSpec(
                id = "scroll_down",
                title = "Scroll Down",
                subtitle = "Next viewport",
                emoji = "⬇️",
                icon = Icons.Rounded.ArrowDownward,
                accentColor = primary,
                onClick = onScrollDown
            ),
            Accessibility3DActionSpec(
                id = "scroll_up",
                title = "Scroll Up",
                subtitle = "Prev viewport",
                emoji = "⬆️",
                icon = Icons.Rounded.ArrowUpward,
                accentColor = primary,
                onClick = onScrollUp
            ),
            Accessibility3DActionSpec(
                id = "system_back",
                title = "Back Key",
                subtitle = "Global nav",
                emoji = "↩️",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                accentColor = tertiary,
                onClick = onTriggerBack
            ),
            Accessibility3DActionSpec(
                id = "swipe_right",
                title = "Swipe Right",
                subtitle = "Drag gesture",
                emoji = "👉",
                icon = Icons.Rounded.SwipeRight,
                accentColor = secondary,
                onClick = onSwipeRight
            ),
            Accessibility3DActionSpec(
                id = "pinch_zoom",
                title = "Pinch Zoom",
                subtitle = "Multi-touch",
                emoji = "🤏",
                icon = Icons.Rounded.Pinch,
                accentColor = primary,
                onClick = onPinchZoom
            ),
            Accessibility3DActionSpec(
                id = "hud_overlay",
                title = "3D HUD",
                subtitle = if (floatingHudActive) "Overlay ON" else "Float overlay",
                emoji = "🛸",
                icon = Icons.Rounded.PictureInPicture,
                accentColor = if (floatingHudActive) secondary else tertiary,
                isActive = floatingHudActive,
                badgeText = if (floatingHudActive) "ON" else "OFF",
                onClick = onToggleFloatingHud
            ),
            Accessibility3DActionSpec(
                id = "inspector",
                title = "Inspector",
                subtitle = "Node tree",
                emoji = "🧬",
                icon = Icons.Rounded.ScreenSearchDesktop,
                accentColor = primary,
                onClick = onOpenInspector
            ),
            Accessibility3DActionSpec(
                id = "clear_trails",
                title = "Clear Trails",
                subtitle = "$gestureCount logged",
                emoji = "✨",
                icon = Icons.Rounded.CleaningServices,
                accentColor = tertiary,
                onClick = onClearTrails
            ),
            Accessibility3DActionSpec(
                id = "a11y_settings",
                title = "Permissions",
                subtitle = if (accessibilityConnected) "Granted" else "Enable now",
                emoji = "🛡️",
                icon = Icons.Rounded.SettingsAccessibility,
                accentColor = if (accessibilityConnected) secondary else errorColor,
                isActive = accessibilityConnected,
                badgeText = if (accessibilityConnected) "OK" else "FIX",
                onClick = onOpenAccessibilitySettings
            )
        )
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 540.dp) 3 else 2
        val rows = remember(actions, columns) { actions.chunked(columns) }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            rows.forEachIndexed { rowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowItems.forEachIndexed { colIdx, spec ->
                        Extruded3DTactileButton(
                            spec = spec,
                            phaseOffset = (rowIdx * columns + colIdx) * 0.45f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // Fill trailing empty slots to keep grid geometry aligned
                    repeat(columns - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Physical extruded 3D tactile keycap button with:
 * - Multi-step extruded 3D side/bottom thickness wall
 * - Directional cast depth shadow that tightens as you press down
 * - Live touch-point perspective tilt (rotationX/rotationY toward finger)
 * - Floating elevated icon/emoji Z-parallax plane
 * - Touch-slop scroll cancellation so parent LazyColumn scrolling stays fluid
 */
@Composable
fun Extruded3DTactileButton(
    spec: Accessibility3DActionSpec,
    modifier: Modifier = Modifier,
    phaseOffset: Float = 0f,
    height: Dp = 104.dp,
    cornerRadius: Dp = 18.dp
) {
    val globalTilt = LocalTilt3D.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val touchPitch = remember { Animatable(0f) }
    val touchRoll = remember { Animatable(0f) }
    val pressDepth = remember { Animatable(0f) }

    val surfaceTop = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceBottom = MaterialTheme.colorScheme.surfaceContainerLowest
    val extrudeBaseColor = spec.accentColor.copy(alpha = if (spec.isActive) 0.50f else 0.30f)

    Box(
        modifier = modifier
            .height(height)
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitPointerEventScope {
                    var trackingId: androidx.compose.ui.input.pointer.PointerId? = null
                    var downPos = Offset.Zero
                    var cancelled = false
                    var depressed = false

                    fun release() {
                        if (!depressed) return
                        depressed = false
                        val springSpec = spring<Float>(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        )
                        scope.launch { touchPitch.animateTo(0f, springSpec) }
                        scope.launch { touchRoll.animateTo(0f, springSpec) }
                        scope.launch { pressDepth.animateTo(0f, springSpec) }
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
                            release()
                            continue
                        }

                        if (trackingId == null) {
                            trackingId = active.id
                            downPos = active.position
                            cancelled = false
                            if (size.width > 0 && size.height > 0) {
                                depressed = true
                                val nx = ((active.position.x / size.width.toFloat()) - 0.5f) * 2f
                                val ny = ((active.position.y / size.height.toFloat()) - 0.5f) * 2f
                                val pressSpec = spring<Float>(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessHigh
                                )
                                scope.launch { touchRoll.animateTo(nx.coerceIn(-1f, 1f), pressSpec) }
                                scope.launch { touchPitch.animateTo((-ny).coerceIn(-1f, 1f), pressSpec) }
                                scope.launch { pressDepth.animateTo(1f, pressSpec) }
                            }
                        } else if (!cancelled) {
                            val dist = hypot(active.position.x - downPos.x, active.position.y - downPos.y)
                            if (active.isConsumed || dist > slop * 1.1f) {
                                cancelled = true
                                release()
                            }
                        }
                    }
                }
            }
            .drawBehind {
                if (size.width <= 1f || size.height <= 1f) return@drawBehind
                val r = cornerRadius.toPx()
                val cr = CornerRadius(r, r)
                val press = pressDepth.value
                val pitch = (globalTilt.pitch * 0.45f + touchPitch.value * 0.9f).coerceIn(-1.2f, 1.2f)
                val roll = (globalTilt.roll * 0.45f + touchRoll.value * 0.9f).coerceIn(-1.2f, 1.2f)

                val travelFactor = (1f - press * 0.68f).coerceIn(0.25f, 1f)
                val baseOffsetX = -roll * 3.8.dp.toPx()
                val baseOffsetY = 7.5.dp.toPx() * travelFactor + pitch * 2.4.dp.toPx()

                // Deep ambient cast floor shadow
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.42f * travelFactor + 0.14f),
                    topLeft = Offset(baseOffsetX * 1.15f, baseOffsetY + 2.5.dp.toPx() * travelFactor),
                    size = size,
                    cornerRadius = cr
                )

                // Multi-layer physical keycap extrusion walls (3 stacked strata)
                for (step in 3 downTo 1) {
                    val f = step / 3f
                    drawRoundRect(
                        color = if (step == 3) {
                            spec.accentColor.copy(alpha = 0.22f)
                        } else {
                            extrudeBaseColor.copy(alpha = (0.35f + (1f - f) * 0.25f))
                        },
                        topLeft = Offset(baseOffsetX * f, baseOffsetY * f),
                        size = size,
                        cornerRadius = cr
                    )
                }
            }
            .graphicsLayer {
                val press = pressDepth.value
                val pitch = (globalTilt.pitch * 0.55f + touchPitch.value * 1.05f).coerceIn(-1.25f, 1.25f)
                val roll = (globalTilt.roll * 0.55f + touchRoll.value * 1.05f).coerceIn(-1.25f, 1.25f)
                cameraDistance = (10f * density).coerceAtLeast(8f)
                rotationX = (-pitch * 11.5f).coerceIn(-15f, 15f)
                rotationY = (roll * 12.5f).coerceIn(-16f, 16f)
                translationY = press * 4.6.dp.toPx()
                val s = (1f - press * 0.025f).coerceIn(0.94f, 1.02f)
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(cornerRadius))
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        surfaceTop.copy(alpha = 0.96f),
                        surfaceBottom.copy(alpha = 0.94f)
                    )
                )
            )
            .drawWithContent {
                drawContent()
                val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
                val press = pressDepth.value
                val pitch = (globalTilt.pitch * 0.5f + touchPitch.value).coerceIn(-1.2f, 1.2f)
                val roll = (globalTilt.roll * 0.5f + touchRoll.value).coerceIn(-1.2f, 1.2f)

                // Specular radial glow tracking the user's touch point
                val gx = size.width * (0.5f + roll * 0.42f)
                val gy = size.height * (0.35f - pitch * 0.42f)
                drawRoundRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            spec.accentColor.copy(alpha = 0.16f + press * 0.14f),
                            Color.White.copy(alpha = 0.06f + press * 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(gx, gy),
                        radius = size.maxDimension * 0.85f
                    ),
                    cornerRadius = cr
                )

                // Glossy top bevel edge highlight
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (spec.isActive) 0.52f else 0.30f),
                            spec.accentColor.copy(alpha = if (spec.isActive) 0.85f else 0.45f),
                            spec.accentColor.copy(alpha = 0.18f)
                        )
                    ),
                    cornerRadius = cr,
                    style = Stroke(width = if (spec.isActive) 1.6.dp.toPx() else 1.2.dp.toPx())
                )
            }
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                spec.onClick()
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "${spec.title}, ${spec.subtitle}"
            }
            .testTag("a11y_3d_btn_${spec.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(11.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top row: elevated 3D icon + optional mini badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val pitch = (globalTilt.pitch * 0.5f + touchPitch.value).coerceIn(-1.2f, 1.2f)
                        val roll = (globalTilt.roll * 0.5f + touchRoll.value).coerceIn(-1.2f, 1.2f)
                        translationX = roll * 4.dp.toPx()
                        translationY = -pitch * 3.5.dp.toPx()
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon3DAnimated(
                    imageVector = spec.icon,
                    contentDescription = null,
                    containerSize = 34.dp,
                    iconSize = 18.dp,
                    accentColor = spec.accentColor,
                    secondaryColor = MaterialTheme.colorScheme.secondary,
                    showOrbitRing = spec.isActive,
                    active = spec.isActive,
                    phaseOffset = phaseOffset
                )

                if (spec.badgeText != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(spec.accentColor.copy(alpha = 0.20f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = spec.badgeText,
                            fontFamily = MonoFontFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = spec.accentColor
                        )
                    }
                } else {
                    Text(
                        text = spec.emoji,
                        fontSize = 16.sp
                    )
                }
            }

            // Bottom labels floating slightly above keycap face
            Column(
                modifier = Modifier.graphicsLayer {
                    val pitch = (globalTilt.pitch * 0.5f + touchPitch.value).coerceIn(-1.2f, 1.2f)
                    val roll = (globalTilt.roll * 0.5f + touchRoll.value).coerceIn(-1.2f, 1.2f)
                    translationX = roll * 2.5.dp.toPx()
                    translationY = -pitch * 2.dp.toPx()
                }
            ) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = spec.subtitle,
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = if (spec.isActive) spec.accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
