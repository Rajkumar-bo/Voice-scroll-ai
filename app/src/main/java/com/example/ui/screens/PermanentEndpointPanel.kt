package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ReliabilitySanitizer
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TunnelProxyType
import com.example.data.TunnelStatus
import com.example.data.TunnelTransportProfile
import com.example.mcp.PersistentRelayTemplates
import com.example.service.ServerPersistenceHelper
import com.example.ui.components.CopyErrorButton
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor

@Composable
internal fun TemporaryTunnelMigrationBanner(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    onSwitchToPermanentRelay: () -> Unit,
    onEnableAlwaysOnHosting: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val durability = config.endpointDurability(stats.liveTunnelUrl)
    if (!durability.isTemporary) return

    val batteryUnrestricted = remember(stats.isRunning, config.continuousServerEnabled) {
        ServerPersistenceHelper.isBatteryOptimizationIgnored(context)
    }

    val isSplashBlocked = config.isSplashWallBlocked(stats.liveTunnelUrl)
    val bannerTint = if (isSplashBlocked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val bannerBg = if (isSplashBlocked) {
        glassInnerPanelColor(
            base = MaterialTheme.colorScheme.tertiaryContainer,
            accent = MaterialTheme.colorScheme.tertiary
        )
    } else {
        glassInnerPanelColor(
            base = MaterialTheme.colorScheme.primaryContainer,
            accent = MaterialTheme.colorScheme.primary
        )
    }
    val bannerFg = if (isSplashBlocked) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = bannerBg,
        border = glassBorderStroke(accent = bannerTint, isHighlighted = true),
        modifier = modifier
            .fillMaxWidth()
            .testTag("temp_tunnel_migration_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isSplashBlocked) Icons.Rounded.WarningAmber else Icons.Rounded.CloudDone,
                    contentDescription = null,
                    tint = bannerTint,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (isSplashBlocked) {
                        stringResource(R.string.temp_tunnel_banner_title, durability.badge)
                    } else {
                        stringResource(R.string.universal_tunnel_info_title, durability.badge)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = bannerFg
                )
            }

            Text(
                text = if (isSplashBlocked) {
                    stringResource(R.string.temp_tunnel_banner_body)
                } else {
                    stringResource(R.string.universal_tunnel_info_body)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSwitchToPermanentRelay,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("switch_to_permanent_relay_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.temp_tunnel_switch_permanent_btn))
                }

                if (!config.continuousServerEnabled || !config.startOnBootEnabled) {
                    OutlinedButton(
                        onClick = {
                            onEnableAlwaysOnHosting()
                            Toast.makeText(
                                context,
                                "24/7 Always-On hosting & auto-start on boot enabled",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("enable_always_on_hosting_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.temp_tunnel_enable_always_on_btn))
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text(
                            text = stringResource(R.string.temp_tunnel_always_on_active),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                if (!batteryUnrestricted) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }.onFailure {
                                Toast.makeText(
                                    context,
                                    "Open Android Settings -> Battery -> Unrestricted for this app",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("open_battery_unrestricted_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.temp_tunnel_battery_btn))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PersistentRelaySetupSection(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    isHttpsLive: Boolean,
    onSaveRelayConfig: (relayUrl: String, relaySecret: String, connectNow: Boolean) -> Unit,
    onRegenerateSecret: () -> Unit,
    onStopTunnel: () -> Unit,
    onSwitchToUniversalHttps: () -> Unit = {},
    onSaveTransportSettings: (
        profile: TunnelTransportProfile,
        proxyType: TunnelProxyType,
        proxyHost: String,
        proxyPort: Int,
        backoffBaseMs: Long,
        backoffMaxMs: Long,
        backoffJitterPct: Int
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var relayUrlInput by remember(config.persistentRelayUrl) { mutableStateOf(config.persistentRelayUrl) }
    var relaySecretInput by remember(config.persistentRelaySecret) { mutableStateOf(config.persistentRelaySecret) }
    var showDeployTemplates by rememberSaveable { mutableStateOf(config.persistentRelayUrl.isBlank()) }
    var selectedTemplateTab by rememberSaveable { mutableIntStateOf(0) }

    val activeScript = remember(selectedTemplateTab, relaySecretInput) {
        when (selectedTemplateTab) {
            0 -> PersistentRelayTemplates.cloudflareWorkerScript(relaySecretInput)
            1 -> PersistentRelayTemplates.cloudflareWranglerToml()
            2 -> PersistentRelayTemplates.cloudflareDeployCli()
            else -> PersistentRelayTemplates.nodeRelayScript(relaySecretInput)
        }
    }
    val copyButtonLabel = when (selectedTemplateTab) {
        0 -> stringResource(R.string.perm_relay_copy_script_btn)
        1 -> stringResource(R.string.perm_relay_copy_wrangler_btn)
        2 -> stringResource(R.string.perm_relay_copy_cli_btn)
        else -> stringResource(R.string.perm_relay_copy_script_btn)
    }
    val copyFeedbackLabel = when (selectedTemplateTab) {
        0 -> "Cloudflare Worker Relay (worker.js)"
        1 -> "Cloudflare Config (wrangler.toml)"
        2 -> "Cloudflare 1-Tap Deploy Command"
        else -> "Node.js Relay (relay-server.mjs)"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("persistent_relay_setup_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = relayUrlInput,
            onValueChange = { relayUrlInput = it.trim() },
            label = { Text(stringResource(R.string.perm_relay_url_label)) },
            placeholder = { Text(stringResource(R.string.perm_relay_url_placeholder)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("persistent_relay_url_input")
        )

        if (relayUrlInput.isNotBlank() && ServerConfig.isTemporaryTunnelDomain(relayUrlInput)) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.perm_relay_temp_url_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    OutlinedButton(
                        onClick = onSwitchToUniversalHttps,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("perm_relay_temp_switch_universal_btn")
                    ) {
                        Text(stringResource(R.string.perm_relay_switch_universal_btn))
                    }
                }
            }
        }

        var revealRelaySecret by rememberSaveable { mutableStateOf(false) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedTextField(
                value = relaySecretInput,
                onValueChange = { relaySecretInput = it.trim() },
                label = { Text(stringResource(R.string.perm_relay_secret_label)) },
                supportingText = {
                    Text(
                        text = "Keystore encrypted (${ReliabilitySanitizer.maskSecret(relaySecretInput)})",
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                visualTransformation = if (revealRelaySecret) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("persistent_relay_secret_input")
            )
            IconButton(
                onClick = { revealRelaySecret = !revealRelaySecret },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("persistent_relay_toggle_secret_btn")
            ) {
                Icon(
                    imageVector = if (revealRelaySecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (revealRelaySecret) "Hide secret" else "Show secret"
                )
            }
            IconButton(
                onClick = { copyText(context, "Relay Secret", relaySecretInput) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("persistent_relay_copy_secret_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(R.string.perm_relay_copy_secret_desc)
                )
            }
            IconButton(
                onClick = {
                    onRegenerateSecret()
                    Toast.makeText(context, "Generated fresh relay secret", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("persistent_relay_regen_secret_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.perm_relay_regen_secret_desc)
                )
            }
        }

        val relayErrorNote = stats.tunnelError?.trim().orEmpty()
        if (stats.tunnelStatus == TunnelStatus.ERROR && relayErrorNote.isNotBlank()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Permanent relay error: $relayErrorNote",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CopyErrorButton(
                            title = "Permanent relay error",
                            message = relayErrorNote,
                            source = "PermanentRelayClient",
                            testTag = "perm_relay_copy_error_btn"
                        )
                        OutlinedButton(
                            onClick = onSwitchToUniversalHttps,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("perm_relay_switch_universal_btn")
                        ) {
                            Text(stringResource(R.string.perm_relay_switch_universal_btn))
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    if (relayUrlInput.isBlank()) {
                        showDeployTemplates = true
                        Toast.makeText(
                            context,
                            "Deploy the relay script below and paste its permanent https:// URL",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        onSaveRelayConfig(relayUrlInput, relaySecretInput, true)
                    }
                },
                enabled = stats.tunnelStatus != TunnelStatus.CONNECTING,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("connect_persistent_relay_btn")
            ) {
                if (stats.tunnelStatus == TunnelStatus.CONNECTING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.perm_relay_connecting_btn))
                } else {
                    Text(
                        stringResource(
                            if (isHttpsLive && stats.tunnelStatus == TunnelStatus.CONNECTED) {
                                R.string.perm_relay_reconnect_btn
                            } else {
                                R.string.perm_relay_connect_btn
                            }
                        )
                    )
                }
            }

            if (stats.tunnelStatus == TunnelStatus.CONNECTED || stats.tunnelStatus == TunnelStatus.CONNECTING) {
                OutlinedButton(
                    onClick = onStopTunnel,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("stop_persistent_relay_btn")
                ) {
                    Text("Stop")
                }
            }
        }

        // Expandable 1-click Cloudflare Worker & Node.js 24/7 Permanent Relay Deployment Templates
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
            border = glassBorderStroke(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .clickable { showDeployTemplates = !showDeployTemplates }
                        .padding(horizontal = 4.dp)
                        .testTag("persistent_relay_deploy_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.perm_relay_deploy_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.perm_relay_deploy_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = if (showDeployTemplates) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(R.string.perm_relay_deploy_expand_desc),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(visible = showDeployTemplates) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedTemplateTab == 0,
                                onClick = { selectedTemplateTab = 0 },
                                label = { Text(stringResource(R.string.perm_relay_tab_cloudflare)) },
                                modifier = Modifier.testTag("perm_relay_tab_cf")
                            )
                            FilterChip(
                                selected = selectedTemplateTab == 1,
                                onClick = { selectedTemplateTab = 1 },
                                label = { Text(stringResource(R.string.perm_relay_tab_wrangler)) },
                                modifier = Modifier.testTag("perm_relay_tab_wrangler")
                            )
                            FilterChip(
                                selected = selectedTemplateTab == 2,
                                onClick = { selectedTemplateTab = 2 },
                                label = { Text(stringResource(R.string.perm_relay_tab_cli)) },
                                modifier = Modifier.testTag("perm_relay_tab_cli")
                            )
                            FilterChip(
                                selected = selectedTemplateTab == 3,
                                onClick = { selectedTemplateTab = 3 },
                                label = { Text(stringResource(R.string.perm_relay_tab_node)) },
                                modifier = Modifier.testTag("perm_relay_tab_node")
                            )
                        }

                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = activeScript.lines().take(12).joinToString("\n") + "\n// … (tap button below to copy full content)",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                copyText(
                                    context,
                                    copyFeedbackLabel,
                                    activeScript
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("copy_permanent_relay_script_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(copyButtonLabel)
                        }
                    }
                }
            }
        }

        TunnelTransportAndBackoffPanel(
            config = config,
            onSaveSettings = onSaveTransportSettings
        )
    }
}
