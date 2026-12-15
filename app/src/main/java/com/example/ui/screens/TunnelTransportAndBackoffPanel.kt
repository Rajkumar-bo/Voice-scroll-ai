package com.example.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ServerConfig
import com.example.data.TunnelProxyType
import com.example.data.TunnelReconnectDefaults
import com.example.data.TunnelTransportProfile
import com.example.ui.theme.MonoFontFamily

@Composable
internal fun TunnelTransportAndBackoffPanel(
    config: ServerConfig,
    onSaveSettings: (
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
    var expanded by rememberSaveable {
        mutableStateOf(config.tunnelTransportProfile == TunnelTransportProfile.UPSTREAM_PROXY)
    }

    var selectedProfile by remember(config.tunnelTransportProfile) {
        mutableStateOf(config.tunnelTransportProfile)
    }
    var selectedProxyType by remember(config.tunnelProxyType) {
        mutableStateOf(config.tunnelProxyType)
    }
    var proxyHostInput by remember(config.tunnelProxyHost) {
        mutableStateOf(config.tunnelProxyHost)
    }
    var proxyPortInput by remember(config.tunnelProxyPort) {
        mutableStateOf(config.tunnelProxyPort.toString())
    }
    var backoffBaseMs by remember(config.tunnelBackoffBaseMs) {
        mutableLongStateOf(config.tunnelBackoffBaseMs)
    }
    var backoffMaxMs by remember(config.tunnelBackoffMaxMs) {
        mutableLongStateOf(config.tunnelBackoffMaxMs)
    }
    var backoffJitterPct by remember(config.tunnelBackoffJitterPct) {
        mutableIntStateOf(config.tunnelBackoffJitterPct)
    }

    fun persist(
        profile: TunnelTransportProfile = selectedProfile,
        proxyType: TunnelProxyType = selectedProxyType,
        host: String = proxyHostInput,
        portText: String = proxyPortInput,
        baseMs: Long = backoffBaseMs,
        maxMs: Long = backoffMaxMs,
        jitterPct: Int = backoffJitterPct
    ) {
        val parsedPort = portText.trim().toIntOrNull()
            ?: TunnelReconnectDefaults.normalizeProxyPort(config.tunnelProxyPort, proxyType)
        onSaveSettings(
            profile,
            proxyType,
            host.trim(),
            parsedPort,
            baseMs,
            maxMs,
            jitterPct
        )
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (selectedProfile == TunnelTransportProfile.UPSTREAM_PROXY) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("tunnel_transport_backoff_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row with expand toggle (minimum 48dp touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .testTag("tunnel_transport_expand_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.tunnel_transport_title),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = selectedProfile.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = selectedProfile.badge,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = stringResource(R.string.tunnel_transport_expand_desc),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Always-accessible quick transport profile switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TunnelTransportProfile.entries.forEach { profile ->
                    FilterChip(
                        selected = selectedProfile == profile,
                        onClick = {
                            selectedProfile = profile
                            if (profile == TunnelTransportProfile.UPSTREAM_PROXY) {
                                expanded = true
                                if (proxyHostInput.isNotBlank()) {
                                    persist(profile = profile)
                                }
                            } else {
                                persist(profile = profile)
                            }
                        },
                        label = { Text(profile.label) },
                        modifier = Modifier.testTag("tunnel_transport_chip_${profile.name.lowercase()}")
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Upstream Proxy (SOCKS5 / HTTP CONNECT) section
                    Text(
                        text = stringResource(R.string.tunnel_proxy_section_label),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TunnelProxyType.entries.forEach { type ->
                            FilterChip(
                                selected = selectedProxyType == type,
                                onClick = {
                                    val previousDefault = selectedProxyType.defaultPort.toString()
                                    selectedProxyType = type
                                    if (proxyPortInput.isBlank() || proxyPortInput == previousDefault) {
                                        proxyPortInput = type.defaultPort.toString()
                                    }
                                },
                                label = { Text(type.label) },
                                modifier = Modifier.testTag("tunnel_proxy_type_${type.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = proxyHostInput,
                            onValueChange = { proxyHostInput = it.trim() },
                            label = { Text(stringResource(R.string.tunnel_proxy_host_label)) },
                            placeholder = { Text(stringResource(R.string.tunnel_proxy_host_placeholder)) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.7f)
                                .testTag("tunnel_proxy_host_input")
                        )
                        OutlinedTextField(
                            value = proxyPortInput,
                            onValueChange = { raw ->
                                proxyPortInput = raw.filter { it.isDigit() }.take(5)
                            },
                            label = { Text(stringResource(R.string.tunnel_proxy_port_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("tunnel_proxy_port_input")
                        )
                    }

                    Text(
                        text = stringResource(R.string.tunnel_proxy_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    // Exponential Backoff schedule presets
                    Text(
                        text = stringResource(R.string.tunnel_backoff_section_label),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isFast = backoffBaseMs == 800L && backoffMaxMs == 15_000L
                        val isBalanced = backoffBaseMs == 1_000L && backoffMaxMs == 30_000L
                        val isPatient = backoffBaseMs == 2_000L && backoffMaxMs == 60_000L

                        FilterChip(
                            selected = isFast,
                            onClick = {
                                backoffBaseMs = 800L
                                backoffMaxMs = 15_000L
                                backoffJitterPct = 20
                                persist(baseMs = 800L, maxMs = 15_000L, jitterPct = 20)
                            },
                            label = { Text(stringResource(R.string.tunnel_backoff_preset_fast)) },
                            modifier = Modifier.testTag("tunnel_backoff_fast_chip")
                        )
                        FilterChip(
                            selected = isBalanced,
                            onClick = {
                                backoffBaseMs = 1_000L
                                backoffMaxMs = 30_000L
                                backoffJitterPct = 25
                                persist(baseMs = 1_000L, maxMs = 30_000L, jitterPct = 25)
                            },
                            label = { Text(stringResource(R.string.tunnel_backoff_preset_balanced)) },
                            modifier = Modifier.testTag("tunnel_backoff_balanced_chip")
                        )
                        FilterChip(
                            selected = isPatient,
                            onClick = {
                                backoffBaseMs = 2_000L
                                backoffMaxMs = 60_000L
                                backoffJitterPct = 35
                                persist(baseMs = 2_000L, maxMs = 60_000L, jitterPct = 35)
                            },
                            label = { Text(stringResource(R.string.tunnel_backoff_preset_patient)) },
                            modifier = Modifier.testTag("tunnel_backoff_patient_chip")
                        )
                    }

                    Text(
                        text = stringResource(R.string.tunnel_backoff_summary, backoffJitterPct),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            persist()
                            Toast.makeText(
                                context,
                                "Applied ${selectedProfile.label} transport & backoff policy",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("tunnel_transport_apply_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.tunnel_proxy_apply_btn))
                    }
                }
            }
        }
    }
}
