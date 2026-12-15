package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MacroBackoffStrategy
import com.example.data.MacroLatencyThresholdDefaults
import com.example.data.MacroRetryDefaults
import com.example.data.MacroRetryPolicyConfig
import com.example.data.TunnelAutoTurboDefaults
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.card3DDepth
import com.example.ui.components.depthLayer3D
import com.example.ui.theme.MonoFontFamily
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun MacroRetryConfigScreen(
    policy: MacroRetryPolicyConfig,
    wsPingThresholdMs: Long = TunnelAutoTurboDefaults.DEFAULT_WS_PING_THRESHOLD_MS,
    macroLatencyWarnMs: Long = MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
    onSavePolicy: (MacroRetryPolicyConfig) -> Unit,
    onResetPolicy: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var enabled by remember(policy) { mutableStateOf(policy.enabled) }
    var maxRetries by remember(policy) {
        mutableIntStateOf(MacroRetryDefaults.normalizeRetries(policy.maxRetries))
    }
    var strategy by remember(policy) { mutableStateOf(policy.strategy) }
    var initialBackoffMs by remember(policy) {
        mutableLongStateOf(MacroRetryDefaults.normalizeBackoffMs(policy.initialBackoffMs))
    }
    var multiplier by remember(policy) {
        mutableFloatStateOf(MacroRetryDefaults.normalizeMultiplier(policy.multiplier))
    }
    var maxBackoffMs by remember(policy) {
        mutableLongStateOf(MacroRetryDefaults.normalizeMaxBackoffMs(policy.maxBackoffMs, policy.initialBackoffMs))
    }
    var jitterPercent by remember(policy) {
        mutableIntStateOf(MacroRetryDefaults.normalizeJitterPercent(policy.jitterPercent))
    }
    var customIntervals by remember(policy) {
        mutableStateOf(
            MacroRetryDefaults.normalizeCustomIntervals(
                policy.customIntervalsMs,
                policy.maxRetries,
                policy.initialBackoffMs
            )
        )
    }

    fun updateRetryCount(next: Int) {
        val safe = MacroRetryDefaults.normalizeRetries(next)
        maxRetries = safe
        customIntervals = MacroRetryDefaults.normalizeCustomIntervals(
            customIntervals,
            safe,
            initialBackoffMs
        )
    }

    fun updateInitialBackoff(nextMs: Long) {
        val safe = MacroRetryDefaults.normalizeBackoffMs(nextMs)
        initialBackoffMs = safe
        if (maxBackoffMs < safe) {
            maxBackoffMs = MacroRetryDefaults.normalizeMaxBackoffMs(safe, safe)
        }
    }

    fun updateCustomStep(index: Int, nextMs: Long) {
        val normalizedList = MacroRetryDefaults.normalizeCustomIntervals(
            customIntervals,
            maxRetries,
            initialBackoffMs
        ).toMutableList()
        if (index in normalizedList.indices) {
            normalizedList[index] = nextMs.coerceIn(
                MacroRetryDefaults.MIN_BACKOFF_MS,
                maxOf(MacroRetryDefaults.MAX_BACKOFF_MS, maxBackoffMs)
            )
            customIntervals = normalizedList
        }
    }

    val draftPolicy = remember(
        enabled,
        maxRetries,
        strategy,
        initialBackoffMs,
        multiplier,
        maxBackoffMs,
        jitterPercent,
        customIntervals
    ) {
        val safeCap = MacroRetryDefaults.normalizeMaxBackoffMs(maxBackoffMs, initialBackoffMs)
        MacroRetryPolicyConfig(
            enabled = enabled,
            maxRetries = maxRetries,
            strategy = strategy,
            initialBackoffMs = initialBackoffMs,
            multiplier = multiplier,
            maxBackoffMs = safeCap,
            jitterPercent = jitterPercent,
            customIntervalsMs = MacroRetryDefaults.normalizeCustomIntervals(
                customIntervals,
                maxRetries,
                initialBackoffMs
            )
        )
    }

    val schedule = remember(draftPolicy) { MacroRetryDefaults.computeBackoffSchedule(draftPolicy) }
    val totalWaitMs = remember(schedule) { schedule.sum() }
    val maxBarMs = remember(schedule) { (schedule.maxOrNull() ?: 1L).coerceAtLeast(1L) }

    val accent = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("macro_retry_config_screen")
        ) {
            // Top Dedicated Header
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .card3DDepth(
                        tiltMultiplier = 0.65f,
                        cornerRadius = 16.dp,
                        accentColor = accent
                    ),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.42f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .depthLayer3D(elevationLevel = 1.2f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("macro_retry_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.macro_retry_config_back_desc),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.macro_retry_config_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.macro_retry_config_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f))
                    ) {
                        Text(
                            text = if (enabled) "${maxRetries}× ${strategy.shortBadge}" else "OFF",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            val defaults = MacroRetryPolicyConfig()
                            enabled = defaults.enabled
                            maxRetries = defaults.maxRetries
                            strategy = defaults.strategy
                            initialBackoffMs = defaults.initialBackoffMs
                            multiplier = defaults.multiplier
                            maxBackoffMs = defaults.maxBackoffMs
                            jitterPercent = defaults.jitterPercent
                            customIntervals = defaults.customIntervalsMs
                            onResetPolicy()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("macro_retry_reset_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = stringResource(R.string.macro_retry_config_reset_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Master Enable Toggle & Spike Trigger Summary
                item(key = "retry_master_card") {
                    Floating3DDepthCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentColor = accent,
                        borderColor = accent.copy(alpha = 0.45f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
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
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.macro_auto_retry_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.macro_auto_retry_triggers,
                                            TunnelAutoTurboDefaults.normalize(wsPingThresholdMs),
                                            macroLatencyWarnMs
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { enabled = it },
                                    modifier = Modifier.testTag("macro_retry_enabled_switch")
                                )
                            }

                            // Quick Profiles Strip
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.macro_retry_config_presets),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = enabled && maxRetries == 2 && strategy == MacroBackoffStrategy.LINEAR && initialBackoffMs == 400L,
                                        onClick = {
                                            enabled = true
                                            strategy = MacroBackoffStrategy.LINEAR
                                            updateInitialBackoff(400L)
                                            maxBackoffMs = 2000L
                                            jitterPercent = 0
                                            updateRetryCount(2)
                                        },
                                        label = { Text(stringResource(R.string.macro_retry_config_preset_fast)) },
                                        modifier = Modifier.testTag("macro_retry_preset_fast")
                                    )
                                    FilterChip(
                                        selected = enabled && maxRetries == 3 && strategy == MacroBackoffStrategy.EXPONENTIAL && initialBackoffMs == 900L,
                                        onClick = {
                                            enabled = true
                                            strategy = MacroBackoffStrategy.EXPONENTIAL
                                            updateInitialBackoff(900L)
                                            multiplier = 1.75f
                                            maxBackoffMs = 10_000L
                                            jitterPercent = 0
                                            updateRetryCount(3)
                                        },
                                        label = { Text(stringResource(R.string.macro_retry_config_preset_balanced)) },
                                        modifier = Modifier.testTag("macro_retry_preset_balanced")
                                    )
                                    FilterChip(
                                        selected = enabled && maxRetries == 5 && strategy == MacroBackoffStrategy.EXPONENTIAL && initialBackoffMs == 1200L,
                                        onClick = {
                                            enabled = true
                                            strategy = MacroBackoffStrategy.EXPONENTIAL
                                            updateInitialBackoff(1200L)
                                            multiplier = 1.8f
                                            maxBackoffMs = 20_000L
                                            jitterPercent = 15
                                            updateRetryCount(5)
                                        },
                                        label = { Text(stringResource(R.string.macro_retry_config_preset_resilient)) },
                                        modifier = Modifier.testTag("macro_retry_preset_resilient")
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Retry Count Configurator
                item(key = "retry_count_card") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.macro_retry_config_attempts_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.macro_retry_config_attempts_value, maxRetries),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = accent
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IconButton(
                                    onClick = { updateRetryCount(maxRetries - 1) },
                                    enabled = enabled && maxRetries > MacroRetryDefaults.MIN_RETRIES,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("macro_retry_count_minus")
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "Decrease retry count")
                                }
                                Slider(
                                    value = maxRetries.toFloat(),
                                    onValueChange = { updateRetryCount(it.roundToInt()) },
                                    valueRange = MacroRetryDefaults.MIN_RETRIES.toFloat()..MacroRetryDefaults.MAX_RETRIES.toFloat(),
                                    steps = MacroRetryDefaults.MAX_RETRIES - MacroRetryDefaults.MIN_RETRIES - 1,
                                    enabled = enabled,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("macro_retry_count_slider")
                                )
                                IconButton(
                                    onClick = { updateRetryCount(maxRetries + 1) },
                                    enabled = enabled && maxRetries < MacroRetryDefaults.MAX_RETRIES,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("macro_retry_count_plus")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "Increase retry count")
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(1, 2, 3, 5, 8, 10).forEach { presetCount ->
                                    FilterChip(
                                        selected = maxRetries == presetCount,
                                        enabled = enabled,
                                        onClick = { updateRetryCount(presetCount) },
                                        label = {
                                            Text(
                                                text = "${presetCount}×",
                                                fontFamily = MonoFontFamily
                                            )
                                        },
                                        modifier = Modifier.testTag("macro_retry_count_chip_$presetCount")
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Backoff Strategy & Interval Parameters Card
                item(key = "backoff_strategy_card") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.macro_retry_config_strategy_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MacroBackoffStrategy.entries.forEach { itemStrategy ->
                                    FilterChip(
                                        selected = strategy == itemStrategy,
                                        enabled = enabled,
                                        onClick = { strategy = itemStrategy },
                                        label = { Text(itemStrategy.label) },
                                        modifier = Modifier.testTag("macro_backoff_strategy_${itemStrategy.name.lowercase()}")
                                    )
                                }
                            }

                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text(
                                    text = strategy.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }

                            if (strategy != MacroBackoffStrategy.CUSTOM) {
                                MillisecondIntervalControl(
                                    label = stringResource(R.string.macro_retry_config_base_delay),
                                    valueMs = initialBackoffMs,
                                    minMs = MacroRetryDefaults.MIN_BACKOFF_MS,
                                    maxMs = 15_000L,
                                    stepMs = 100L,
                                    enabled = enabled,
                                    onChange = ::updateInitialBackoff,
                                    tagPrefix = "macro_backoff_base"
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(300L, 600L, 900L, 1500L, 3000L).forEach { quickMs ->
                                        FilterChip(
                                            selected = initialBackoffMs == quickMs,
                                            enabled = enabled,
                                            onClick = { updateInitialBackoff(quickMs) },
                                            label = {
                                                Text(
                                                    text = "${quickMs}ms",
                                                    fontFamily = MonoFontFamily,
                                                    fontSize = 11.sp
                                                )
                                            },
                                            modifier = Modifier.testTag("macro_backoff_base_chip_$quickMs")
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = strategy == MacroBackoffStrategy.EXPONENTIAL) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(R.string.macro_retry_config_multiplier),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            text = "${formatMultiplier(multiplier)}×",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        IconButton(
                                            onClick = {
                                                multiplier = MacroRetryDefaults.normalizeMultiplier(multiplier - 0.25f)
                                            },
                                            enabled = enabled && multiplier > MacroRetryDefaults.MIN_MULTIPLIER,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("macro_backoff_mult_minus")
                                        ) {
                                            Icon(Icons.Rounded.Remove, contentDescription = "Decrease multiplier")
                                        }
                                        Slider(
                                            value = multiplier,
                                            onValueChange = {
                                                val snapped = ((it * 20f).roundToInt() / 20f)
                                                multiplier = MacroRetryDefaults.normalizeMultiplier(snapped)
                                            },
                                            valueRange = MacroRetryDefaults.MIN_MULTIPLIER..MacroRetryDefaults.MAX_MULTIPLIER,
                                            enabled = enabled,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("macro_backoff_mult_slider")
                                        )
                                        IconButton(
                                            onClick = {
                                                multiplier = MacroRetryDefaults.normalizeMultiplier(multiplier + 0.25f)
                                            },
                                            enabled = enabled && multiplier < MacroRetryDefaults.MAX_MULTIPLIER,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("macro_backoff_mult_plus")
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = "Increase multiplier")
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = strategy == MacroBackoffStrategy.LINEAR || strategy == MacroBackoffStrategy.EXPONENTIAL
                            ) {
                                val minCap = maxOf(initialBackoffMs, MacroRetryDefaults.MIN_MAX_BACKOFF_MS)
                                MillisecondIntervalControl(
                                    label = stringResource(R.string.macro_retry_config_max_cap),
                                    valueMs = maxBackoffMs.coerceAtLeast(minCap),
                                    minMs = minCap,
                                    maxMs = MacroRetryDefaults.MAX_CAP_BACKOFF_MS,
                                    stepMs = 500L,
                                    enabled = enabled,
                                    onChange = { nextCap ->
                                        maxBackoffMs = MacroRetryDefaults.normalizeMaxBackoffMs(nextCap, initialBackoffMs)
                                    },
                                    tagPrefix = "macro_backoff_cap"
                                )
                            }

                            AnimatedVisibility(visible = strategy == MacroBackoffStrategy.CUSTOM) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = stringResource(R.string.macro_retry_config_custom_steps_title),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    val normalizedCustom = MacroRetryDefaults.normalizeCustomIntervals(
                                        customIntervals,
                                        maxRetries,
                                        initialBackoffMs
                                    )
                                    normalizedCustom.forEachIndexed { idx, stepDelayMs ->
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                MillisecondIntervalControl(
                                                    label = stringResource(R.string.macro_retry_config_step_label, idx + 1),
                                                    valueMs = stepDelayMs,
                                                    minMs = MacroRetryDefaults.MIN_BACKOFF_MS,
                                                    maxMs = 30_000L,
                                                    stepMs = 100L,
                                                    enabled = enabled,
                                                    onChange = { next -> updateCustomStep(idx, next) },
                                                    tagPrefix = "macro_backoff_custom_step_${idx + 1}"
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Jitter Control
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.macro_retry_config_jitter_title),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = "±$jitterPercent%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = if (jitterPercent > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.macro_retry_config_jitter_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(0, 10, 20, 30).forEach { pct ->
                                        FilterChip(
                                            selected = jitterPercent == pct,
                                            enabled = enabled,
                                            onClick = { jitterPercent = pct },
                                            label = {
                                                Text(
                                                    text = if (pct == 0) "0% (Exact)" else "±$pct%",
                                                    fontFamily = MonoFontFamily,
                                                    fontSize = 11.sp
                                                )
                                            },
                                            modifier = Modifier.testTag("macro_backoff_jitter_$pct")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Visual Schedule Timeline Preview
                item(key = "backoff_schedule_preview") {
                    Floating3DDepthCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("macro_retry_schedule_preview_card"),
                        accentColor = MaterialTheme.colorScheme.secondary,
                        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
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
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.macro_retry_config_schedule_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.macro_retry_config_total_budget,
                                        formatDurationCompact(totalWaitMs)
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }

                            schedule.forEachIndexed { index, delayMs ->
                                val fraction = (delayMs.toFloat() / maxBarMs.toFloat()).coerceIn(0.08f, 1f)
                                val rangeLabel = if (jitterPercent > 0) {
                                    val low = (delayMs * (1f - jitterPercent / 100f)).roundToLong()
                                        .coerceAtLeast(MacroRetryDefaults.MIN_BACKOFF_MS)
                                    val high = (delayMs * (1f + jitterPercent / 100f)).roundToLong()
                                        .coerceAtMost(draftPolicy.maxBackoffMs)
                                    "${delayMs}ms (${low}..${high})"
                                } else {
                                    "${delayMs}ms"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "#${index + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(26.dp)
                                    )
                                    LinearProgressIndicator(
                                        progress = { if (enabled) fraction else 0f },
                                        color = MaterialTheme.colorScheme.secondary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(8.dp)
                                    )
                                    Text(
                                        text = rangeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Save & Cancel Action Bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onBack,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("macro_retry_cancel_btn")
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    Button(
                        onClick = {
                            onSavePolicy(draftPolicy)
                            Toast.makeText(
                                context,
                                context.getString(
                                    R.string.macro_retry_config_saved_toast,
                                    draftPolicy.maxRetries,
                                    draftPolicy.strategy.label
                                ),
                                Toast.LENGTH_SHORT
                            ).show()
                            onBack()
                        },
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("macro_retry_save_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.macro_retry_config_save_btn))
                    }
                }
            }
        }
    }
}

@Composable
private fun MillisecondIntervalControl(
    label: String,
    valueMs: Long,
    minMs: Long,
    maxMs: Long,
    stepMs: Long,
    enabled: Boolean,
    onChange: (Long) -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                text = "${valueMs}ms",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = { onChange((valueMs - stepMs).coerceAtLeast(minMs)) },
                enabled = enabled && valueMs > minMs,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("${tagPrefix}_minus")
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label")
            }
            Slider(
                value = valueMs.coerceIn(minMs, maxMs).toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / stepMs).roundToLong() * stepMs).coerceIn(minMs, maxMs)
                    onChange(snapped)
                },
                valueRange = minMs.toFloat()..maxMs.coerceAtLeast(minMs + stepMs).toFloat(),
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .testTag("${tagPrefix}_slider")
            )
            IconButton(
                onClick = { onChange((valueMs + stepMs).coerceAtMost(maxMs)) },
                enabled = enabled && valueMs < maxMs,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("${tagPrefix}_plus")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase $label")
            }
        }
    }
}

private fun formatMultiplier(value: Float): String {
    val rounded = (value * 100f).roundToInt() / 100f
    return if (rounded % 1f == 0f) "${rounded.toInt()}" else rounded.toString()
}

private fun formatDurationCompact(ms: Long): String {
    return if (ms >= 1000L) {
        val sec = (ms / 100.0).roundToInt() / 10.0
        "${sec}s"
    } else {
        "${ms}ms"
    }
}
