package com.example.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.AppThemeMode
import com.example.data.GlassmorphismStyle
import com.example.data.ThemeGlassDefaults

private val DarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = CyanDeep,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = CyanOnContainerDark,
    secondary = EmeraldSignal,
    onSecondary = EmeraldDeep,
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = EmeraldOnContainerDark,
    tertiary = AmberShield,
    onTertiary = AmberDeep,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = AmberOnContainerDark,
    error = CoralError,
    onError = CoralContainerDark,
    errorContainer = CoralContainerDark,
    onErrorContainer = CoralOnContainerDark,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant
)

private val LightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = SlateSurfaceLight,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = CyanOnContainerLight,
    secondary = EmeraldLight,
    onSecondary = SlateSurfaceLight,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = EmeraldDeep,
    tertiary = AmberLight,
    onTertiary = SlateSurfaceLight,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = AmberDeep,
    error = CoralLight,
    onError = SlateSurfaceLight,
    errorContainer = CoralContainerLight,
    onErrorContainer = CoralOnContainerLight,
    background = SlateBgLight,
    onBackground = TextPrimaryLight,
    surface = SlateSurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = SlateSurfaceVariantLight,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = SlateSurfaceLowestLight,
    surfaceContainerLow = SlateSurfaceLowLight,
    surfaceContainer = SlateSurfaceVariantLight,
    surfaceContainerHigh = SlateSurfaceHighestLight,
    outline = SlateOutlineLight,
    outlineVariant = SlateOutlineVariantLight
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Immutable
data class GlassThemeTokens(
    val isDark: Boolean = true,
    val themeMode: AppThemeMode = ThemeGlassDefaults.DEFAULT_THEME_MODE,
    val glassStyle: GlassmorphismStyle = ThemeGlassDefaults.DEFAULT_GLASS_STYLE,
    val panelAlpha: Float = GlassmorphismStyle.AURORA_FROST.panelAlphaDark,
    val innerPanelAlpha: Float = GlassmorphismStyle.AURORA_FROST.innerAlphaDark,
    val chromeAlpha: Float = GlassmorphismStyle.AURORA_FROST.chromeAlphaDark,
    val borderGlowAlpha: Float = GlassmorphismStyle.AURORA_FROST.borderGlowAlpha,
    val specularAlpha: Float = GlassmorphismStyle.AURORA_FROST.specularAlpha,
    val accentTintAlpha: Float = GlassmorphismStyle.AURORA_FROST.accentTintAlpha
)

val LocalGlassThemeStyle = compositionLocalOf { GlassThemeTokens() }

@Composable
fun glassCardContainerColor(
    base: Color = MaterialTheme.colorScheme.surface,
    accent: Color = MaterialTheme.colorScheme.primary
): Color {
    val glass = LocalGlassThemeStyle.current
    val tintWeight = if (accent == Color.Unspecified) 0f else (glass.accentTintAlpha * 0.34f).coerceIn(0f, 0.14f)
    val tinted = if (tintWeight > 0f) lerp(base, accent, tintWeight) else base
    return tinted.copy(alpha = glass.panelAlpha.coerceIn(0.32f, 1f))
}

@Composable
fun glassInnerPanelColor(
    base: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    accent: Color = Color.Unspecified
): Color {
    val glass = LocalGlassThemeStyle.current
    val tintWeight = if (accent == Color.Unspecified) 0f else (glass.accentTintAlpha * 0.25f).coerceIn(0f, 0.12f)
    val tinted = if (tintWeight > 0f) lerp(base, accent, tintWeight) else base
    return tinted.copy(alpha = glass.innerPanelAlpha.coerceIn(0.28f, 1f))
}

@Composable
fun glassChromeContainerColor(
    base: Color = MaterialTheme.colorScheme.surface
): Color {
    val glass = LocalGlassThemeStyle.current
    return base.copy(alpha = glass.chromeAlpha.coerceIn(0.45f, 1f))
}

@Composable
fun glassCardColors(
    accent: Color = MaterialTheme.colorScheme.primary,
    base: Color = MaterialTheme.colorScheme.surface
): CardColors = CardDefaults.cardColors(
    containerColor = glassCardContainerColor(base = base, accent = accent)
)

@Composable
fun glassBorderStroke(
    accent: Color = MaterialTheme.colorScheme.primary,
    isHighlighted: Boolean = false,
    width: Dp = 1.dp
): BorderStroke {
    val glass = LocalGlassThemeStyle.current
    val baseBorder = if (isHighlighted) {
        accent.copy(alpha = (glass.borderGlowAlpha * 1.25f).coerceIn(0.32f, 0.96f))
    } else {
        val edgeFrost = if (glass.isDark) Color(0xFFF8FAFF) else Color.White
        val neutral = MaterialTheme.colorScheme.outlineVariant
        val rimMix = lerp(neutral, edgeFrost, (glass.borderGlowAlpha * 0.56f).coerceIn(0f, 0.58f))
        val accentMix = lerp(rimMix, accent, (glass.accentTintAlpha * 1.7f).coerceIn(0f, 0.46f))
        accentMix.copy(alpha = (0.32f + glass.borderGlowAlpha * 0.52f).coerceIn(0.24f, 0.90f))
    }
    return BorderStroke(width = width, color = baseBorder)
}

/**
 * Adds a live 3-point studio Principled BSDF sheen, softbox key reflection, and Fresnel rim bevel
 * to any M3 Card or Surface, adapting automatically to Dark/Light and [GlassmorphismStyle].
 */
