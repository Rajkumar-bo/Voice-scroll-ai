package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.automation.GeminiConnectStage
import com.example.automation.ClaudeWebConnectorAutomator
import com.example.automation.GeminiWebConnectorAutomator
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AuthMode
import com.example.data.DeviceReadiness
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TunnelStatus
import com.example.mcp.ClientConfigGenerator
import com.example.mcp.UniversalSshTunnelClient
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassInnerPanelColor

private enum class AiConnectorClient(
    val id: String,
    val label: String,
    val emoji: String,
    val subtitle: String,
    val externalUrl: String? = null,
    val externalLabelRes: Int? = null,
    val requiresPublicHttpsByDefault: Boolean = false
) {
    CLAUDE(
        id = "claude",
        label = "Claude",
        emoji = "🧠",
        subtitle = "Claude.ai Web & Mobile • Desktop • Code CLI",
        externalUrl = ClientConfigGenerator.CLAUDE_CONNECTOR_URL,
        externalLabelRes = R.string.ai_connectors_open_claude,
        requiresPublicHttpsByDefault = true
    ),
    GEMINI(
        id = "gemini",
        label = "Gemini",
        emoji = "✨",
        subtitle = "Gemini Web / Connected Apps • Gemini CLI",
        externalUrl = ClientConfigGenerator.GEMINI_APP_URL,
        externalLabelRes = R.string.ai_connectors_open_gemini,
        requiresPublicHttpsByDefault = true
    ),
    CHATGPT(
        id = "chatgpt",
        label = "ChatGPT",
        emoji = "💬",
        subtitle = "ChatGPT Apps & Connectors (Developer Mode)",
        externalUrl = ClientConfigGenerator.CHATGPT_CONNECTORS_URL,
        externalLabelRes = R.string.ai_connectors_open_chatgpt,
        requiresPublicHttpsByDefault = true
    ),
    CURSOR(
        id = "cursor",
        label = "Cursor",
        emoji = "⚡",
        subtitle = "Cursor IDE • ~/.cursor/mcp.json",
        requiresPublicHttpsByDefault = false
    ),
    VSCODE(
        id = "vscode",
        label = "VS Code",
        emoji = "💻",
        subtitle = "VS Code / Copilot • .vscode/mcp.json",
        requiresPublicHttpsByDefault = false
    ),
    WINDSURF(
        id = "windsurf",
        label = "Windsurf",
        emoji = "🌊",
        subtitle = "Windsurf Cascade • mcp_config.json",
        requiresPublicHttpsByDefault = false
    ),
    OTHER(
        id = "other",
        label = "Other / CLI",
        emoji = "🔗",
        subtitle = "Any MCP Client • SSE • curl • ADB USB",
        requiresPublicHttpsByDefault = false
    )
}

