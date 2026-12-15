package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.AppStateRegistry
import com.example.data.MacroLatencyThresholdDefaults
import com.example.data.MacroRetryDefaults
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.service.GestureFeedbackEngine
import com.example.ui.theme.MonoFontFamily
import kotlin.math.roundToLong

private data class ThresholdPreset(
    val id: String,
    val label: String,
    val warningMs: Long,
    val criticalMs: Long
)

private val LATENCY_PRESETS = listOf(
    ThresholdPreset("fast", "500 / 1500ms", 500L, 1500L),
    ThresholdPreset("balanced", "1500 / 3000ms", 1500L, 3000L),
    ThresholdPreset("relaxed", "3000 / 6000ms", 3000L, 6000L),
    ThresholdPreset("heavy", "5000 / 10000ms", 5000L, 10000L)
)

@Composable
fun MacroLatencyThresholdDialog(
    initialEnabled: Boolean,
    initialWarningMs: Long,
    initialCriticalMs: Long,
    initialAudioAlertEnabled: Boolean = true,
    initialVibrationAlertEnabled: Boolean = true,
    initialAutoRetryOnSpike: Boolean = true,
    initialMaxRetries: Int = MacroRetryDefaults.DEFAULT_MAX_RETRIES,
    currentAvgLatencyMs: Long,
    onSave: (enabled: Boolean, warningMs: Long, criticalMs: Long, audioEnabled: Boolean, vibrationEnabled: Boolean) -> Unit,
    onUpdateRetrySettings: (enabled: Boolean, maxRetries: Int) -> Unit = { _, _ -> },
    onOpenRetryConfig: () -> Unit = {},
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val initialNormalized = remember(initialWarningMs, initialCriticalMs) {
        MacroLatencyThresholdDefaults.normalize(initialWarningMs, initialCriticalMs)
    }
    var enabled by remember { mutableStateOf(initialEnabled) }
    var warningMs by remember { mutableLongStateOf(initialNormalized.first) }
    var criticalMs by remember { mutableLongStateOf(initialNormalized.second) }
    var audioAlertEnabled by remember { mutableStateOf(initialAudioAlertEnabled) }
    var vibrationAlertEnabled by remember { mutableStateOf(initialVibrationAlertEnabled) }
    var autoRetryOnSpike by remember { mutableStateOf(initialAutoRetryOnSpike) }
    var maxRetries by remember { mutableIntStateOf(MacroRetryDefaults.normalizeRetries(initialMaxRetries)) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    fun updateWarning(nextWarn: Long) {
        val (safeWarn, safeCrit) = MacroLatencyThresholdDefaults.normalize(nextWarn, criticalMs)
        warningMs = safeWarn
        criticalMs = safeCrit
    }

    fun updateCritical(nextCrit: Long) {
        val (safeWarn, safeCrit) = MacroLatencyThresholdDefaults.normalize(warningMs, nextCrit)
        warningMs = safeWarn
        criticalMs = safeCrit
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("macro_latency_threshold_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.2.dp, primaryColor.copy(alpha = 0.5f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = tertiaryColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, tertiaryColor.copy(alpha = 0.45f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = tertiaryColor,
                            modifier = Modifier
                                .padding(9.dp)
                                .size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.macro_latency_settings_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.macro_latency_settings_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Enable / Disable Alerts Toggle
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.macro_latency_settings_enable),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = enabled,
                            onCheckedChange = { enabled = it },
                            modifier = Modifier.testTag("latency_threshold_enable_switch")
                        )
                    }
                }

                // Quick Presets
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.macro_latency_settings_presets),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LATENCY_PRESETS.forEach { preset ->
                            val isSelected = warningMs == preset.warningMs && criticalMs == preset.criticalMs
                            FilterChip(
                                selected = isSelected,
                                enabled = enabled,
                                onClick = {
                                    warningMs = preset.warningMs
                                    criticalMs = preset.criticalMs
                                },
                                label = {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                modifier = Modifier.testTag("latency_preset_${preset.id}")
                            )
                        }
                    }
                }

                // Warning Threshold Control
                ThresholdSliderBlock(
                    label = stringResource(R.string.macro_latency_settings_warn_label),
                    valueMs = warningMs,
                    minMs = MacroLatencyThresholdDefaults.MIN_WARNING_MS,
                    maxMs = 15_000L,
                    enabled = enabled,
                    accent = tertiaryColor,
                    onStepDown = { updateWarning(warningMs - 100L) },
                    onStepUp = { updateWarning(warningMs + 100L) },
                    onSlide = { updateWarning(it) },
                    minusTag = "latency_warn_minus",
                    plusTag = "latency_warn_plus",
                    sliderTag = "latency_warn_slider"
                )

                // Critical Threshold Control
                ThresholdSliderBlock(
                    label = stringResource(R.string.macro_latency_settings_crit_label),
                    valueMs = criticalMs,
                    minMs = (warningMs + MacroLatencyThresholdDefaults.MIN_GAP_MS).coerceAtMost(30_000L),
                    maxMs = 30_000L,
                    enabled = enabled,
                    accent = errorColor,
                    onStepDown = { updateCritical(criticalMs - 100L) },
                    onStepUp = { updateCritical(criticalMs + 100L) },
                    onSlide = { updateCritical(it) },
                    minusTag = "latency_crit_minus",
                    plusTag = "latency_crit_plus",
                    sliderTag = "latency_crit_slider"
                )

                // Audio & Vibration Alert Toggles
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (audioAlertEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                                contentDescription = null,
                                tint = if (enabled && audioAlertEnabled) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.macro_latency_settings_audio_toggle),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(R.string.macro_latency_settings_audio_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = audioAlertEnabled,
                                enabled = enabled,
                                onCheckedChange = { audioAlertEnabled = it },
                                modifier = Modifier.testTag("latency_audio_alert_switch")
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Vibration,
                                contentDescription = null,
                                tint = if (enabled && vibrationAlertEnabled) tertiaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.macro_latency_settings_vibration_toggle),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = stringResource(R.string.macro_latency_settings_vibration_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = vibrationAlertEnabled,
                                enabled = enabled,
                                onCheckedChange = { vibrationAlertEnabled = it },
                                modifier = Modifier.testTag("latency_vibration_alert_switch")
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val isCritTest = currentAvgLatencyMs >= criticalMs
                                GestureFeedbackEngine.playLatencyThresholdAlert(
                                    context = context,
                                    isCritical = isCritTest,
                                    audioEnabled = audioAlertEnabled,
                                    vibrationEnabled = vibrationAlertEnabled,
                                    bypassCooldown = true
                                )
                                AppStateRegistry.recordTelemetryEvent(
                                    TelemetryEventLog(
                                        category = TelemetryLogCategory.WARNING_ALERT,
                                        severity = if (isCritTest) TelemetryLogSeverity.WARNING else TelemetryLogSeverity.INFO,
                                        title = "Latency alert test triggered",
                                        message = "Tested ${if (isCritTest) "critical" else "warning"} alert cue (Audio ${if (audioAlertEnabled) "ON" else "OFF"}, Vibe ${if (vibrationAlertEnabled) "ON" else "OFF"}).",
                                        source = "LatencyThresholdDialog",
                                        detail = "Configured thresholds: warn=${warningMs}ms, crit=${criticalMs}ms, avg=${currentAvgLatencyMs}ms"
                                    )
                                )
                            },
                            enabled = enabled && (audioAlertEnabled || vibrationAlertEnabled),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("latency_test_alert_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.macro_latency_settings_test_alert))
                        }
                    }
                }

                // Auto-Retry Failed Macros on Latency Spike
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (autoRetryOnSpike) {
                        primaryColor.copy(alpha = 0.08f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    border = BorderStroke(
                        1.dp,
                        if (autoRetryOnSpike) primaryColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                tint = if (autoRetryOnSpike) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.macro_auto_retry_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.macro_auto_retry_hint, maxRetries),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoRetryOnSpike,
                                onCheckedChange = { autoRetryOnSpike = it },
                                modifier = Modifier.testTag("latency_dialog_auto_retry_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.macro_auto_retry_max_label),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val quickRetryCounts = remember(maxRetries) {
                                if (maxRetries > 3) listOf(1, 2, 3, maxRetries) else listOf(1, 2, 3)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                quickRetryCounts.forEach { count ->
                                    FilterChip(
                                        selected = maxRetries == count,
                                        enabled = autoRetryOnSpike,
                                        onClick = { maxRetries = count },
                                        label = {
                                            Text(
                                                text = "${count}×",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily
                                            )
                                        },
                                        modifier = Modifier.testTag("latency_dialog_retry_chip_$count")
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onOpenRetryConfig()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("latency_dialog_open_retry_config_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.macro_retry_config_open_btn))
                        }
                    }
                }

                // Live Preview vs Current Avg Latency
                if (enabled && currentAvgLatencyMs > 0L) {
                    val (previewText, previewColor, previewIcon) = when {
                        currentAvgLatencyMs >= criticalMs -> Triple(
                            stringResource(R.string.macro_latency_settings_preview_crit, currentAvgLatencyMs, criticalMs),
                            errorColor,
                            Icons.Rounded.WarningAmber
                        )
                        currentAvgLatencyMs >= warningMs -> Triple(
                            stringResource(R.string.macro_latency_settings_preview_warn, currentAvgLatencyMs, warningMs),
                            tertiaryColor,
                            Icons.Rounded.WarningAmber
                        )
                        else -> Triple(
                            stringResource(R.string.macro_latency_settings_preview_healthy, currentAvgLatencyMs, warningMs),
                            secondaryColor,
                            Icons.Rounded.CheckCircle
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = previewColor.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, previewColor.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("latency_threshold_live_preview")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = previewIcon,
                                contentDescription = null,
                                tint = previewColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            enabled = true
                            warningMs = MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS
                            criticalMs = MacroLatencyThresholdDefaults.DEFAULT_CRITICAL_MS
                            audioAlertEnabled = true
                            vibrationAlertEnabled = true
                            autoRetryOnSpike = true
                            maxRetries = MacroRetryDefaults.DEFAULT_MAX_RETRIES
                            onReset()
                            onUpdateRetrySettings(true, MacroRetryDefaults.DEFAULT_MAX_RETRIES)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("latency_threshold_reset_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.macro_latency_settings_reset))
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("latency_threshold_cancel_btn"),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Text(stringResource(R.string.macro_stats_picker_cancel))
                    }
                    Button(
                        onClick = {
                            onSave(enabled, warningMs, criticalMs, audioAlertEnabled, vibrationAlertEnabled)
                            onUpdateRetrySettings(autoRetryOnSpike, maxRetries)
                            onDismiss()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("latency_threshold_save_btn"),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Text(stringResource(R.string.macro_latency_settings_save))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThresholdSliderBlock(
    label: String,
    valueMs: Long,
    minMs: Long,
    maxMs: Long,
    enabled: Boolean,
    accent: Color,
    onStepDown: () -> Unit,
    onStepUp: () -> Unit,
    onSlide: (Long) -> Unit,
    minusTag: String,
    plusTag: String,
    sliderTag: String
) {
    val effectiveMax = maxMs.coerceAtLeast(minMs + 100L)
    val clampedVal = valueMs.coerceIn(minMs, effectiveMax)

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, accent.copy(alpha = if (enabled) 0.42f else 0.18f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent.copy(alpha = if (enabled) 0.16f else 0.08f),
                    border = BorderStroke(1.dp, accent.copy(alpha = if (enabled) 0.45f else 0.2f))
                ) {
                    Text(
                        text = "${clampedVal} ms",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onStepDown,
                    enabled = enabled && clampedVal > minMs,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(minusTag)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "-100 ms",
                        tint = accent
                    )
                }

                Slider(
                    value = clampedVal.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 50f).roundToLong() * 50L).coerceIn(minMs, effectiveMax)
                        onSlide(snapped)
                    },
                    valueRange = minMs.toFloat()..effectiveMax.toFloat(),
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = accent.copy(alpha = 0.24f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag(sliderTag)
                )

                IconButton(
                    onClick = onStepUp,
                    enabled = enabled && clampedVal < effectiveMax,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag(plusTag)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "+100 ms",
                        tint = accent
                    )
                }
            }
        }
    }
}
