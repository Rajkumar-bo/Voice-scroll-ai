package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.McpToolDescriptor
import com.example.data.ServerConfig
import com.example.data.ToolCategory
import com.example.mcp.McpSchemaParser
import com.example.mcp.McpToolRegistry
import com.example.ui.PlaygroundLogEntry
import com.example.ui.components.Terminal3DWaveGrid
import com.example.ui.components.card3DDepth
import com.example.ui.components.entrance3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay

@Composable
fun McpPlaygroundScreen(
    config: ServerConfig,
    selectedToolName: String,
    logs: List<PlaygroundLogEntry>,
    isRunning: Boolean,
    onSelectTool: (String) -> Unit,
    onRunTool: (String, String) -> Unit,
    onRunDiagnosticSuite: () -> Unit,
    onClearLogs: () -> Unit,
    onClearLogsByIds: (Set<String>, String?) -> Unit,
    onTrimOlderLogs: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val allTools = McpToolRegistry.allTools
    val selectedTool = remember(selectedToolName) {
        McpToolRegistry.findByName(selectedToolName) ?: allTools.first()
    }
    val schemaFields = remember(selectedTool.name) {
        McpSchemaParser.parseParameters(selectedTool)
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var autoScrollEnabled by rememberSaveable { mutableStateOf(true) }
    val handheldListState = rememberLazyListState()
    val selectedCategory = remember(selectedCategoryName) {
        selectedCategoryName?.let { name -> ToolCategory.entries.firstOrNull { it.name == name } }
    }

    var formValues by remember(selectedTool.name) {
        mutableStateOf(McpSchemaParser.initialValuesFromSample(schemaFields, selectedTool.sampleArgsJson))
    }
    var rawJsonText by remember(selectedTool.name) {
        mutableStateOf(McpSchemaParser.prettyJson(selectedTool.sampleArgsJson))
    }

    LaunchedEffect(selectedTool.name) {
        val initial = McpSchemaParser.initialValuesFromSample(schemaFields, selectedTool.sampleArgsJson)
        formValues = initial
        rawJsonText = McpSchemaParser.prettyJson(
            McpSchemaParser.buildArgsJson(schemaFields, initial).toString()
        )
    }

    val filteredTools = remember(searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        allTools.filter { tool ->
            val matchesCat = selectedCategory == null || tool.category == selectedCategory
            val matchesQ = q.isEmpty() ||
                tool.name.lowercase().contains(q) ||
                tool.title.lowercase().contains(q) ||
                tool.description.lowercase().contains(q)
            matchesCat && matchesQ
        }
    }

    fun handleFormChange(paramName: String, newValue: String) {
        val updated = formValues.toMutableMap().apply {
            if (newValue.isEmpty()) remove(paramName) else put(paramName, newValue)
        }
        formValues = updated
        rawJsonText = McpSchemaParser.prettyJson(
            McpSchemaParser.buildArgsJson(schemaFields, updated).toString()
        )
    }

    fun handleRawJsonChange(newJson: String) {
        rawJsonText = newJson
        McpSchemaParser.parseJsonToValues(schemaFields, newJson).onSuccess { parsedMap ->
            formValues = parsedMap
        }
    }

    fun handleLoadSample() {
        val sampleMap = McpSchemaParser.initialValuesFromSample(schemaFields, selectedTool.sampleArgsJson)
        formValues = sampleMap
        rawJsonText = McpSchemaParser.prettyJson(selectedTool.sampleArgsJson)
    }

    fun handleResetFields() {
        formValues = emptyMap()
        rawJsonText = "{}"
    }

    fun handleRerunFromConsole(toolName: String, argsJson: String) {
        if (toolName != selectedTool.name) {
            onSelectTool(toolName)
        }
        onRunTool(toolName, argsJson)
    }

    // When auto-scroll is ON on handheld screens, smoothly bring the live console into view when a new tool run begins
    val newestEntryId = logs.firstOrNull()?.id
    val newestEntryTool = logs.firstOrNull()?.toolName
    var lastAutoScrolledEntryId by remember { mutableStateOf(newestEntryId) }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWideWorkbench = maxWidth >= 840.dp

        LaunchedEffect(newestEntryId, autoScrollEnabled, isWideWorkbench) {
            if (!isWideWorkbench &&
                autoScrollEnabled &&
                newestEntryId != null &&
                newestEntryId != lastAutoScrolledEntryId &&
                newestEntryTool != "playground"
            ) {
                lastAutoScrolledEntryId = newestEntryId
                val isConsoleVisible = handheldListState.layoutInfo.visibleItemsInfo.any { it.index == 3 }
                if (!isConsoleVisible) {
                    runCatching { handheldListState.animateScrollToItem(3) }
                }
            } else if (newestEntryId != null && newestEntryId != lastAutoScrolledEntryId) {
                lastAutoScrolledEntryId = newestEntryId
            }
        }

        if (isWideWorkbench) {
            // Two-pane tablet / foldable workbench: Tool Picker + Runner on left, Live Output Console on right
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1.05f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        PlaygroundHeaderCard(
                            totalTools = allTools.size,
                            isRunning = isRunning,
                            onRunDiagnosticSuite = onRunDiagnosticSuite
                        )
                    }
                    item {
                        ToolPickerSection(
                            allTools = allTools,
                            filteredTools = filteredTools,
                            selectedTool = selectedTool,
                            config = config,
                            searchQuery = searchQuery,
                            selectedCategory = selectedCategory,
                            onSearchChange = { searchQuery = it },
                            onCategorySelect = { selectedCategoryName = it?.name },
                            onSelectTool = onSelectTool
                        )
                    }
                    item {
                        ToolParameterRunnerCard(
                            tool = selectedTool,
                            config = config,
                            fields = schemaFields,
                            formValues = formValues,
                            rawJsonText = rawJsonText,
                            isRunning = isRunning,
                            onFormValueChange = ::handleFormChange,
                            onRawJsonChange = ::handleRawJsonChange,
                            onLoadSample = ::handleLoadSample,
                            onResetFields = ::handleResetFields,
                            onFormatJson = { rawJsonText = McpSchemaParser.prettyJson(rawJsonText) },
                            onRunTool = { args -> onRunTool(selectedTool.name, args) }
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(0.95f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    item {
                        LiveOutputConsoleCard(
                            logs = logs,
                            isRunning = isRunning,
                            autoScrollEnabled = autoScrollEnabled,
                            onToggleAutoScroll = { autoScrollEnabled = !autoScrollEnabled },
                            onRerunEntry = ::handleRerunFromConsole,
                            onClearLogs = onClearLogs,
                            onClearLogsByIds = onClearLogsByIds,
                            onTrimOlderLogs = onTrimOlderLogs
                        )
                    }
                }
            }
        } else {
            // Handheld responsive single-column workbench
            LazyColumn(
                state = handheldListState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    PlaygroundHeaderCard(
                        totalTools = allTools.size,
                        isRunning = isRunning,
                        onRunDiagnosticSuite = onRunDiagnosticSuite
                    )
                }

                item {
                    ToolPickerSection(
                        allTools = allTools,
                        filteredTools = filteredTools,
                        selectedTool = selectedTool,
                        config = config,
                        searchQuery = searchQuery,
                        selectedCategory = selectedCategory,
                        onSearchChange = { searchQuery = it },
                        onCategorySelect = { selectedCategoryName = it?.name },
                        onSelectTool = onSelectTool
                    )
                }

                item {
                    ToolParameterRunnerCard(
                        tool = selectedTool,
                        config = config,
                        fields = schemaFields,
                        formValues = formValues,
                        rawJsonText = rawJsonText,
                        isRunning = isRunning,
                        onFormValueChange = ::handleFormChange,
                        onRawJsonChange = ::handleRawJsonChange,
                        onLoadSample = ::handleLoadSample,
                        onResetFields = ::handleResetFields,
                        onFormatJson = { rawJsonText = McpSchemaParser.prettyJson(rawJsonText) },
                        onRunTool = { args -> onRunTool(selectedTool.name, args) }
                    )
                }

                item {
                    LiveOutputConsoleCard(
                        logs = logs,
                        isRunning = isRunning,
                        autoScrollEnabled = autoScrollEnabled,
                        onToggleAutoScroll = { autoScrollEnabled = !autoScrollEnabled },
                        onRerunEntry = ::handleRerunFromConsole,
                        onClearLogs = onClearLogs,
                        onClearLogsByIds = onClearLogsByIds,
                        onTrimOlderLogs = onTrimOlderLogs
                    )
                }

                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun PlaygroundHeaderCard(
    totalTools: Int,
    isRunning: Boolean,
    onRunDiagnosticSuite: () -> Unit
) {
    val glowPrimary = MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 0)
            .card3DDepth(
                tiltMultiplier = 1.0f,
                cornerRadius = 20.dp,
                accentColor = MaterialTheme.colorScheme.primary
            )
            .glassPanelOverlay(cornerRadius = 20.dp, accentColor = MaterialTheme.colorScheme.primary),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(accent = MaterialTheme.colorScheme.primary),
        border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Terminal3DWaveGrid(
                modifier = Modifier
                    .matchParentSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        if (size.width <= 1f || size.height <= 1f) return@drawBehind
                        val r = (size.width * 0.55f).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(glowPrimary.copy(alpha = 0.16f), glowPrimary.copy(alpha = 0f)),
                                center = Offset(size.width * 0.9f, size.height * 0.2f),
                                radius = r
                            ),
                            center = Offset(size.width * 0.9f, size.height * 0.2f),
                            radius = r
                        )
                    }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "MCP Tool Playground",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Test all $totalTools local Android MCP tools with live output",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onRunDiagnosticSuite,
                    enabled = !isRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .press3D()
                        .testTag("playground_run_diagnostic_suite")
                ) {
                    Icon(Icons.Rounded.PlayCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Run Safe Read-Only Diagnostic Suite (7 Tools)")
                }
            }
        }
    }
}

