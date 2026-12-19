package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import com.example.data.GestureMacroPlaybackState
import com.example.data.GestureMacroRunRecord
import com.example.data.GestureMacroStats
import com.example.data.GestureMacroStepType
import com.example.data.MacroBackoffStrategy
import com.example.data.MacroLatencyThresholdDefaults
import com.example.data.MacroRetryDefaults
import com.example.data.TunnelAutoTurboDefaults
import com.example.service.VoiceMacroUiState
import com.example.ui.theme.MonoFontFamily

@Composable
fun GestureMacroStudioCard(
    macros: List<GestureMacro>,
    playbackState: GestureMacroPlaybackState,
    runHistory: List<GestureMacroRunRecord> = emptyList(),
    voiceState: VoiceMacroUiState = VoiceMacroUiState(),
    transferFeedback: String? = null,
    readOnlyMode: Boolean,
    autoRetryOnSpike: Boolean = true,
    maxRetries: Int = MacroRetryDefaults.DEFAULT_MAX_RETRIES,
    backoffStrategy: MacroBackoffStrategy = MacroBackoffStrategy.EXPONENTIAL,
    initialBackoffMs: Long = MacroRetryDefaults.DEFAULT_INITIAL_BACKOFF_MS,
    wsPingThresholdMs: Long = TunnelAutoTurboDefaults.DEFAULT_WS_PING_THRESHOLD_MS,
    macroLatencyWarnMs: Long = MacroLatencyThresholdDefaults.DEFAULT_WARNING_MS,
    onOpenRecorder: () -> Unit,
    onPlayMacro: (GestureMacro) -> Unit,
    onStopPlayback: () -> Unit,
    onClearRunHistory: () -> Unit = {},
    onToggleVoiceListening: () -> Unit = {},
    onToggleVoiceContinuous: (Boolean) -> Unit = {},
    onToggleVoiceConfirmation: (Boolean) -> Unit = {},
    onClearVoiceCommands: () -> Unit = {},
    onUpdateRetrySettings: (Boolean, Int) -> Unit = { _, _ -> },
    onOpenRetryConfig: () -> Unit = {},
    onEditTimeline: (GestureMacro) -> Unit = {},
    onExportMacros: (List<GestureMacro>) -> Unit = {},
    onImportMacrosJson: () -> Unit = {},
    onDismissTransferFeedback: () -> Unit = {},
    onRunMacroWithAgent: (GestureMacro) -> Unit,
    onDeleteMacro: (GestureMacro) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }

    val libraryTags = remember(macros) { GestureMacroCodec.collectLibraryTags(macros) }
    val untaggedCount = remember(macros) { macros.count { it.tags.isEmpty() } }

    // Clear stale selected tag if deleted from all macros
    val activeTag = remember(selectedTag, libraryTags, untaggedCount) {
        when {
            selectedTag == null -> null
            selectedTag == "__UNTAGGED__" -> if (untaggedCount > 0) "__UNTAGGED__" else null
            libraryTags.any { it.first.equals(selectedTag, ignoreCase = true) } -> selectedTag
            else -> null
        }
    }

    val filteredMacros = remember(macros, searchQuery, activeTag) {
        macros.filter { GestureMacroCodec.matchesFilter(it, searchQuery, activeTag) }
    }
    val hasActiveFilter = searchQuery.isNotBlank() || activeTag != null

    val accent = if (playbackState.isPlaying) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 4)
            .testTag("gesture_macro_studio_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        borderColor = accent.copy(alpha = if (playbackState.isPlaying) 0.65f else 0.36f),
        accentColor = accent,
        tiltMultiplier = 0.9f,
        maxTiltDeg = 7.0f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.4f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gesture_macro_card_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.gesture_macro_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = accent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = when {
                            playbackState.isPlaying -> "PLAYING"
                            hasActiveFilter -> "${filteredMacros.size}/${macros.size}"
                            else -> "${macros.size} SAVED"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // Real-Time Visual Playback Monitor (step-by-step status + success rate telemetry)
            GestureMacroPlaybackMonitor(
                playbackState = playbackState,
                runHistory = runHistory,
                onStopPlayback = onStopPlayback,
                onClearHistory = onClearRunHistory
            )

            // Auto-Retry Failed Macros on Network / Tunnel Latency Spike
            val normalizedRetries = MacroRetryDefaults.normalizeRetries(maxRetries)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (autoRetryOnSpike) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                border = BorderStroke(
                    1.dp,
                    if (autoRetryOnSpike) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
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
                            tint = if (autoRetryOnSpike) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.macro_auto_retry_title),
                                style = MaterialTheme.typography.titleSmall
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
                            checked = autoRetryOnSpike,
                            onCheckedChange = { enabled ->
                                onUpdateRetrySettings(enabled, normalizedRetries)
                            },
                            modifier = Modifier.testTag("macro_studio_auto_retry_switch")
                        )
                    }

                    AnimatedVisibility(visible = autoRetryOnSpike) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                val quickRetryCounts = remember(normalizedRetries) {
                                    if (normalizedRetries > 3) listOf(1, 2, 3, normalizedRetries) else listOf(1, 2, 3)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    quickRetryCounts.forEach { count ->
                                        FilterChip(
                                            selected = normalizedRetries == count,
                                            onClick = { onUpdateRetrySettings(true, count) },
                                            label = {
                                                Text(
                                                    text = "${count}×",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = MonoFontFamily
                                                )
                                            },
                                            modifier = Modifier.testTag("macro_studio_retry_chip_$count")
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = onOpenRetryConfig,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("macro_studio_open_retry_config"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "${stringResource(R.string.macro_retry_config_open_btn)} • ${
                                        stringResource(
                                            R.string.macro_retry_config_policy_summary,
                                            normalizedRetries,
                                            backoffStrategy.shortBadge,
                                            initialBackoffMs
                                        )
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily
                                )
                            }
                        }
                    }
                }
            }

            // Hands-Free Voice Command Recognition Console
            VoiceMacroTriggerPanel(
                voiceState = voiceState,
                macros = macros,
                readOnlyMode = readOnlyMode,
                onToggleListening = onToggleVoiceListening,
                onToggleContinuousHandsFree = onToggleVoiceContinuous,
                onToggleVoiceConfirmation = onToggleVoiceConfirmation,
                onClearRecentCommands = onClearVoiceCommands
            )

            // Read-only notice
            if (readOnlyMode) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.gesture_macro_readonly_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            // Record New Macro Primary CTA
            Button(
                onClick = onOpenRecorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .press3D()
                    .testTag("open_gesture_recorder_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.FiberManualRecord,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.gesture_macro_record_new_btn))
            }

            // Library JSON Export / Import Toolbar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        val targets = if (hasActiveFilter && filteredMacros.isNotEmpty()) filteredMacros else macros
                        onExportMacros(targets)
                    },
                    enabled = macros.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("export_gesture_macros_json_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.gesture_export_library_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onImportMacrosJson,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("import_gesture_macros_json_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.gesture_import_library_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Export / Import Feedback Banner
            AnimatedVisibility(
                visible = !transferFeedback.isNullOrBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = transferFeedback.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissTransferFeedback,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("dismiss_macro_transfer_feedback")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.gesture_export_dismiss_feedback_desc),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Search Filtering & Custom Tag Category Filter Strip (shown when library has macros)
            if (macros.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { if (it.length <= 64) searchQuery = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.gesture_search_placeholder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("clear_gesture_macro_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.gesture_search_clear_desc)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("gesture_macro_search_input")
                    )

                    if (libraryTags.isNotEmpty() || activeTag != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = activeTag == null,
                                onClick = { selectedTag = null },
                                label = {
                                    Text(
                                        text = stringResource(R.string.gesture_filter_all, macros.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily
                                    )
                                },
                                modifier = Modifier.testTag("macro_tag_filter_all")
                            )

                            libraryTags.forEach { (tag, count) ->
                                val isSelected = activeTag.equals(tag, ignoreCase = true)
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        selectedTag = if (isSelected) null else tag
                                    },
                                    label = {
                                        Text(
                                            text = "#$tag ($count)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily
                                        )
                                    },
                                    modifier = Modifier.testTag("macro_tag_filter_${tag.lowercase()}")
                                )
                            }

                            if (untaggedCount > 0 && libraryTags.isNotEmpty()) {
                                val isUntaggedSelected = activeTag == "__UNTAGGED__"
                                FilterChip(
                                    selected = isUntaggedSelected,
                                    onClick = {
                                        selectedTag = if (isUntaggedSelected) null else "__UNTAGGED__"
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.gesture_filter_untagged, untaggedCount),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily
                                        )
                                    },
                                    modifier = Modifier.testTag("macro_tag_filter_untagged")
                                )
                            }
                        }
                    }
                }
            }

            // Saved Macros List, Empty Library State, or No-Matches Filter State
            when {
                macros.isEmpty() -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TouchApp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = stringResource(R.string.gesture_macro_empty_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.gesture_macro_empty_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                filteredMacros.isEmpty() -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FilterListOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = stringResource(R.string.gesture_filter_no_matches_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.gesture_filter_no_matches_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    searchQuery = ""
                                    selectedTag = null
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clear_macro_filters_button")
                            ) {
                                Text(stringResource(R.string.gesture_filter_clear_btn))
                            }
                        }
                    }
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        filteredMacros.forEach { macro ->
                            val macroStats = remember(runHistory, macro.id) {
                                GestureMacroCodec.computeStats(runHistory, macro.id)
                            }
                            SavedGestureMacroItemCard(
                                macro = macro,
                                stats = macroStats,
                                activeTagFilter = activeTag,
                                isPlayingThis = playbackState.isPlaying && playbackState.activeMacroId == macro.id,
                                anyPlaying = playbackState.isPlaying,
                                readOnlyMode = readOnlyMode,
                                onPlay = { onPlayMacro(macro) },
                                onEditTimeline = { onEditTimeline(macro) },
                                onShareJson = { onExportMacros(listOf(macro)) },
                                onTapTag = { tag ->
                                    selectedTag = if (activeTag.equals(tag, ignoreCase = true)) null else tag
                                },
                                onRunWithAgent = { onRunMacroWithAgent(macro) },
                                onDelete = { onDeleteMacro(macro) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedGestureMacroItemCard(
    macro: GestureMacro,
    stats: GestureMacroStats,
    activeTagFilter: String?,
    isPlayingThis: Boolean,
    anyPlaying: Boolean,
    readOnlyMode: Boolean,
    onPlay: () -> Unit,
    onEditTimeline: () -> Unit,
    onShareJson: () -> Unit,
    onTapTag: (String) -> Unit,
    onRunWithAgent: () -> Unit,
    onDelete: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val rateColor = when {
        stats.totalRuns == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
        stats.successRatePercent >= 85 -> secondaryColor
        stats.successRatePercent >= 50 -> tertiaryColor
        else -> errorColor
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .depthLayer3D(elevationLevel = 0.9f)
            .testTag("gesture_macro_item_${macro.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (isPlayingThis) secondaryColor.copy(alpha = 0.75f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Mini trajectory vector preview thumbnail
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 74.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                        val w = size.width
                        val h = size.height
                        macro.steps.forEachIndexed { idx, step ->
                            val sx = step.startXNorm * w
                            val sy = step.startYNorm * h
                            val ex = step.endXNorm * w
                            val ey = step.endYNorm * h
                            val color = when (step.type) {
                                GestureMacroStepType.TAP, GestureMacroStepType.DOUBLE_TAP -> secondaryColor
                                GestureMacroStepType.LONG_PRESS -> tertiaryColor
                                GestureMacroStepType.SWIPE -> primaryColor
                                GestureMacroStepType.MULTI_TOUCH -> tertiaryColor
                            }
                            if (step.type == GestureMacroStepType.MULTI_TOUCH) {
                                val palette = listOf(primaryColor, secondaryColor, tertiaryColor)
                                step.resolvedStrokes().forEachIndexed { sIdx, stroke ->
                                    val pts = stroke.points
                                    if (pts.isEmpty()) return@forEachIndexed
                                    val sColor = palette[(idx + sIdx) % palette.size]
                                    if (pts.size >= 2) {
                                        val path = Path().apply {
                                            moveTo(pts.first().x * w, pts.first().y * h)
                                            for (i in 1 until pts.size) {
                                                lineTo(pts[i].x * w, pts[i].y * h)
                                            }
                                        }
                                        drawPath(
                                            path = path,
                                            color = sColor,
                                            style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                    }
                                    drawCircle(
                                        color = sColor,
                                        radius = 3.2f,
                                        center = Offset(pts.first().x * w, pts.first().y * h)
                                    )
                                }
                            } else {
                                if (step.type == GestureMacroStepType.SWIPE) {
                                    val path = Path()
                                    if (step.pointsNorm.size >= 2) {
                                        path.moveTo(step.pointsNorm.first().x * w, step.pointsNorm.first().y * h)
                                        for (i in 1 until step.pointsNorm.size) {
                                            path.lineTo(step.pointsNorm[i].x * w, step.pointsNorm[i].y * h)
                                        }
                                    } else {
                                        path.moveTo(sx, sy)
                                        path.lineTo(ex, ey)
                                    }
                                    drawPath(
                                        path = path,
                                        color = color,
                                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                                drawCircle(color = color, radius = 3.6f, center = Offset(sx, sy))
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = macro.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (macro.syncedToCloud) secondaryColor.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (macro.syncedToCloud) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudDone,
                                        contentDescription = null,
                                        tint = secondaryColor,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        if (macro.syncedToCloud) R.string.gesture_macro_cloud_badge
                                        else R.string.gesture_macro_local_badge
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (macro.syncedToCloud) secondaryColor
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Text(
                        text = "${macro.compactSummary()} • ${macro.repeatCount}x @ ${if (macro.speedMultiplier % 1f == 0f) "${macro.speedMultiplier.toInt()}x" else "${macro.speedMultiplier}x"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = primaryColor
                    )

                    if (macro.tags.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            macro.tags.forEach { tag ->
                                val highlighted = activeTagFilter.equals(tag, ignoreCase = true)
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { onTapTag(tag) },
                                    shape = RoundedCornerShape(50),
                                    color = if (highlighted) primaryColor.copy(alpha = 0.24f)
                                    else tertiaryColor.copy(alpha = 0.14f),
                                    border = BorderStroke(
                                        1.dp,
                                        if (highlighted) primaryColor.copy(alpha = 0.7f)
                                        else tertiaryColor.copy(alpha = 0.35f)
                                    )
                                ) {
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = if (highlighted) primaryColor else tertiaryColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (macro.voiceTriggerPhrase.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = secondaryColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, secondaryColor.copy(alpha = 0.42f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = secondaryColor,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = stringResource(R.string.voice_macro_badge_say_prefix, macro.voiceTriggerPhrase),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = secondaryColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (macro.description.isNotBlank()) {
                        Text(
                            text = macro.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (macro.targetPackage.isNotBlank()) {
                        Text(
                            text = "App: ${macro.targetPackage}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Per-macro success rate pill + mini reliability bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = rateColor.copy(alpha = if (stats.totalRuns > 0) 0.14f else 0.08f),
                            border = BorderStroke(
                                1.dp,
                                rateColor.copy(alpha = if (stats.totalRuns > 0) 0.45f else 0.25f)
                            )
                        ) {
                            Text(
                                text = if (stats.totalRuns > 0) {
                                    "${stats.successRatePercent}% (${stats.successfulRuns}/${stats.totalRuns})"
                                } else {
                                    stringResource(R.string.gesture_monitor_macro_untested)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                color = rateColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (stats.totalRuns > 0) {
                            LinearProgressIndicator(
                                progress = { (stats.successRatePercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = rateColor,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }
            }

            // Primary Playback Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onPlay,
                    enabled = !anyPlaying && !readOnlyMode,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("play_gesture_macro_${macro.id}"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    if (isPlayingThis) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.gesture_macro_play_desc, macro.name),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.gesture_macro_play_label), maxLines = 1)
                }

                OutlinedButton(
                    onClick = onRunWithAgent,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("agent_run_gesture_macro_${macro.id}"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = stringResource(R.string.gesture_macro_agent_desc, macro.name),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.gesture_macro_agent_label), maxLines = 1)
                }
            }

            // Secondary Management Row: Timeline + Share JSON + Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onEditTimeline,
                    enabled = !isPlayingThis,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("edit_gesture_timeline_${macro.id}"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.gesture_macro_edit_timeline_desc, macro.name),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.gesture_macro_edit_timeline_label),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onShareJson,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("share_gesture_macro_${macro.id}"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.gesture_macro_share_json_desc, macro.name),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.gesture_macro_share_json_label),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onDelete,
                    enabled = !isPlayingThis,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("delete_gesture_macro_${macro.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.gesture_macro_delete_desc, macro.name),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
