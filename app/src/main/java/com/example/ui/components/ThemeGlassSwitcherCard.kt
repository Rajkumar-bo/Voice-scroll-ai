package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.GlassmorphismStyle
import com.example.ui.theme.LocalGlassThemeStyle
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor
import kotlin.math.roundToInt

@Composable
fun ThemeGlassSwitcherCard(
    themeMode: AppThemeMode,
    glassStyle: GlassmorphismStyle,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSelectGlassStyle: (GlassmorphismStyle) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glassTheme = LocalGlassThemeStyle.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val activeOpacityPct = (
        (if (glassTheme.isDark) glassStyle.panelAlphaDark else glassStyle.panelAlphaLight) * 100f
        ).roundToInt()

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("theme_glass_switcher_card"),
        accentColor = primary,
        maxTiltDeg = 5.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Live Badge + Reset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.5f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesomeMosaic,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.theme_glass_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.theme_glass_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onResetDefaults,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("theme_glass_reset_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.theme_glass_reset_desc),
                        tint = primary
                    )
                }
            }

            // Active Configuration Summary Pill
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(accent = primary),
                border = glassBorderStroke(accent = primary)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${themeMode.label} • ${glassStyle.label}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = primary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, primary.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "${themeMode.shortBadge} • ${glassStyle.shortBadge} $activeOpacityPct%",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // 1. Dark / Light / System Color Polarity Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.theme_glass_appearance_label),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        val selected = themeMode == mode
                        val modeIcon = when (mode) {
                            AppThemeMode.DARK -> Icons.Rounded.DarkMode
                            AppThemeMode.LIGHT -> Icons.Rounded.LightMode
                            AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectThemeMode(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .press3D()
                                .testTag("theme_mode_${mode.name.lowercase()}"),
                            leadingIcon = {
                                Icon(
                                    imageVector = modeIcon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = mode.shortBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = primary.copy(alpha = 0.22f),
                                selectedLabelColor = primary,
                                selectedLeadingIconColor = primary
                            )
                        )
                    }
                }
                Text(
                    text = themeMode.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 2. Glassmorphism Surface Style Selector (2x2 Frosted Swatch Tiles)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.theme_glass_surface_label),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                val styleRows = GlassmorphismStyle.entries.chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    styleRows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { styleOption ->
                                val selected = glassStyle == styleOption
                                val swatchAlpha = if (glassTheme.isDark) {
                                    styleOption.panelAlphaDark
                                } else {
                                    styleOption.panelAlphaLight
                                }
                                val tileAccent = when (styleOption) {
                                    GlassmorphismStyle.CRYSTAL_GLASS -> primary
                                    GlassmorphismStyle.AURORA_FROST -> secondary
                                    GlassmorphismStyle.LIQUID_NEON -> tertiary
                                    GlassmorphismStyle.SOLID_SLATE -> MaterialTheme.colorScheme.onSurfaceVariant
                                }

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 94.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { onSelectGlassStyle(styleOption) }
                                        .press3D()
                                        .testTag("glass_style_${styleOption.name.lowercase()}"),
                                    shape = MaterialTheme.shapes.medium,
                                    color = glassInnerPanelColor(
                                        base = MaterialTheme.colorScheme.surfaceContainerLow,
                                        accent = if (selected) tileAccent else Color.Unspecified
                                    ),
                                    border = glassBorderStroke(
                                        accent = tileAccent,
                                        isHighlighted = selected,
                                        width = if (selected) 1.5.dp else 1.dp
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        // Miniature live glassmorphism preview swatch
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(34.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        ) {
                                            val bgBase = MaterialTheme.colorScheme.background
                                            val panelSurface = MaterialTheme.colorScheme.surface
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                drawRect(color = bgBase)
                                                drawCircle(
                                                    brush = Brush.radialGradient(
                                                        colors = listOf(
                                                            tileAccent.copy(alpha = 0.65f),
                                                            secondary.copy(alpha = 0.25f),
                                                            Color.Transparent
                                                        ),
                                                        center = Offset(size.width * 0.25f, size.height * 0.4f),
                                                        radius = size.maxDimension * 0.72f
                                                    )
                                                )
                                                drawCircle(
                                                    color = tertiary.copy(alpha = 0.42f),
                                                    radius = size.height * 0.28f,
                                                    center = Offset(size.width * 0.80f, size.height * 0.65f)
                                                )
                                                val cr = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                                                val pad = 3.dp.toPx()
                                                drawRoundRect(
                                                    color = panelSurface.copy(alpha = swatchAlpha),
                                                    topLeft = Offset(pad, pad),
                                                    size = Size(size.width - pad * 2f, size.height - pad * 2f),
                                                    cornerRadius = cr
                                                )
                                                drawRoundRect(
                                                    brush = Brush.linearGradient(
                                                        colors = listOf(
                                                            Color.White.copy(alpha = styleOption.specularAlpha * 1.4f),
                                                            tileAccent.copy(alpha = styleOption.borderGlowAlpha)
                                                        )
                                                    ),
                                                    topLeft = Offset(pad, pad),
                                                    size = Size(size.width - pad * 2f, size.height - pad * 2f),
                                                    cornerRadius = cr,
                                                    style = Stroke(width = 1.dp.toPx())
                                                )
                                            }
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = tileAccent,
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(4.dp)
                                                        .size(14.dp)
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = styleOption.label,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) tileAccent else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = "${(swatchAlpha * 100f).roundToInt()}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = styleOption.summary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ThemeGlassQuickDialog(
    themeMode: AppThemeMode,
    glassStyle: GlassmorphismStyle,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSelectGlassStyle: (GlassmorphismStyle) -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 16.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
            border = glassBorderStroke(isHighlighted = true, width = 1.2.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ThemeGlassSwitcherCard(
                    themeMode = themeMode,
                    glassStyle = glassStyle,
                    onSelectThemeMode = onSelectThemeMode,
                    onSelectGlassStyle = onSelectGlassStyle,
                    onResetDefaults = onResetDefaults
                )
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("theme_glass_dialog_done"),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text(stringResource(R.string.theme_glass_done_btn))
                }
            }
        }
    }
}
