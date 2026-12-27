package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AiProvider
import com.example.data.AutomationMacroDoc
import com.example.data.ChatMessage
import com.example.data.CloudUiState
import com.example.data.GestureMacro
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.ToolCallTrace
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import com.example.ai.ParsedSpeechIntent
import com.example.service.AgentVoiceConsoleState
import com.example.ui.components.AgentSpeechIntentHud
import com.example.ui.components.AiNeural3DSphere
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.Icon3DAnimated
import com.example.ui.components.Spatial3DRasterImage
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.card3DDepth
import com.example.ui.components.entrance3D
import com.example.ui.components.floating3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay

private val QUICK_PROMPTS = listOf(
    "Check my device info & battery",
    "List my installed apps",
    "Read what is on my screen right now",
    "Check active notifications",
    "Open Settings app"
)

@Composable
fun AiAgentScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats = ServerRuntimeStats(),
    messages: List<ChatMessage>,
    savedMacrosState: CloudUiState<List<AutomationMacroDoc>>,
    isSignedIn: Boolean,
    isBusy: Boolean,
    onSelectProvider: (AiProvider) -> Unit,
    onSendPrompt: (String) -> Unit,
    onSaveMacro: (String, String) -> Unit,
    onDeleteMacro: (String) -> Unit,
    onSignInWithGoogle: () -> Unit,
    onClearChat: () -> Unit,
    onOpenApiKeys: () -> Unit,
    onConnectClaudeNoKey: () -> Unit = {},
    gestureMacros: List<GestureMacro> = emptyList(),
    onOpenGestureRecorder: () -> Unit = {},
    onRunGestureMacro: (GestureMacro) -> Unit = {},
    voiceState: AgentVoiceConsoleState = AgentVoiceConsoleState(),
    onToggleVoiceListening: () -> Unit = {},
    onToggleVoiceAutoExecute: (Boolean) -> Unit = {},
    onDispatchParsedIntent: (ParsedSpeechIntent) -> Unit = {},
    onDismissParsedIntent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var showMacroDialog by remember { mutableStateOf(false) }
    var macroTitle by remember { mutableStateOf("") }
    var macroPrompt by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    if (showMacroDialog) {
        if (isSignedIn) {
            AlertDialog(
                onDismissRequest = { showMacroDialog = false },
                title = { Text("Save Cloud Automation Macro") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = macroTitle,
                            onValueChange = { if (it.length <= 80) macroTitle = it },
                            label = { Text("Macro Name") },
                            placeholder = { Text("e.g. Morning Briefing") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("macro_title_input")
                        )
                        OutlinedTextField(
                            value = macroPrompt,
                            onValueChange = { if (it.length <= 500) macroPrompt = it },
                            label = { Text("MCP Agent Prompt") },
                            placeholder = { Text("Check device battery, unread notifications, and active screen") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("macro_prompt_input")
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (macroTitle.isNotBlank() && macroPrompt.isNotBlank()) {
                                onSaveMacro(macroTitle, macroPrompt)
                                macroTitle = ""
                                macroPrompt = ""
                                showMacroDialog = false
                            }
                        },
                        enabled = macroTitle.isNotBlank() && macroPrompt.isNotBlank(),
                        modifier = Modifier.testTag("save_macro_confirm_button")
                    ) {
                        Text("Save to Cloud")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showMacroDialog = false }) { Text("Cancel") }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showMacroDialog = false },
                title = { Text("Sign in for Cloud Macros") },
                text = {
                    Text(
                        "You are currently in Local Mode. Sign in with Google to save and sync reusable AI automation macros across your devices."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showMacroDialog = false
                            onSignInWithGoogle()
                        },
                        modifier = Modifier.testTag("macro_sign_in_confirm_button")
                    ) {
                        Text("Sign in with Google")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showMacroDialog = false }) { Text("Not now") }
                }
            )
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
        ) {
            // Provider Switcher Header
            Surface(
                color = glassChromeContainerColor(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .floating3D(amplitudeDp = 3.dp, maxRotationDeg = 7f)
                                    .clip(CircleShape)
                            ) {
                                Spatial3DRasterImage(
                                    drawableResId = R.drawable.img_3d_emoji_robot,
                                    contentDescription = "3D AI Agent Robot",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text3DAnimated(
                                    text = "On-Device MCP AI Agent",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    layers = 2,
                                    depthStepDp = 0.8.dp
                                )
                                Emoji3DAnimated(
                                    emoji = "🤖",
                                    size = 26.dp,
                                    fontSize = 13.sp,
                                    accentColor = MaterialTheme.colorScheme.secondary,
                                    showOrbitGlow = true
                                )
                            }
                        }
                        Row {
                            IconButton(
                                onClick = {
                                    macroPrompt = draft
                                    showMacroDialog = true
                                },
                                modifier = Modifier
                                    .press3D()
                                    .testTag("add_macro_button")
                            ) {
                                Icon3DAnimated(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Save cloud automation macro",
                                    containerSize = 30.dp,
                                    iconSize = 18.dp,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    showOrbitRing = false,
                                    active = false
                                )
                            }
                            IconButton(
                                onClick = onClearChat,
                                modifier = Modifier
                                    .press3D()
                                    .testTag("clear_chat_button")
                            ) {
                                Icon3DAnimated(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = "Reset conversation",
                                    containerSize = 30.dp,
                                    iconSize = 18.dp,
                                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    showOrbitRing = false,
                                    active = false
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AiProvider.entries.forEach { provider ->
                            val hasKey = when (provider) {
                                AiProvider.GEMINI_BUILT_IN -> true
                                AiProvider.CLAUDE_API -> config.claudeApiKey.isNotBlank()
                                AiProvider.CHATGPT_API -> config.openAiApiKey.isNotBlank()
                            }
                            val statusSuffix = when (provider) {
                                AiProvider.GEMINI_BUILT_IN -> "Built-in"
                                AiProvider.CLAUDE_API -> if (hasKey) "API Ready" else "No-Key MCP"
                                AiProvider.CHATGPT_API -> if (hasKey) "API Ready" else "Optional Key"
                            }
                            FilterChip(
                                selected = config.activeAiProvider == provider,
                                onClick = { onSelectProvider(provider) },
                                label = {
                                    Text(
                                        text = "${provider.label} • $statusSuffix",
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.testTag("provider_chip_${provider.id}")
                            )
                        }
                    }

                    // Cloud-Synced Saved Macros Strip
                    when (savedMacrosState) {
                        is CloudUiState.Success -> {
                            if (savedMacrosState.data.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    savedMacrosState.data.forEach { macro ->
                                        InputChip(
                                            selected = true,
                                            onClick = { if (!isBusy) onSendPrompt(macro.prompt) },
                                            label = { Text(macro.title, maxLines = 1) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.Bookmark,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            trailingIcon = {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "Delete macro ${macro.title}",
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .clickable { onDeleteMacro(macro.id) }
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        is CloudUiState.Error -> {
                            Text(
                                text = "Macros sync issue: ${savedMacrosState.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        CloudUiState.Loading -> Unit
                    }

                    // Recorded Touch Gesture Macros Strip + 1-Tap Record
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = onOpenGestureRecorder,
                            label = {
                                Text(
                                    text = stringResource(R.string.agent_record_gesture_btn),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.FiberManualRecord,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            modifier = Modifier.testTag("agent_record_gesture_button")
                        )
                        gestureMacros.forEach { gMacro ->
                            AssistChip(
                                onClick = { if (!isBusy) onRunGestureMacro(gMacro) },
                                label = {
                                    Text(
                                        text = "${gMacro.name} (${gMacro.steps.size})",
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.TouchApp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                modifier = Modifier.testTag("agent_gesture_macro_chip_${gMacro.id}")
                            )
                        }
                    }

                    if (config.activeAiProvider == AiProvider.CLAUDE_API && config.claudeApiKey.isBlank()) {
                        val httpsEndpoint = config.claudeHttpsMcpEndpoint(stats.liveTunnelUrl)
                        var pendingHttpsCopy by remember { mutableStateOf(false) }
                        val startingHttpsToast = stringResource(R.string.claude_https_starting_toast)
                        val autoCopiedToast = stringResource(R.string.claude_https_autocopied_toast)

                        LaunchedEffect(httpsEndpoint, pendingHttpsCopy) {
                            if (pendingHttpsCopy && httpsEndpoint != null) {
                                pendingHttpsCopy = false
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("No-Key Claude HTTPS MCP URL", httpsEndpoint))
                                Toast.makeText(context, autoCopiedToast, Toast.LENGTH_LONG).show()
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("agent_claude_nokey_banner"),
                            color = if (httpsEndpoint != null) {
                                glassInnerPanelColor(
                                    base = MaterialTheme.colorScheme.secondaryContainer,
                                    accent = MaterialTheme.colorScheme.secondary
                                )
                            } else {
                                glassInnerPanelColor(
                                    base = MaterialTheme.colorScheme.errorContainer,
                                    accent = MaterialTheme.colorScheme.error
                                )
                            },
                            shape = MaterialTheme.shapes.medium,
                            border = glassBorderStroke(
                                accent = if (httpsEndpoint != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                isHighlighted = true
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Link,
                                        contentDescription = null,
                                        tint = if (httpsEndpoint != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(
                                            if (httpsEndpoint != null) R.string.claude_nokey_banner_title
                                            else R.string.claude_https_required_title
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (httpsEndpoint != null) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        }
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        if (httpsEndpoint != null) R.string.claude_nokey_banner_body
                                        else R.string.claude_https_required_body
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            onConnectClaudeNoKey()
                                            if (httpsEndpoint != null) {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("No-Key Claude HTTPS MCP URL", httpsEndpoint))
                                                Toast.makeText(
                                                    context,
                                                    "No-Key HTTPS MCP URL copied for Claude!",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                pendingHttpsCopy = true
                                                Toast.makeText(context, startingHttpsToast, Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("agent_connect_claude_nokey_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(
                                                if (httpsEndpoint != null) R.string.claude_https_copy_btn
                                                else R.string.claude_https_start_btn
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onOpenApiKeys,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("agent_open_claude_setup_btn")
                                    ) {
                                        Text(stringResource(R.string.claude_nokey_setup_btn))
                                    }
                                }
                            }
                        }
                    } else if (config.activeAiProvider == AiProvider.CHATGPT_API && config.openAiApiKey.isBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onOpenApiKeys),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "Tap here to configure your ${config.activeAiProvider.label} API key in Connect, or switch to Built-in Gemini (works immediately with no key).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // Chat Stream
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatMessageBubble(msg = msg)
                }
            }

            // Real-Time Speech-to-Intent HUD
            AgentSpeechIntentHud(
                voiceState = voiceState,
                isAgentBusy = isBusy,
                onToggleAutoExecute = onToggleVoiceAutoExecute,
                onExecuteIntent = onDispatchParsedIntent,
                onEditIntentPrompt = { editedPrompt ->
                    draft = editedPrompt
                    onDismissParsedIntent()
                },
                onDismiss = onDismissParsedIntent
            )

            // Quick Prompt Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QUICK_PROMPTS.forEach { prompt ->
                    AssistChip(
                        onClick = { if (!isBusy) onSendPrompt(prompt) },
                        label = { Text(prompt, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }

            // Input Composer
            Surface(
                color = glassChromeContainerColor(),
                border = glassBorderStroke(),
                tonalElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = onToggleVoiceListening,
                        enabled = !isBusy,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (voiceState.isListening) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (voiceState.isListening) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        ),
                        modifier = Modifier
                            .size(50.dp)
                            .press3D()
                            .testTag("agent_voice_mic_button")
                    ) {
                        Icon(
                            imageVector = if (voiceState.isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                            contentDescription = stringResource(
                                if (voiceState.isListening) R.string.agent_voice_mic_stop_desc
                                else R.string.agent_voice_mic_start_desc
                            )
                        )
                    }

                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("agent_prompt_input"),
                        placeholder = {
                            Text("Command ${config.activeAiProvider.label} via MCP tools...")
                        },
                        maxLines = 3,
                        shape = MaterialTheme.shapes.medium
                    )

                    FilledIconButton(
                        onClick = {
                            if (draft.isNotBlank() && !isBusy) {
                                val toSend = draft
                                draft = ""
                                onSendPrompt(toSend)
                            }
                        },
                        enabled = draft.isNotBlank() && !isBusy,
                        modifier = Modifier
                            .size(50.dp)
                            .press3D()
                            .testTag("agent_send_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send command"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(msg: ChatMessage) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (!msg.isUser && msg.toolTraces.isNotEmpty()) {
            msg.toolTraces.forEach { trace ->
                ToolTraceCard(trace = trace)
            }
        }

        Surface(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .entrance3D(index = 0, initialRotationX = 12f, initialOffsetY = 20f)
                .card3DDepth(
                    tiltMultiplier = 0.65f,
                    cornerRadius = 18.dp,
                    accentColor = if (msg.isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                ),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (msg.isUser) 18.dp else 6.dp,
                bottomEnd = if (msg.isUser) 6.dp else 18.dp
            ),
            color = when {
                msg.isUser -> glassCardContainerColor(
                    base = MaterialTheme.colorScheme.primaryContainer,
                    accent = MaterialTheme.colorScheme.primary
                )
                msg.isError -> glassCardContainerColor(
                    base = MaterialTheme.colorScheme.errorContainer,
                    accent = MaterialTheme.colorScheme.error
                )
                else -> glassCardContainerColor(accent = MaterialTheme.colorScheme.secondary)
            },
            border = glassBorderStroke(
                accent = when {
                    msg.isUser -> MaterialTheme.colorScheme.primary
                    msg.isError -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.secondary
                },
                isHighlighted = msg.isUser || msg.isError
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!msg.isUser && msg.providerLabel.isNotBlank()) {
                    Text(
                        text = msg.providerLabel.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (msg.isError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }

                if (msg.isStreaming && msg.text.isBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = "Planning MCP actions...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        text = msg.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = when {
                            msg.isUser -> MaterialTheme.colorScheme.onPrimaryContainer
                            msg.isError -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    if (msg.isError && msg.text.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        com.example.ui.components.CopyErrorButton(
                            title = "AI Agent Error",
                            message = msg.text,
                            source = msg.providerLabel.ifBlank { "AiAgentConsole" },
                            testTag = "agent_bubble_copy_error_btn"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolTraceCard(trace: ToolCallTrace) {
    var expanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .card3DDepth(
                tiltMultiplier = 0.55f,
                cornerRadius = 14.dp,
                accentColor = if (trace.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
            .glassPanelOverlay(
                cornerRadius = 14.dp,
                accentColor = if (trace.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
            .clip(MaterialTheme.shapes.medium)
            .clickable { expanded = !expanded },
        shape = MaterialTheme.shapes.medium,
        color = glassInnerPanelColor(),
        border = glassBorderStroke(
            accent = if (trace.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            isHighlighted = !trace.success
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Build,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = trace.toolName,
                    fontFamily = MonoFontFamily,
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (trace.piiRedactions > 0) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "PII redacted",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = "${trace.durationMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = if (trace.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = if (trace.success) "Success" else "Failed",
                    tint = if (trace.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle tool output",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "args: ${trace.argsJson}",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = trace.resultText.take(800),
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
