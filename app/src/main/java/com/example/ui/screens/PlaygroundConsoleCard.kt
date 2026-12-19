package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.mcp.McpSchemaParser
import com.example.ui.PlaygroundLogEntry
import com.example.ui.PlaygroundLogLevel
import com.example.ui.components.card3DDepth
import com.example.ui.components.entrance3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassPanelOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private enum class ConsoleSearchScope(val label: String) {
    ALL("All Fields"),
    ARGS("Args Payload"),
    OUTPUT("Output"),
    TRACES("Error Traces")
}

private enum class ConsoleStatusFilter(val label: String) {
    ALL("All"),
    PASS("Pass"),
    ERROR("Errors"),
    BLOCKED("Blocked"),
    SLOW("Slow >200ms"),
    PII("PII"),
    SCREENSHOT("Screenshots")
}

private enum class ConsoleSortOrder(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    SLOWEST("Slowest")
}

@Composable
fun LiveOutputConsoleCard(
    logs: List<PlaygroundLogEntry>,
    isRunning: Boolean,
    autoScrollEnabled: Boolean,
    onToggleAutoScroll: () -> Unit,
    onRerunEntry: (String, String) -> Unit,
    onClearLogs: () -> Unit,
    onClearLogsByIds: (Set<String>, String?) -> Unit,
    onTrimOlderLogs: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val logListState = rememberLazyListState()
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var useRegex by rememberSaveable { mutableStateOf(false) }
    var searchScopeOrdinal by rememberSaveable { mutableIntStateOf(ConsoleSearchScope.ALL.ordinal) }
    var statusFilterOrdinal by rememberSaveable { mutableIntStateOf(ConsoleStatusFilter.ALL.ordinal) }
    var sortOrderOrdinal by rememberSaveable { mutableIntStateOf(ConsoleSortOrder.NEWEST.ordinal) }
    var selectedToolFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedErrorCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var expandAllOverride by remember { mutableStateOf<Boolean?>(null) }
    var expandAllVersion by remember { mutableIntStateOf(0) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var pendingExportCount by remember { mutableIntStateOf(0) }
    var isBatchSelectMode by rememberSaveable { mutableStateOf(false) }
    var selectedLogIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val jsonContent = pendingExportJson
        val count = pendingExportCount
        pendingExportJson = null
        if (uri == null || jsonContent == null) return@rememberLauncherForActivityResult

        coroutineScope.launch {
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(jsonContent.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("Unable to open output stream for selected file.")
                }
            }
            if (writeResult.isSuccess) {
                Toast.makeText(
                    context,
                    "Exported $count log ${if (count == 1) "entry" else "entries"} as JSON",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    context,
                    "Export failed: ${writeResult.exceptionOrNull()?.localizedMessage ?: "Unknown error"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val searchScope = ConsoleSearchScope.entries[searchScopeOrdinal.coerceIn(0, ConsoleSearchScope.entries.lastIndex)]
    val statusFilter = ConsoleStatusFilter.entries[statusFilterOrdinal.coerceIn(0, ConsoleStatusFilter.entries.lastIndex)]
    val sortOrder = ConsoleSortOrder.entries[sortOrderOrdinal.coerceIn(0, ConsoleSortOrder.entries.lastIndex)]

    val compiledRegexResult = remember(searchQuery, useRegex) {
        val q = searchQuery.trim()
        if (useRegex && q.isNotEmpty()) {
            runCatching { Regex(q, RegexOption.IGNORE_CASE) }
        } else {
            Result.success(null)
        }
    }
    val regexError = compiledRegexResult.exceptionOrNull()?.localizedMessage
    val compiledRegex = compiledRegexResult.getOrNull()

    val hasActiveFilters = searchQuery.isNotBlank() ||
        statusFilter != ConsoleStatusFilter.ALL ||
        selectedToolFilter != null ||
        selectedErrorCategory != null

    val filteredLogs = remember(
        logs,
        searchQuery,
        useRegex,
        compiledRegex,
        searchScope,
        statusFilter,
        sortOrder,
        selectedToolFilter,
        selectedErrorCategory
    ) {
        val trimmedQuery = searchQuery.trim()
        val matched = logs.filter { entry ->
            val matchesStatus = when (statusFilter) {
                ConsoleStatusFilter.ALL -> true
                ConsoleStatusFilter.PASS -> entry.level == PlaygroundLogLevel.SUCCESS
                ConsoleStatusFilter.ERROR -> entry.level == PlaygroundLogLevel.ERROR
                ConsoleStatusFilter.BLOCKED -> entry.level == PlaygroundLogLevel.BLOCKED
                ConsoleStatusFilter.SLOW -> entry.durationMs >= 200L
                ConsoleStatusFilter.PII -> entry.piiRedactions > 0
                ConsoleStatusFilter.SCREENSHOT -> entry.imageBase64 != null
            }
            if (!matchesStatus) return@filter false

            if (selectedToolFilter != null && entry.toolName != selectedToolFilter) {
                return@filter false
            }

            if (selectedErrorCategory != null && entry.errorCategory != selectedErrorCategory) {
                return@filter false
            }

            if (trimmedQuery.isEmpty()) return@filter true

            val haystack = when (searchScope) {
                ConsoleSearchScope.ALL -> listOfNotNull(
                    entry.toolName,
                    entry.requestArgsJson,
                    entry.outputText,
                    entry.errorCategory,
                    entry.errorTrace
                ).joinToString("\n")
                ConsoleSearchScope.ARGS -> "${entry.toolName}\n${entry.requestArgsJson}"
                ConsoleSearchScope.OUTPUT -> entry.outputText
                ConsoleSearchScope.TRACES -> listOfNotNull(
                    entry.errorCategory,
                    entry.errorTrace,
                    if (entry.level == PlaygroundLogLevel.ERROR || entry.level == PlaygroundLogLevel.BLOCKED) entry.outputText else null
                ).joinToString("\n")
            }

            if (useRegex) {
                compiledRegex?.containsMatchIn(haystack) ?: false
            } else {
                haystack.contains(trimmedQuery, ignoreCase = true)
            }
        }

        when (sortOrder) {
            ConsoleSortOrder.NEWEST -> matched
            ConsoleSortOrder.OLDEST -> matched.reversed()
            ConsoleSortOrder.SLOWEST -> matched.sortedByDescending { it.durationMs }
        }
    }

    val statusCounts = remember(logs) {
        mapOf(
            ConsoleStatusFilter.ALL to logs.size,
            ConsoleStatusFilter.PASS to logs.count { it.level == PlaygroundLogLevel.SUCCESS },
            ConsoleStatusFilter.ERROR to logs.count { it.level == PlaygroundLogLevel.ERROR },
            ConsoleStatusFilter.BLOCKED to logs.count { it.level == PlaygroundLogLevel.BLOCKED },
            ConsoleStatusFilter.SLOW to logs.count { it.durationMs >= 200L },
            ConsoleStatusFilter.PII to logs.count { it.piiRedactions > 0 },
            ConsoleStatusFilter.SCREENSHOT to logs.count { it.imageBase64 != null }
        )
    }

    // Prune stale selection IDs whenever logs are cleared or rotated
    LaunchedEffect(logs) {
        if (selectedLogIds.isNotEmpty()) {
            val existingIds = logs.mapTo(HashSet(logs.size)) { it.id }
            val validSelection = selectedLogIds.filterTo(HashSet()) { it in existingIds }
            if (validSelection.size != selectedLogIds.size) {
                selectedLogIds = validSelection
            }
        }
    }

    // Live Auto-Scroll effect tracking newest incoming/updated entry
    val newestEntry = logs.firstOrNull()
    val autoScrollKey = remember(
        newestEntry?.id,
        newestEntry?.inFlight,
        newestEntry?.outputText?.length,
        filteredLogs.size,
        sortOrder
    ) {
        "${newestEntry?.id}:${newestEntry?.inFlight}:${newestEntry?.outputText?.length}:${filteredLogs.size}:${sortOrder.name}"
    }

    LaunchedEffect(autoScrollKey, autoScrollEnabled) {
        if (!autoScrollEnabled || filteredLogs.isEmpty()) return@LaunchedEffect
        val targetIndex = when (sortOrder) {
            ConsoleSortOrder.NEWEST -> 0
            ConsoleSortOrder.OLDEST -> filteredLogs.lastIndex
            ConsoleSortOrder.SLOWEST -> {
                val idx = newestEntry?.id?.let { id -> filteredLogs.indexOfFirst { it.id == id } } ?: 0
                if (idx >= 0) idx else 0
            }
        }
        runCatching { logListState.animateScrollToItem(targetIndex) }
    }

    val isScrolledAwayFromLatest by remember(sortOrder, filteredLogs.size) {
        derivedStateOf {
            if (filteredLogs.size <= 1) return@derivedStateOf false
            when (sortOrder) {
                ConsoleSortOrder.OLDEST -> {
                    val lastVisible = logListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    lastVisible < filteredLogs.lastIndex
                }
                ConsoleSortOrder.NEWEST, ConsoleSortOrder.SLOWEST -> {
                    logListState.firstVisibleItemIndex > 0 || logListState.firstVisibleItemScrollOffset > 48
                }
            }
        }
    }

    val passedCount = statusCounts[ConsoleStatusFilter.PASS] ?: 0
    val errorAndBlockedCount = (statusCounts[ConsoleStatusFilter.ERROR] ?: 0) +
        (statusCounts[ConsoleStatusFilter.BLOCKED] ?: 0)
    val trimOlderCount = (logs.size - 10).coerceAtLeast(0)
    val filteredIds = remember(filteredLogs) { filteredLogs.mapTo(HashSet(filteredLogs.size)) { it.id } }
    val allFilteredSelected = filteredIds.isNotEmpty() && filteredIds.all { it in selectedLogIds }

    val pulseTransition = rememberInfiniteTransition(label = "console_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "console_dot"
    )

    fun clearAllFilters() {
        searchQuery = ""
        useRegex = false
        searchScopeOrdinal = ConsoleSearchScope.ALL.ordinal
        statusFilterOrdinal = ConsoleStatusFilter.ALL.ordinal
        selectedToolFilter = null
        selectedErrorCategory = null
    }

    fun triggerJsonExport() {
        if (filteredLogs.isEmpty()) {
            Toast.makeText(context, "No filtered log entries to export.", Toast.LENGTH_SHORT).show()
            return
        }
        val payload = buildFilteredExportJson(
            allLogs = logs,
            filteredLogs = filteredLogs,
            searchQuery = searchQuery.trim(),
            useRegex = useRegex,
            searchScope = searchScope,
            statusFilter = statusFilter,
            sortOrder = sortOrder,
            selectedToolFilter = selectedToolFilter,
            selectedErrorCategory = selectedErrorCategory
        )
        pendingExportJson = payload
        pendingExportCount = filteredLogs.size
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        exportJsonLauncher.launch("remote-mcp-playground-logs-$stamp.json")
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 2)
            .card3DDepth(
                tiltMultiplier = 0.75f,
                cornerRadius = 20.dp,
                accentColor = MaterialTheme.colorScheme.secondary
            )
            .glassPanelOverlay(cornerRadius = 20.dp, accentColor = MaterialTheme.colorScheme.secondary),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(
            accent = MaterialTheme.colorScheme.secondary,
            base = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Live Session Analytics Panel (KPIs, Sparkline, Tool & Error Hotspots)
            PlaygroundAnalyticsPanel(
                logs = logs,
                selectedToolFilter = selectedToolFilter,
                selectedErrorCategory = selectedErrorCategory,
                onSelectToolFilter = { selectedToolFilter = it },
                onSelectErrorCategory = { category ->
                    selectedErrorCategory = category
                    if (category != null) {
                        statusFilterOrdinal = ConsoleStatusFilter.ALL.ordinal
                    }
                }
            )

            // 2. Console Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(
                                if (isRunning) MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha)
                                else MaterialTheme.colorScheme.secondary
                            )
                    )
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isRunning) "LIVE OUTPUT • RUNNING" else "LIVE OUTPUT CONSOLE",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val next = !(expandAllOverride ?: false)
                            expandAllOverride = next
                            expandAllVersion++
                        },
                        modifier = Modifier.testTag("playground_toggle_expand_all")
                    ) {
                        Icon(
                            imageVector = if (expandAllOverride == true) Icons.Rounded.UnfoldLess else Icons.Rounded.UnfoldMore,
                            contentDescription = if (expandAllOverride == true) "Collapse all logs" else "Expand all logs",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = ::triggerJsonExport,
                        enabled = filteredLogs.isNotEmpty(),
                        modifier = Modifier.testTag("playground_export_json_icon_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "Export filtered logs as JSON file",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val transcript = buildConsoleTranscript(filteredLogs)
                            copyToClipboardLocal(context, "Filtered Console Log (${filteredLogs.size})", transcript)
                        },
                        modifier = Modifier.testTag("playground_copy_all_logs")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy filtered console logs",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            isBatchSelectMode = false
                            selectedLogIds = emptySet()
                            clearAllFilters()
                            onClearLogs()
                        },
                        modifier = Modifier.testTag("playground_clear_logs")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear all console logs",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 2b. Live Monitoring Bar: Auto-Scroll Toggle + Batch Clear Menu
            ConsoleMonitoringToolbar(
                autoScrollEnabled = autoScrollEnabled,
                isBatchSelectMode = isBatchSelectMode,
                totalCount = logs.size,
                filteredCount = filteredLogs.size,
                passedCount = passedCount,
                errorAndBlockedCount = errorAndBlockedCount,
                trimOlderCount = trimOlderCount,
                onToggleAutoScroll = {
                    val nextEnabled = !autoScrollEnabled
                    onToggleAutoScroll()
                    if (nextEnabled && filteredLogs.isNotEmpty()) {
                        coroutineScope.launch {
                            val idx = if (sortOrder == ConsoleSortOrder.OLDEST) filteredLogs.lastIndex else 0
                            logListState.animateScrollToItem(idx)
                        }
                    }
                },
                onClearFilteredBatch = {
                    val ids = filteredLogs.mapTo(HashSet()) { it.id }
                    if (ids.isNotEmpty()) {
                        selectedLogIds = selectedLogIds - ids
                        onClearLogsByIds(ids, "Cleared ${ids.size} filtered log entries.")
                        Toast.makeText(
                            context,
                            "Cleared ${ids.size} filtered ${if (ids.size == 1) "entry" else "entries"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onClearPassedBatch = {
                    val ids = logs.filter { it.level == PlaygroundLogLevel.SUCCESS }.mapTo(HashSet()) { it.id }
                    if (ids.isNotEmpty()) {
                        selectedLogIds = selectedLogIds - ids
                        onClearLogsByIds(ids, "Cleared ${ids.size} passed log entries.")
                        Toast.makeText(
                            context,
                            "Cleared ${ids.size} passed ${if (ids.size == 1) "entry" else "entries"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onClearErrorsBatch = {
                    val ids = logs.filter {
                        it.level == PlaygroundLogLevel.ERROR || it.level == PlaygroundLogLevel.BLOCKED
                    }.mapTo(HashSet()) { it.id }
                    if (ids.isNotEmpty()) {
                        selectedLogIds = selectedLogIds - ids
                        onClearLogsByIds(ids, "Cleared ${ids.size} error & blocked log entries.")
                        Toast.makeText(
                            context,
                            "Cleared ${ids.size} error/blocked ${if (ids.size == 1) "entry" else "entries"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onTrimOlderBatch = {
                    if (trimOlderCount > 0) {
                        onTrimOlderLogs(10)
                        Toast.makeText(
                            context,
                            "Trimmed $trimOlderCount older ${if (trimOlderCount == 1) "entry" else "entries"} (kept latest 10)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onToggleBatchSelectMode = {
                    isBatchSelectMode = !isBatchSelectMode
                    if (!isBatchSelectMode) selectedLogIds = emptySet()
                },
                onClearAllLogs = {
                    isBatchSelectMode = false
                    selectedLogIds = emptySet()
                    clearAllFilters()
                    onClearLogs()
                    Toast.makeText(context, "Cleared all console logs", Toast.LENGTH_SHORT).show()
                }
            )

            // 3. Payload & Error Trace Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("console_search_input"),
                singleLine = true,
                isError = regexError != null,
                placeholder = {
                    Text(
                        text = if (useRegex) "Regex search payloads & traces (e.g. battery|error)"
                        else "Search payloads, JSON args, outputs, error traces...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = "Search console logs")
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { useRegex = !useRegex },
                            modifier = Modifier.testTag("console_regex_toggle")
                        ) {
                            Text(
                                text = ".*",
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = if (useRegex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    }
                },
                supportingText = if (regexError != null) {
                    { Text("Invalid regex: $regexError", color = MaterialTheme.colorScheme.error) }
                } else null
            )

            // 4. Search Scope + Sort Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConsoleSearchScope.entries.forEach { scope ->
                    FilterChip(
                        selected = searchScope == scope,
                        onClick = { searchScopeOrdinal = scope.ordinal },
                        label = { Text(scope.label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("console_scope_${scope.name.lowercase()}")
                    )
                }

                FilterChip(
                    selected = sortOrder != ConsoleSortOrder.NEWEST,
                    onClick = {
                        val nextOrd = (sortOrderOrdinal + 1) % ConsoleSortOrder.entries.size
                        sortOrderOrdinal = nextOrd
                    },
                    leadingIcon = {
                        Icon(Icons.Rounded.Sort, contentDescription = null, modifier = Modifier.size(15.dp))
                    },
                    label = { Text("Sort: ${sortOrder.label}", fontSize = 11.sp) },
                    modifier = Modifier.testTag("console_sort_toggle")
                )
            }

            // 5. Status & Attribute Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConsoleStatusFilter.entries.forEach { filter ->
                    val count = statusCounts[filter] ?: 0
                    FilterChip(
                        selected = statusFilter == filter,
                        onClick = { statusFilterOrdinal = filter.ordinal },
                        label = { Text("${filter.label} ($count)", fontSize = 11.sp) },
                        modifier = Modifier.testTag("console_filter_${filter.name.lowercase()}")
                    )
                }
            }

            // 6. Active Filter Summary, Export JSON & Match Count Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append("Showing ${filteredLogs.size} of ${logs.size}")
                        selectedToolFilter?.let { append(" • tool:$it") }
                        selectedErrorCategory?.let { append(" • err:$it") }
                    },
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = ::triggerJsonExport,
                        enabled = filteredLogs.isNotEmpty(),
                        modifier = Modifier.testTag("playground_export_json_button")
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export JSON")
                    }
                    if (hasActiveFilters) {
                        TextButton(
                            onClick = ::clearAllFilters,
                            modifier = Modifier.testTag("console_reset_filters")
                        ) {
                            Icon(Icons.Rounded.FilterAltOff, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reset")
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 6b. Multi-Select Batch Action Bar
            BatchSelectionActionBar(
                visible = isBatchSelectMode,
                selectedCount = selectedLogIds.size,
                filteredCount = filteredLogs.size,
                allFilteredSelected = allFilteredSelected,
                onToggleSelectAllFiltered = {
                    selectedLogIds = if (allFilteredSelected) {
                        selectedLogIds - filteredIds
                    } else {
                        selectedLogIds + filteredIds
                    }
                },
                onClearSelected = {
                    val toClear = selectedLogIds.toSet()
                    if (toClear.isNotEmpty()) {
                        onClearLogsByIds(toClear, "Batch-cleared ${toClear.size} selected log entries.")
                        selectedLogIds = emptySet()
                        isBatchSelectMode = false
                        Toast.makeText(
                            context,
                            "Cleared ${toClear.size} selected ${if (toClear.size == 1) "entry" else "entries"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onExitSelectMode = {
                    isBatchSelectMode = false
                    selectedLogIds = emptySet()
                }
            )

            // 7. Scrollable Live Log Stream Viewport with Auto-Scroll & Jump-to-Latest
            if (filteredLogs.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No log entries match your current search & filter criteria.",
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (hasActiveFilters) {
                            TextButton(onClick = ::clearAllFilters) {
                                Text("Clear active filters")
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 480.dp)
                ) {
                    LazyColumn(
                        state = logListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playground_log_stream_list"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = if (isScrolledAwayFromLatest) 52.dp else 4.dp)
                    ) {
                        itemsIndexed(
                            items = filteredLogs,
                            key = { _, item -> item.id }
                        ) { idx, entry ->
                            val isLatestIndex = if (sortOrder == ConsoleSortOrder.OLDEST) {
                                idx == filteredLogs.lastIndex
                            } else {
                                idx == 0
                            }
                            val defaultExpanded = expandAllOverride
                                ?: (isLatestIndex || entry.inFlight || searchQuery.isNotBlank())
                            val isSelected = entry.id in selectedLogIds

                            ConsoleLogEntryCard(
                                entry = entry,
                                initiallyExpanded = defaultExpanded,
                                expandResetVersion = expandAllVersion,
                                highlightQuery = searchQuery.trim(),
                                highlightRegex = if (useRegex) compiledRegex else null,
                                isBatchSelectMode = isBatchSelectMode,
                                isBatchSelected = isSelected,
                                onToggleBatchSelect = {
                                    selectedLogIds = if (isSelected) {
                                        selectedLogIds - entry.id
                                    } else {
                                        selectedLogIds + entry.id
                                    }
                                },
                                onRerun = { onRerunEntry(entry.toolName, entry.requestArgsJson) },
                                onCopyPayload = {
                                    copyToClipboardLocal(
                                        context,
                                        "${entry.toolName} args",
                                        McpSchemaParser.prettyJson(entry.requestArgsJson)
                                    )
                                },
                                onCopyOutput = {
                                    copyToClipboardLocal(context, "${entry.toolName} output", entry.outputText)
                                },
                                onCopyTrace = {
                                    copyToClipboardLocal(
                                        context,
                                        "${entry.toolName} trace",
                                        entry.errorTrace ?: entry.outputText
                                    )
                                }
                            )
                        }
                    }

                    JumpToLatestPill(
                        visible = isScrolledAwayFromLatest,
                        scrollToTop = sortOrder != ConsoleSortOrder.OLDEST,
                        onClick = {
                            coroutineScope.launch {
                                val target = if (sortOrder == ConsoleSortOrder.OLDEST) filteredLogs.lastIndex else 0
                                logListState.animateScrollToItem(target)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 6.dp, bottom = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsoleLogEntryCard(
    entry: PlaygroundLogEntry,
    initiallyExpanded: Boolean,
    expandResetVersion: Int,
    highlightQuery: String,
    highlightRegex: Regex?,
    isBatchSelectMode: Boolean,
    isBatchSelected: Boolean,
    onToggleBatchSelect: () -> Unit,
    onRerun: () -> Unit,
    onCopyPayload: () -> Unit,
    onCopyOutput: () -> Unit,
    onCopyTrace: () -> Unit
) {
    var expanded by remember(entry.id, expandResetVersion) { mutableStateOf(initiallyExpanded) }
    var showErrorTrace by remember(entry.id) { mutableStateOf(entry.level == PlaygroundLogLevel.ERROR) }

    val timeStr = remember(entry.timestampMs) {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(entry.timestampMs))
    }

    val accentColor = when (entry.level) {
        PlaygroundLogLevel.SUCCESS -> MaterialTheme.colorScheme.secondary
        PlaygroundLogLevel.ERROR -> MaterialTheme.colorScheme.error
        PlaygroundLogLevel.BLOCKED -> MaterialTheme.colorScheme.tertiary
        PlaygroundLogLevel.INFO -> MaterialTheme.colorScheme.primary
    }

    val highlightBg = MaterialTheme.colorScheme.tertiaryContainer
    val highlightFg = MaterialTheme.colorScheme.onTertiaryContainer

    val statusBadge = when {
        entry.inFlight -> "RUNNING"
        entry.level == PlaygroundLogLevel.SUCCESS -> "OK"
        entry.level == PlaygroundLogLevel.BLOCKED -> "BLOCKED"
        entry.level == PlaygroundLogLevel.ERROR -> "ERROR"
        else -> "INFO"
    }

    val screenshotBitmap = remember(entry.imageBase64) {
        entry.imageBase64?.let { b64 ->
            runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (isBatchSelectMode && isBatchSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isBatchSelectMode && isBatchSelected) 1.5.dp else 1.dp,
            color = if (isBatchSelectMode && isBatchSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                accentColor.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (isBatchSelectMode) {
                            onToggleBatchSelect()
                        } else {
                            expanded = !expanded
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isBatchSelectMode) {
                    Checkbox(
                        checked = isBatchSelected,
                        onCheckedChange = { onToggleBatchSelect() },
                        modifier = Modifier.testTag("batch_checkbox_${entry.id}")
                    )
                }

                if (entry.inFlight) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = accentColor
                    )
                } else {
                    Icon(
                        imageVector = when (entry.level) {
                            PlaygroundLogLevel.SUCCESS -> Icons.Rounded.CheckCircle
                            PlaygroundLogLevel.ERROR -> Icons.Rounded.ErrorOutline
                            PlaygroundLogLevel.BLOCKED -> Icons.Rounded.Lock
                            PlaygroundLogLevel.INFO -> Icons.Rounded.Info
                        },
                        contentDescription = statusBadge,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = highlightMatches(entry.toolName, highlightQuery, highlightRegex, highlightBg, highlightFg),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accentColor.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = statusBadge,
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                        if (entry.errorCategory != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                            ) {
                                Text(
                                    text = entry.errorCategory,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.5.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = buildString {
                            append(timeStr)
                            if (entry.durationMs > 0) append(" • ${entry.durationMs}ms")
                            if (entry.piiRedactions > 0) append(" • ${entry.piiRedactions} PII redacted")
                            if (entry.estimatedTokensSaved > 0) append(" • ~${entry.estimatedTokensSaved} tok saved")
                        },
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse log" else "Expand log",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Request Arguments Payload Block
                    if (entry.toolName != "playground" && entry.requestArgsJson != "{}") {
                        val prettyArgs = remember(entry.requestArgsJson) {
                            McpSchemaParser.prettyJson(entry.requestArgsJson)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "REQUEST PAYLOAD",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    TextButton(onClick = onCopyPayload) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Copy Args", fontSize = 11.sp)
                                    }
                                }
                                Text(
                                    text = highlightMatches(prettyArgs, highlightQuery, highlightRegex, highlightBg, highlightFg),
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    // Output Payload Block
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val outputLines = remember(entry.outputText) {
                                entry.outputText.lines().size
                            }
                            Text(
                                text = "OUTPUT PAYLOAD ($outputLines ${if (outputLines == 1) "line" else "lines"})",
                                fontFamily = MonoFontFamily,
                                fontSize = 9.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = highlightMatches(
                                    entry.outputText.ifBlank { "(empty output)" },
                                    highlightQuery,
                                    highlightRegex,
                                    highlightBg,
                                    highlightFg
                                ),
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Dedicated Error Trace Inspector (when present)
                    if (!entry.errorTrace.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showErrorTrace = !showErrorTrace },
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.BugReport,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "ERROR TRACE • ${entry.errorCategory ?: "DIAGNOSTIC"}",
                                            fontFamily = MonoFontFamily,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = onCopyTrace) {
                                            Text("Copy Trace", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                        Icon(
                                            imageVector = if (showErrorTrace) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = "Toggle error trace",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                AnimatedVisibility(visible = showErrorTrace) {
                                    Text(
                                        text = highlightMatches(
                                            entry.errorTrace,
                                            highlightQuery,
                                            highlightRegex,
                                            highlightBg,
                                            highlightFg
                                        ),
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.5.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Inline Screenshot Preview
                    if (screenshotBitmap != null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Image(
                                bitmap = screenshotBitmap,
                                contentDescription = "Captured device screenshot preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                            )
                        }
                    }

                    if (entry.toolName != "playground" && entry.toolName != "diagnostic_suite") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = onCopyOutput) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy Output")
                            }
                            TextButton(onClick = onRerun) {
                                Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Re-run")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightMatches(
    text: String,
    query: String,
    regex: Regex?,
    bgColor: Color,
    fgColor: Color
): AnnotatedString {
    if (query.isEmpty()) return AnnotatedString(text)
    val style = SpanStyle(background = bgColor, color = fgColor, fontWeight = FontWeight.Bold)
    return buildAnnotatedString {
        append(text)
        if (regex != null) {
            regex.findAll(text).take(60).forEach { match ->
                if (!match.range.isEmpty()) {
                    addStyle(style, match.range.first, match.range.last + 1)
                }
            }
        } else {
            val lowerText = text.lowercase()
            val lowerQuery = query.lowercase()
            var start = 0
            var hits = 0
            while (start < lowerText.length && hits < 60) {
                val idx = lowerText.indexOf(lowerQuery, startIndex = start)
                if (idx < 0) break
                addStyle(style, idx, idx + lowerQuery.length)
                start = idx + lowerQuery.length.coerceAtLeast(1)
                hits++
            }
        }
    }
}

private fun buildFilteredExportJson(
    allLogs: List<PlaygroundLogEntry>,
    filteredLogs: List<PlaygroundLogEntry>,
    searchQuery: String,
    useRegex: Boolean,
    searchScope: ConsoleSearchScope,
    statusFilter: ConsoleStatusFilter,
    sortOrder: ConsoleSortOrder,
    selectedToolFilter: String?,
    selectedErrorCategory: String?
): String {
    val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val metrics = computePlaygroundMetrics(filteredLogs)

    val root = JSONObject().apply {
        put("exportedAt", isoFmt.format(Date()))
        put("appVersion", BuildConfig.VERSION_NAME)
        put("appVersionCode", BuildConfig.VERSION_CODE)
        put("totalLogCount", allLogs.size)
        put("exportedCount", filteredLogs.size)

        put(
            "activeFilters",
            JSONObject().apply {
                put("query", searchQuery)
                put("regex", useRegex)
                put("scope", searchScope.name)
                put("status", statusFilter.name)
                put("sort", sortOrder.name)
                put("tool", selectedToolFilter ?: JSONObject.NULL)
                put("errorCategory", selectedErrorCategory ?: JSONObject.NULL)
            }
        )

        put(
            "analytics",
            JSONObject().apply {
                put("totalRuns", metrics.totalRuns)
                put("passCount", metrics.passCount)
                put("errorCount", metrics.errorCount)
                put("blockedCount", metrics.blockedCount)
                put("successRatePct", metrics.successRatePct)
                put("avgDurationMs", metrics.avgDurationMs)
                put("p95DurationMs", metrics.p95DurationMs)
                put("maxDurationMs", metrics.maxDurationMs)
                put("totalPiiRedactions", metrics.totalPiiRedactions)
                put("totalTokensSaved", metrics.totalTokensSaved)
            }
        )

        val entriesArray = JSONArray()
        filteredLogs.forEach { entry ->
            val parsedPayload: Any = runCatching { JSONObject(entry.requestArgsJson) }
                .getOrElse { entry.requestArgsJson }
            entriesArray.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("timestampMs", entry.timestampMs)
                    put("timestampIso", isoFmt.format(Date(entry.timestampMs)))
                    put("level", entry.level.name)
                    put("toolName", entry.toolName)
                    put("durationMs", entry.durationMs)
                    put("piiRedactions", entry.piiRedactions)
                    put("estimatedTokensSaved", entry.estimatedTokensSaved)
                    put("requestPayload", parsedPayload)
                    put("outputText", entry.outputText)
                    put("errorCategory", entry.errorCategory ?: JSONObject.NULL)
                    put("errorTrace", entry.errorTrace ?: JSONObject.NULL)
                    put("hasScreenshot", entry.imageBase64 != null)
                }
            )
        }
        put("entries", entriesArray)
    }

    return root.toString(2)
}

private fun buildConsoleTranscript(logs: List<PlaygroundLogEntry>): String {
    val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    return logs.reversed().joinToString("\n\n") { entry ->
        buildString {
            append("[${fmt.format(Date(entry.timestampMs))}] [${entry.level.name}] ${entry.toolName} (${entry.durationMs}ms)")
            entry.errorCategory?.let { append(" [$it]") }
            appendLine()
            appendLine("args=${entry.requestArgsJson}")
            append(entry.outputText)
            if (!entry.errorTrace.isNullOrBlank()) {
                appendLine()
                appendLine("--- ERROR TRACE ---")
                append(entry.errorTrace)
            }
        }
    }
}

private fun copyToClipboardLocal(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