@Composable
private fun ToolPickerSection(
    allTools: List<McpToolDescriptor>,
    filteredTools: List<McpToolDescriptor>,
    selectedTool: McpToolDescriptor,
    config: ServerConfig,
    searchQuery: String,
    selectedCategory: ToolCategory?,
    onSearchChange: (String) -> Unit,
    onCategorySelect: (ToolCategory?) -> Unit,
    onSelectTool: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("playground_tool_search"),
            singleLine = true,
            placeholder = { Text("Filter ${allTools.size} MCP tools (read_screen, tap, volume, alarm...)") },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = "Search tools")
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                    }
                }
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { onCategorySelect(null) },
                label = { Text("All (${allTools.size})") },
                modifier = Modifier.testTag("playground_cat_all")
            )
            ToolCategory.entries.forEach { category ->
                val count = remember(category) { allTools.count { it.category == category } }
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { onCategorySelect(if (selectedCategory == category) null else category) },
                    label = { Text("${category.label} ($count)") },
                    modifier = Modifier.testTag("playground_cat_${category.name.lowercase()}")
                )
            }
        }

        if (filteredTools.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                border = glassBorderStroke()
            ) {
                Text(
                    text = "No tools match \"$searchQuery\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(filteredTools, key = { it.name }) { tool ->
                    val isSelected = tool.name == selectedTool.name
                    val isDisabled = tool.name in config.disabledTools
                    val isLocked = config.readOnlyMode && tool.isWriteAction

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) {
                            glassCardContainerColor(
                                base = MaterialTheme.colorScheme.primaryContainer,
                                accent = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            glassCardContainerColor()
                        },
                        border = glassBorderStroke(
                            accent = MaterialTheme.colorScheme.primary,
                            isHighlighted = isSelected,
                            width = if (isSelected) 1.5.dp else 1.dp
                        ),
                        modifier = Modifier
                            .widthIn(min = 148.dp, max = 210.dp)
                            .clickable { onSelectTool(tool.name) }
                            .testTag("playground_pick_${tool.name}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = tool.name,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = when {
                                        isDisabled || isLocked -> MaterialTheme.colorScheme.errorContainer
                                        tool.isWriteAction -> MaterialTheme.colorScheme.tertiaryContainer
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    }
                                ) {
                                    Text(
                                        text = when {
                                            isDisabled -> "OFF"
                                            isLocked -> "RO"
                                            tool.isWriteAction -> "ACT"
                                            else -> "RD"
                                        },
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = when {
                                            isDisabled || isLocked -> MaterialTheme.colorScheme.onErrorContainer
                                            tool.isWriteAction -> MaterialTheme.colorScheme.onTertiaryContainer
                                            else -> MaterialTheme.colorScheme.onSecondaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
