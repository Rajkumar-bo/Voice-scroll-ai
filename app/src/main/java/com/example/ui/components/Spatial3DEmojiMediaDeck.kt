package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassPanelOverlay

/**
 * Loads pre-bundled 3D raster artwork via Coil [AsyncImage] with explicit preview support.
 */
@Composable
fun Spatial3DRasterImage(
    @DrawableRes drawableResId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val isPreview = LocalInspectionMode.current
    val fallbackPainter = if (isPreview) painterResource(id = drawableResId) else null
    AsyncImage(
        model = drawableResId,
        contentDescription = contentDescription,
        contentScale = contentScale,
        placeholder = fallbackPainter,
        error = fallbackPainter,
        modifier = modifier
    )
}

data class Emoji3DItem(
    val id: String,
    val emoji: String,
    val label: String,
    val statusBadge: String
)

data class Spatial3DArtworkItem(
    val id: String,
    @DrawableRes val drawableResId: Int,
    val title: String,
    val subtitle: String,
    val emoji: String,
    val badge: String
)

object Spatial3DShowcaseCatalog {
    val emojis: List<Emoji3DItem> = listOf(
        Emoji3DItem("robot", "🤖", "AI", "AI Agent Engine"),
        Emoji3DItem("shield", "🛡️", "Shield", "Zero-Trust Guard"),
        Emoji3DItem("tunnel", "🌐", "Relay", "3D Tunnel Bridge"),
        Emoji3DItem("ports", "🔌", "Ports", "Live Port Monitor"),
        Emoji3DItem("rocket", "🚀", "Sync", "Hot-Sync Ready"),
        Emoji3DItem("spatial", "🧊", "3D Deck", "Stereoscopic Deck"),
        Emoji3DItem("bolt", "⚡", "Macro", "Playbook Runner"),
        Emoji3DItem("spark", "✨", "HUD", "Holographic Overlay")
    )

    val artworks: List<Spatial3DArtworkItem> = listOf(
        Spatial3DArtworkItem(
            id = "emoji_squad",
            drawableResId = R.drawable.img_3d_emoji_squad,
            title = "3D Emoji Squad",
            subtitle = "Sculpted robot, rocket, shield & lightning figurines",
            emoji = "✨",
            badge = "3D EMOJI PACK"
        ),
        Spatial3DArtworkItem(
            id = "core_engine",
            drawableResId = R.drawable.img_hero_3d_core,
            title = "Holographic MCP Core",
            subtitle = "Real-time glass neural hub & automation telemetry",
            emoji = "🧊",
            badge = "CORE 3D"
        ),
        Spatial3DArtworkItem(
            id = "network_relay",
            drawableResId = R.drawable.img_3d_network_relay,
            title = "3D Quantum Relay",
            subtitle = "Multi-relay HTTPS & SSH failover fiber bridge",
            emoji = "🌐",
            badge = "3D TUNNEL"
        ),
        Spatial3DArtworkItem(
            id = "agent_robot",
            drawableResId = R.drawable.img_3d_emoji_robot,
            title = "Autonomous MCP Bot",
            subtitle = "Gemini & accessibility gesture intelligence",
            emoji = "🤖",
            badge = "3D AGENT"
        ),
        Spatial3DArtworkItem(
            id = "media_shield",
            drawableResId = R.drawable.img_3d_media_shield,
            title = "Crystal OAuth Shield",
            subtitle = "SHA-256 releases, PII vault & zero-trust tokens",
            emoji = "🛡️",
            badge = "3D VAULT"
        )
    )
}

/**
 * Interactive holographic 3D Emoji Dock featuring floating, bouncing volumetric emojis.
 * Tapping any 3D emoji triggers a spring pop animation and routes optional quick actions.
 */
