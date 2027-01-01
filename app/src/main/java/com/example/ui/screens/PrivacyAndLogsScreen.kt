package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AuditLogEntry
import com.example.data.PiiCategory
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TelemetryEventLog
import com.example.data.TelemetryLogCategory
import com.example.security.PiiPrivacyEngine
import com.example.ui.PrivacySandboxState
import com.example.ui.components.AnimatedContent3D
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.LiquidBottomTab
import com.example.ui.components.LiquidBottomTabs
import com.example.ui.components.SecurityShield3DPrism
import com.example.ui.components.card3DDepth
import com.example.ui.components.entrance3D
import com.example.ui.components.floating3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrivacyAndLogsScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    sandbox: PrivacySandboxState,
    auditLogs: List<AuditLogEntry>,
    telemetryLogs: List<TelemetryEventLog> = emptyList(),
    tunnelEventCount: Int = 0,
    gestureTraceCount: Int = 0,
    isExportingDiagnostics: Boolean = false,
    activeSessionCount: Int,
    onOpenSecurityVault: () -> Unit,
    onOpenTelemetryLogs: (TelemetryLogCategory?) -> Unit = {},
    onExportDiagnosticArchive: () -> Unit = {},
    onTogglePrivacy: (Boolean) -> Unit,
    onToggleRestoreOnType: (Boolean) -> Unit,
    onToggleCategory: (PiiCategory) -> Unit,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onSandboxInputChange: (String) -> Unit,
    onClearVault: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
        ) {
            // Direct Launch Banner for Dedicated Security & Token Management Screen
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                    .entrance3D(index = 0)
                    .card3DDepth(
                        tiltMultiplier = 0.85f,
                        cornerRadius = 14.dp,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    .press3D()
                    .clickable(onClick = onOpenSecurityVault)
                    .testTag("privacy_open_security_vault"),
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(
                    base = MaterialTheme.colorScheme.primaryContainer,
                    accent = MaterialTheme.colorScheme.primary
                ),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary, isHighlighted = true)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Emoji3DAnimated(
                        emoji = "🔐",
                        size = 32.dp,
                        fontSize = 16.sp,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "OAuth 2.1 Security & Token Vault",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Client credentials, scopes & $activeSessionCount active ${if (activeSessionCount == 1) "session" else "sessions"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "Open Security and Token Management",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Direct Launch Banner for Dedicated Telemetry, Alert & Retry Logs Screen
            val wsDropLogsCount = remember(telemetryLogs) {
                telemetryLogs.count { it.category == TelemetryLogCategory.WS_RECONNECT }
            }
            val warningLogsCount = remember(telemetryLogs) {
                telemetryLogs.count { it.category == TelemetryLogCategory.WARNING_ALERT }
            }
            val retryLogsCount = remember(telemetryLogs) {
                telemetryLogs.count { it.category == TelemetryLogCategory.MACRO_RETRY }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .entrance3D(index = 1)
                    .card3DDepth(
                        tiltMultiplier = 0.85f,
                        cornerRadius = 14.dp,
                        accentColor = MaterialTheme.colorScheme.secondary
                    )
                    .press3D()
                    .clickable { onOpenTelemetryLogs(null) }
                    .testTag("privacy_open_telemetry_logs"),
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(
                    base = MaterialTheme.colorScheme.secondaryContainer,
                    accent = MaterialTheme.colorScheme.secondary
                ),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary, isHighlighted = true)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Emoji3DAnimated(
                        emoji = "📜",
                        size = 32.dp,
                        fontSize = 16.sp,
                        accentColor = MaterialTheme.colorScheme.secondary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.telemetry_logs_open_banner_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = stringResource(
                                R.string.telemetry_logs_open_banner_subtitle,
                                wsDropLogsCount,
                                warningLogsCount,
                                retryLogsCount
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = stringResource(R.string.telemetry_logs_open_banner_desc),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // One-Tap Redacted Diagnostic Archive JSON Export Banner
            val securityEventTotal = remember(auditLogs.size, telemetryLogs.size) {
                auditLogs.size + telemetryLogs.size
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                    .entrance3D(index = 2)
                    .card3DDepth(
                        tiltMultiplier = 0.85f,
                        cornerRadius = 14.dp,
                        accentColor = MaterialTheme.colorScheme.tertiary
                    )
                    .press3D()
                    .clickable(enabled = !isExportingDiagnostics, onClick = onExportDiagnosticArchive)
                    .testTag("export_diagnostic_archive_btn"),
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(
                    base = MaterialTheme.colorScheme.tertiaryContainer,
                    accent = MaterialTheme.colorScheme.tertiary
                ),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.tertiary, isHighlighted = true)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isExportingDiagnostics) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    } else {
                        Emoji3DAnimated(
                            emoji = "📦",
                            size = 32.dp,
                            fontSize = 16.sp,
                            accentColor = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.diag_export_banner_title),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                R.string.diag_export_banner_subtitle,
                                tunnelEventCount,
                                gestureTraceCount,
                                securityEventTotal
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = if (isExportingDiagnostics) {
                                stringResource(R.string.diag_export_banner_exporting)
                            } else {
                                stringResource(R.string.diag_export_banner_btn)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            LiquidBottomTabs(
                selectedTabIndex = { selectedSubTab },
                onTabSelected = { selectedSubTab = it },
                tabsCount = 2,
                accentColor = MaterialTheme.colorScheme.primary,
                capsuleHeight = 56.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                LiquidBottomTab(
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("subtab_privacy"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.Shield, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.tab_privacy_shield),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                LiquidBottomTab(
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("subtab_logs"),
                    icon = {
                        Icon(imageVector = Icons.Rounded.History, contentDescription = null)
                    },
                    label = {
                        Text(
                            text = "${stringResource(R.string.tab_audit_log)} (${auditLogs.size})",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            AnimatedContent3D(
                targetState = selectedSubTab,
                directionOf = { a, b -> b.compareTo(a) },
                label = "privacy_subtab_3d"
            ) { tab ->
                if (tab == 0) {
                    PrivacyShieldTab(
                        config = config,
                        stats = stats,
                        sandbox = sandbox,
                        onTogglePrivacy = onTogglePrivacy,
                        onToggleRestoreOnType = onToggleRestoreOnType,
                        onToggleCategory = onToggleCategory,
                        onAddKeyword = onAddKeyword,
                        onRemoveKeyword = onRemoveKeyword,
                        onSandboxInputChange = onSandboxInputChange,
                        onClearVault = onClearVault
                    )
                } else {
                    AuditLogTab(
                        logs = auditLogs,
                        isExportingDiagnostics = isExportingDiagnostics,
                        onExportDiagnosticArchive = onExportDiagnosticArchive,
                        onClearLogs = onClearLogs
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrivacyShieldTab(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    sandbox: PrivacySandboxState,
    onTogglePrivacy: (Boolean) -> Unit,
    onToggleRestoreOnType: (Boolean) -> Unit,
    onToggleCategory: (PiiCategory) -> Unit,
    onAddKeyword: (String) -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onSandboxInputChange: (String) -> Unit,
    onClearVault: () -> Unit
) {
    var keywordDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Master Shield Card
        item {
            val shieldAccent = if (config.privacy.enabled) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.tertiary
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance3D(index = 1)
                    .card3DDepth(
                        tiltMultiplier = 1.0f,
                        cornerRadius = 20.dp,
                        accentColor = shieldAccent
                    )
                    .glassPanelOverlay(cornerRadius = 20.dp, accentColor = shieldAccent),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(accent = shieldAccent),
                border = glassBorderStroke(
                    accent = shieldAccent,
                    isHighlighted = config.privacy.enabled
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            SecurityShield3DPrism(
                                isProtected = config.privacy.enabled,
                                modifier = Modifier
                                    .size(56.dp)
                                    .floating3D(amplitudeDp = 3.dp, maxRotationDeg = 5f)
                            )
                            Column {
                                Text("Local PII Privacy Mode", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "${stats.totalPiiRedactions} items redacted • ${PiiPrivacyEngine.vaultSize()} tokens in local vault",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = config.privacy.enabled,
                            onCheckedChange = onTogglePrivacy,
                            modifier = Modifier.testTag("privacy_master_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Restore Placeholders on Type", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Automatically substitutes [EMAIL_1] back to the real value on-device when an AI calls type_text.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.privacy.restoreOnType,
                            enabled = config.privacy.enabled,
                            onCheckedChange = onToggleRestoreOnType
                        )
                    }

                    OutlinedButton(
                        onClick = onClearVault,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Flush Session Vault")
                    }
                }
            }
        }

        // PII Category Toggles
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Protected PII Categories", style = MaterialTheme.typography.titleMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PiiCategory.entries.forEach { category ->
                            FilterChip(
                                selected = category in config.privacy.enabledCategories,
                                enabled = config.privacy.enabled,
                                onClick = { onToggleCategory(category) },
                                label = { Text(category.label) }
                            )
                        }
                    }
                }
            }
        }

        // Custom Secret Keywords
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Custom Secret Keywords", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Always mask specific names, internal project codenames, or passwords as [SECRET_N].",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = keywordDraft,
                            onValueChange = { keywordDraft = it },
                            placeholder = { Text("Add keyword to redact...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                if (keywordDraft.isNotBlank()) {
                                    onAddKeyword(keywordDraft)
                                    keywordDraft = ""
                                }
                            },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add keyword")
                        }
                    }

                    if (config.privacy.customKeywords.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            config.privacy.customKeywords.forEach { kw ->
                                InputChip(
                                    selected = true,
                                    onClick = { onRemoveKeyword(kw) },
                                    label = { Text(kw) },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove $kw",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Interactive Redaction & Restoration Sandbox
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp, accentColor = MaterialTheme.colorScheme.tertiary),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(accent = MaterialTheme.colorScheme.tertiary),
                border = glassBorderStroke(accent = MaterialTheme.colorScheme.tertiary)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Live Redaction Sandbox", style = MaterialTheme.typography.titleMedium)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = "${sandbox.redactionCount} masked",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = sandbox.sampleInput,
                        onValueChange = onSandboxInputChange,
                        label = { Text("Sample On-Screen Text") },
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("privacy_sandbox_input")
                    )

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = glassInnerPanelColor(),
                        border = glassBorderStroke(accent = MaterialTheme.colorScheme.tertiary)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "OUTBOUND TO AI (REDACTED)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = sandbox.redactedOutput,
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = glassInnerPanelColor(),
                        border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "LOCAL RESTORATION ON TYPE_TEXT",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = sandbox.restoredOutput,
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun AuditLogTab(
    logs: List<AuditLogEntry>,
    isExportingDiagnostics: Boolean,
    onExportDiagnosticArchive: () -> Unit,
    onClearLogs: () -> Unit
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Live JSON-RPC & Tool Activity",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconButton(
                    onClick = onExportDiagnosticArchive,
                    enabled = !isExportingDiagnostics,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("audit_export_diagnostics_btn")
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
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                TextButton(
                    onClick = onClearLogs,
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier.testTag("clear_logs_button")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.clear_logs))
                }
            }
        }

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "No MCP calls recorded yet",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Start the server, run a tool test, or send a prompt in the AI Agent tab to inspect live MCP traffic here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    AuditLogCard(
                        entry = entry,
                        formattedTime = timeFormatter.format(Date(entry.timestampMs))
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun AuditLogCard(entry: AuditLogEntry, formattedTime: String) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(
                cornerRadius = 16.dp,
                accentColor = if (entry.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
            .clickable { expanded = !expanded },
        shape = MaterialTheme.shapes.medium,
        colors = glassCardColors(
            accent = if (entry.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
        ),
        border = glassBorderStroke(
            accent = if (entry.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (entry.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (entry.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = entry.toolName ?: entry.method,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${entry.durationMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = entry.source,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                if (entry.piiRedactions > 0) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = "${entry.piiRedactions} PII masked",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                if (entry.estimatedTokensSaved > 0) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "~${entry.estimatedTokensSaved} tok saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Text(
                text = entry.responseSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) 12 else 2,
                overflow = TextOverflow.Ellipsis
            )

            AnimatedVisibility(visible = expanded) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = glassInnerPanelColor()
                ) {
                    Text(
                        text = "REQ: ${entry.requestSummary}\nRES: ${entry.responseSummary}",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp)
                    )
                }
            }
        }
    }
}
