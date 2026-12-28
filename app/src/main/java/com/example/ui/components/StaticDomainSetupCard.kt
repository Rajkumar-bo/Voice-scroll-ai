package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ReliabilitySanitizer
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.StaticDomainHelper
import com.example.data.TunnelMode
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor

/**
 * Default MCP Static Domain connector card shared across the Main Dashboard and Connect tab.
 * Exclusively configures the three permanent static domain providers (ngrok, Cloudflare Tunnel,
 * Tailscale Funnel) with Android Keystore AES-256-GCM auth token storage and smart clipboard
 * auto-fill — no ephemeral rotating free-tunnel churn.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StaticDomainSetupCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    onSaveStaticDomain: (mode: TunnelMode, domainUrl: String, authToken: String) -> Unit,
    onRunSelfTest: (() -> Unit)? = null,
    isRunningSelfTest: Boolean = false,
    testTagPrefix: String = "static_domain",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val initialMode = if (StaticDomainHelper.isStaticProvider(config.tunnelMode)) {
        config.tunnelMode
    } else {
        TunnelMode.NGROK
    }

    var selectedMode by remember(config.tunnelMode) { mutableStateOf(initialMode) }
    var domainInput by remember(config.customPublicUrl) { mutableStateOf(config.customPublicUrl) }
    var tokenInput by remember(config.tunnelAuthToken) { mutableStateOf(config.tunnelAuthToken) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var inlineError by rememberSaveable { mutableStateOf<String?>(null) }
    var autoFillStatus by rememberSaveable { mutableStateOf<String?>(null) }

    val spec = remember(selectedMode) { StaticDomainHelper.specFor(selectedMode) }
    val normalizedSavedBase = remember(config.customPublicUrl) { config.normalizedCustomPublicBase() }
    val hasValidSavedDomain = remember(config.customPublicUrl, config.tunnelMode) {
        StaticDomainHelper.isStaticProvider(config.tunnelMode) &&
            normalizedSavedBase.startsWith("https://") &&
            !ServerConfig.isTemporaryTunnelDomain(normalizedSavedBase)
    }
    val fixedConnectorUrl = remember(config, stats.localIp, stats.liveTunnelUrl) {
        config.universalConnectorUrl(stats.localIp, stats.liveTunnelUrl)
    }
    val commandHint = remember(selectedMode, domainInput, config.port) {
        spec.commandTemplate(StaticDomainHelper.extractHostOnly(domainInput), config.port)
    }

    val accentColor by animateColorAsState(
        targetValue = if (hasValidSavedDomain) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        label = "static_domain_accent"
    )

    fun copyToClip(label: String, value: String, toast: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
    }

    fun autoFillFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val raw = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
        if (raw.isEmpty()) {
            inlineError = "Clipboard is empty. Copy your ngrok / Cloudflare / Tailscale domain URL, token, or CLI command first."
            autoFillStatus = null
            return
        }
        val parsed = StaticDomainHelper.parseClipboardForStaticDomain(raw)
        if (parsed.rejectedTempDomain != null && parsed.detectedUrl == null) {
            inlineError = "Blocked rotating domain (${parsed.rejectedTempDomain}). Copy a permanent static domain from ngrok, Cloudflare Tunnel, or Tailscale Funnel instead."
            autoFillStatus = null
            return
        }
        if (!parsed.hasAnyValue) {
            inlineError = "Could not detect a static domain URL or auth token in clipboard. Paste it directly into the fields below."
            autoFillStatus = null
            return
        }
        inlineError = null
        val filledParts = mutableListOf<String>()
        parsed.detectedMode?.takeIf { StaticDomainHelper.isStaticProvider(it) }?.let {
            selectedMode = it
            filledParts += StaticDomainHelper.specFor(it).shortName
        }
        parsed.detectedUrl?.let {
            domainInput = it
            filledParts += "domain"
        }
        parsed.detectedToken?.let {
            tokenInput = it
            filledParts += "Keystore token"
        }
        autoFillStatus = "Auto-filled: ${filledParts.joinToString(" • ")}. Tap Save & Lock Fixed URL."
        Toast.makeText(context, autoFillStatus, Toast.LENGTH_SHORT).show()
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 0)
            .testTag("${testTagPrefix}_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 22.dp,
        accentColor = accentColor,
        borderColor = accentColor.copy(alpha = if (hasValidSavedDomain) 0.58f else 0.36f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 3D Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.4f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Emoji3DAnimated(
                        emoji = spec.emoji,
                        size = 34.dp,
                        fontSize = 18.sp,
                        accentColor = accentColor,
                        showOrbitGlow = hasValidSavedDomain
                    )
                    Column {
                        Text3DAnimated(
                            text = "Static Domain Connector",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            depthColor = accentColor.copy(alpha = 0.28f),
                            layers = 2,
                            depthStepDp = 0.6.dp
                        )
                        Text(
                            text = "Fixed HTTPS MCP URL • Android Keystore AES-256-GCM",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (hasValidSavedDomain) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_status_pill")
                ) {
                    Text(
                        text = if (hasValidSavedDomain) "URL LOCKED" else "DEFAULT SETUP",
                        fontFamily = MonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hasValidSavedDomain) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // Provider Selector (ONLY the 3 Reserved Static Domain Providers)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StaticDomainHelper.PRIMARY_PROVIDERS.forEach { provider ->
                    val isSelected = selectedMode == provider.mode
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedMode = provider.mode
                            inlineError = null
                        },
                        leadingIcon = {
                            Text(provider.emoji, fontSize = 14.sp)
                        },
                        label = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = provider.shortName,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (provider.isCompletelyFree) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    }
                                ) {
                                    Text(
                                        text = provider.freeBadge,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = MonoFontFamily,
                                        color = if (provider.isCompletelyFree) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onTertiaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .press3D()
                            .testTag("${testTagPrefix}_provider_${provider.mode.name.lowercase()}")
                    )
                }
            }

            // Honest Free-Tier Info Strip + Open Portal Button
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = glassInnerPanelColor(
                    base = if (spec.isCompletelyFree) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.28f)
                    },
                    accent = accentColor
                ),
                border = glassBorderStroke(accent = accentColor, isHighlighted = false),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = if (spec.isCompletelyFree) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${spec.shortName} • ${spec.freeBadge}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = spec.costNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(spec.portalUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.onFailure {
                                copyToClip("Portal URL", spec.portalUrl, "Copied portal link to clipboard")
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("${testTagPrefix}_open_portal_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(spec.portalLabel)
                    }
                }
            }

            // One-Tap Auto-Fill from Clipboard Button
            OutlinedButton(
                onClick = { autoFillFromClipboard() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .press3D()
                    .testTag("${testTagPrefix}_autofill_clipboard_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = "Auto-fill domain and token from clipboard",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Auto-Fill Domain & Token from Clipboard")
            }

            AnimatedVisibility(visible = !autoFillStatus.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = autoFillStatus.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Reserved Static Domain Input (with automatic provider detection)
            OutlinedTextField(
                value = domainInput,
                onValueChange = { raw ->
                    domainInput = raw.trim()
                    inlineError = null
                    val parsedMode = StaticDomainHelper.detectProviderFromUrl(raw)
                    if (parsedMode != null && StaticDomainHelper.isStaticProvider(parsedMode)) {
                        selectedMode = parsedMode
                    }
                },
                label = { Text("Reserved Static Domain URL") },
                placeholder = { Text(spec.domainPlaceholder) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = accentColor
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_url_input")
            )

            // Keystore-Encrypted Auth Token Input (masked in UI)
            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it.trim() },
                label = { Text(spec.tokenLabel) },
                placeholder = { Text(spec.tokenPlaceholder) },
                supportingText = {
                    Text(
                        text = "Keystore AES-256-GCM • Stored: ${ReliabilitySanitizer.maskSecret(config.tunnelAuthToken)}",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(
                        onClick = { showToken = !showToken },
                        modifier = Modifier.testTag("${testTagPrefix}_toggle_token_visibility_btn")
                    ) {
                        Icon(
                            imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showToken) "Hide token" else "Show token"
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_token_input")
            )

            // Inline Error Banner (Long-press to copy!)
            AnimatedVisibility(visible = !inlineError.isNullOrBlank()) {
                val errText = inlineError.orEmpty()
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                copyToClip("Static Domain Error", errText, "Error copied (long-press)")
                            }
                        )
                        .testTag("${testTagPrefix}_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "$errText\n(Long-press to copy)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        CopyErrorIconButton(
                            title = "Static Domain Configuration Error",
                            message = errText,
                            source = "StaticDomainSetupCard",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            testTag = "${testTagPrefix}_copy_error_btn"
                        )
                    }
                }
            }

            // Command Hint (never displays raw token)
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = commandHint,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val safeCmd = if (selectedMode == TunnelMode.CLOUDFLARE && tokenInput.isNotBlank()) {
                                "cloudflared tunnel run --token $tokenInput"
                            } else {
                                commandHint
                            }
                            copyToClip("Tunnel Command", safeCmd, "Copied tunnel command")
                        },
                        modifier = Modifier.testTag("${testTagPrefix}_copy_command_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy tunnel command",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Fixed MCP URL Output Strip
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (hasValidSavedDomain) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .combinedClickable(
                        onClick = { copyToClip("Fixed MCP URL", fixedConnectorUrl, "Copied fixed MCP URL") },
                        onLongClick = { copyToClip("Fixed MCP URL", fixedConnectorUrl, "Copied fixed MCP URL") }
                    )
                    .testTag("${testTagPrefix}_fixed_url_box")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (hasValidSavedDomain) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (hasValidSavedDomain) {
                                "FIXED MCP CONNECTOR URL (NEVER CHANGES)"
                            } else {
                                "SET YOUR STATIC DOMAIN ABOVE TO LOCK URL"
                            },
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = MonoFontFamily,
                            color = accentColor
                        )
                        Text(
                            text = fixedConnectorUrl,
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { copyToClip("Fixed MCP URL", fixedConnectorUrl, "Copied fixed MCP URL") },
                        modifier = Modifier.testTag("${testTagPrefix}_copy_mcp_url_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy fixed MCP URL",
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Primary Action Row: Save & Lock + Optional Self-Test
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val validationError = StaticDomainHelper.validateStaticDomain(domainInput)
                        if (validationError != null) {
                            inlineError = validationError
                            autoFillStatus = null
                            return@Button
                        }
                        inlineError = null
                        autoFillStatus = null
                        val normalized = ServerConfig.normalizePublicHttpsUrl(domainInput)
                        domainInput = normalized
                        onSaveStaticDomain(selectedMode, normalized, tokenInput)
                        Toast.makeText(
                            context,
                            "Saved & locked fixed URL (${spec.shortName}). Token encrypted in Android Keystore.",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D(pressScale = 0.96f)
                        .testTag("${testTagPrefix}_save_lock_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Save & Lock Fixed URL", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (onRunSelfTest != null) {
                    OutlinedButton(
                        onClick = onRunSelfTest,
                        enabled = !isRunningSelfTest,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("${testTagPrefix}_verify_btn")
                    ) {
                        Text(if (isRunningSelfTest) "Checking…" else "Verify")
                    }
                }
            }
        }
    }
}
