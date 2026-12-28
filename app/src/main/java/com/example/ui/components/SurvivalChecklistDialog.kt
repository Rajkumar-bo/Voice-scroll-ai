package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.AppStateRegistry
import com.example.data.MonitoredPortsLiveSummary
import com.example.data.SettingsRepository
import com.example.data.TelemetryEventLog
import com.example.data.TunnelStatus
import com.example.mcp.TermuxBridgeClient
import com.example.service.DeviceMemorySnapshot
import com.example.service.LocalPortMonitor
import com.example.service.McpServerService
import com.example.service.MonitoredPortEntry
import com.example.service.PortFailureState
import com.example.service.PortImportMode
import com.example.service.PortProbeResult
import com.example.service.PortProbeState
import com.example.service.PortRecoveryRecord
import com.example.service.PortServicePreset
import com.example.service.PortUptimeStats
import com.example.service.RecoveryCheckStatus
import com.example.service.RelayFailoverState
import com.example.service.RuntimeHealthEvaluator
import com.example.service.SurvivalChecklistItem
import com.example.service.SurvivalDeepLinkAction
import com.example.service.SurvivalItemStatus
import com.example.service.TunnelFailoverController
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    tunnelStatus: TunnelStatus = TunnelStatus.IDLE,
    activeRelayLabel: String = "",
    tunnelError: String? = null,
    recentLogs: List<TelemetryEventLog> = emptyList(),
    startWithImportDialogOpen: Boolean = false,
    onRunAction: (SurvivalDeepLinkAction) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val portsRevision by AppStateRegistry.monitoredPortsRevision.collectAsStateWithLifecycle()
    var monitoredPorts by remember { mutableStateOf(LocalPortMonitor.loadPorts(context)) }
    LaunchedEffect(portsRevision) {
        val disk = LocalPortMonitor.loadPorts(context)
        if (disk != monitoredPorts) {
            monitoredPorts = disk
        }
    }
    var monitorIntervalMs by remember { mutableStateOf(LocalPortMonitor.loadMonitorIntervalMs(context)) }
    var failureStates by remember { mutableStateOf(LocalPortMonitor.loadFailureStates(context)) }
    var uptimeStats by remember { mutableStateOf(LocalPortMonitor.loadUptimeStats(context)) }
    var recoveryHistory by remember { mutableStateOf(LocalPortMonitor.loadRecoveryHistory(context)) }
    var checkStatus by remember { mutableStateOf(LocalPortMonitor.loadRecoveryCheckStatus(context)) }
    var failoverState by remember { mutableStateOf(TunnelFailoverController.loadState(context)) }
    var snoozeNowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var showImportDialog by remember(startWithImportDialogOpen) { mutableStateOf(startWithImportDialogOpen) }
    var importMode by remember { mutableStateOf(PortImportMode.MERGE) }
    var importDraft by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var portResults by remember { mutableStateOf<Map<Int, PortProbeResult>>(emptyMap()) }
    var isProbingPorts by remember { mutableStateOf(false) }
    var probeTrigger by remember { mutableIntStateOf(0) }
    var portInput by remember { mutableStateOf("") }
    var labelInput by remember { mutableStateOf("") }
    var portInputError by remember { mutableStateOf<String?>(null) }

    fun publishLiveSummary(
        portsList: List<MonitoredPortEntry> = monitoredPorts,
        resultsMap: Map<Int, PortProbeResult> = portResults,
        failuresMap: Map<Int, PortFailureState> = failureStates,
        interval: Long = monitorIntervalMs,
        checkedAtMs: Long? = AppStateRegistry.monitoredPortsSummary.value.lastCheckedAtMs
    ) {
        val online = portsList.count { entry ->
            val st = resultsMap[entry.port]?.state
            st != null && st != PortProbeState.OFFLINE && st != PortProbeState.CHECKING
        }
        val offline = if (checkedAtMs != null) (portsList.size - online).coerceAtLeast(0) else 0
        val paused = portsList.count { failuresMap[it.port]?.isPaused == true }
        AppStateRegistry.updateMonitoredPortsSummary(
            MonitoredPortsLiveSummary(
                totalPorts = portsList.size,
                onlinePorts = online,
                offlinePorts = offline,
                pausedPorts = paused,
                intervalMs = interval,
                lastCheckedAtMs = checkedAtMs
            )
        )
    }

    val invalidPortMsg = stringResource(R.string.port_monitor_invalid_port)
    val limitReachedMsg = stringResource(R.string.port_monitor_limit_reached, LocalPortMonitor.MAX_MONITORED_PORTS)

    val pickJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.onSuccess { text ->
                importDraft = text
                importError = null
            }.onFailure { err ->
                importError = err.localizedMessage ?: "Could not read selected file"
            }
        }
    }

    val portIds = remember(monitoredPorts) { monitoredPorts.map { it.port } }
    LaunchedEffect(portIds, probeTrigger) {
        failureStates = LocalPortMonitor.loadFailureStates(context)
        uptimeStats = LocalPortMonitor.loadUptimeStats(context)
        recoveryHistory = LocalPortMonitor.loadRecoveryHistory(context)
        checkStatus = LocalPortMonitor.loadRecoveryCheckStatus(context)
        failoverState = TunnelFailoverController.loadState(context)
        monitorIntervalMs = LocalPortMonitor.loadMonitorIntervalMs(context)
        snoozeNowMs = System.currentTimeMillis()
        if (monitoredPorts.isEmpty()) {
            portResults = emptyMap()
            isProbingPorts = false
            publishLiveSummary(emptyList(), emptyMap(), failureStates, monitorIntervalMs, System.currentTimeMillis())
            return@LaunchedEffect
        }
        isProbingPorts = true
        val results = LocalPortMonitor.probeAll(monitoredPorts)
        uptimeStats = LocalPortMonitor.recordProbeStats(context, results)
        results.filter { it.state != PortProbeState.OFFLINE }.forEach { online ->
            LocalPortMonitor.markPortOnline(context, online.entry.port)
        }
        val mapped = results.associateBy { it.entry.port }
        val loadedFailures = LocalPortMonitor.loadFailureStates(context)
        portResults = mapped
        failureStates = loadedFailures
        checkStatus = LocalPortMonitor.loadRecoveryCheckStatus(context)
        failoverState = TunnelFailoverController.loadState(context)
        snoozeNowMs = System.currentTimeMillis()
        publishLiveSummary(monitoredPorts, mapped, loadedFailures, monitorIntervalMs, System.currentTimeMillis())
        isProbingPorts = false
    }

    // Auto-probe monitored ports every 15 seconds while the Survival Checklist modal stays open.
    LaunchedEffect(portIds) {
        if (portIds.isEmpty()) return@LaunchedEffect
        while (isActive) {
            delay(15_000L)
            if (!isActive || monitoredPorts.isEmpty()) break
            val results = LocalPortMonitor.probeAll(monitoredPorts)
            uptimeStats = LocalPortMonitor.recordProbeStats(context, results)
            results.filter { it.state != PortProbeState.OFFLINE }.forEach { online ->
                LocalPortMonitor.markPortOnline(context, online.entry.port)
            }
            val mapped = results.associateBy { it.entry.port }
            val loadedFailures = LocalPortMonitor.loadFailureStates(context)
            portResults = mapped
            failureStates = loadedFailures
            checkStatus = LocalPortMonitor.loadRecoveryCheckStatus(context)
            failoverState = TunnelFailoverController.loadState(context)
            snoozeNowMs = System.currentTimeMillis()
            publishLiveSummary(monitoredPorts, mapped, loadedFailures, monitorIntervalMs, System.currentTimeMillis())
        }
    }

    // Keep the alert mute countdown fresh while a 1-hour snooze is active.
    LaunchedEffect(failoverState.snoozedUntilMs) {
        val until = failoverState.snoozedUntilMs ?: return@LaunchedEffect
        while (isActive && System.currentTimeMillis() < until) {
            snoozeNowMs = System.currentTimeMillis()
            delay(1_000L)
        }
        snoozeNowMs = System.currentTimeMillis()
        failoverState = TunnelFailoverController.loadState(context)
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

    fun updateMonitoredPort(updatedEntry: MonitoredPortEntry) {
        val sanitized = updatedEntry.copy(
            label = updatedEntry.label.take(32),
            healthPath = LocalPortMonitor.normalizeHealthPath(updatedEntry.healthPath),
            notes = updatedEntry.notes.take(LocalPortMonitor.MAX_NOTES_LENGTH)
        )
        val updated = monitoredPorts.map { if (it.port == sanitized.port) sanitized else it }
        monitoredPorts = updated
        LocalPortMonitor.savePorts(context, updated)
    }

    fun moveMonitoredPort(fromIndex: Int, toIndex: Int) {
        val reordered = LocalPortMonitor.movePort(monitoredPorts, fromIndex, toIndex)
        if (reordered != monitoredPorts) {
            monitoredPorts = reordered
            LocalPortMonitor.savePorts(context, reordered)
        }
    }

    fun selectMonitorInterval(intervalMs: Long) {
        val saved = LocalPortMonitor.saveMonitorIntervalMs(context, intervalMs)
        monitorIntervalMs = saved
        publishLiveSummary(interval = saved)
        Toast.makeText(
            context,
            context.getString(R.string.port_monitor_interval_toast, LocalPortMonitor.formatIntervalLabel(saved)),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun restartPortNow(entry: MonitoredPortEntry) {
        val cmd = entry.restartCommand.trim()
        if (cmd.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.notif_port_restart_missing_cmd), Toast.LENGTH_SHORT).show()
            return
        }
        if (AppStateRegistry.runtimeStats.value.isRunning) {
            McpServerService.restartMonitoredPort(context, entry.port)
            Toast.makeText(
                context,
                context.getString(R.string.port_monitor_restart_now_toast, entry.port),
                Toast.LENGTH_SHORT
            ).show()
            scope.launch {
                delay(2_500L)
                recoveryHistory = LocalPortMonitor.loadRecoveryHistory(context)
                failureStates = LocalPortMonitor.loadFailureStates(context)
                probeTrigger++
            }
        } else {
            Toast.makeText(
                context,
                context.getString(R.string.port_monitor_restart_now_toast, entry.port),
                Toast.LENGTH_SHORT
            ).show()
            scope.launch {
                LocalPortMonitor.resumeAutoRestart(context, entry.port)
                val cfg = SettingsRepository(context).ensureInitialized()
                val res = if (!cfg.termuxBridge.enabled) {
                    LocalPortMonitor.recordRestartOutcome(
                        context = context,
                        entry = entry,
                        success = false,
                        manual = true,
                        detail = "Enable Termux Bridge to restart port :${entry.port}"
                    )
                } else {
                    val execResult = TermuxBridgeClient.executeCommand(
                        config = cfg.termuxBridge,
                        command = cmd,
                        timeoutMs = 15_000L,
                        readOnlyMode = cfg.readOnlyMode
                    )
                    LocalPortMonitor.recordRestartOutcome(
                        context = context,
                        entry = entry,
                        success = execResult.success,
                        manual = true,
                        detail = execResult.text.ifBlank {
                            if (execResult.success) "Restart command succeeded" else "Restart command failed"
                        }
                    )
                }
                Toast.makeText(context, res.lastOutcomeDetail, Toast.LENGTH_SHORT).show()
                recoveryHistory = LocalPortMonitor.loadRecoveryHistory(context)
                failureStates = LocalPortMonitor.loadFailureStates(context)
                probeTrigger++
            }
        }
    }

    fun resumePortAutoRestart(port: Int) {
        LocalPortMonitor.resumeAutoRestart(context, port)
        failureStates = LocalPortMonitor.loadFailureStates(context)
        Toast.makeText(context, context.getString(R.string.port_monitor_resumed_toast, port), Toast.LENGTH_SHORT).show()
    }

    fun clearRecoveryHistory() {
        LocalPortMonitor.clearRecoveryHistory(context)
        recoveryHistory = emptyList()
    }

    fun addPresetPort(preset: PortServicePreset) {
        if (monitoredPorts.any { it.port == preset.port }) {
            Toast.makeText(
                context,
                context.getString(R.string.port_monitor_duplicate_port, preset.port),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        if (monitoredPorts.size >= LocalPortMonitor.MAX_MONITORED_PORTS) {
            portInputError = limitReachedMsg
            return
        }
        val updated = monitoredPorts + MonitoredPortEntry(
            port = preset.port,
            label = preset.label,
            restartCommand = preset.restartCommand,
            autoRestart = false
        )
        monitoredPorts = updated
        LocalPortMonitor.savePorts(context, updated)
        portInputError = null
        probeTrigger++
        Toast.makeText(
            context,
            context.getString(R.string.port_monitor_preset_added, preset.shortName, preset.port),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun runManualRecoveryCheck() {
        McpServerService.runRecoveryCheck(context)
        probeTrigger++
        onRefresh()
        Toast.makeText(
            context,
            context.getString(R.string.port_monitor_run_check_toast),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun switchToBackupRelay() {
        McpServerService.switchToBackupRelay(context)
        failoverState = TunnelFailoverController.loadState(context)
        Toast.makeText(
            context,
            context.getString(R.string.failover_switch_backup_toast),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun toggleAlertSnooze() {
        val now = System.currentTimeMillis()
        if (failoverState.isSnoozed(now)) {
            TunnelFailoverController.clearAlertSnooze(context)
            Toast.makeText(context, context.getString(R.string.alerts_unmuted_toast), Toast.LENGTH_SHORT).show()
        } else {
            TunnelFailoverController.snoozeAlertsFor(context, nowMs = now)
            Toast.makeText(context, context.getString(R.string.alerts_snoozed_toast), Toast.LENGTH_SHORT).show()
        }
        snoozeNowMs = now
        failoverState = TunnelFailoverController.loadState(context)
    }

    fun resetUptimeStats() {
        LocalPortMonitor.clearUptimeStats(context)
        uptimeStats = emptyMap()
        Toast.makeText(context, context.getString(R.string.port_stats_reset_toast), Toast.LENGTH_SHORT).show()
    }

    fun returnToPrimaryRelay() {
        McpServerService.returnToPrimaryRelay(context)
        failoverState = TunnelFailoverController.loadState(context)
        Toast.makeText(context, context.getString(R.string.failover_return_primary_toast), Toast.LENGTH_SHORT).show()
    }

    fun exportPortsJson() {
        val json = LocalPortMonitor.exportPortsJsonSafe(monitoredPorts)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "remote_mcp_ports_safe.json")
            putExtra(Intent.EXTRA_TEXT, json)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(shareIntent, context.getString(R.string.port_json_export_chooser))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Monitored Ports JSON", json))
            Toast.makeText(context, context.getString(R.string.port_json_export_copied), Toast.LENGTH_SHORT).show()
        }
    }

    fun confirmImportPortsJson() {
        LocalPortMonitor.importPortsJsonSafe(importDraft).fold(
            onSuccess = { res ->
                val (nextPorts, toastText) = if (importMode == PortImportMode.MERGE) {
                    val (merged, addedCount) = LocalPortMonitor.mergeImportedPorts(monitoredPorts, res.ports)
                    val msg = if (res.disabledAutoRestartCount > 0) {
                        context.getString(
                            R.string.port_json_import_merged_disabled_toast,
                            addedCount,
                            res.disabledAutoRestartCount
                        )
                    } else {
                        context.getString(R.string.port_json_import_merged_toast, addedCount, merged.size)
                    }
                    merged to msg
                } else {
                    val msg = if (res.disabledAutoRestartCount > 0) {
                        context.getString(
                            R.string.port_json_import_success_disabled,
                            res.ports.size,
                            res.disabledAutoRestartCount
                        )
                    } else {
                        context.getString(R.string.port_json_import_success, res.ports.size)
                    }
                    res.ports to msg
                }
                monitoredPorts = nextPorts
                LocalPortMonitor.savePorts(context, nextPorts)
                portResults = emptyMap()
                showImportDialog = false
                importDraft = ""
                importError = null
                probeTrigger++
                Toast.makeText(context, toastText, Toast.LENGTH_SHORT).show()
            },
            onFailure = { err ->
                importError = err.localizedMessage ?: "Invalid JSON format"
            }
        )
    }

    fun shareCrashAndRecoverySummary() {
        val summary = LocalPortMonitor.buildShareableRecoverySummary(
            memory = memory,
            tunnelStatus = tunnelStatus,
            activeRelayLabel = activeRelayLabel,
            tunnelError = tunnelError,
            ports = monitoredPorts,
            probeResults = portResults,
            failureStates = failureStates,
            recoveryHistory = recoveryHistory,
            recentLogs = recentLogs,
            checkStatus = checkStatus,
            failoverState = failoverState,
            uptimeStats = uptimeStats
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Remote MCP Crash & Recovery Summary")
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(shareIntent, context.getString(R.string.port_monitor_share_chooser))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Crash & Recovery Summary", summary))
            Toast.makeText(context, context.getString(R.string.survival_report_copied), Toast.LENGTH_SHORT).show()
        }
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
                    item(key = "hyperos_plain_steps_card") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = glassInnerPanelColor(
                                base = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                                accent = MaterialTheme.colorScheme.primary
                            ),
                            border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hyperos_plain_steps_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "HyperOS / Android Keep-Alive Steps",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "1. Set Battery to \"No restrictions\".\n" +
                                        "2. Enable \"Autostart\" for Remote MCP.\n" +
                                        "3. Lock Remote MCP in Recents (swipe down / hold card → Lock).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onRunAction(SurvivalDeepLinkAction.HYPEROS_BATTERY_SAVER) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("hyperos_battery_btn"),
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text("Battery", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { onRunAction(SurvivalDeepLinkAction.HYPEROS_AUTOSTART) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("hyperos_autostart_btn"),
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text("Autostart", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { onRunAction(SurvivalDeepLinkAction.APP_INFO_SELF) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("hyperos_app_info_btn"),
                                        contentPadding = PaddingValues(horizontal = 8.dp)
                                    ) {
                                        Text("App Info", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "local_port_monitor_section") {
                        LocalPortMonitorSection(
                            ports = monitoredPorts,
                            results = portResults,
                            failureStates = failureStates,
                            uptimeStats = uptimeStats,
                            recoveryHistory = recoveryHistory,
                            checkStatus = checkStatus,
                            failoverState = failoverState,
                            snoozeNowMs = snoozeNowMs,
                            monitorIntervalMs = monitorIntervalMs,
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
                            onAddPreset = ::addPresetPort,
                            onSelectInterval = ::selectMonitorInterval,
                            onRunRecoveryCheck = ::runManualRecoveryCheck,
                            onSwitchBackupRelay = ::switchToBackupRelay,
                            onToggleAlertSnooze = ::toggleAlertSnooze,
                            onResetUptimeStats = ::resetUptimeStats,
                            onReturnToPrimaryRelay = ::returnToPrimaryRelay,
                            onExportJson = ::exportPortsJson,
                            onOpenImportJson = {
                                importError = null
                                showImportDialog = true
                            },
                            onRemovePort = ::removeMonitoredPort,
                            onUpdatePort = ::updateMonitoredPort,
                            onMovePort = ::moveMonitoredPort,
                            onRestartPortNow = ::restartPortNow,
                            onResumePort = ::resumePortAutoRestart,
                            onClearHistory = ::clearRecoveryHistory,
                            onShareSummary = ::shareCrashAndRecoverySummary,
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

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.port_json_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.port_json_import_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = importMode == PortImportMode.MERGE,
                            onClick = { importMode = PortImportMode.MERGE },
                            label = {
                                Text(
                                    text = stringResource(R.string.port_json_import_mode_merge),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("port_json_import_mode_merge")
                        )
                        FilterChip(
                            selected = importMode == PortImportMode.REPLACE,
                            onClick = { importMode = PortImportMode.REPLACE },
                            label = {
                                Text(
                                    text = stringResource(R.string.port_json_import_mode_replace),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("port_json_import_mode_replace")
                        )
                    }
                    OutlinedTextField(
                        value = importDraft,
                        onValueChange = {
                            importDraft = it
                            importError = null
                        },
                        label = { Text(stringResource(R.string.port_json_import_field_label)) },
                        isError = importError != null,
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("port_json_import_input")
                    )
                    importError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    OutlinedButton(
                        onClick = { pickJsonLauncher.launch(arrayOf("application/json", "text/*")) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("port_json_import_pick_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.port_json_import_pick_file))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = ::confirmImportPortsJson,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("port_json_import_confirm_btn")
                ) {
                    Text(stringResource(R.string.port_json_import_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showImportDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.port_json_import_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalPortMonitorSection(
    ports: List<MonitoredPortEntry>,
    results: Map<Int, PortProbeResult>,
    failureStates: Map<Int, PortFailureState>,
    uptimeStats: Map<Int, PortUptimeStats>,
    recoveryHistory: List<PortRecoveryRecord>,
    checkStatus: RecoveryCheckStatus,
    failoverState: RelayFailoverState,
    snoozeNowMs: Long,
    monitorIntervalMs: Long,
    isProbing: Boolean,
    portInput: String,
    labelInput: String,
    errorText: String?,
    onPortInputChange: (String) -> Unit,
    onLabelInputChange: (String) -> Unit,
    onAddPort: () -> Unit,
    onAddPreset: (PortServicePreset) -> Unit,
    onSelectInterval: (Long) -> Unit,
    onRunRecoveryCheck: () -> Unit,
    onSwitchBackupRelay: () -> Unit,
    onToggleAlertSnooze: () -> Unit,
    onResetUptimeStats: () -> Unit,
    onReturnToPrimaryRelay: () -> Unit,
    onExportJson: () -> Unit,
    onOpenImportJson: () -> Unit,
    onRemovePort: (Int) -> Unit,
    onUpdatePort: (MonitoredPortEntry) -> Unit,
    onMovePort: (Int, Int) -> Unit,
    onRestartPortNow: (MonitoredPortEntry) -> Unit,
    onResumePort: (Int) -> Unit,
    onClearHistory: () -> Unit,
    onShareSummary: () -> Unit,
    onProbeAll: () -> Unit,
    onCopyPortUrl: (Int) -> Unit
) {
    var showHistory by remember { mutableStateOf(recoveryHistory.isNotEmpty()) }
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.port_monitor_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("port_monitor_live_badge")
                        ) {
                            Text(
                                text = stringResource(R.string.port_monitor_live_refresh_badge),
                                fontFamily = MonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                maxLines = 1
                            )
                        }
                    }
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

            // Recovery controls summary note + reboot/network recovery check status
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val statusFmt = remember { SimpleDateFormat("MMM dd HH:mm", Locale.US) }
                    Text(
                        text = stringResource(R.string.port_monitor_recovery_note),
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(
                            R.string.failover_status_line,
                            failoverState.consecutiveDrops,
                            TunnelFailoverController.DROP_THRESHOLD_BEFORE_SWITCH,
                            failoverState.totalSwitches
                        ),
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = if (failoverState.consecutiveDrops > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.failover_policy_hint),
                        fontFamily = MonoFontFamily,
                        fontSize = 9.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (failoverState.isUsingServeoFallback) {
                        Text(
                            text = stringResource(
                                R.string.failover_serveo_active_line,
                                failoverState.failedRelaysInCycle.count { !it.contains("serveo", ignoreCase = true) },
                                TunnelFailoverController.RELIABLE_RELAY_ORDER.size
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else if (failoverState.activeBackupRelay.isNotBlank()) {
                        Text(
                            text = stringResource(
                                R.string.failover_staying_on_backup_line,
                                TunnelFailoverController.labelForRelay(failoverState.activeBackupRelay)
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    failoverState.lastSwitchAtMs?.let { ts ->
                        Text(
                            text = stringResource(
                                R.string.failover_last_switch_line,
                                statusFmt.format(Date(ts)),
                                failoverState.fromRelay,
                                failoverState.toRelay
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val snoozeSec = TunnelFailoverController.remainingSnoozeSeconds(
                        failoverState.snoozedUntilMs,
                        snoozeNowMs
                    )
                    if (snoozeSec > 0L) {
                        Text(
                            text = stringResource(
                                R.string.alerts_snoozed_line,
                                snoozeSec / 60L,
                                snoozeSec % 60L
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("alerts_snoozed_status_line")
                        )
                    }
                    val cooldownSec = TunnelFailoverController.remainingAlertCooldownSeconds(
                        failoverState.lastGroupedAlertAtMs,
                        snoozeNowMs
                    )
                    if (cooldownSec > 0L) {
                        Text(
                            text = stringResource(R.string.failover_alert_cooldown_line, cooldownSec),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    checkStatus.lastRebootResetAtMs?.let { ts ->
                        Text(
                            text = stringResource(
                                R.string.port_monitor_check_status_reboot,
                                statusFmt.format(Date(ts)),
                                checkStatus.lastRebootResetCount
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    checkStatus.lastNetworkCheckAtMs?.let { ts ->
                        Text(
                            text = stringResource(
                                R.string.port_monitor_check_status_network,
                                statusFmt.format(Date(ts)),
                                checkStatus.lastNetworkCheckSummary.ifBlank { "checked" }
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    val showReturnPrimary = failoverState.activeBackupRelay.isNotBlank() &&
                        !failoverState.activeBackupRelay.equals(
                            TunnelFailoverController.RELIABLE_RELAY_ORDER.first(),
                            ignoreCase = true
                        )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        TextButton(
                            onClick = onRunRecoveryCheck,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("port_monitor_run_check_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.port_monitor_run_check_btn),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TextButton(
                            onClick = onSwitchBackupRelay,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("port_monitor_backup_relay_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.failover_switch_backup_btn),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        TextButton(
                            onClick = onToggleAlertSnooze,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("alerts_snooze_btn")
                        ) {
                            Text(
                                text = stringResource(
                                    if (snoozeSec > 0L) R.string.alerts_unmute_btn else R.string.alerts_snooze_1h_btn
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (snoozeSec > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                            )
                        }
                        TextButton(
                            onClick = onResetUptimeStats,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("port_stats_reset_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.port_stats_reset_btn),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (showReturnPrimary) {
                            TextButton(
                                onClick = onReturnToPrimaryRelay,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("failover_return_primary_btn")
                            ) {
                                Text(
                                    text = stringResource(R.string.failover_return_primary_btn),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    // Background port check interval picker (30s / 45s / 2m / 5m)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.testTag("port_monitor_interval_row")
                    ) {
                        Text(
                            text = stringResource(R.string.port_monitor_interval_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .padding(end = 2.dp)
                        )
                        LocalPortMonitor.MONITOR_INTERVAL_OPTIONS.forEach { (ms, label) ->
                            FilterChip(
                                selected = monitorIntervalMs == ms,
                                onClick = { onSelectInterval(ms) },
                                label = {
                                    Text(
                                        text = label,
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.5.sp,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("port_monitor_interval_$ms")
                            )
                        }
                    }
                }
            }

            // Quick Termux service preset chips (dsh, Node, Python, SSH)
            Text(
                text = stringResource(R.string.port_monitor_presets_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("port_monitor_presets_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LocalPortMonitor.SERVICE_PRESETS, key = { it.port }) { preset ->
                    val alreadyAdded = ports.any { it.port == preset.port }
                    FilterChip(
                        selected = alreadyAdded,
                        onClick = { onAddPreset(preset) },
                        label = {
                            Text(
                                text = "${preset.shortName} :${preset.port}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("port_monitor_preset_${preset.port}")
                    )
                }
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
            ports.forEachIndexed { index, entry ->
                val result = results[entry.port]
                PortMonitorStatusRow(
                    entry = entry,
                    result = result,
                    failureState = failureStates[entry.port],
                    uptime = uptimeStats[entry.port],
                    isProbing = isProbing && result == null,
                    canMoveUp = index > 0,
                    canMoveDown = index < ports.lastIndex,
                    onMoveUp = { onMovePort(index, index - 1) },
                    onMoveDown = { onMovePort(index, index + 1) },
                    onRestartNow = { onRestartPortNow(entry) },
                    onCopyUrl = { onCopyPortUrl(entry.port) },
                    onUpdateEntry = onUpdatePort,
                    onResumeAutoRestart = { onResumePort(entry.port) },
                    onRemove = { onRemovePort(entry.port) }
                )
            }

            // Shareable summary, safe JSON export/import & collapsible Recovery History
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(
                    onClick = onShareSummary,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("port_monitor_share_summary_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.port_monitor_share_summary),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onExportJson,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("port_json_export_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = stringResource(R.string.port_json_export_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onOpenImportJson,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("port_json_import_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = stringResource(R.string.port_json_import_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                if (recoveryHistory.isNotEmpty()) {
                    TextButton(
                        onClick = { showHistory = !showHistory },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("port_monitor_history_toggle_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.port_monitor_history_header, recoveryHistory.size),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                    TextButton(
                        onClick = onClearHistory,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("port_monitor_history_clear_btn")
                    ) {
                        Text(
                            text = stringResource(R.string.port_monitor_history_clear),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            if (showHistory && recoveryHistory.isNotEmpty()) {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("port_monitor_recovery_history_list"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    recoveryHistory.take(5).forEach { rec ->
                        val outcomeColor = if (rec.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        val outcomeText = if (rec.success) "OK" else "FAIL"
                        val modeText = if (rec.manual) "MANUAL" else "AUTO"
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.35f)
                        ) {
                            Text(
                                text = "[${timeFmt.format(Date(rec.timestampMs))}] :${rec.port} $outcomeText ($modeText) — ${rec.detail}",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = outcomeColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortMonitorStatusRow(
    entry: MonitoredPortEntry,
    result: PortProbeResult?,
    failureState: PortFailureState?,
    uptime: PortUptimeStats?,
    isProbing: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRestartNow: () -> Unit,
    onCopyUrl: () -> Unit,
    onUpdateEntry: (MonitoredPortEntry) -> Unit,
    onResumeAutoRestart: () -> Unit,
    onRemove: () -> Unit
) {
    var expandedConfig by remember(entry.port) { mutableStateOf(false) }
    var labelDraft by remember(entry.port, entry.label) { mutableStateOf(entry.label) }
    var healthPathDraft by remember(entry.port, entry.healthPath) { mutableStateOf(entry.healthPath) }
    var notesDraft by remember(entry.port, entry.notes) { mutableStateOf(entry.notes) }
    var cmdDraft by remember(entry.port, entry.restartCommand) { mutableStateOf(entry.restartCommand) }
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
    val normalizedPath = LocalPortMonitor.normalizeHealthPath(entry.healthPath)
    val detailText = when (state) {
        PortProbeState.CHECKING -> "Probing http://127.0.0.1:${entry.port}${normalizedPath.ifEmpty { "/" }}…"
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
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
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
                        if (normalizedPath.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = normalizedPath,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (failureState?.isPaused == true) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.port_monitor_paused_badge,
                                        failureState.consecutiveFailures,
                                        LocalPortMonitor.MAX_CONSECUTIVE_FAILURES
                                    ),
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    maxLines = 1
                                )
                            }
                        } else if (entry.autoRestart && entry.restartCommand.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = stringResource(R.string.port_monitor_auto_badge),
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                    maxLines = 1
                                )
                            }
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
                    if (entry.notes.isNotBlank()) {
                        Text(
                            text = entry.notes,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("port_notes_${entry.port}")
                        )
                    }
                    val uptimePct = uptime?.uptimePercent
                    if (uptime != null && uptimePct != null) {
                        val seenFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
                        val uptimeLine = if (uptime.lastOnlineAtMs != null) {
                            stringResource(
                                R.string.port_uptime_line,
                                uptimePct,
                                uptime.onlineProbes,
                                uptime.totalProbes,
                                seenFmt.format(Date(uptime.lastOnlineAtMs))
                            )
                        } else {
                            stringResource(
                                R.string.port_uptime_never_seen,
                                uptimePct,
                                uptime.onlineProbes,
                                uptime.totalProbes
                            )
                        }
                        Text(
                            text = uptimeLine,
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            color = if (uptimePct >= 80) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("port_uptime_${entry.port}")
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (entry.restartCommand.isNotBlank()) {
                            TextButton(
                                onClick = onRestartNow,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("port_monitor_restart_now_${entry.port}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.size(3.dp))
                                Text(
                                    text = stringResource(R.string.port_monitor_restart_now_btn),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (failureState?.isPaused == true) {
                            TextButton(
                                onClick = onResumeAutoRestart,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("port_monitor_resume_${entry.port}")
                            ) {
                                Text(
                                    text = stringResource(R.string.port_monitor_resume_btn),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = { expandedConfig = !expandedConfig },
                    modifier = Modifier.testTag("port_monitor_config_${entry.port}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.port_monitor_auto_restart_label),
                        tint = if (entry.autoRestart) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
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

            if (expandedConfig) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (canMoveUp || canMoveDown) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Order:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(
                                onClick = onMoveUp,
                                enabled = canMoveUp,
                                modifier = Modifier.testTag("port_monitor_move_up_${entry.port}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = stringResource(R.string.port_monitor_move_up_desc, entry.port),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = onMoveDown,
                                enabled = canMoveDown,
                                modifier = Modifier.testTag("port_monitor_move_down_${entry.port}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDownward,
                                    contentDescription = stringResource(R.string.port_monitor_move_down_desc, entry.port),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = labelDraft,
                        onValueChange = {
                            labelDraft = it.take(32)
                            onUpdateEntry(
                                entry.copy(
                                    label = it.trim().take(32),
                                    healthPath = healthPathDraft,
                                    notes = notesDraft,
                                    restartCommand = cmdDraft.trim()
                                )
                            )
                        },
                        label = { Text(stringResource(R.string.port_monitor_edit_label), maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("port_monitor_edit_label_${entry.port}")
                    )
                    OutlinedTextField(
                        value = healthPathDraft,
                        onValueChange = {
                            healthPathDraft = it.take(LocalPortMonitor.MAX_HEALTH_PATH_LENGTH)
                            onUpdateEntry(
                                entry.copy(
                                    label = labelDraft.trim(),
                                    healthPath = it,
                                    notes = notesDraft,
                                    restartCommand = cmdDraft.trim()
                                )
                            )
                        },
                        label = { Text(stringResource(R.string.port_monitor_health_path_label), maxLines = 1) },
                        placeholder = { Text(stringResource(R.string.port_monitor_health_path_placeholder)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("port_monitor_health_path_${entry.port}")
                    )
                    OutlinedTextField(
                        value = notesDraft,
                        onValueChange = {
                            notesDraft = it.take(LocalPortMonitor.MAX_NOTES_LENGTH)
                            onUpdateEntry(
                                entry.copy(
                                    label = labelDraft.trim(),
                                    healthPath = healthPathDraft,
                                    notes = it,
                                    restartCommand = cmdDraft.trim()
                                )
                            )
                        },
                        label = { Text(stringResource(R.string.port_monitor_notes_label), maxLines = 1) },
                        placeholder = { Text(stringResource(R.string.port_monitor_notes_placeholder)) },
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("port_monitor_notes_input_${entry.port}")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.port_monitor_auto_restart_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Switch(
                            checked = entry.autoRestart,
                            onCheckedChange = { enabled ->
                                onUpdateEntry(
                                    entry.copy(
                                        label = labelDraft.trim(),
                                        healthPath = healthPathDraft,
                                        notes = notesDraft,
                                        autoRestart = enabled,
                                        restartCommand = cmdDraft.trim()
                                    )
                                )
                            },
                            modifier = Modifier.testTag("port_monitor_autorestart_switch_${entry.port}")
                        )
                    }
                    OutlinedTextField(
                        value = cmdDraft,
                        onValueChange = {
                            cmdDraft = it
                            onUpdateEntry(
                                entry.copy(
                                    label = labelDraft.trim(),
                                    healthPath = healthPathDraft,
                                    notes = notesDraft,
                                    restartCommand = it.trim()
                                )
                            )
                        },
                        label = { Text(stringResource(R.string.port_monitor_restart_cmd_label), maxLines = 1) },
                        placeholder = { Text(stringResource(R.string.port_monitor_restart_cmd_placeholder)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("port_monitor_restart_cmd_${entry.port}")
                    )
                }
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