fun Modifier.glassPanelOverlay(
    cornerRadius: Dp = 20.dp,
    accentColor: Color? = null
): Modifier = composed {
    val glass = LocalGlassThemeStyle.current
    val accent = accentColor ?: MaterialTheme.colorScheme.primary
    val topGlintColor = if (glass.isDark) Color(0xFFF8FAFF) else Color.White
    val rimBounce = lerp(accent, Color(0xFF93C5FD), 0.35f)

    this.drawWithContent {
        drawContent()
        if (size.width <= 1f || size.height <= 1f) return@drawWithContent
        if (glass.glassStyle == GlassmorphismStyle.SOLID_SLATE) return@drawWithContent

        val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
        // 3-point studio key light radial wash (top-left overhead softbox)
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    topGlintColor.copy(alpha = (glass.specularAlpha * 0.92f).coerceIn(0f, if (glass.isDark) 0.16f else 0.36f)),
                    accent.copy(alpha = (glass.accentTintAlpha * 0.48f).coerceIn(0f, 0.12f)),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.22f, size.height * 0.08f),
                radius = (size.maxDimension * 0.88f).coerceAtLeast(1f)
            ),
            cornerRadius = cr
        )
        // Subtle lower bounce shade for volumetric curvature
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Transparent,
                    Color.Black.copy(alpha = if (glass.isDark) 0.18f else 0.05f)
                )
            ),
            cornerRadius = cr
        )
        // Crisp machined studio bevel: bright key top-left, colored Fresnel rim bottom-right
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    topGlintColor.copy(alpha = (glass.borderGlowAlpha * 0.72f).coerceIn(0.14f, if (glass.isDark) 0.56f else 0.88f)),
                    accent.copy(alpha = (glass.borderGlowAlpha * 0.46f).coerceIn(0.08f, 0.50f)),
                    Color.Transparent,
                    rimBounce.copy(alpha = (glass.borderGlowAlpha * 0.52f).coerceIn(0.08f, 0.48f))
                ),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            ),
            cornerRadius = cr,
            style = Stroke(width = 1.15.dp.toPx())
        )
    }
}

@Composable
private fun animatedScheme(target: ColorScheme): ColorScheme {
    val spec = tween<Color>(durationMillis = 320)
    val primary by animateColorAsState(target.primary, spec, label = "theme_primary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "theme_on_primary")
    val secondary by animateColorAsState(target.secondary, spec, label = "theme_secondary")
    val tertiary by animateColorAsState(target.tertiary, spec, label = "theme_tertiary")
    val background by animateColorAsState(target.background, spec, label = "theme_bg")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "theme_on_bg")
    val surface by animateColorAsState(target.surface, spec, label = "theme_surface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "theme_on_surface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "theme_surface_var")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "theme_on_surface_var")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "theme_sc_lowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "theme_sc_low")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "theme_sc")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "theme_sc_high")
    val outline by animateColorAsState(target.outline, spec, label = "theme_outline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "theme_outline_var")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        secondary = secondary,
        tertiary = tertiary,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        outline = outline,
        outlineVariant = outlineVariant
    )
}

@Composable
fun RemoteMcpTheme(
    darkTheme: Boolean? = null,
    themeMode: AppThemeMode = ThemeGlassDefaults.DEFAULT_THEME_MODE,
    glassStyle: GlassmorphismStyle = ThemeGlassDefaults.DEFAULT_GLASS_STYLE,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val resolvedDark = darkTheme ?: when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val effectiveMode = when {
        darkTheme == true && themeMode == ThemeGlassDefaults.DEFAULT_THEME_MODE -> AppThemeMode.DARK
        darkTheme == false -> AppThemeMode.LIGHT
        else -> themeMode
    }

    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val targetScheme = when {
        useDynamic && resolvedDark -> dynamicDarkColorScheme(context)
        useDynamic && !resolvedDark -> dynamicLightColorScheme(context)
        resolvedDark -> DarkColorScheme
        else -> LightColorScheme
    }
    val scheme = animatedScheme(targetScheme)

    val floatSpec = tween<Float>(durationMillis = 280)
    val panelAlpha by animateFloatAsState(
        targetValue = if (resolvedDark) glassStyle.panelAlphaDark else glassStyle.panelAlphaLight,
        animationSpec = floatSpec,
        label = "glass_panel_alpha"
    )
    val innerPanelAlpha by animateFloatAsState(
        targetValue = if (resolvedDark) glassStyle.innerAlphaDark else glassStyle.innerAlphaLight,
        animationSpec = floatSpec,
        label = "glass_inner_alpha"
    )
    val chromeAlpha by animateFloatAsState(
        targetValue = if (resolvedDark) glassStyle.chromeAlphaDark else glassStyle.chromeAlphaLight,
        animationSpec = floatSpec,
        label = "glass_chrome_alpha"
    )
    val borderGlowAlpha by animateFloatAsState(
        targetValue = glassStyle.borderGlowAlpha,
        animationSpec = floatSpec,
        label = "glass_border_glow_alpha"
    )
    val specularAlpha by animateFloatAsState(
        targetValue = glassStyle.specularAlpha,
        animationSpec = floatSpec,
        label = "glass_specular_alpha"
    )
    val accentTintAlpha by animateFloatAsState(
        targetValue = glassStyle.accentTintAlpha,
        animationSpec = floatSpec,
        label = "glass_accent_tint_alpha"
    )

    val glassTokens = GlassThemeTokens(
        isDark = resolvedDark,
        themeMode = effectiveMode,
        glassStyle = glassStyle,
        panelAlpha = panelAlpha,
        innerPanelAlpha = innerPanelAlpha,
        chromeAlpha = chromeAlpha,
        borderGlowAlpha = borderGlowAlpha,
        specularAlpha = specularAlpha,
        accentTintAlpha = accentTintAlpha
    )

    CompositionLocalProvider(LocalGlassThemeStyle provides glassTokens) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
