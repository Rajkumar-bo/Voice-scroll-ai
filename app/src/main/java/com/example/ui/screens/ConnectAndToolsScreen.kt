package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AuthMode
import com.example.data.McpToolDescriptor
import com.example.data.OAuthAuthorizedClient
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.ToolCategory
import com.example.data.TunnelMode
import com.example.mcp.ClientConfigGenerator
import com.example.mcp.ClientGuideSnippet
import com.example.mcp.LoopbackTestResult
import com.example.mcp.McpToolRegistry
import com.example.ui.theme.MonoFontFamily

@Composable
fun ConnectAndToolsScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    authorizedClients: List<OAuthAuthorizedClient>,
    loopbackTest: LoopbackTestResult?,
    isRunningSelfTest: Boolean,
    toolTestOutput: Pair<String, String>?,
    onRunSelfTest: () -> Unit,
    onUpdatePort: (Int) -> Unit,
    onUpdateBindAll: (Boolean) -> Unit,
    onUpdateAuthMode: (AuthMode) -> Unit,
    onRegenerateToken: () -> Unit,
    onUpdateTunnel: (TunnelMode, String) -> Unit,
    onRevokeClient: (String) -> Unit,
    onTriggerOAuthDemo: () -> Unit,
    onUpdateApiKeys: (String, String, String, String) -> Unit,
    onToggleTool: (String, Boolean) -> Unit,
    onRunToolNow: (String, String) -> Unit,
    onDismissToolOutput: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current

    if (toolTestOutput != null) {
        AlertDialog(
            onDismissRequest = onDismissToolOutput,
            title = {
                Text(
                    text = "Tool Output: ${toolTestOutput.first}",
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Text(
                        text = toolTestOutput.second.take(2000),
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    copyText(context, toolTestOutput.first, toolTestOutput.second)
                    onDismissToolOutput()
                }) {
                    Text("Copy & Close")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissToolOutput) { Text("Close") }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                SegmentedButton(
                    selected = selectedSubTab == 0,
                    onClick = { selectedSubTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("subtab_clients")
                ) {
                    Text(stringResource(R.string.tab_clients))
                }
                SegmentedButton(
                    selected = selectedSubTab == 1,
                    onClick = { selectedSubTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("subtab_tools")
                ) {
                    Text("${stringResource(R.string.tab_tools)} (${McpToolRegistry.allTools.size})")
                }
            }

            if (selectedSubTab == 0) {
                ClientsAndTunnelTab(
                    config = config,
                    stats = stats,
                    authorizedClients = authorizedClients,
                    loopbackTest = loopbackTest,
                    isRunningSelfTest = isRunningSelfTest,
                    onRunSelfTest = onRunSelfTest,
                    onUpdatePort = onUpdatePort,
                    onUpdateBindAll = onUpdateBindAll,
                    onUpdateAuthMode = onUpdateAuthMode,
                    onRegenerateToken = onRegenerateToken,
                    onUpdateTunnel = onUpdateTunnel,
                    onRevokeClient = onRevokeClient,
                    onTriggerOAuthDemo = onTriggerOAuthDemo,
                    onUpdateApiKeys = onUpdateApiKeys
                )
            } else {
                McpToolsTab(
                    config = config,
                    onToggleTool = onToggleTool,
                    onRunToolNow = onRunToolNow
                )
            }
        }
    }
}

@Composable
private fun ClientsAndTunnelTab(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    authorizedClients: List<OAuthAuthorizedClient>,
    loopbackTest: LoopbackTestResult?,
    isRunningSelfTest: Boolean,
    onRunSelfTest: () -> Unit,
    onUpdatePort: (Int) -> Unit,
    onUpdateBindAll: (Boolean) -> Unit,
    onUpdateAuthMode: (AuthMode) -> Unit,
    onRegenerateToken: () -> Unit,
    onUpdateTunnel: (TunnelMode, String) -> Unit,
    onRevokeClient: (String) -> Unit,
    onTriggerOAuthDemo: () -> Unit,
    onUpdateApiKeys: (String, String, String, String) -> Unit
) {
    val context = LocalContext.current
    val guides = remember(config, stats.localIp) {
        ClientConfigGenerator.buildClientGuides(config, stats.localIp)
    }

    var portInput by remember(config.port) { mutableStateOf(config.port.toString()) }
    var publicUrlInput by remember(config.customPublicUrl) { mutableStateOf(config.customPublicUrl) }
    var claudeKeyInput by remember(config.claudeApiKey) { mutableStateOf(config.claudeApiKey) }
    var claudeModelInput by remember(config.claudeModel) { mutableStateOf(config.claudeModel) }
    var openAiKeyInput by remember(config.openAiApiKey) { mutableStateOf(config.openAiApiKey) }
    var openAiModelInput by remember(config.openAiModel) { mutableStateOf(config.openAiModel) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Loopback Self-Test Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Live MCP Protocol Verification", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Sends a real JSON-RPC 2.0 initialize & tools/list request to your local MCP server to verify connectivity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onRunSelfTest,
                        enabled = !isRunningSelfTest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("loopback_test_button")
                    ) {
                        if (isRunningSelfTest) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.run_self_test))
                    }
                    loopbackTest?.let { res ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (res.success) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (res.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (res.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = res.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (res.success) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Client Guides (Claude, ChatGPT, Gemini CLI, Cursor)
        item {
            Text(
                text = "AI Client Connectors (Claude, ChatGPT, Gemini, Cursor)",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        items(guides, key = { it.id }) { guide ->
            ClientGuideCard(guide = guide)
        }

        // Server Network, Auth & OAuth 2.1 Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Server Binding & OAuth 2.1 Security", style = MaterialTheme.typography.titleLarge)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) portInput = it },
                            label = { Text("HTTP Port") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { portInput.toIntOrNull()?.let(onUpdatePort) },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text("Apply Port")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Bind to Wi-Fi LAN (0.0.0.0)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Turn off to restrict server strictly to 127.0.0.1 (ADB / local tunnel)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.bindAllInterfaces,
                            onCheckedChange = onUpdateBindAll
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Authentication Mode", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AuthMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = config.authMode == mode,
                                    onClick = { onUpdateAuthMode(mode) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        Text(
                            text = config.authMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Bearer Token Display
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VpnKey,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("BEARER TOKEN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = config.bearerToken,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { copyText(context, "Bearer Token", config.bearerToken) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy token")
                            }
                            IconButton(onClick = onRegenerateToken) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate token")
                            }
                        }
                    }

                    // OAuth 2.1 Client Approval Test & Connected Clients
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Authorized OAuth Clients (${authorizedClients.size})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        TextButton(
                            onClick = onTriggerOAuthDemo,
                            modifier = Modifier.testTag("test_oauth_approval_button")
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test 2-Digit Prompt")
                        }
                    }

                    if (authorizedClients.isEmpty()) {
                        Text(
                            text = "No external OAuth clients paired yet. Connect Claude.ai or ChatGPT to approve via 2-digit code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        authorizedClients.forEach { client ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(client.clientName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            client.clientId,
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onRevokeClient(client.clientId) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Revoke client",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Tunneling Card (Cloudflare, ngrok, E2E HTTPS Relay)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Remote HTTPS Tunneling", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Cloud clients (Claude.ai & ChatGPT) require a public HTTPS URL. Run a tunnel pointing to port ${config.port} and paste its HTTPS base URL below so OAuth metadata & connector URLs update automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TunnelMode.entries.forEach { mode ->
                            FilterChip(
                                selected = config.tunnelMode == mode,
                                onClick = { onUpdateTunnel(mode, publicUrlInput) },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    val cmd = ClientConfigGenerator.tunnelCommandHint(config.tunnelMode, config.port)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cmd,
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { copyText(context, "Tunnel Command", cmd) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy tunnel command")
                            }
                        }
                    }

                    if (config.tunnelMode != TunnelMode.LOCAL_LAN) {
                        OutlinedTextField(
                            value = publicUrlInput,
                            onValueChange = { publicUrlInput = it },
                            label = { Text("Public HTTPS Base URL") },
                            placeholder = { Text("https://my-phone.trycloudflare.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onUpdateTunnel(config.tunnelMode, publicUrlInput) },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Tunnel URL")
                        }
                    }
                }
            }
        }

        // Optional Direct AI Keys for Built-in Agent Tab (Claude & ChatGPT BYOK)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Optional Direct AI Keys (AI Agent Tab)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Built-in Gemini requires no API key. Add your own Anthropic or OpenAI keys here if you also want to chat directly with Claude or ChatGPT inside the AI Agent tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = claudeKeyInput,
                        onValueChange = { claudeKeyInput = it },
                        label = { Text("Anthropic Claude API Key (sk-ant-...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = claudeModelInput,
                        onValueChange = { claudeModelInput = it },
                        label = { Text("Claude Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiKeyInput,
                        onValueChange = { openAiKeyInput = it },
                        label = { Text("OpenAI ChatGPT API Key (sk-...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = openAiModelInput,
                        onValueChange = { openAiModelInput = it },
                        label = { Text("OpenAI Model ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onUpdateApiKeys(claudeKeyInput, claudeModelInput, openAiKeyInput, openAiModelInput)
                        },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("save_api_keys_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Keys Locally")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ClientGuideCard(guide: ClientGuideSnippet) {
    var expanded by remember { mutableStateOf(guide.id == "claude_ai") }
    val context = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(guide.clientName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        guide.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Expand guide"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    guide.steps.forEachIndexed { idx, step ->
                        Text(
                            text = "${idx + 1}. $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = guide.snippetLabel.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(
                                    onClick = { copyText(context, guide.snippetLabel, guide.snippetContent) }
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy")
                                }
                            }
                            Text(
                                text = guide.snippetContent,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpToolsTab(
    config: ServerConfig,
    onToggleTool: (String, Boolean) -> Unit,
    onRunToolNow: (String, String) -> Unit
) {
    val grouped = remember { McpToolRegistry.allTools.groupBy { it.category } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ToolCategory.entries.forEach { category ->
            val tools = grouped[category].orEmpty()
            if (tools.isNotEmpty()) {
                item(key = "header_${category.name}") {
                    Text(
                        text = category.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(tools, key = { it.name }) { tool ->
                    val enabled = tool.name !in config.disabledTools
                    val blockedByReadOnly = config.readOnlyMode && tool.isWriteAction
                    McpToolCard(
                        tool = tool,
                        enabled = enabled && !blockedByReadOnly,
                        blockedByReadOnly = blockedByReadOnly,
                        onToggle = { onToggleTool(tool.name, it) },
                        onRun = { onRunToolNow(tool.name, tool.sampleArgsJson) }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun McpToolCard(
    tool: McpToolDescriptor,
    enabled: Boolean,
    blockedByReadOnly: Boolean,
    onToggle: (Boolean) -> Unit,
    onRun: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tool.name,
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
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
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(tool.title, style = MaterialTheme.typography.titleMedium)
                }

                Switch(
                    checked = enabled,
                    enabled = !blockedByReadOnly,
                    onCheckedChange = onToggle
                )
            }

            Text(
                text = tool.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (blockedByReadOnly) "Locked by Read-Only Mode" else "Sample: ${tool.sampleArgsJson}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onRun,
                    enabled = enabled,
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("run_tool_${tool.name}"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Run")
                }
            }
        }
    }
}
