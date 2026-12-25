package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.data.TelemetryLogSeverity
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.card3DDepth
import com.example.ui.components.depthLayer3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassChromeContainerColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TelemetryLogsScreen(
    logs: List<TelemetryEventLog>,
    selectedCategory: TelemetryLogCategory?,
    onSelectCategory: (TelemetryLogCategory?) -> Unit,
    onClearLogs: (TelemetryLogCategory?) -> Unit,
    onBack: () -> Unit,
    isExportingDiagnostics: Boolean = false,
    onExportDiagnosticArchive: (() -> Unit)? = null,
    initialWarningsOnly: Boolean = false,
    onWarningsOnlyChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var warningsOnly by rememberSaveable(initialWarningsOnly) { mutableStateOf(initialWarningsOnly) }
    fun updateWarningsOnly(next: Boolean) {
        warningsOnly = next
        onWarningsOnlyChange?.invoke(next)
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedLogId by rememberSaveable { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val wsCount = remember(logs) { logs.count { it.category == TelemetryLogCategory.WS_RECONNECT } }
    val alertCount = remember(logs) { logs.count { it.category == TelemetryLogCategory.WARNING_ALERT } }
    val retryCount = remember(logs) { logs.count { it.category == TelemetryLogCategory.MACRO_RETRY } }

    val filteredLogs = remember(logs, selectedCategory, warningsOnly, searchQuery) {
        val query = searchQuery.trim().lowercase(Locale.US)
        logs.filter { entry ->
            val matchesCategory = selectedCategory == null || entry.category == selectedCategory
            val matchesSeverity = !warningsOnly || entry.severity != TelemetryLogSeverity.INFO
            val matchesQuery = query.isEmpty() ||
                entry.title.lowercase(Locale.US).contains(query) ||
                entry.message.lowercase(Locale.US).contains(query) ||
                entry.source.lowercase(Locale.US).contains(query) ||
                entry.detail.lowercase(Locale.US).contains(query)
            matchesCategory && matchesSeverity && matchesQuery
        }
    }

    val clearTargetCount = if (selectedCategory == null) logs.size else {
        logs.count { it.category == selectedCategory }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.telemetry_logs_clear_confirm_title)) },
            text = {
                Text(
                    text = if (selectedCategory == null) {
                        stringResource(R.string.telemetry_logs_clear_confirm_all, clearTargetCount)
                    } else {
                        stringResource(R.string.telemetry_logs_clear_confirm_cat, clearTargetCount, selectedCategory.label)
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearLogs(selectedCategory)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.telemetry_logs_clear_confirm_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("telemetry_logs_screen")
        ) {
            // Top Dedicated Header Bar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .card3DDepth(
                        tiltMultiplier = 0.65f,
                        cornerRadius = 16.dp,
                        accentColor = MaterialTheme.colorScheme.primary
                    ),
                shape = MaterialTheme.shapes.large,
                color = glassChromeContainerColor(base = MaterialTheme.colorScheme.surfaceContainerHigh),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary, isHighlighted = true)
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
                            .testTag("telemetry_logs_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.telemetry_logs_back_desc),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.telemetry_logs_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = "${filteredLogs.size}/${logs.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.telemetry_logs_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (onExportDiagnosticArchive != null) {
                        IconButton(
                            onClick = onExportDiagnosticArchive,
                            enabled = !isExportingDiagnostics,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("telemetry_export_diagnostics_btn")
                        ) {
                            if (isExportingDiagnostics) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.diag_export_action_desc),
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                    }

                    if (filteredLogs.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                val text = formatLogsForClipboard(filteredLogs)
                                copyToClipboard(context, "Telemetry Logs", text)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.telemetry_logs_copied_toast, filteredLogs.size),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("telemetry_logs_copy_all_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = stringResource(R.string.telemetry_logs_copy_all_desc),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (clearTargetCount > 0) {
                        IconButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("telemetry_logs_clear_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = stringResource(R.string.telemetry_logs_clear_desc),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // 4-Tile Interactive KPI Summary Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryKpiTile(
                    label = stringResource(R.string.telemetry_logs_kpi_total),
                    count = logs.size,
                    accent = MaterialTheme.colorScheme.primary,
                    selected = selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("telemetry_kpi_total")
                )
                TelemetryKpiTile(
                    label = stringResource(R.string.telemetry_logs_kpi_ws),
                    count = wsCount,
                    accent = MaterialTheme.colorScheme.secondary,
                    selected = selectedCategory == TelemetryLogCategory.WS_RECONNECT,
                    onClick = {
                        onSelectCategory(
                            if (selectedCategory == TelemetryLogCategory.WS_RECONNECT) null
                            else TelemetryLogCategory.WS_RECONNECT
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("telemetry_kpi_ws")
                )
                TelemetryKpiTile(
                    label = stringResource(R.string.telemetry_logs_kpi_alerts),
                    count = alertCount,
                    accent = MaterialTheme.colorScheme.tertiary,
                    selected = selectedCategory == TelemetryLogCategory.WARNING_ALERT,
                    onClick = {
                        onSelectCategory(
                            if (selectedCategory == TelemetryLogCategory.WARNING_ALERT) null
                            else TelemetryLogCategory.WARNING_ALERT
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("telemetry_kpi_alerts")
                )
                TelemetryKpiTile(
                    label = stringResource(R.string.telemetry_logs_kpi_retries),
                    count = retryCount,
                    accent = MaterialTheme.colorScheme.error,
                    selected = selectedCategory == TelemetryLogCategory.MACRO_RETRY,
                    onClick = {
                        onSelectCategory(
                            if (selectedCategory == TelemetryLogCategory.MACRO_RETRY) null
                            else TelemetryLogCategory.MACRO_RETRY
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("telemetry_kpi_retries")
                )
            }

            // Category & Severity Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    label = { Text("${stringResource(R.string.telemetry_logs_filter_all)} (${logs.size})") },
                    modifier = Modifier.testTag("telemetry_filter_all")
                )
                FilterChip(
                    selected = selectedCategory == TelemetryLogCategory.WS_RECONNECT,
                    onClick = { onSelectCategory(TelemetryLogCategory.WS_RECONNECT) },
                    label = { Text("${stringResource(R.string.telemetry_logs_filter_ws)} ($wsCount)") },
                    modifier = Modifier.testTag("telemetry_filter_ws")
                )
                FilterChip(
                    selected = selectedCategory == TelemetryLogCategory.WARNING_ALERT,
                    onClick = { onSelectCategory(TelemetryLogCategory.WARNING_ALERT) },
                    label = { Text("${stringResource(R.string.telemetry_logs_filter_alerts)} ($alertCount)") },
                    modifier = Modifier.testTag("telemetry_filter_alerts")
                )
                FilterChip(
                    selected = selectedCategory == TelemetryLogCategory.MACRO_RETRY,
                    onClick = { onSelectCategory(TelemetryLogCategory.MACRO_RETRY) },
                    label = { Text("${stringResource(R.string.telemetry_logs_filter_retries)} ($retryCount)") },
                    modifier = Modifier.testTag("telemetry_filter_retries")
                )
                FilterChip(
                    selected = warningsOnly,
                    onClick = { updateWarningsOnly(!warningsOnly) },
                    label = { Text(stringResource(R.string.telemetry_logs_filter_warnings_only)) },
                    modifier = Modifier.testTag("telemetry_filter_warnings_only")
                )
            }

            // Search Field
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.telemetry_logs_search_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(android.R.string.cancel)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("telemetry_logs_search_input")
            )

            // Log Entries List or Empty State
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("telemetry_logs_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (filteredLogs.isEmpty()) {
                    item(key = "telemetry_empty") {
                        val hasFilters = selectedCategory != null || warningsOnly || searchQuery.isNotBlank()
                        Floating3DDepthCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("telemetry_logs_empty_state"),
                            accentColor = MaterialTheme.colorScheme.primary
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (hasFilters) R.string.telemetry_logs_no_match_title
                                        else R.string.telemetry_logs_empty_title
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = stringResource(
                                        if (hasFilters) R.string.telemetry_logs_no_match_body
                                        else R.string.telemetry_logs_empty_body
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (hasFilters) {
                                    OutlinedButton(
                                        onClick = {
                                            onSelectCategory(null)
                                            updateWarningsOnly(false)
                                            searchQuery = ""
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("telemetry_logs_reset_filters_btn")
                                    ) {
                                        Text(stringResource(R.string.telemetry_logs_reset_filters))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(items = filteredLogs, key = { it.id }) { entry ->
                        val isExpanded = expandedLogId == entry.id
                        TelemetryEventLogCard(
                            entry = entry,
                            expanded = isExpanded,
                            onToggleExpand = {
                                expandedLogId = if (isExpanded) null else entry.id
                            },
                            onCopySingle = {
                                copyToClipboard(context, entry.title, formatSingleLog(entry))
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.telemetry_logs_copied_toast, 1),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryKpiTile(
    label: String,
    count: Int,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 58.dp)
            .clip(MaterialTheme.shapes.medium)
            .press3D(pressScale = 0.96f)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent.copy(alpha = 0.72f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = if (count > 0 || selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TelemetryEventLogCard(
    entry: TelemetryEventLog,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onCopySingle: () -> Unit
) {
    val categoryAccent = when (entry.category) {
        TelemetryLogCategory.WS_RECONNECT -> MaterialTheme.colorScheme.secondary
        TelemetryLogCategory.WARNING_ALERT -> MaterialTheme.colorScheme.tertiary
        TelemetryLogCategory.MACRO_RETRY -> MaterialTheme.colorScheme.primary
    }
    val severityAccent = when (entry.severity) {
        TelemetryLogSeverity.ERROR -> MaterialTheme.colorScheme.error
        TelemetryLogSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
        TelemetryLogSeverity.INFO -> MaterialTheme.colorScheme.secondary
    }
    val icon: ImageVector = when (entry.category) {
        TelemetryLogCategory.WS_RECONNECT ->
            if (entry.severity == TelemetryLogSeverity.INFO) Icons.Rounded.CheckCircle
            else Icons.Rounded.SyncProblem
        TelemetryLogCategory.WARNING_ALERT ->
            if (entry.severity == TelemetryLogSeverity.ERROR) Icons.Rounded.ErrorOutline
            else Icons.Rounded.NotificationsActive
        TelemetryLogCategory.MACRO_RETRY ->
            if (entry.severity == TelemetryLogSeverity.ERROR) Icons.Rounded.WarningAmber
            else Icons.Rounded.RestartAlt
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onToggleExpand)
            .testTag("telemetry_log_item_${entry.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (entry.severity == TelemetryLogSeverity.ERROR) 1.3.dp else 1.dp,
            color = severityAccent.copy(alpha = if (entry.severity == TelemetryLogSeverity.INFO) 0.34f else 0.56f)
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = severityAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, severityAccent.copy(alpha = 0.4f))
                ) {
                    Box(
                        modifier = Modifier.size(36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = severityAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = categoryAccent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, categoryAccent.copy(alpha = 0.42f))
                        ) {
                            Text(
                                text = entry.category.shortBadge,
                                fontSize = 9.sp,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = categoryAccent,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = severityAccent.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = entry.severity.label.uppercase(Locale.US),
                                fontSize = 9.sp,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = severityAccent,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = formatEventTimestamp(entry.timestampMs),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expanded) 3 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) 10 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "SOURCE: ${entry.source}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = categoryAccent
                        )
                        if (entry.detail.isNotBlank()) {
                            Text(
                                text = entry.detail,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = onCopySingle,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.telemetry_logs_copy_single))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatEventTimestamp(timestampMs: Long): String {
    val fmt = SimpleDateFormat("HH:mm:ss.SSS • MMM dd", Locale.US)
    return fmt.format(Date(timestampMs))
}

private fun formatSingleLog(entry: TelemetryEventLog): String = buildString {
    append('[')
    append(formatEventTimestamp(entry.timestampMs))
    append("] [")
    append(entry.category.label)
    append(" / ")
    append(entry.severity.label)
    append("] ")
    append(entry.title)
    append('\n')
    append(entry.message)
    append("\nSource: ")
    append(entry.source)
    if (entry.detail.isNotBlank()) {
        append('\n')
        append(entry.detail)
    }
}

private fun formatLogsForClipboard(logs: List<TelemetryEventLog>): String =
    logs.joinToString("\n\n---\n\n") { formatSingleLog(it) }

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