@Composable
fun Emoji3DReactionDock(
    modifier: Modifier = Modifier,
    title: String = "Interactive 3D Emojis",
    onEmojiSelected: ((Emoji3DItem) -> Unit)? = null
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val items = remember { Spatial3DShowcaseCatalog.emojis }
    var selectedId by rememberSaveable { mutableStateOf(items.first().id) }
    val selectedItem = remember(selectedId) { items.firstOrNull { it.id == selectedId } ?: items.first() }
    val accentPalette = remember(primary, secondary, tertiary) {
        listOf(secondary, primary, tertiary, primary, secondary, tertiary, primary, secondary)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 1)
            .card3DDepth(tiltMultiplier = 0.7f, cornerRadius = 20.dp, accentColor = primary)
            .glassPanelOverlay(cornerRadius = 20.dp)
            .testTag("emoji_3d_reaction_dock"),
        shape = RoundedCornerShape(20.dp),
        color = glassCardContainerColor(),
        border = glassBorderStroke(accent = primary, isHighlighted = true)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Emoji3DAnimated(
                        emoji = selectedItem.emoji,
                        size = 32.dp,
                        fontSize = 16.sp,
                        accentColor = secondary,
                        showOrbitGlow = true
                    )
                    Text3DAnimated(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        layers = 2,
                        depthStepDp = 0.8.dp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = secondary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, secondary.copy(alpha = 0.45f))
                ) {
                    AnimatedContent(
                        targetState = selectedItem.statusBadge,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "emoji_3d_dock_badge"
                    ) { badge ->
                        Text(
                            text = badge,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { idx, item ->
                    val isSelected = item.id == selectedId
                    val itemAccent = accentPalette[idx % accentPalette.size]
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            itemAccent.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.68f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) itemAccent.copy(alpha = 0.85f) else itemAccent.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .press3D(pressScale = 0.92f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                selectedId = item.id
                                onEmojiSelected?.invoke(item)
                            }
                            .testTag("emoji_3d_dock_${item.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Emoji3DAnimated(
                                emoji = item.emoji,
                                size = 38.dp,
                                fontSize = 19.sp,
                                accentColor = itemAccent,
                                phaseOffset = idx * 0.55f,
                                showOrbitGlow = isSelected
                            )
                            Text(
                                text = item.label,
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (isSelected) itemAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Interactive 3D Rendered Images Carousel & Gallery stage showcasing all bundled 3D visuals
 * inside parallax Ken Burns frames with thumbnail 3D orbs and tap-to-inspect modal preview.
 */
@Composable
fun Spatial3DImageGalleryCard(
    modifier: Modifier = Modifier,
    initialIndex: Int = 0
) {
    val artworks = remember { Spatial3DShowcaseCatalog.artworks }
    var activeIndex by rememberSaveable { mutableIntStateOf(initialIndex.coerceIn(0, artworks.lastIndex)) }
    var showLightbox by remember { mutableStateOf(false) }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val current = artworks[activeIndex.coerceIn(0, artworks.lastIndex)]

    if (showLightbox) {
        Dialog(onDismissRequest = { showLightbox = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = glassBorderStroke(accent = secondary, isHighlighted = true),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("spatial_3d_gallery_lightbox")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Emoji3DAnimated(
                                emoji = current.emoji,
                                size = 32.dp,
                                fontSize = 16.sp,
                                accentColor = secondary,
                                showOrbitGlow = true
                            )
                            Text3DAnimated(
                                text = current.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                layers = 2,
                                depthStepDp = 0.8.dp
                            )
                        }
                        IconButton(
                            onClick = { showLightbox = false },
                            modifier = Modifier.testTag("spatial_3d_gallery_lightbox_close")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close 3D artwork preview")
                        }
                    }

                    Media3DAnimatedFrame(
                        drawableResId = current.drawableResId,
                        contentDescription = current.title,
                        height = 240.dp,
                        cornerRadius = 18.dp,
                        accentColor = secondary,
                        secondaryColor = primary
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            contentAlignment = Alignment.BottomStart
                        ) {
                            Text(
                                text = current.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.92f)
                            )
                        }
                    }
                }
            }
        }
    }

    Stereoscopic3DDepthCard(
        stereoDepth = 1.0f,
        primaryRim = secondary,
        secondaryRim = primary,
        modifier = modifier
            .entrance3D(index = 2)
            .testTag("spatial_3d_image_gallery_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon3DAnimated(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        containerSize = 32.dp,
                        iconSize = 16.dp,
                        accentColor = secondary,
                        secondaryColor = primary,
                        showOrbitRing = true
                    )
                    Column {
                        Text3DAnimated(
                            text = "3D Rendered Media Stage",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            layers = 2,
                            depthStepDp = 0.8.dp
                        )
                        Text(
                            text = "Tap frame to zoom • Select orb to switch scene",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            activeIndex = (activeIndex - 1 + artworks.size) % artworks.size
                        },
                        modifier = Modifier.testTag("gallery_3d_prev_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous 3D artwork"
                        )
                    }
                    IconButton(
                        onClick = {
                            activeIndex = (activeIndex + 1) % artworks.size
                        },
                        modifier = Modifier.testTag("gallery_3d_next_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next 3D artwork"
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = current,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "spatial_3d_gallery_stage"
            ) { art ->
                Media3DAnimatedFrame(
                    drawableResId = art.drawableResId,
                    contentDescription = art.title,
                    height = 188.dp,
                    cornerRadius = 18.dp,
                    accentColor = secondary,
                    secondaryColor = tertiary,
                    onClick = { showLightbox = true },
                    modifier = Modifier.testTag("gallery_3d_active_frame")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color(0xFF071226).copy(alpha = 0.78f),
                                border = BorderStroke(1.dp, secondary.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = art.badge,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }

                            Emoji3DAnimated(
                                emoji = art.emoji,
                                size = 34.dp,
                                fontSize = 17.sp,
                                accentColor = secondary,
                                showOrbitGlow = true
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text3DAnimated(
                                text = art.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                depthColor = primary.copy(alpha = 0.72f),
                                highlightColor = secondary.copy(alpha = 0.55f),
                                layers = 3,
                                depthStepDp = 1.dp,
                                animateFloat = true
                            )
                            Text(
                                text = art.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.86f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 3D Orb Thumbnail Selector Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                artworks.forEachIndexed { idx, art ->
                    val selected = idx == activeIndex
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(if (selected) 50.dp else 44.dp)
                            .clip(CircleShape)
                            .press3D(pressScale = 0.9f)
                            .clickable { activeIndex = idx }
                            .drawWithContent {
                                drawContent()
                                drawCircle(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            if (selected) secondary else primary.copy(alpha = 0.45f),
                                            if (selected) primary else Color.White.copy(alpha = 0.25f)
                                        )
                                    ),
                                    style = Stroke(width = if (selected) 2.5.dp.toPx() else 1.2.dp.toPx())
                                )
                            }
                            .testTag("gallery_3d_thumb_${art.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Spatial3DRasterImage(
                            drawableResId = art.drawableResId,
                            contentDescription = art.title,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}