@Composable
fun AiClientConnectorsCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    readiness: DeviceReadiness,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleServer: () -> Unit,
    onStartHttpsTunnel: () -> Unit,
    onOpenAuthSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedClientIdx by rememberSaveable { mutableIntStateOf(0) }
    var claudeSubTab by rememberSaveable { mutableIntStateOf(0) }
    var geminiSubTab by rememberSaveable { mutableIntStateOf(0) }
    var otherSubTab by rememberSaveable { mutableIntStateOf(0) }

    val selectedClient = AiConnectorClient.entries.getOrElse(selectedClientIdx) { AiConnectorClient.CLAUDE }
    val universalUrl = remember(config, stats.localIp, stats.liveTunnelUrl) {
        ClientConfigGenerator.universalMcpUrl(config, stats.localIp, stats.liveTunnelUrl)
    }
    val sseUrl = remember(config, stats.localIp, stats.liveTunnelUrl) {
        ClientConfigGenerator.claudeSseUrl(config, stats.localIp, stats.liveTunnelUrl)
    }
    val isHttpsLive = remember(config, stats.liveTunnelUrl) {
        config.hasPublicHttpsUrl(stats.liveTunnelUrl)
    }
    val isTunnelConnecting = stats.tunnelStatus == TunnelStatus.CONNECTING
    val isTunnelError = stats.tunnelStatus == TunnelStatus.ERROR
    val guidesById = remember(config, stats.localIp, stats.liveTunnelUrl) {
        ClientConfigGenerator.buildClientGuides(config, stats.localIp, stats.liveTunnelUrl)
            .associateBy { it.id }
    }

    val activeGuide = remember(selectedClient, claudeSubTab, geminiSubTab, otherSubTab, guidesById) {
        when (selectedClient) {
            AiConnectorClient.CLAUDE -> when (claudeSubTab) {
                0 -> guidesById["claude_ai"]
                1 -> guidesById["claude_desktop_native"]
                2 -> guidesById["claude_code"]
                else -> guidesById["claude_desktop_bridge"]
            }
            AiConnectorClient.GEMINI -> when (geminiSubTab) {
                0 -> guidesById["gemini_app"]
                else -> guidesById["gemini_cli"]
            }
            AiConnectorClient.CHATGPT -> guidesById["chatgpt"]
            AiConnectorClient.CURSOR -> guidesById["cursor"]
            AiConnectorClient.VSCODE -> guidesById["vscode"]
            AiConnectorClient.WINDSURF -> guidesById["windsurf"]
            AiConnectorClient.OTHER -> when (otherSubTab) {
                0 -> guidesById["universal_single_url"]
                1 -> guidesById["direct_auth_url"]
                2 -> guidesById["cursor_curl"]
                else -> guidesById["adb_usb_reverse"]
            }
        }
    }

    val accentColor = when {
        isHttpsLive && stats.isRunning -> MaterialTheme.colorScheme.secondary
        isTunnelError -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 0)
            .card3DDepth(
                tiltMultiplier = 1.0f,
                cornerRadius = 22.dp,
                accentColor = accentColor
            )
            .testTag("ai_client_connectors_card"),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(accent = accentColor),
        border = glassBorderStroke(accent = accentColor, isHighlighted = isHttpsLive && stats.isRunning)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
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
                    Emoji3DAnimated(
                        emoji = "🔌",
                        size = 34.dp,
                        fontSize = 18.sp,
                        accentColor = accentColor
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.ai_connectors_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.ai_connectors_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = when {
                        isHttpsLive && stats.isRunning -> MaterialTheme.colorScheme.secondaryContainer
                        isTunnelError -> MaterialTheme.colorScheme.errorContainer
                        isTunnelConnecting -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = when {
                            isHttpsLive && stats.isRunning -> stringResource(R.string.ai_connectors_status_ready)
                            isTunnelError -> stringResource(R.string.ai_connectors_status_error)
                            isTunnelConnecting -> stringResource(R.string.ai_connectors_status_connecting)
                            else -> stringResource(R.string.ai_connectors_status_local)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            isHttpsLive && stats.isRunning -> MaterialTheme.colorScheme.onSecondaryContainer
                            isTunnelError -> MaterialTheme.colorScheme.onErrorContainer
                            isTunnelConnecting -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // 3-Step Readiness Strip (Accessibility → Server → Public HTTPS)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReadinessStepTile(
                    icon = Icons.Rounded.AccessibilityNew,
                    label = stringResource(R.string.ai_connectors_step_a11y),
                    statusText = stringResource(
                        if (readiness.accessibilityEnabled) R.string.ai_connectors_status_on
                        else R.string.ai_connectors_status_enable
                    ),
                    isOk = readiness.accessibilityEnabled,
                    isError = false,
                    isLoading = false,
                    onClick = onOpenAccessibilitySettings,
                    testTag = "ai_conn_step_a11y",
                    modifier = Modifier.weight(1f)
                )
                ReadinessStepTile(
                    icon = Icons.Rounded.Dns,
                    label = stringResource(R.string.ai_connectors_step_server),
                    statusText = stringResource(
                        if (stats.isRunning) R.string.ai_connectors_status_on
                        else R.string.ai_connectors_status_start
                    ),
                    isOk = stats.isRunning,
                    isError = false,
                    isLoading = false,
                    onClick = onToggleServer,
                    testTag = "ai_conn_step_server",
                    modifier = Modifier.weight(1f)
                )
                ReadinessStepTile(
                    icon = Icons.Rounded.Public,
                    label = stringResource(R.string.ai_connectors_step_https),
                    statusText = when {
                        isHttpsLive -> stringResource(R.string.ai_connectors_status_live)
                        isTunnelError -> stringResource(R.string.ai_connectors_status_error)
                        isTunnelConnecting -> stringResource(R.string.ai_connectors_status_connecting)
                        else -> stringResource(R.string.ai_connectors_status_start)
                    },
                    isOk = isHttpsLive,
                    isError = isTunnelError,
                    isLoading = isTunnelConnecting,
                    onClick = onStartHttpsTunnel,
                    testTag = "ai_conn_step_https",
                    modifier = Modifier.weight(1f)
                )
            }

            // Live tunnel progress / exact error message when not yet connected
            val liveTunnelNote = stats.tunnelError?.trim().orEmpty()
            AnimatedVisibility(visible = !isHttpsLive && liveTunnelNote.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isTunnelError) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isTunnelError) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isTunnelConnecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = liveTunnelNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isTunnelError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isTunnelError) {
                            CopyErrorIconButton(
                                title = "AI Connector Tunnel Error",
                                message = liveTunnelNote,
                                source = "AiClientConnectorsCard",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                testTag = "ai_connectors_copy_error_btn"
                            )
                        }
                    }
                }
            }

            // AI Client Selector Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiConnectorClient.entries.forEachIndexed { idx, client ->
                    FilterChip(
                        selected = selectedClientIdx == idx,
                        onClick = { selectedClientIdx = idx },
                        leadingIcon = {
                            Text(
                                text = client.emoji,
                                fontSize = 14.sp
                            )
                        },
                        label = {
                            Text(
                                text = client.label,
                                fontWeight = if (selectedClientIdx == idx) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .press3D()
                            .testTag("ai_connector_chip_${client.id}")
                    )
                }
            }

            // Active Client Detail Panel
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_connector_panel_${selectedClient.id}"),
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                border = glassBorderStroke(accent = accentColor, isHighlighted = isHttpsLive)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Emoji3DAnimated(
                            emoji = selectedClient.emoji,
                            size = 30.dp,
                            fontSize = 16.sp,
                            accentColor = accentColor
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeGuide?.clientName ?: selectedClient.label,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = activeGuide?.subtitle ?: selectedClient.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Sub-mode selector for Claude, Gemini, and Other
                    when (selectedClient) {
                        AiConnectorClient.CLAUDE -> {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val labels = listOf("Web/App", "Desktop", "CLI", "Bridge")
                                labels.forEachIndexed { idx, label ->
                                    SegmentedButton(
                                        selected = claudeSubTab == idx,
                                        onClick = { claudeSubTab = idx },
                                        shape = SegmentedButtonDefaults.itemShape(idx, labels.size),
                                        modifier = Modifier.testTag("ai_claude_subtab_$idx")
                                    ) {
                                        Text(label, maxLines = 1, fontSize = 11.5.sp, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        AiConnectorClient.GEMINI -> {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val labels = listOf("Gemini Web / App", "Gemini CLI")
                                labels.forEachIndexed { idx, label ->
                                    SegmentedButton(
                                        selected = geminiSubTab == idx,
                                        onClick = { geminiSubTab = idx },
                                        shape = SegmentedButtonDefaults.itemShape(idx, labels.size),
                                        modifier = Modifier.testTag("ai_gemini_subtab_$idx")
                                    ) {
                                        Text(label, maxLines = 1, fontSize = 11.5.sp, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        AiConnectorClient.OTHER -> {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val labels = listOf("URL", "SSE", "curl", "USB")
                                labels.forEachIndexed { idx, label ->
                                    SegmentedButton(
                                        selected = otherSubTab == idx,
                                        onClick = { otherSubTab = idx },
                                        shape = SegmentedButtonDefaults.itemShape(idx, labels.size),
                                        modifier = Modifier.testTag("ai_other_subtab_$idx")
                                    ) {
                                        Text(label, maxLines = 1, fontSize = 11.5.sp, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        else -> Unit
                    }

                    // Auth mode status pill (clickable to jump to Security / Auth settings)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onOpenAuthSettings),
                        shape = MaterialTheme.shapes.small,
                        color = if (config.authMode == AuthMode.OPEN_LAN) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (config.authMode == AuthMode.OPEN_LAN) Icons.Rounded.Lock else Icons.Rounded.VpnKey,
                                contentDescription = null,
                                tint = if (config.authMode == AuthMode.OPEN_LAN) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    when (config.authMode) {
                                        AuthMode.OPEN_LAN -> R.string.ai_connectors_auth_nokey
                                        AuthMode.BEARER_TOKEN -> R.string.ai_connectors_auth_bearer
                                        AuthMode.OAUTH_2_1 -> R.string.ai_connectors_auth_oauth
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Honest URL lifetime badge so users know how long this HTTPS URL stays valid
                    if (isHttpsLive) {
                        val durability = remember(config, stats.liveTunnelUrl) {
                            config.endpointDurability(stats.liveTunnelUrl)
                        }
                        val lifetimeBadge = remember(stats.liveTunnelUrl, durability) {
                            UniversalSshTunnelClient.estimateSessionLifetimeBadge(
                                publicUrl = stats.liveTunnelUrl.ifBlank { config.effectiveBaseUrl(stats.localIp, stats.liveTunnelUrl) },
                                isPermanent = !durability.isTemporary
                            )
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (!durability.isTemporary) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_connector_url_lifetime_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = if (!durability.isTemporary) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = stringResource(R.string.ai_connectors_url_lifetime_label, lifetimeBadge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // HTTPS Warning if this client requires public HTTPS and tunnel isn't live
                    if (selectedClient.requiresPublicHttpsByDefault && !isHttpsLive &&
                        !(selectedClient == AiConnectorClient.CLAUDE && claudeSubTab != 0) &&
                        !(selectedClient == AiConnectorClient.GEMINI && geminiSubTab != 0)
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.ai_connectors_https_missing_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Button(
                                    onClick = onStartHttpsTunnel,
                                    enabled = !isTunnelConnecting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_connector_start_https_btn")
                                ) {
                                    if (isTunnelConnecting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(
                                            if (isTunnelConnecting) R.string.claude_https_connecting_btn
                                            else R.string.ai_connectors_start_https_cta
                                        )
                                    )
                                }
                            }
                        }
                    }

                    // Numbered Step-by-Step Setup Instructions
                    val steps = activeGuide?.steps.orEmpty()
                    if (steps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            steps.forEachIndexed { idx, step ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }
                                    Text(
                                        text = step,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // Copyable Config Snippet / URL Box
                    val snippetLabel = activeGuide?.snippetLabel ?: "MCP URL"
                    val snippetContent = if (selectedClient == AiConnectorClient.OTHER && otherSubTab == 1) {
                        sseUrl
                    } else {
                        activeGuide?.snippetContent ?: universalUrl
                    }
                    val displaySnippetLabel = if (selectedClient == AiConnectorClient.OTHER && otherSubTab == 1) {
                        stringResource(R.string.ai_connectors_sse_label)
                    } else {
                        snippetLabel.uppercase()
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            1.dp,
                            if (isHttpsLive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = displaySnippetLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        copyConnectorText(context, snippetLabel, snippetContent)
                                        val isUrlOnly = snippetContent.startsWith("http")
                                        val toastMsg = if (isUrlOnly && !isHttpsLive) {
                                            context.getString(R.string.universal_mcp_copied_local_warning_toast)
                                        } else {
                                            context.getString(R.string.ai_connectors_copied_snippet, snippetLabel)
                                        }
                                        Toast.makeText(
                                            context,
                                            toastMsg,
                                            if (isUrlOnly && !isHttpsLive) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier.testTag("ai_connector_copy_snippet_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy $snippetLabel",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Text(
                                text = snippetContent,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Bearer Token row when Bearer Auth is active
                    if (config.authMode == AuthMode.BEARER_TOKEN) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.ai_connectors_bearer_label),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = config.bearerToken,
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyConnectorText(context, "Bearer Token", config.bearerToken)
                                        Toast.makeText(context, "Bearer token copied", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.testTag("ai_connector_copy_token_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = stringResource(R.string.ai_connectors_copy_token),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Primary Actions: Copy URL/Config + Open External Client
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isSnippetMultiline = snippetContent.contains('\n') || snippetContent.startsWith("claude ") || snippetContent.startsWith("adb ")
                        Button(
                            onClick = {
                                val labelToCopy = if (isSnippetMultiline) snippetLabel else "${selectedClient.label} MCP URL"
                                copyConnectorText(context, labelToCopy, snippetContent)
                                val msg = if (!isSnippetMultiline && !isHttpsLive) {
                                    context.getString(R.string.universal_mcp_copied_local_warning_toast)
                                } else {
                                    context.getString(R.string.ai_connectors_copied_snippet, labelToCopy)
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .press3D()
                                .testTag("ai_connector_primary_copy_btn"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (isSnippetMultiline) R.string.ai_connectors_copy_snippet
                                    else R.string.ai_connectors_copy_url
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val extUrl = selectedClient.externalUrl
                        val extLabelRes = selectedClient.externalLabelRes
                        if (extUrl != null && extLabelRes != null) {
                            OutlinedButton(
                                onClick = {
                                    val opened = runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(extUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        context.startActivity(intent)
                                        true
                                    }.getOrDefault(false)
                                    if (!opened) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.ai_connectors_open_failed),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .press3D()
                                    .testTag("ai_connector_open_client_btn"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = stringResource(extLabelRes),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(5.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Special Gemini Web Auto-Connect Button (1-tap workflow)
                    if (selectedClient == AiConnectorClient.GEMINI && geminiSubTab == 0) {
                        val autoConnectProgress by GeminiWebConnectorAutomator.progress.collectAsStateWithLifecycle()
                        val isAutoConnecting = autoConnectProgress.isRunning

                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = {
                                if (isAutoConnecting) {
                                    GeminiWebConnectorAutomator.cancel()
                                    Toast.makeText(context, "Cancelled Gemini auto-connect", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, R.string.gemini_auto_connect_starting, Toast.LENGTH_SHORT).show()
                                    GeminiWebConnectorAutomator.launchAutoConnect(context, config, stats) { res ->
                                        val toastText = if (res.success) {
                                            context.getString(R.string.gemini_auto_connect_success_toast)
                                        } else {
                                            res.message
                                        }
                                        Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .blenderKeycapButton(cornerRadius = 24.dp, extrusionDp = 3.5.dp)
                                .testTag("gemini_auto_connect_btn"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isAutoConnecting) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            if (isAutoConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onTertiary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoMode,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isAutoConnecting) {
                                    "${autoConnectProgress.stage.emoji} ${autoConnectProgress.stage.label} (${(autoConnectProgress.progressPercent * 100).toInt()}%)"
                                } else {
                                    stringResource(R.string.gemini_auto_connect_btn)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Special Claude.ai Web Auto-Connect Button (1-tap workflow)
                    if (selectedClient == AiConnectorClient.CLAUDE && claudeSubTab == 0) {
                        val claudeAutoConnectProgress by ClaudeWebConnectorAutomator.progress.collectAsStateWithLifecycle()
                        val isClaudeAutoConnecting = claudeAutoConnectProgress.isRunning

                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = {
                                if (isClaudeAutoConnecting) {
                                    ClaudeWebConnectorAutomator.cancel()
                                    Toast.makeText(context, "Cancelled Claude auto-connect", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, R.string.claude_auto_connect_starting, Toast.LENGTH_SHORT).show()
                                    ClaudeWebConnectorAutomator.launchAutoConnect(context, config, stats) { res ->
                                        val toastText = if (res.success) {
                                            context.getString(R.string.claude_auto_connect_success_toast)
                                        } else {
                                            res.message
                                        }
                                        Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .blenderKeycapButton(cornerRadius = 24.dp, extrusionDp = 3.5.dp)
                                .testTag("claude_auto_connect_btn"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isClaudeAutoConnecting) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            if (isClaudeAutoConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onTertiary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoMode,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isClaudeAutoConnecting) {
                                    "${claudeAutoConnectProgress.stage.emoji} ${claudeAutoConnectProgress.stage.label} (${(claudeAutoConnectProgress.progressPercent * 100).toInt()}%)"
                                } else {
                                    stringResource(R.string.claude_auto_connect_btn)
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

@Composable
private fun ReadinessStepTile(
    icon: ImageVector,
    label: String,
    statusText: String,
    isOk: Boolean,
    isError: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val bgColor: Color
    val fgColor: Color
    val borderColor: Color
    when {
        isOk -> {
            bgColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            fgColor = MaterialTheme.colorScheme.secondary
            borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
        }
        isError -> {
            bgColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
            fgColor = MaterialTheme.colorScheme.error
            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
        }
        isLoading -> {
            bgColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
            fgColor = MaterialTheme.colorScheme.tertiary
            borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        }
        else -> {
            bgColor = MaterialTheme.colorScheme.surfaceContainerLow
            fgColor = MaterialTheme.colorScheme.onSurfaceVariant
            borderColor = MaterialTheme.colorScheme.outlineVariant
        }
    }

    Surface(
        modifier = modifier
            .heightIn(min = 58.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .press3D()
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when {
                    isLoading -> CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 2.dp,
                        color = fgColor
                    )
                    isOk -> Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(14.dp)
                    )
                    else -> Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = fgColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = fgColor,
                    maxLines = 1
                )
            }
            Text(
                text = label,
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun copyConnectorText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
