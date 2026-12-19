package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.McpToolDescriptor
import com.example.data.ServerConfig
import com.example.mcp.McpSchemaParser
import com.example.mcp.ParamType
import com.example.mcp.ToolParameterField
import com.example.ui.components.card3DDepth
import com.example.ui.components.entrance3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import org.json.JSONObject

@Composable
fun ToolParameterRunnerCard(
    tool: McpToolDescriptor,
    config: ServerConfig,
    fields: List<ToolParameterField>,
    formValues: Map<String, String>,
    rawJsonText: String,
    isRunning: Boolean,
    onFormValueChange: (String, String) -> Unit,
    onRawJsonChange: (String) -> Unit,
    onLoadSample: () -> Unit,
    onResetFields: () -> Unit,
    onFormatJson: () -> Unit,
    onRunTool: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var editorMode by rememberSaveable { mutableIntStateOf(0) } // 0 = Form, 1 = Raw JSON
    var showRpcPreview by remember { mutableStateOf(false) }

    val isDisabled = tool.name in config.disabledTools
    val isBlockedByReadOnly = config.readOnlyMode && tool.isWriteAction
    val effectiveArgsJson = remember(editorMode, fields, formValues, rawJsonText) {
        if (editorMode == 0) {
            McpSchemaParser.buildArgsJson(fields, formValues).toString()
        } else {
            rawJsonText.trim().ifEmpty { "{}" }
        }
    }
    val jsonValidationError = remember(editorMode, rawJsonText) {
        if (editorMode == 1) {
            val trimmed = rawJsonText.trim().ifEmpty { "{}" }
            runCatching { JSONObject(trimmed); null }.getOrElse { it.localizedMessage ?: "Invalid JSON" }
        } else {
            null
        }
    }

    val runnerAccent = if (isDisabled || isBlockedByReadOnly) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 1)
            .card3DDepth(
                tiltMultiplier = 0.85f,
                cornerRadius = 20.dp,
                accentColor = runnerAccent
            )
            .glassPanelOverlay(cornerRadius = 20.dp, accentColor = runnerAccent),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(accent = runnerAccent),
        border = glassBorderStroke(
            accent = runnerAccent,
            isHighlighted = isDisabled || isBlockedByReadOnly
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Tool header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = tool.name,
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (tool.isWriteAction) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Text(
                                text = if (tool.isWriteAction) "ACTION" else "READ",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tool.isWriteAction) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tool.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = { showRpcPreview = !showRpcPreview },
                    modifier = Modifier.testTag("playground_toggle_rpc_preview")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = "Preview JSON-RPC payload",
                        tint = if (showRpcPreview) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = tool.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isDisabled || isBlockedByReadOnly) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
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
                            text = if (isDisabled) {
                                "This tool is disabled in Connect -> MCP Tools. Running it will log a blocked response."
                            } else {
                                "Read-Only Mode is active on the Dashboard. Running write actions will log a safety block."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            // Form / Raw JSON switcher + quick utility buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.width(176.dp)) {
                    SegmentedButton(
                        selected = editorMode == 0,
                        onClick = { editorMode = 0 },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        modifier = Modifier.testTag("playground_mode_form")
                    ) {
                        Text("Form", maxLines = 1)
                    }
                    SegmentedButton(
                        selected = editorMode == 1,
                        onClick = { editorMode = 1 },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        modifier = Modifier.testTag("playground_mode_json")
                    ) {
                        Text("JSON", maxLines = 1)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onLoadSample,
                        modifier = Modifier.testTag("playground_load_sample")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sample")
                    }
                    TextButton(
                        onClick = if (editorMode == 1) onFormatJson else onResetFields,
                        modifier = Modifier.testTag("playground_reset_or_format")
                    ) {
                        Text(if (editorMode == 1) "Format" else "Clear")
                    }
                }
            }

            // Parameter Inputs
            if (editorMode == 0) {
                if (fields.isEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = glassBorderStroke()
                    ) {
                        Text(
                            text = "No input parameters required — tap Run Tool to execute immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        fields.forEach { field ->
                            ParameterFieldRow(
                                field = field,
                                value = formValues[field.name].orEmpty(),
                                onValueChange = { onFormValueChange(field.name, it) }
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = rawJsonText,
                    onValueChange = onRawJsonChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 110.dp, max = 220.dp)
                        .testTag("playground_raw_json_input"),
                    textStyle = TextStyle(
                        fontFamily = MonoFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    label = { Text("JSON Arguments") },
                    isError = jsonValidationError != null,
                    supportingText = {
                        if (jsonValidationError != null) {
                            Text(
                                text = jsonValidationError,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            Text("Valid JSON object ready for tools/call")
                        }
                    }
                )
            }

            // Optional JSON-RPC 2.0 Preview Drawer
            AnimatedVisibility(visible = showRpcPreview) {
                val rpcPayload = remember(tool.name, effectiveArgsJson) {
                    McpSchemaParser.formatJsonRpcCall(tool.name, effectiveArgsJson)
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = glassInnerPanelColor(),
                    border = glassBorderStroke()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "MCP JSON-RPC 2.0 PAYLOAD",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                onClick = {
                                    copyToClipboard(context, "MCP JSON-RPC", rpcPayload)
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy")
                            }
                        }
                        Text(
                            text = rpcPayload,
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Primary Run CTA
            Button(
                onClick = { onRunTool(effectiveArgsJson) },
                enabled = !isRunning && jsonValidationError == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("playground_run_tool_button")
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Running ${tool.name}...")
                } else {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Run ${tool.name}")
                }
            }
        }
    }
}

@Composable
private fun ParameterFieldRow(
    field: ToolParameterField,
    value: String,
    onValueChange: (String) -> Unit
) {
    val labelText = buildString {
        append(field.name)
        if (field.required) append(" *")
    }

    when (field.type) {
        ParamType.BOOLEAN -> {
            val checked = value.equals("true", ignoreCase = true)
            Surface(
                shape = MaterialTheme.shapes.small,
                color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                border = glassBorderStroke()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = labelText,
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (field.description.isNotBlank()) {
                            Text(
                                text = field.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = checked,
                        onCheckedChange = { onValueChange(it.toString()) },
                        modifier = Modifier.testTag("param_bool_${field.name}")
                    )
                }
            }
        }

        ParamType.ENUM -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = labelText,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (field.description.isNotBlank()) {
                        Text(
                            text = field.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    field.enumValues.forEach { option ->
                        val selected = value.equals(option, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { onValueChange(if (selected && !field.required) "" else option) },
                            label = { Text(option, fontFamily = MonoFontFamily, fontSize = 12.sp) },
                            modifier = Modifier.testTag("param_enum_${field.name}_$option")
                        )
                    }
                }
            }
        }

        ParamType.INTEGER, ParamType.NUMBER -> {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("param_num_${field.name}"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (field.type == ParamType.INTEGER) KeyboardType.Number else KeyboardType.Decimal
                ),
                label = { Text("$labelText (${field.type.name.lowercase()})") },
                placeholder = { field.defaultValue?.let { Text("default: $it") } },
                supportingText = if (field.description.isNotBlank()) {
                    { Text(field.description) }
                } else null
            )
        }

        ParamType.STRING -> {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("param_str_${field.name}"),
                singleLine = true,
                label = { Text(labelText) },
                placeholder = {
                    Text(
                        field.defaultValue?.let { "default: $it" }
                            ?: field.description.ifBlank { "Enter ${field.name}" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                supportingText = if (field.description.isNotBlank()) {
                    { Text(field.description) }
                } else null
            )
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied $label", Toast.LENGTH_SHORT).show()
}
