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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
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
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppErrorCode
import com.example.data.DropIncidentRecord
import com.example.data.ReliabilitySelfTestReport
import com.example.data.SelfTestStepResult
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.mcp.CheckSeverity
import com.example.mcp.ConnectorClientProfile
import com.example.mcp.ConnectorHandshakeSimulator
import com.example.mcp.ConnectorSimulationReport
import com.example.mcp.DiagnosticPhase
import com.example.mcp.DiagnosticStepResult
import com.example.mcp.ParsedUrlSnapshot
import com.example.mcp.WebSocketPingState
import com.example.ui.ConnectorDiagnosticsUiState
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.Terminal3DWaveGrid
import com.example.ui.components.card3DDepth
import com.example.ui.components.depthLayer3D
import com.example.ui.components.entrance3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ConnectorDiagnosticsScreen(
    state: ConnectorDiagnosticsUiState,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    accessibilityEnabled: Boolean = false,
    wsPingState: WebSocketPingState = WebSocketPingState(),
    dropIncidents: List<DropIncidentRecord> = emptyList(),
    selfTestReport: ReliabilitySelfTestReport? = null,
    isRunningSelfTest: Boolean = false,
    onRunSelfTest: () -> Unit = {},
    onClearDropIncidents: () -> Unit = {},
    onOpenAccessibilitySettings: () -> Unit = {},
    onSelectProfile: (ConnectorClientProfile) -> Unit,
    onTargetUrlChange: (String) -> Unit,
    onRunSimulation: (Boolean) -> Unit,
    onSelectReport: (String) -> Unit,
    onClearReports: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val activeUniversalUrl = remember(config, stats.localIp, stats.liveTunnelUrl) {
        config.universalConnectorUrl(stats.localIp, stats.liveTunnelUrl)
    }
    val parsedSnapshot = remember(state.targetUrlInput) {
        ConnectorHandshakeSimulator.parseUrl(state.targetUrlInput)
    }
    var expandedStepId by rememberSaveable { mutableStateOf<String?>(null) }

    val reportCopiedToast = stringResource(R.string.connector_diag_report_copied)
    val traceCopiedToast = stringResource(R.string.connector_diag_trace_copied)

    fun copyToClipboard(label: String, text: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
        ) {
            DiagnosticsTopHeader(
                latestReport = state.latestReport,
                onCopyReport = {
                    val report = state.latestReport ?: return@DiagnosticsTopHeader
                    copyToClipboard("Connector Handshake Report", report.toCopyableReport(), reportCopiedToast)
                },
                onBack = onBack
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 0. Live Reliability Status + Fixed Connector URL + 5-Step Self-Test
                item(key = "live_reliability_card") {
                    LiveReliabilityStatusCard(
                        config = config,
                        stats = stats,
                        accessibilityEnabled = accessibilityEnabled,
                        activeUniversalUrl = activeUniversalUrl,
                        wsPingState = wsPingState,
                        selfTestReport = selfTestReport,
                        isRunningSelfTest = isRunningSelfTest,
                        onCopyConnectorUrl = {
                            copyToClipboard(
                                "Claude Connector URL",
                                activeUniversalUrl,
                                "Connector URL copied"
                            )
                        },
                        onCopySelfTestSummary = { reportSummary ->
                            copyToClipboard(
                                "Remote MCP Self-Test",
                                reportSummary,
                                reportCopiedToast
                            )
                        },
                        onRunSelfTest = onRunSelfTest,
                        onOpenAccessibilitySettings = onOpenAccessibilitySettings
                    )
                }

                // 0b. Last 10 Drops Log
                item(key = "last_10_drops_card") {
                    LastDropsIncidentCard(
                        incidents = dropIncidents,
                        onClearIncidents = onClearDropIncidents
                    )
                }

                // 1. Simulated Client Profile Selector
                item(key = "profile_selector") {
                    ProfileSelectorCard(
                        selectedProfile = state.selectedProfile,
                        onSelectProfile = onSelectProfile
                    )
                }

                // 2. Target URL Input + Live URI Parser + Run Button
                item(key = "url_target_card") {
                    TargetUrlAndRunCard(
                        targetUrl = state.targetUrlInput,
                        parsed = parsedSnapshot,
                        activeUniversalUrl = activeUniversalUrl,
                        config = config,
                        stats = stats,
                        isRunning = state.isRunning,
                        onTargetUrlChange = onTargetUrlChange,
                        onRunSimulation = onRunSimulation
                    )
                }

                // 3. Scorecard / Empty State
                val report = state.latestReport
                if (report == null) {
                    item(key = "empty_state_card") {
                        EmptyDiagnosticsStateCard()
                    }
                } else {
                    item(key = "scorecard_${report.id}") {
                        SimulationScorecardHeroCard(
                            report = report,
                            onCopyReport = {
                                copyToClipboard(
                                    "Connector Handshake Report",
                                    report.toCopyableReport(),
                                    reportCopiedToast
                                )
                            }
                        )
                    }

                    // 4. Phase Cards
                    DiagnosticPhase.entries.forEachIndexed { phaseIdx, phase ->
                        val phaseSteps = report.steps.filter { it.phase == phase }
                        if (phaseSteps.isNotEmpty()) {
                            item(key = "phase_${report.id}_${phase.name}") {
                                DiagnosticPhaseCard(
                                    phase = phase,
                                    phaseIndex = phaseIdx,
                                    steps = phaseSteps,
                                    expandedStepId = expandedStepId,
                                    onToggleExpand = { stepId ->
                                        expandedStepId = if (expandedStepId == stepId) null else stepId
                                    },
                                    onCopyTrace = { step ->
                                        val traceText = buildString {
                                            appendLine("=== ${step.title} [${step.severity.badge}] (${step.durationMs}ms) ===")
                                            appendLine(step.summary)
                                            if (!step.remediationHint.isNullOrBlank()) {
                                                appendLine("Fix: ${step.remediationHint}")
                                            }
                                            if (step.requestTrace.isNotBlank()) {
                                                appendLine()
                                                appendLine("--- REQUEST ---")
                                                appendLine(step.requestTrace)
                                            }
                                            if (step.responseTrace.isNotBlank()) {
                                                appendLine()
                                                appendLine("--- RESPONSE ---")
                                                appendLine(step.responseTrace)
                                            }
                                        }
                                        copyToClipboard(step.title, traceText, traceCopiedToast)
                                    }
                                )
                            }
                        }
                    }
                }

                // 5. Recent Simulation History Switcher
                if (state.recentReports.isNotEmpty()) {
                    item(key = "recent_runs") {
                        RecentReportsCard(
                            reports = state.recentReports,
                            activeReportId = state.latestReport?.id,
                            onSelectReport = onSelectReport,
                            onClearReports = onClearReports
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(Modifier.height(18.dp))
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsTopHeader(
    latestReport: ConnectorSimulationReport?,
    onCopyReport: () -> Unit,
    onBack: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = glassChromeContainerColor(),
        border = glassBorderStroke()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .press3D()
                    .testTag("connector_diag_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.connector_diag_back_desc)
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.connector_diag_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.connector_diag_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (latestReport != null) {
                IconButton(
                    onClick = onCopyReport,
                    modifier = Modifier
                        .press3D()
                        .testTag("connector_diag_copy_report_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.connector_diag_copy_report_desc),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileSelectorCard(
    selectedProfile: ConnectorClientProfile,
    onSelectProfile: (ConnectorClientProfile) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 0)
            .card3DDepth(tiltMultiplier = 0.7f, cornerRadius = 18.dp, accentColor = MaterialTheme.colorScheme.primary)
            .glassPanelOverlay(cornerRadius = 16.dp, accentColor = MaterialTheme.colorScheme.primary),
        shape = MaterialTheme.shapes.medium,
        color = glassCardContainerColor(accent = MaterialTheme.colorScheme.primary),
        border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.connector_diag_profile_header),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.primary
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConnectorClientProfile.entries.forEach { profile ->
                    FilterChip(
                        selected = profile == selectedProfile,
                        onClick = { onSelectProfile(profile) },
                        label = {
                            Text(
                                text = profile.displayName,
                                maxLines = 1,
                                fontSize = 12.sp
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("diag_profile_${profile.id}")
                    )
                }
            }
            Surface(
                shape = MaterialTheme.shapes.small,
                color = glassInnerPanelColor(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = selectedProfile.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "UA: ${selectedProfile.defaultUserAgent} • Redirect: ${selectedProfile.redirectUri}",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetUrlAndRunCard(
    targetUrl: String,
    parsed: ParsedUrlSnapshot,
    activeUniversalUrl: String,
    config: ServerConfig,
    stats: ServerRuntimeStats,
    isRunning: Boolean,
    onTargetUrlChange: (String) -> Unit,
    onRunSimulation: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 1)
            .card3DDepth(tiltMultiplier = 0.8f, cornerRadius = 18.dp, accentColor = MaterialTheme.colorScheme.secondary)
            .glassPanelOverlay(cornerRadius = 16.dp, accentColor = MaterialTheme.colorScheme.secondary),
        shape = MaterialTheme.shapes.medium,
        color = glassCardContainerColor(accent = MaterialTheme.colorScheme.secondary),
        border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.connector_diag_url_header),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (stats.isRunning) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                ) {
                    Text(
                        text = if (stats.isRunning) "SERVER LIVE :${config.port}" else "SERVER STOPPED",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stats.isRunning) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            OutlinedTextField(
                value = targetUrl,
                onValueChange = onTargetUrlChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("diag_target_url_input"),
                label = { Text(stringResource(R.string.connector_diag_url_label)) },
                placeholder = { Text(stringResource(R.string.connector_diag_url_placeholder)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                trailingIcon = {
                    if (targetUrl.isNotEmpty()) {
                        IconButton(onClick = { onTargetUrlChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.connector_diag_clear_url_desc)
                            )
                        }
                    }
                }
            )

            // Quick URL Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = targetUrl.trim() == activeUniversalUrl,
                    onClick = { onTargetUrlChange(activeUniversalUrl) },
                    label = { Text(stringResource(R.string.connector_diag_preset_active), fontSize = 11.5.sp) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("diag_preset_active_url")
                )
                val localhostPreset = "http://127.0.0.1:${config.port}/mcp"
                FilterChip(
                    selected = targetUrl.trim() == localhostPreset,
                    onClick = { onTargetUrlChange(localhostPreset) },
                    label = { Text(stringResource(R.string.connector_diag_preset_localhost, config.port), fontSize = 11.5.sp) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("diag_preset_localhost")
                )
                val localtPreset = "https://remote-mcp-demo.loca.lt/mcp"
                FilterChip(
                    selected = targetUrl.trim() == localtPreset,
                    onClick = { onTargetUrlChange(localtPreset) },
                    label = { Text(stringResource(R.string.connector_diag_preset_localt), fontSize = 11.5.sp) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("diag_preset_localt")
                )
                val badLanPreset = "http://${stats.localIp}:${config.port}/mcp"
                FilterChip(
                    selected = targetUrl.trim() == badLanPreset,
                    onClick = { onTargetUrlChange(badLanPreset) },
                    label = { Text(stringResource(R.string.connector_diag_preset_bad_http), fontSize = 11.5.sp) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("diag_preset_bad_http")
                )
            }

            // Live Parsed URI Breakdown
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    1.dp,
                    if (parsed.validSyntax) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!parsed.validSyntax) {
                        Text(
                            text = "URI Parse Error: ${parsed.errorDetail ?: "Invalid URL"}",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            UriBreakdownBadge(
                                label = "scheme",
                                value = parsed.scheme.uppercase(),
                                isGood = parsed.scheme == "https"
                            )
                            UriBreakdownBadge(
                                label = "host",
                                value = parsed.host,
                                isGood = !parsed.isLocalOrLan && !parsed.isTemporaryTunnel
                            )
                            UriBreakdownBadge(
                                label = "port",
                                value = parsed.port.toString(),
                                isGood = true
                            )
                            UriBreakdownBadge(
                                label = "path",
                                value = parsed.path,
                                isGood = parsed.path in setOf("/mcp", "/sse", "/")
                            )
                            UriBreakdownBadge(
                                label = "auth",
                                value = if (parsed.hasQueryToken) "?${parsed.tokenParamName}" else config.authMode.name,
                                isGood = true
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { onRunSimulation(!stats.isRunning) },
                enabled = !isRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .press3D()
                    .testTag("connector_diag_run_btn")
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.connector_diag_running_btn))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (stats.isRunning) R.string.connector_diag_run_btn
                            else R.string.connector_diag_start_run_btn
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun UriBreakdownBadge(
    label: String,
    value: String,
    isGood: Boolean
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isGood) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
        },
        border = BorderStroke(
            1.dp,
            if (isGood) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        )
    ) {
        Text(
            text = "$label=$value",
            fontFamily = MonoFontFamily,
            fontSize = 10.5.sp,
            color = if (isGood) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun EmptyDiagnosticsStateCard() {
    Floating3DDepthCard(
        modifier = Modifier.entrance3D(index = 2),
        accentColor = MaterialTheme.colorScheme.primary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Terminal3DWaveGrid(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.depthLayer3D(elevationLevel = 1.5f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NetworkCheck,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.connector_diag_empty_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = stringResource(R.string.connector_diag_empty_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SimulationScorecardHeroCard(
    report: ConnectorSimulationReport,
    onCopyReport: () -> Unit
) {
    val accent = severityColor(report.overallSeverity)
    Floating3DDepthCard(
        modifier = Modifier
            .entrance3D(index = 0)
            .testTag("connector_diag_scorecard"),
        accentColor = accent,
        borderColor = accent.copy(alpha = 0.65f),
        borderWidth = 1.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Terminal3DWaveGrid(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.5f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.connector_diag_scorecard_title),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = accent
                    )
                    Text(
                        text = "${report.profile.displayName} • ${report.totalDurationMs}ms",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                SeverityPill(severity = report.overallSeverity)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScoreMetricTile(
                    label = "PASS",
                    value = report.passCount.toString(),
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                ScoreMetricTile(
                    label = "WARN",
                    value = report.warnCount.toString(),
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
                ScoreMetricTile(
                    label = "FAIL",
                    value = report.failCount.toString(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                ScoreMetricTile(
                    label = "TOOLS",
                    value = if (report.toolCount > 0) report.toolCount.toString() else "—",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append("Auth: ${report.serverAuthMode.label}")
                        if (report.protocolVersion.isNotBlank()) {
                            append(" • MCP ${report.protocolVersion}")
                        }
                    },
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedButton(
                    onClick = onCopyReport,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("connector_diag_hero_copy_btn"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.copy), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ScoreMetricTile(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DiagnosticPhaseCard(
    phase: DiagnosticPhase,
    phaseIndex: Int,
    steps: List<DiagnosticStepResult>,
    expandedStepId: String?,
    onToggleExpand: (String) -> Unit,
    onCopyTrace: (DiagnosticStepResult) -> Unit
) {
    val phaseSeverity = when {
        steps.any { it.severity == CheckSeverity.FAIL } -> CheckSeverity.FAIL
        steps.any { it.severity == CheckSeverity.WARN } -> CheckSeverity.WARN
        else -> CheckSeverity.PASS
    }
    val phaseAccent = severityColor(phaseSeverity)
    val phaseIcon = when (phase) {
        DiagnosticPhase.URL_PARSING -> Icons.Rounded.Http
        DiagnosticPhase.OAUTH_EXCHANGE -> Icons.Rounded.Lock
        DiagnosticPhase.JSON_RPC_WIRE -> Icons.Rounded.Terminal
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = phaseIndex + 2)
            .card3DDepth(tiltMultiplier = 0.7f, cornerRadius = 18.dp, accentColor = phaseAccent)
            .glassPanelOverlay(cornerRadius = 16.dp, accentColor = phaseAccent),
        shape = MaterialTheme.shapes.medium,
        color = glassCardContainerColor(accent = phaseAccent),
        border = glassBorderStroke(accent = phaseAccent)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                    Icon(
                        imageVector = phaseIcon,
                        contentDescription = null,
                        tint = phaseAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = phase.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                SeverityPill(severity = phaseSeverity)
            }

            steps.forEach { step ->
                DiagnosticStepRow(
                    step = step,
                    isExpanded = expandedStepId == step.id,
                    onToggleExpand = { onToggleExpand(step.id) },
                    onCopyTrace = { onCopyTrace(step) }
                )
            }
        }
    }
}

@Composable
private fun DiagnosticStepRow(
    step: DiagnosticStepResult,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onCopyTrace: () -> Unit
) {
    val accent = severityColor(step.severity)
    val icon = when (step.severity) {
        CheckSeverity.PASS -> Icons.Rounded.CheckCircle
        CheckSeverity.WARN -> Icons.Rounded.WarningAmber
        CheckSeverity.FAIL -> Icons.Rounded.ErrorOutline
        CheckSeverity.SKIPPED -> Icons.Rounded.RemoveCircleOutline
    }
    val hasTrace = step.requestTrace.isNotBlank() || step.responseTrace.isNotBlank()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .let { mod ->
                if (hasTrace) {
                    mod
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onToggleExpand)
                } else {
                    mod
                }
            }
            .testTag("diag_step_${step.id}"),
        shape = MaterialTheme.shapes.small,
        color = glassInnerPanelColor(accent = accent),
        border = glassBorderStroke(accent = accent)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = step.severity.badge,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${step.durationMs}ms",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasTrace) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = stringResource(R.string.connector_diag_expand_trace),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Text(
                text = step.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!step.remediationHint.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.40f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = step.remediationHint,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isExpanded && hasTrace,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (step.requestTrace.isNotBlank()) {
                        WireTraceBlock(label = "REQUEST", content = step.requestTrace)
                    }
                    if (step.responseTrace.isNotBlank()) {
                        WireTraceBlock(label = "RESPONSE", content = step.responseTrace)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onCopyTrace,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("diag_copy_trace_${step.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.connector_diag_copy_trace), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WireTraceBlock(label: String, content: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = content,
                fontFamily = MonoFontFamily,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun RecentReportsCard(
    reports: List<ConnectorSimulationReport>,
    activeReportId: String?,
    onSelectReport: (String) -> Unit,
    onClearReports: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 16.dp),
        shape = MaterialTheme.shapes.medium,
        color = glassCardContainerColor(),
        border = glassBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.connector_diag_recent_header, reports.size),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onClearReports,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("connector_diag_clear_history_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.connector_diag_clear_history), fontSize = 12.sp)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                reports.forEach { item ->
                    val timeLabel = formatter.format(Date(item.startedAtMs))
                    FilterChip(
                        selected = item.id == activeReportId,
                        onClick = { onSelectReport(item.id) },
                        label = {
                            Text(
                                text = "${item.overallSeverity.badge} • ${item.profile.displayName} ($timeLabel)",
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("diag_history_${item.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun SeverityPill(severity: CheckSeverity) {
    val accent = severityColor(severity)
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
    ) {
        Text(
            text = severity.badge,
            fontFamily = MonoFontFamily,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun severityColor(severity: CheckSeverity): Color = when (severity) {
    CheckSeverity.PASS -> MaterialTheme.colorScheme.secondary
    CheckSeverity.WARN -> MaterialTheme.colorScheme.tertiary
    CheckSeverity.FAIL -> MaterialTheme.colorScheme.error
    CheckSeverity.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun LiveReliabilityStatusCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    accessibilityEnabled: Boolean,
    activeUniversalUrl: String,
    wsPingState: WebSocketPingState,
    selfTestReport: ReliabilitySelfTestReport?,
    isRunningSelfTest: Boolean,
    onCopyConnectorUrl: () -> Unit,
    onCopySelfTestSummary: (String) -> Unit,
    onRunSelfTest: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val accent = if (stats.isRunning && accessibilityEnabled) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }
    Floating3DDepthCard(
        modifier = Modifier
            .entrance3D(index = 0)
            .testTag("diagnostics_live_status_card"),
        accentColor = accent,
        borderColor = accent.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "LIVE DIAGNOSTICS & 5-STEP SELF-TEST",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = accent
            )

            // Server State, Accessibility State, Current WS Ping
            Surface(
                shape = MaterialTheme.shapes.small,
                color = glassInnerPanelColor(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DiagnosticKeyValueRow(
                        label = "Server state",
                        value = if (stats.isRunning) "ONLINE (port ${config.port})" else "STOPPED (port ${config.port})",
                        isGood = stats.isRunning
                    )
                    DiagnosticKeyValueRow(
                        label = "Accessibility state",
                        value = if (accessibilityEnabled) "ENABLED" else "OFF — Enable in Settings → Accessibility → Remote MCP",
                        isGood = accessibilityEnabled
                    )
                    val pingText = wsPingState.lastRttMs?.let { "${it}ms (${wsPingState.status.label})" }
                        ?: wsPingState.status.label
                    DiagnosticKeyValueRow(
                        label = "Current WS ping",
                        value = pingText,
                        isGood = wsPingState.lastRttMs != null && wsPingState.lastRttMs < 4000L
                    )
                }
            }

            if (!accessibilityEnabled) {
                OutlinedButton(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("diagnostics_enable_a11y_btn")
                ) {
                    Text(AppErrorCode.ACCESSIBILITY_DISABLED.formatMessage())
                }
            }

            // Fixed Tunnel / Connector URL + Copy button
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "FIXED CONNECTOR URL",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = activeUniversalUrl,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OutlinedButton(
                        onClick = onCopyConnectorUrl,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("diagnostics_copy_connector_url_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Copy connector URL")
                    }
                }
            }

            // Run self-test button
            Button(
                onClick = onRunSelfTest,
                enabled = !isRunningSelfTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .press3D()
                    .testTag("diagnostics_run_self_test_btn")
            ) {
                if (isRunningSelfTest) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Running 5-Step Self-Test...")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Run self-test")
                }
            }

            if (selfTestReport != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (selfTestReport.allPassed) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        }
                    ),
                    modifier = Modifier.testTag("diagnostics_self_test_results")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selfTestReport.allPassed) {
                                    "SELF-TEST: ALL 5 CHECKS PASS (${selfTestReport.totalDurationMs}ms)"
                                } else {
                                    "SELF-TEST: CHECK FAILED STEPS (${selfTestReport.totalDurationMs}ms)"
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selfTestReport.allPassed) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onCopySelfTestSummary(selfTestReport.toCopyableSummary()) },
                                modifier = Modifier.testTag("diagnostics_copy_self_test_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy self-test summary",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        selfTestReport.steps.forEach { step ->
                            SelfTestStepRow(step = step)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticKeyValueRow(
    label: String,
    value: String,
    isGood: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 10.dp)
        )
        Text(
            text = value,
            fontFamily = MonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isGood) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SelfTestStepRow(step: SelfTestStepResult) {
    val badgeColor = if (step.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diagnostics_self_test_step_${step.stepNumber}"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = badgeColor.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f))
        ) {
            Text(
                text = step.statusLabel,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${step.stepNumber}. ${step.title} (${step.durationMs}ms)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = step.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LastDropsIncidentCard(
    incidents: List<DropIncidentRecord>,
    onClearIncidents: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 16.dp)
            .testTag("diagnostics_last_10_drops_card"),
        shape = MaterialTheme.shapes.medium,
        color = glassCardContainerColor(),
        border = glassBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LAST 10 DROPS (${incidents.size})",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.primary
                )
                if (incidents.isNotEmpty()) {
                    TextButton(
                        onClick = onClearIncidents,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("diagnostics_clear_drops_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear drop history",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Clear", fontSize = 12.sp)
                    }
                }
            }

            if (incidents.isEmpty()) {
                Text(
                    text = "No connection or server drops recorded in this session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                incidents.forEach { incident ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "[${incident.formattedTimestamp()}] ${incident.errorCode.code} • ${incident.source}",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = incident.cause,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (incident.endpoint.isNotBlank()) {
                                Text(
                                    text = incident.endpoint,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
}
