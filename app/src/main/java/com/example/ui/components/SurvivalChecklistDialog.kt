package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.service.DeviceMemorySnapshot
import com.example.service.LocalPortMonitor
import com.example.service.MonitoredPortEntry
import com.example.service.PortProbeResult
import com.example.service.PortProbeState
import com.example.service.RuntimeHealthEvaluator
import com.example.service.SurvivalChecklistItem
import com.example.service.SurvivalDeepLinkAction
import com.example.service.SurvivalItemStatus
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor

/**
 * Interactive Xiaomi HyperOS & Termux Survival Checklist modal with real Android/vendor deep links,
 * live free-RAM readout (warn-only below 1.2 GB), a built-in loopback custom port monitor (e.g. 3080),
 * copyable watchdog script, and a 1-tap diagnostic report exporter.
 */
@Composable
fun SurvivalChecklistDialog(
    items: List<SurvivalChecklistItem>,
    memory: DeviceMemorySnapshot,
    isHyperOsDevice: Boolean,
    copyableReport: String,
    onRunAction: (SurvivalDeepLinkAction) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var monitoredPorts by remember { mutableStateOf(LocalPortMonitor.loadPorts(context)) }
    var portResults by remember { mutableStateOf<Map<Int, PortProbeResult>>(emptyMap()) }
    var isProbingPorts by remember { mutableStateOf(false) }
    var probeTrigger by remember { mutableIntStateOf(0) }
    var portInput by remember { mutableStateOf("") }
    var labelInput by remember { mutableStateOf("") }
    var portInputError by remember { mutableStateOf<String?>(null) }

    val invalidPortMsg = stringResource(R.string.port_monitor_invalid_port)
    val limitReachedMsg = stringResource(R.string.port_monitor_limit_reached, LocalPortMonitor.MAX_MONITORED_PORTS)

    LaunchedEffect(monitoredPorts, probeTrigger) {
        if (monitoredPorts.isEmpty()) {
            portResults = emptyMap()
            isProbingPorts = false
            return@LaunchedEffect
        }
        isProbingPorts = true
        val results = LocalPortMonitor.probeAll(monitoredPorts)
        portResults = results.associateBy { it.entry.port }
        isProbingPorts = false
    }

    fun addMonitoredPort() {
        val parsed = LocalPortMonitor.parsePortInput(portInput)
        if (parsed == null) {
            portInputError = invalidPortMsg
            return
        }
        if (monitoredPorts.any { it.port == parsed }) {
            portInputError = context.getString(R.string.port_monitor_duplicate_port, parsed)
            return
        }
        if (monitoredPorts.size >= LocalPortMonitor.MAX_MONITORED_PORTS) {
            portInputError = limitReachedMsg
            return
        }
        val cleanLabel = labelInput.trim().take(32)
        val updated = monitoredPorts + MonitoredPortEntry(port = parsed, label = cleanLabel)
        monitoredPorts = updated
        LocalPortMonitor.savePorts(context, updated)
        portInput = ""
        labelInput = ""
        portInputError = null
        probeTrigger++
    }

    fun removeMonitoredPort(port: Int) {
        val updated = monitoredPorts.filterNot { it.port == port }
        monitoredPorts = updated
        portResults = portResults - port
        LocalPortMonitor.savePorts(context, updated)
    }

    val readyCount = items.count { it.status == SurvivalItemStatus.OK }
    val trackedTotal = items.count { it.status != SurvivalItemStatus.RECOMMENDED }.coerceAtLeast(1)
    val progress = (readyCount.toFloat() / trackedTotal.toFloat()).coerceIn(0f, 1f)
    val ramLabel = when {
        memory.availableRamMb != null && memory.totalRamMb != null ->
            "${memory.availableRamMb} / ${memory.totalRamMb} MB free"
        memory.availableRamMb != null -> "${memory.availableRamMb} MB free"
        else -> "RAM --"
    }
    val ramAccent = if (
        memory.isLowMemory ||
        (memory.availableRamMb != null && memory.availableRamMb < RuntimeHealthEvaluator.LOW_RAM_WARNING_THRESHOLD_MB)
    ) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.secondary
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 580.dp)
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("survival_checklist_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = glassCardContainerColor(),
            border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Emoji3DAnimated(
                        emoji = "🛡️",
                        size = 32.dp,
                        fontSize = 16.sp,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.survival_checklist_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${Build.MANUFACTURER} ${Build.MODEL} • SDK ${Build.VERSION.SDK_INT}",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            probeTrigger++
                            onRefresh()
                        },
                        modifier = Modifier.testTag("survival_checklist_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.survival_checklist_refresh_desc),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("survival_checklist_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.survival_checklist_close_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Live device RAM & HyperOS status badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = ramAccent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, ramAccent.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "RAM: $ramLabel",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = ramAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = if (isHyperOsDevice) "HyperOS / MIUI" else "Android Background",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.survival_checklist_progress_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$readyCount / $trackedTotal verified",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "local_port_monitor_section") {
                        LocalPortMonitorSection(
                            ports = monitoredPorts,
                            results = portResults,
                            isProbing = isProbingPorts,
                            portInput = portInput,
                            labelInput = labelInput,
                            errorText = portInputError,
                            onPortInputChange = {
                                portInput = it
                                portInputError = null
                            },
                            onLabelInputChange = { labelInput = it },
                            onAddPort = ::addMonitoredPort,
                            onRemovePort = ::removeMonitoredPort,
                            onProbeAll = { probeTrigger++ },
                            onCopyPortUrl = { port ->
                                val url = LocalPortMonitor.localHttpUrl(port)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("Local HTTP URL", url))
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.port_monitor_copy_url_toast, port),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }

                    items(items, key = { it.id }) { item ->
                        SurvivalChecklistItemRow(
                            item = item,
                            onRunAction = onRunAction
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Footer actions
                val reportCopiedToast = stringResource(R.string.survival_report_copied)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("HyperOS Survival Report", copyableReport))
                            Toast.makeText(context, reportCopiedToast, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("survival_copy_report_btn"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = stringResource(R.string.survival_copy_report),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = { onRunAction(SurvivalDeepLinkAction.RECONNECT_TUNNEL) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .press3D()
                            .testTag("survival_reconnect_tunnel_btn"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.survival_reconnect_tunnel),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalPortMonitorSection(
    ports: List<MonitoredPortEntry>,
    results: Map<Int, PortProbeResult>,
    isProbing: Boolean,
    portInput: String,
    labelInput: String,
    errorText: String?,
    onPortInputChange: (String) -> Unit,
    onLabelInputChange: (String) -> Unit,
    onAddPort: () -> Unit,
    onRemovePort: (Int) -> Unit,
    onProbeAll: () -> Unit,
    onCopyPortUrl: (Int) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("local_port_monitor_section"),
        shape = RoundedCornerShape(14.dp),
        color = glassInnerPanelColor(),
        border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.port_monitor_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.port_monitor_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onProbeAll,
                    enabled = !isProbing,
                    modifier = Modifier.testTag("port_monitor_refresh_btn")
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.port_monitor_check_all_desc),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Recovery controls summary note (warn-only RAM + notification actions)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Text(
                    text = stringResource(R.string.port_monitor_recovery_note),
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // Add custom port input row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = onPortInputChange,
                    label = { Text(stringResource(R.string.port_monitor_port_label), maxLines = 1) },
                    placeholder = { Text(stringResource(R.string.port_monitor_port_placeholder)) },
                    singleLine = true,
                    isError = errorText != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .weight(0.36f)
                        .testTag("port_monitor_port_input")
                )
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = onLabelInputChange,
                    label = { Text(stringResource(R.string.port_monitor_name_label), maxLines = 1) },
                    placeholder = { Text(stringResource(R.string.port_monitor_name_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddPort() }),
                    modifier = Modifier
                        .weight(0.42f)
                        .testTag("port_monitor_label_input")
                )
                Button(
                    onClick = onAddPort,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("port_monitor_add_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.port_monitor_add_btn),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (errorText != null) {
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("port_monitor_error_text")
                )
            }

            // Monitored ports status rows
            ports.forEach { entry ->
                val result = results[entry.port]
                PortMonitorStatusRow(
                    entry = entry,
                    result = result,
                    isProbing = isProbing && result == null,
                    onCopyUrl = { onCopyPortUrl(entry.port) },
                    onRemove = { onRemovePort(entry.port) }
                )
            }
        }
    }
}

@Composable
private fun PortMonitorStatusRow(
    entry: MonitoredPortEntry,
    result: PortProbeResult?,
    isProbing: Boolean,
    onCopyUrl: () -> Unit,
    onRemove: () -> Unit
) {
    val state = when {
        isProbing || result == null -> PortProbeState.CHECKING
        else -> result.state
    }
    val accent = when (state) {
        PortProbeState.HTTP_OK -> MaterialTheme.colorScheme.secondary
        PortProbeState.TCP_OPEN -> MaterialTheme.colorScheme.primary
        PortProbeState.HTTP_ERROR -> MaterialTheme.colorScheme.tertiary
        PortProbeState.OFFLINE -> MaterialTheme.colorScheme.error
        PortProbeState.CHECKING -> MaterialTheme.colorScheme.outline
    }
    val badgeText = when (state) {
        PortProbeState.CHECKING -> "CHECK…"
        PortProbeState.HTTP_OK -> "HTTP ${result?.httpCode ?: 200}"
        PortProbeState.HTTP_ERROR -> "HTTP ${result?.httpCode ?: "ERR"}"
        PortProbeState.TCP_OPEN -> "TCP OPEN"
        PortProbeState.OFFLINE -> "OFFLINE"
    }
    val latencySuffix = result?.latencyMs?.let { " • ${it}ms" } ?: ""
    val detailText = when (state) {
        PortProbeState.CHECKING -> "Probing http://127.0.0.1:${entry.port}…"
        else -> result?.detail.orEmpty()
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("port_monitor_row_${entry.port}"),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (entry.label.isNotBlank()) ":${entry.port} ${entry.label}" else "127.0.0.1:${entry.port}",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accent.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "$badgeText$latencySuffix",
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onCopyUrl,
                modifier = Modifier.testTag("port_monitor_copy_${entry.port}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(R.string.port_monitor_copy_url_desc, entry.port),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("port_monitor_remove_${entry.port}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.port_monitor_remove_desc, entry.port),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SurvivalChecklistItemRow(
    item: SurvivalChecklistItem,
    onRunAction: (SurvivalDeepLinkAction) -> Unit
) {
    val accent = when (item.status) {
        SurvivalItemStatus.OK -> MaterialTheme.colorScheme.secondary
        SurvivalItemStatus.NEEDS_ACTION -> MaterialTheme.colorScheme.error
        SurvivalItemStatus.RECOMMENDED -> MaterialTheme.colorScheme.primary
    }
    val statusIcon = when (item.status) {
        SurvivalItemStatus.OK -> Icons.Rounded.CheckCircle
        SurvivalItemStatus.NEEDS_ACTION -> Icons.Rounded.WarningAmber
        SurvivalItemStatus.RECOMMENDED -> Icons.Rounded.Info
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("survival_item_${item.id}"),
        shape = RoundedCornerShape(14.dp),
        color = glassInnerPanelColor(),
        border = glassBorderStroke(accent = accent)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = item.status.name,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${item.emoji} ${item.title}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onRunAction(item.primaryAction) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("survival_action_${item.id}_primary")
                ) {
                    Text(
                        text = item.primaryLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
                val secLabel = item.secondaryLabel
                val secAction = item.secondaryAction
                if (!secLabel.isNullOrBlank() && secAction != null) {
                    OutlinedButton(
                        onClick = { onRunAction(secAction) },
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("survival_action_${item.id}_secondary")
                    ) {
                        Text(
                            text = secLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
