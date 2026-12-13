package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DeviceDownloadEntry
import com.example.data.DownloadsRenderer3DConfig
import com.example.data.Lighting3DPreset
import com.example.ui.theme.MonoFontFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private data class RendererVec3(val x: Float, val y: Float, val z: Float)
private data class RendererProj2D(val x: Float, val y: Float, val z: Float, val scale: Float)
private data class RendererFace(val indices: IntArray)

private enum class ArtifactMeshKind {
    APK_CRYSTAL,
    ARCHIVE_CRATE,
    DOCUMENT_SLAB,
    GENERIC_PRISM
}

private data class ArtifactMesh(
    val vertices: List<RendererVec3>,
    val faces: List<RendererFace>,
    val edges: List<Pair<Int, Int>>
)

/**
 * Interactive 3D Download File Renderer viewport with touch-drag orbiting,
 * custom directional lighting controls, lighting presets, and orbit sensitivity sliders.
 *
 * All filenames and metadata are rendered in crisp, un-distorted Material 3 HUD typography
 * outside the 3D projection matrix so filenames stay legible at every angle.
 */
@Composable
fun DownloadsFile3DRendererView(
    selectedEntry: DeviceDownloadEntry?,
    selectedIndex: Int,
    totalCount: Int,
    rendererConfig: DownloadsRenderer3DConfig,
    onSelectPrevious: () -> Unit,
    onSelectNext: () -> Unit,
    onCommitConfig: (DownloadsRenderer3DConfig) -> Unit,
    onResetConfig: () -> Unit,
    onLiveOrbitSensChanged: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Live local state keeps 60fps dragging crisp without DataStore churn; persisted on release.
    var liveConfig by remember { mutableStateOf(rendererConfig) }
    LaunchedEffect(rendererConfig) {
        liveConfig = rendererConfig
    }

    var controlsExpanded by rememberSaveable { mutableStateOf(true) }
    var orbitYaw by remember { mutableFloatStateOf(0.55f) }
    var orbitPitch by remember { mutableFloatStateOf(0.32f) }
    var isDragging by remember { mutableStateOf(false) }

    // Continuous smooth auto-orbit scaled by orbitSensitivity
    LaunchedEffect(liveConfig.autoOrbit, isDragging, liveConfig.orbitSensitivity) {
        if (!liveConfig.autoOrbit || isDragging) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    orbitYaw = (orbitYaw + dt * 0.55f * liveConfig.orbitSensitivity) % (2f * PI.toFloat())
                }
                lastNanos = nanos
            }
        }
    }

    val meshKind = remember(selectedEntry?.displayName, selectedEntry?.mimeType) {
        classifyArtifactMesh(selectedEntry)
    }

    val palettePrimary = MaterialTheme.colorScheme.primary
    val paletteSecondary = MaterialTheme.colorScheme.secondary
    val paletteTertiary = MaterialTheme.colorScheme.tertiary
    val paletteMuted = MaterialTheme.colorScheme.onSurfaceVariant

    val (lightColor, rimColor) = when (liveConfig.lightingPreset) {
        Lighting3DPreset.STUDIO_CYAN -> paletteSecondary to palettePrimary
        Lighting3DPreset.SOLAR_WARM -> paletteTertiary to paletteSecondary
        Lighting3DPreset.CYBER_NEON -> palettePrimary to paletteSecondary
        Lighting3DPreset.STEALTH_LOW -> paletteMuted to palettePrimary
        Lighting3DPreset.CUSTOM -> lerp(palettePrimary, paletteTertiary, liveConfig.lightAzimuthDeg / 360f) to paletteSecondary
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = 1.dp,
            color = lightColor.copy(alpha = (0.28f + liveConfig.ambientGlow * 0.42f).coerceIn(0.2f, 0.8f))
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("downloads_3d_renderer_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top viewport header with real filename (never stretched/zoomed) & cycling controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ViewInAr,
                    contentDescription = null,
                    tint = lightColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedEntry?.displayName
                            ?: stringResource(R.string.downloads_3d_empty_model),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("downloads_3d_selected_filename")
                    )
                    Text(
                        text = if (selectedEntry != null) {
                            "${selectedEntry.relativePath} • ${formatCompactSize(selectedEntry.sizeBytes)} • ${liveConfig.lightingPreset.label}"
                        } else {
                            stringResource(R.string.downloads_3d_drag_hint)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (totalCount > 1) {
                    IconButton(
                        onClick = onSelectPrevious,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("downloads_3d_prev_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.downloads_3d_prev_file_desc),
                            tint = lightColor
                        )
                    }
                    Text(
                        text = "${selectedIndex + 1}/$totalCount",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = onSelectNext,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("downloads_3d_next_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.downloads_3d_next_file_desc),
                            tint = lightColor
                        )
                    }
                }
            }

            // Interactive 3D Viewport Canvas
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, rimColor.copy(alpha = 0.30f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(172.dp)
                    .testTag("downloads_3d_viewport")
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    DownloadsArtifact3DCanvas(
                        meshKind = meshKind,
                        orbitYaw = orbitYaw,
                        orbitPitch = orbitPitch,
                        orbitSensitivity = liveConfig.orbitSensitivity,
                        keyLightIntensity = liveConfig.keyLightIntensity,
                        lightAzimuthDeg = liveConfig.lightAzimuthDeg,
                        ambientGlow = liveConfig.ambientGlow,
                        lightColor = lightColor,
                        rimColor = rimColor,
                        onOrbitDrag = { dx, dy ->
                            val speed = 0.011f * liveConfig.orbitSensitivity
                            orbitYaw = (orbitYaw + dx * speed) % (2f * PI.toFloat())
                            orbitPitch = (orbitPitch + dy * speed).coerceIn(-1.15f, 1.15f)
                        },
                        onDragStateChanged = { dragging -> isDragging = dragging },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Subtle bottom-left drag / sensitivity HUD badge
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        border = BorderStroke(0.8.dp, lightColor.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "ORBIT ${"%.2fx".format(LocaleCompat.US, liveConfig.orbitSensitivity)} • LIGHT ${(liveConfig.keyLightIntensity * 100).roundToInt()}% @ ${liveConfig.lightAzimuthDeg.roundToInt()}°",
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Controls header bar (Auto-Orbit + Reset + Expand/Collapse)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = lightColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.downloads_3d_controls_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = liveConfig.autoOrbit,
                        onClick = {
                            val next = liveConfig.copy(autoOrbit = !liveConfig.autoOrbit)
                            liveConfig = next
                            onCommitConfig(next)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("downloads_3d_auto_orbit_chip"),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AutoMode,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        label = {
                            Text(
                                text = stringResource(
                                    if (liveConfig.autoOrbit) R.string.downloads_3d_auto_orbit_on
                                    else R.string.downloads_3d_auto_orbit_off
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    )

                    IconButton(
                        onClick = {
                            orbitYaw = 0.55f
                            orbitPitch = 0.32f
                            val defaults = DownloadsRenderer3DConfig()
                            liveConfig = defaults
                            onLiveOrbitSensChanged(defaults.orbitSensitivity)
                            onResetConfig()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("downloads_3d_reset_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = stringResource(R.string.downloads_3d_reset_desc),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = { controlsExpanded = !controlsExpanded },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("downloads_3d_controls_toggle_btn")
                    ) {
                        Icon(
                            imageVector = if (controlsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = stringResource(R.string.downloads_3d_controls_toggle_desc),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Custom Lighting Controls & Orbit Sensitivity Sliders
            AnimatedVisibility(
                visible = controlsExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Lighting Preset Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Lighting3DPreset.entries
                            .filter { it != Lighting3DPreset.CUSTOM }
                            .forEach { preset ->
                                FilterChip(
                                    selected = liveConfig.lightingPreset == preset,
                                    onClick = {
                                        val next = liveConfig.copy(
                                            lightingPreset = preset,
                                            keyLightIntensity = preset.keyLightIntensity,
                                            lightAzimuthDeg = preset.lightAzimuthDeg,
                                            ambientGlow = preset.ambientGlow
                                        )
                                        liveConfig = next
                                        onCommitConfig(next)
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("downloads_3d_preset_${preset.name.lowercase()}"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.LightMode,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    }
                                )
                            }
                    }

                    // 1. Orbit Sensitivity Slider (0.25x - 2.50x)
                    RendererControlSliderRow(
                        label = stringResource(R.string.downloads_3d_orbit_sens_label),
                        valueText = "${"%.2fx".format(LocaleCompat.US, liveConfig.orbitSensitivity)}",
                        value = liveConfig.orbitSensitivity,
                        valueRange = 0.25f..2.50f,
                        accentColor = rimColor,
                        testTag = "downloads_3d_orbit_sensitivity_slider",
                        onValueChange = { nextVal ->
                            liveConfig = liveConfig.copy(orbitSensitivity = nextVal)
                            onLiveOrbitSensChanged(nextVal)
                        },
                        onValueChangeFinished = {
                            onCommitConfig(liveConfig)
                        }
                    )

                    // 2. Key Light Intensity Slider (10% - 100%)
                    RendererControlSliderRow(
                        label = stringResource(R.string.downloads_3d_key_light_label),
                        valueText = "${(liveConfig.keyLightIntensity * 100).roundToInt()}%",
                        value = liveConfig.keyLightIntensity,
                        valueRange = 0.10f..1.00f,
                        accentColor = lightColor,
                        testTag = "downloads_3d_key_light_slider",
                        onValueChange = { nextVal ->
                            liveConfig = liveConfig.copy(
                                lightingPreset = Lighting3DPreset.CUSTOM,
                                keyLightIntensity = nextVal
                            )
                        },
                        onValueChangeFinished = {
                            onCommitConfig(liveConfig)
                        }
                    )

                    // 3. Light Azimuth Angle Slider (0° - 360°)
                    RendererControlSliderRow(
                        label = stringResource(R.string.downloads_3d_light_angle_label),
                        valueText = "${liveConfig.lightAzimuthDeg.roundToInt()}°",
                        value = liveConfig.lightAzimuthDeg,
                        valueRange = 0f..360f,
                        accentColor = lightColor,
                        testTag = "downloads_3d_light_azimuth_slider",
                        onValueChange = { nextVal ->
                            liveConfig = liveConfig.copy(
                                lightingPreset = Lighting3DPreset.CUSTOM,
                                lightAzimuthDeg = nextVal
                            )
                        },
                        onValueChangeFinished = {
                            onCommitConfig(liveConfig)
                        }
                    )

                    // 4. Ambient Rim Glow Slider (5% - 100%)
                    RendererControlSliderRow(
                        label = stringResource(R.string.downloads_3d_ambient_glow_label),
                        valueText = "${(liveConfig.ambientGlow * 100).roundToInt()}%",
                        value = liveConfig.ambientGlow,
                        valueRange = 0.05f..1.00f,
                        accentColor = rimColor,
                        testTag = "downloads_3d_ambient_glow_slider",
                        onValueChange = { nextVal ->
                            liveConfig = liveConfig.copy(
                                lightingPreset = Lighting3DPreset.CUSTOM,
                                ambientGlow = nextVal
                            )
                        },
                        onValueChangeFinished = {
                            onCommitConfig(liveConfig)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RendererControlSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    testTag: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = accentColor.copy(alpha = 0.22f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(testTag)
        )
    }
}

@Composable
private fun DownloadsArtifact3DCanvas(
    meshKind: ArtifactMeshKind,
    orbitYaw: Float,
    orbitPitch: Float,
    orbitSensitivity: Float,
    keyLightIntensity: Float,
    lightAzimuthDeg: Float,
    ambientGlow: Float,
    lightColor: Color,
    rimColor: Color,
    onOrbitDrag: (dx: Float, dy: Float) -> Unit,
    onDragStateChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tilt = LocalTilt3D.current
    val mesh = remember(meshKind) { buildArtifactMesh(meshKind) }
    val floorGridColor = MaterialTheme.colorScheme.outlineVariant
    val darkShadowColor = MaterialTheme.colorScheme.surfaceContainerLowest

    Canvas(
        modifier = modifier
            .semantics {
                contentDescription = "Interactive 3D download file renderer viewport"
            }
            .pointerInput(orbitSensitivity) {
                detectDragGestures(
                    onDragStart = { onDragStateChanged(true) },
                    onDragEnd = { onDragStateChanged(false) },
                    onDragCancel = { onDragStateChanged(false) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onOrbitDrag(dragAmount.x, dragAmount.y)
                    }
                )
            }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.46f
        val modelRadius = (size.minDimension * 0.27f).coerceAtLeast(1f)

        val azRad = (lightAzimuthDeg * PI / 180.0).toFloat()
        val rawLight = RendererVec3(cos(azRad), -0.58f, sin(azRad))
        val lightDir = normalizeVec(rawLight)

        // Dynamic radial spotlight centered according to azimuth & keyLightIntensity
        val spotX = cx + cos(azRad) * (w * 0.28f)
        val spotY = cy + sin(azRad) * (h * 0.14f) - h * 0.10f
        val spotRadius = (size.maxDimension * (0.52f + keyLightIntensity * 0.36f)).coerceAtLeast(1f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    lightColor.copy(alpha = (0.08f + keyLightIntensity * 0.26f).coerceIn(0.05f, 0.40f)),
                    rimColor.copy(alpha = (ambientGlow * 0.10f).coerceIn(0.01f, 0.15f)),
                    Color.Transparent
                ),
                center = Offset(spotX, spotY),
                radius = spotRadius
            )
        )

        // Soft ambient horizon rings below the 3D file artifact
        val rx = orbitPitch + tilt.pitch * 0.28f * orbitSensitivity.coerceIn(0.4f, 1.8f)
        val ry = orbitYaw + tilt.roll * 0.38f * orbitSensitivity.coerceIn(0.4f, 1.8f)

        drawOrbitalRing3D(
            cx = cx,
            cy = cy,
            radius = modelRadius * 1.48f,
            rx = 1.18f + rx * 0.16f,
            ry = ry * 0.4f,
            color = rimColor.copy(alpha = (0.14f + ambientGlow * 0.45f).coerceIn(0.1f, 0.65f)),
            strokeWidth = (1.0f + ambientGlow * 0.9f).coerceAtLeast(0.8f)
        )
        drawOrbitalRing3D(
            cx = cx,
            cy = cy,
            radius = modelRadius * 1.18f,
            rx = -0.95f + rx * 0.12f,
            ry = -ry * 0.65f,
            color = lightColor.copy(alpha = (0.12f + keyLightIntensity * 0.38f).coerceIn(0.1f, 0.6f)),
            strokeWidth = 1.0f
        )

        // Orbiting directional key light source orb
        val lightOrbWorld = RendererVec3(
            x = lightDir.x * 1.62f,
            y = lightDir.y * 1.10f,
            z = lightDir.z * 1.62f
        )
        val lightOrbProj = projectRenderer3D(lightOrbWorld, cx, cy, modelRadius)
        val orbGlowRadius = (11f + keyLightIntensity * 14f).coerceAtLeast(1f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = (0.35f + keyLightIntensity * 0.6f).coerceIn(0.2f, 0.95f)),
                    lightColor.copy(alpha = (0.25f + keyLightIntensity * 0.45f).coerceIn(0.1f, 0.7f)),
                    Color.Transparent
                ),
                center = Offset(lightOrbProj.x, lightOrbProj.y),
                radius = orbGlowRadius
            ),
            radius = orbGlowRadius,
            center = Offset(lightOrbProj.x, lightOrbProj.y)
        )
        drawCircle(
            color = Color.White.copy(alpha = (0.45f + keyLightIntensity * 0.55f).coerceIn(0.3f, 1f)),
            radius = (2.4f + keyLightIntensity * 2.2f).coerceAtLeast(1.5f),
            center = Offset(lightOrbProj.x, lightOrbProj.y)
        )
        // Subtle directional light ray towards artifact center
        drawLine(
            color = lightColor.copy(alpha = (0.08f + keyLightIntensity * 0.22f).coerceIn(0.05f, 0.32f)),
            start = Offset(lightOrbProj.x, lightOrbProj.y),
            end = Offset(cx, cy),
            strokeWidth = 1f
        )

        // Transform mesh vertices
        val worldVerts = mesh.vertices.map { v -> rotateRendererVec3(v, rx, ry, 0.12f) }
        val projVerts = worldVerts.map { v -> projectRenderer3D(v, cx, cy, modelRadius) }

        // Sort faces back-to-front by centroid Z
        val sortedFaces = mesh.faces.map { face ->
            var cz = 0f
            for (idx in face.indices) cz += worldVerts[idx].z
            cz /= face.indices.size.coerceAtLeast(1)
            face to cz
        }.sortedBy { it.second }

        val viewDir = RendererVec3(0f, 0f, 1f)
        for ((face, _) in sortedFaces) {
            if (face.indices.size < 3) continue
            val v0 = worldVerts[face.indices[0]]
            val v1 = worldVerts[face.indices[1]]
            val v2 = worldVerts[face.indices[2]]
            val normal = computeFaceNormal(v0, v1, v2)

            // Flip normal if facing away for double-sided prism clarity, or compute front-facing factor
            val orientedNormal = if (normal.z < 0f) {
                RendererVec3(-normal.x, -normal.y, -normal.z)
            } else {
                normal
            }
            val ndotl = max(0f, dotVec(orientedNormal, lightDir))
            val halfVec = normalizeVec(
                RendererVec3(lightDir.x + viewDir.x, lightDir.y + viewDir.y, lightDir.z + viewDir.z)
            )
            val spec = max(0f, dotVec(orientedNormal, halfVec)).pow(12f) * keyLightIntensity

            val baseFill = lerp(
                darkShadowColor,
                lerp(rimColor, lightColor, 0.55f),
                (0.14f + ambientGlow * 0.28f + ndotl * keyLightIntensity * 0.62f).coerceIn(0.10f, 0.92f)
            )
            val shadedColor = lerp(baseFill, Color.White, (spec * 0.55f).coerceIn(0f, 0.65f))
                .copy(alpha = (0.42f + ambientGlow * 0.25f + ndotl * 0.25f).coerceIn(0.32f, 0.92f))

            val path = Path().apply {
                val first = projVerts[face.indices[0]]
                moveTo(first.x, first.y)
                for (i in 1 until face.indices.size) {
                    val p = projVerts[face.indices[i]]
                    lineTo(p.x, p.y)
                }
                close()
            }
            drawPath(path = path, color = shadedColor)
            drawPath(
                path = path,
                color = floorGridColor.copy(alpha = 0.22f),
                style = Stroke(width = 0.8f)
            )
        }

        // Rim-lit wireframe edges
        val edgeBaseAlpha = (0.30f + ambientGlow * 0.55f + keyLightIntensity * 0.15f).coerceIn(0.25f, 0.98f)
        for ((a, b) in mesh.edges) {
            val pa = projVerts[a]
            val pb = projVerts[b]
            val avgZ = (pa.z + pb.z) * 0.5f
            val depthFactor = ((avgZ + 1.4f) / 2.6f).coerceIn(0.28f, 1.0f)
            drawLine(
                color = lightColor.copy(alpha = (edgeBaseAlpha * depthFactor).coerceIn(0.18f, 0.98f)),
                start = Offset(pa.x, pa.y),
                end = Offset(pb.x, pb.y),
                strokeWidth = (1.1f + ambientGlow * 1.1f).coerceAtLeast(0.8f),
                cap = StrokeCap.Round
            )
        }

        // Specular glowing vertices
        for (p in projVerts) {
            val depthAlpha = ((p.z + 1.4f) / 2.6f).coerceIn(0.30f, 1.0f)
            val nodeRadius = (1.6f + ambientGlow * 1.5f).coerceAtLeast(1.0f)
            drawCircle(
                color = lightColor.copy(alpha = depthAlpha * (0.28f + ambientGlow * 0.4f).coerceIn(0.15f, 0.7f)),
                radius = (nodeRadius * 2.2f).coerceAtLeast(1.5f),
                center = Offset(p.x, p.y)
            )
            drawCircle(
                color = Color.White.copy(alpha = (depthAlpha * (0.45f + keyLightIntensity * 0.5f)).coerceIn(0.2f, 0.95f)),
                radius = nodeRadius,
                center = Offset(p.x, p.y)
            )
        }
    }
}

private fun DrawScope.drawOrbitalRing3D(
    cx: Float,
    cy: Float,
    radius: Float,
    rx: Float,
    ry: Float,
    color: Color,
    strokeWidth: Float
) {
    val segments = 32
    var prev: RendererProj2D? = null
    for (s in 0..segments) {
        val theta = (s.toFloat() / segments.toFloat()) * (2f * PI.toFloat())
        val rot = rotateRendererVec3(RendererVec3(cos(theta), sin(theta), 0f), rx, ry, 0f)
        val proj = projectRenderer3D(rot, cx, cy, radius)
        if (prev != null) {
            drawLine(
                color = color,
                start = Offset(prev.x, prev.y),
                end = Offset(proj.x, proj.y),
                strokeWidth = strokeWidth
            )
        }
        prev = proj
    }
}

private fun classifyArtifactMesh(entry: DeviceDownloadEntry?): ArtifactMeshKind {
    val name = entry?.displayName.orEmpty().lowercase()
    val mime = entry?.mimeType.orEmpty().lowercase()
    return when {
        name.endsWith(".apk") || mime == "application/vnd.android.package-archive" -> ArtifactMeshKind.APK_CRYSTAL
        name.endsWith(".zip") || name.endsWith(".tar") || name.endsWith(".gz") || mime == "application/zip" ->
            ArtifactMeshKind.ARCHIVE_CRATE
        name.endsWith(".pdf") || mime == "application/pdf" || mime.startsWith("text/") ||
            name.endsWith(".json") || name.endsWith(".md") || name.endsWith(".txt") -> ArtifactMeshKind.DOCUMENT_SLAB
        else -> ArtifactMeshKind.GENERIC_PRISM
    }
}

private fun buildArtifactMesh(kind: ArtifactMeshKind): ArtifactMesh {
    return when (kind) {
        ArtifactMeshKind.APK_CRYSTAL -> {
            val verts = listOf(
                RendererVec3(0f, -1.18f, 0f),
                RendererVec3(0.88f, 0f, 0f),
                RendererVec3(0f, 0f, 0.88f),
                RendererVec3(-0.88f, 0f, 0f),
                RendererVec3(0f, 0f, -0.88f),
                RendererVec3(0f, 1.18f, 0f)
            )
            val faces = listOf(
                RendererFace(intArrayOf(0, 1, 2)),
                RendererFace(intArrayOf(0, 2, 3)),
                RendererFace(intArrayOf(0, 3, 4)),
                RendererFace(intArrayOf(0, 4, 1)),
                RendererFace(intArrayOf(5, 2, 1)),
                RendererFace(intArrayOf(5, 3, 2)),
                RendererFace(intArrayOf(5, 4, 3)),
                RendererFace(intArrayOf(5, 1, 4))
            )
            val edges = listOf(
                0 to 1, 0 to 2, 0 to 3, 0 to 4,
                5 to 1, 5 to 2, 5 to 3, 5 to 4,
                1 to 2, 2 to 3, 3 to 4, 4 to 1
            )
            ArtifactMesh(verts, faces, edges)
        }
        ArtifactMeshKind.ARCHIVE_CRATE -> {
            buildBoxMesh(0.76f, 0.76f, 0.76f)
        }
        ArtifactMeshKind.DOCUMENT_SLAB -> {
            buildBoxMesh(0.66f, 0.92f, 0.24f)
        }
        ArtifactMeshKind.GENERIC_PRISM -> {
            val verts = listOf(
                RendererVec3(0f, -0.98f, 0.56f),
                RendererVec3(0.84f, 0.56f, 0.56f),
                RendererVec3(-0.84f, 0.56f, 0.56f),
                RendererVec3(0f, -0.98f, -0.56f),
                RendererVec3(0.84f, 0.56f, -0.56f),
                RendererVec3(-0.84f, 0.56f, -0.56f)
            )
            val faces = listOf(
                RendererFace(intArrayOf(0, 1, 2)),
                RendererFace(intArrayOf(3, 5, 4)),
                RendererFace(intArrayOf(0, 3, 4, 1)),
                RendererFace(intArrayOf(1, 4, 5, 2)),
                RendererFace(intArrayOf(2, 5, 3, 0))
            )
            val edges = listOf(
                0 to 1, 1 to 2, 2 to 0,
                3 to 4, 4 to 5, 5 to 3,
                0 to 3, 1 to 4, 2 to 5
            )
            ArtifactMesh(verts, faces, edges)
        }
    }
}

private fun buildBoxMesh(hx: Float, hy: Float, hz: Float): ArtifactMesh {
    val verts = listOf(
        RendererVec3(-hx, -hy, hz),
        RendererVec3(hx, -hy, hz),
        RendererVec3(hx, hy, hz),
        RendererVec3(-hx, hy, hz),
        RendererVec3(-hx, -hy, -hz),
        RendererVec3(hx, -hy, -hz),
        RendererVec3(hx, hy, -hz),
        RendererVec3(-hx, hy, -hz)
    )
    val faces = listOf(
        RendererFace(intArrayOf(0, 1, 2, 3)),
        RendererFace(intArrayOf(5, 4, 7, 6)),
        RendererFace(intArrayOf(4, 0, 3, 7)),
        RendererFace(intArrayOf(1, 5, 6, 2)),
        RendererFace(intArrayOf(4, 5, 1, 0)),
        RendererFace(intArrayOf(3, 2, 6, 7))
    )
    val edges = listOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 0,
        4 to 5, 5 to 6, 6 to 7, 7 to 4,
        0 to 4, 1 to 5, 2 to 6, 3 to 7
    )
    return ArtifactMesh(verts, faces, edges)
}

private fun rotateRendererVec3(v: RendererVec3, rx: Float, ry: Float, rz: Float): RendererVec3 {
    val cosX = cos(rx)
    val sinX = sin(rx)
    val y1 = v.y * cosX - v.z * sinX
    val z1 = v.y * sinX + v.z * cosX

    val cosY = cos(ry)
    val sinY = sin(ry)
    val x2 = v.x * cosY + z1 * sinY
    val z2 = -v.x * sinY + z1 * cosY

    val cosZ = cos(rz)
    val sinZ = sin(rz)
    val x3 = x2 * cosZ - y1 * sinZ
    val y3 = x2 * sinZ + y1 * cosZ
    return RendererVec3(x3, y3, z2)
}

private fun projectRenderer3D(
    v: RendererVec3,
    cx: Float,
    cy: Float,
    scaleFactor: Float,
    viewerDist: Float = 3.5f
): RendererProj2D {
    val denom = (viewerDist - v.z).coerceAtLeast(0.6f)
    val perspective = viewerDist / denom
    return RendererProj2D(
        x = cx + v.x * scaleFactor * perspective,
        y = cy + v.y * scaleFactor * perspective,
        z = v.z,
        scale = perspective
    )
}

private fun normalizeVec(v: RendererVec3): RendererVec3 {
    val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z).coerceAtLeast(0.0001f)
    return RendererVec3(v.x / len, v.y / len, v.z / len)
}

private fun dotVec(a: RendererVec3, b: RendererVec3): Float =
    a.x * b.x + a.y * b.y + a.z * b.z

private fun computeFaceNormal(a: RendererVec3, b: RendererVec3, c: RendererVec3): RendererVec3 {
    val ux = b.x - a.x
    val uy = b.y - a.y
    val uz = b.z - a.z
    val vx = c.x - a.x
    val vy = c.y - a.y
    val vz = c.z - a.z
    return normalizeVec(
        RendererVec3(
            x = uy * vz - uz * vy,
            y = uz * vx - ux * vz,
            z = ux * vy - uy * vx
        )
    )
}

private object LocaleCompat {
    val US: java.util.Locale = java.util.Locale.US
}

private fun formatCompactSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> "${"%.1f".format(LocaleCompat.US, safe / 1024.0)} KB"
        safe < 1024L * 1024L * 1024L -> "${"%.2f".format(LocaleCompat.US, safe / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(LocaleCompat.US, safe / (1024.0 * 1024.0 * 1024.0))} GB"
    }
}
