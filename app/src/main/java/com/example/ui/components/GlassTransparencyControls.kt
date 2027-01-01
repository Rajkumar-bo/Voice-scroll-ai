package com.example.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.roundToInt

/**
 * Per-app persisted glass transparency controller.
 * - `0%` (`0f`, default): 100% full transparent crystal-clear optical glass (0.dp blur, Color.Transparent).
 * - `100%` (`1f`): full frosted tinted glass (14.dp blur, ~78% dark tint).
 */
object GlassSettingsState {
    private const val PREFS_NAME = "liquid_glass_prefs"
    private const val KEY_TINT_PERCENT = "glass_tint_percent"

    var tintFraction by mutableFloatStateOf(0f)
        private set

    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        tintFraction = prefs.getFloat(KEY_TINT_PERCENT, 0f).coerceIn(0f, 1f)
        loaded = true
    }

    fun updateTintFraction(context: Context, value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        tintFraction = clamped
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_TINT_PERCENT, clamped)
            .apply()
    }

    fun surfaceTint(baseColor: Color = Color(0xFF0D1614)): Color =
        if (tintFraction <= 0.005f) Color.Transparent
        else baseColor.copy(alpha = (tintFraction * 0.78f).coerceIn(0f, 0.78f))

    fun pillTint(accentColor: Color): Color =
        if (tintFraction <= 0.005f) Color.Transparent
        else accentColor.copy(alpha = (tintFraction * 0.30f).coerceIn(0f, 0.30f))

    fun blurRadiusDp(): Float =
        if (tintFraction <= 0.005f) 0f else (tintFraction * 14f)
}

val LocalGlassOverlayMounted = compositionLocalOf { false }

/**
 * Discreet vertically-draggable liquid-glass droplet orb on the right edge that opens
 * a live Clear (0%) <-> Tint (100%) slider applying immediately to the entire app.
 */
@Composable
fun BoxScope.GlassTransparencyOverlay(
    backdrop: LayerBackdrop
) {
    if (LocalGlassOverlayMounted.current) return

    val context = LocalContext.current
    GlassSettingsState.ensureLoaded(context)

    var expanded by remember { mutableStateOf(false) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val percent = (GlassSettingsState.tintFraction * 100f).roundToInt()
    val accent = MaterialTheme.colorScheme.primary
    val modeLabel = when {
        percent == 0 -> "Clear"
        percent < 35 -> "Crystal"
        percent < 75 -> "Frosted"
        else -> "Tinted"
    }

    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .offset { IntOffset(x = 0, y = dragOffsetY.roundToInt()) }
            .padding(end = 8.dp)
            .size(38.dp)
            .shadow(8.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.30f))
            .drawBackdrop(
                backdrop = backdrop,
                shape = { CircleShape },
                shadow = null,
                effects = {
                    vibrancy()
                    val b = GlassSettingsState.blurRadiusDp()
                    if (b > 0.1f) blur(b.dp.toPx())
                    lens(
                        refractionHeight = 14.dp.toPx(),
                        refractionAmount = 24.dp.toPx(),
                        chromaticAberration = true
                    )
                },
                onDrawSurface = { drawRect(GlassSettingsState.surfaceTint()) }
            )
            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            .clip(CircleShape)
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    dragOffsetY = (dragOffsetY + dragAmount).coerceIn(-650f, 650f)
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { expanded = !expanded },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Opacity,
            contentDescription = "Glass Clear / Tint ($percent%)",
            tint = Color.White,
            modifier = Modifier.size(18.dp)
        )
    }

    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = Modifier
            .align(Alignment.Center)
            .padding(horizontal = 20.dp)
    ) {
        val cardShape = RoundedCornerShape(28.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .shadow(20.dp, cardShape, ambientColor = Color.Black.copy(alpha = 0.40f), spotColor = Color.Black.copy(alpha = 0.45f))
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { cardShape },
                    shadow = null,
                    effects = {
                        vibrancy()
                        val b = GlassSettingsState.blurRadiusDp()
                        if (b > 0.1f) blur(b.dp.toPx())
                        lens(
                            refractionHeight = 20.dp.toPx(),
                            refractionAmount = 40.dp.toPx(),
                            chromaticAberration = true
                        )
                    },
                    onDrawSurface = { drawRect(GlassSettingsState.surfaceTint()) }
                )
                .border(1.dp, Color.White.copy(alpha = 0.30f), cardShape)
                .clip(cardShape)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Opacity,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Glass Transparency",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable { expanded = false },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "0% Clear",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp
                )
                Text(
                    text = "$percent% • $modeLabel",
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "100% Tint",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp
                )
            }

            Slider(
                value = GlassSettingsState.tintFraction * 100f,
                onValueChange = { GlassSettingsState.updateTintFraction(context, it / 100f) },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "Clear", 25 to "25%", 50 to "50%", 100 to "Tint").forEach { (presetPct, label) ->
                    val selected = percent == presetPct
                    val pillShape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(pillShape)
                            .background(if (selected) accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.10f))
                            .border(
                                width = 1.dp,
                                color = if (selected) accent else Color.White.copy(alpha = 0.25f),
                                shape = pillShape
                            )
                            .clickable {
                                GlassSettingsState.updateTintFraction(context, presetPct / 100f)
                            }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
