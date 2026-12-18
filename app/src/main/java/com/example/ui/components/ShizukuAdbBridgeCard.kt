package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.shizuku.ShizukuBridgeState
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ShizukuAdbBridgeCard(
    shizukuState: ShizukuBridgeState,
    readOnlyMode: Boolean,
    onRequestPermission: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onRefreshStatus: () -> Unit,
    onTestRebind: () -> Unit = {},
    onBoostPermissions: () -> Unit,
    onQuickInspect: (String) -> Unit,
    onRunShellCommand: (String) -> Unit,
    onClearOutput: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var commandInput by rememberSaveable { mutableStateOf("") }

    val pulseTransition = rememberInfiniteTransition(label = "shizuku_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shizuku_pulse_alpha"
    )

    val accentColor = when {
        shizukuState.isReadyForAdb -> MaterialTheme.colorScheme.secondary
        shizukuState.isBinderAlive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.tertiary
    }

    val badgeLabel = when {
        shizukuState.isReadyForAdb -> stringResource(R.string.shizuku_badge_authorized)
        shizukuState.isBinderAlive -> stringResource(R.string.shizuku_badge_ready)
        shizukuState.isShizukuInstalled -> stringResource(R.string.shizuku_badge_stopped)
        else -> stringResource(R.string.shizuku_badge_missing)
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 3)
            .testTag("shizuku_adb_bridge_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        borderColor = accentColor.copy(alpha = if (shizukuState.isReadyForAdb) 0.62f else 0.38f),
        accentColor = accentColor,
        tiltMultiplier = 0.95f,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.4f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier.size(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (shizukuState.isReadyForAdb) Icons.Rounded.VerifiedUser else Icons.Rounded.AdminPanelSettings,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.shizuku_card_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(R.string.shizuku_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (shizukuState.isReadyForAdb) accentColor.copy(alpha = pulseAlpha)
                                    else accentColor.copy(alpha = 0.7f)
                                )
                        )
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                    }
                }

                IconButton(
                    onClick = onRefreshStatus,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("shizuku_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.shizuku_refresh_desc),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live status & privilege pill banner
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 0.9f),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.30f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = shizukuState.privilegeLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                        val versionInfo = buildString {
                            if (shizukuState.shizukuVersion > 0) append("Shizuku v${shizukuState.shizukuVersion}")
                            else append(if (shizukuState.isShizukuInstalled) "Shizuku Installed" else "Shizuku Missing")
                            if (shizukuState.isServiceBound) append(" • UserService Active")
                        }
                        Text(
                            text = versionInfo,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = shizukuState.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    // Real-time 3-pill IPC telemetry strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shizuku_ipc_telemetry_row"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ShizukuIpcPill(
                            label = stringResource(R.string.shizuku_ipc_daemon_label),
                            value = if (shizukuState.isBinderAlive) "Alive" else "Offline",
                            active = shizukuState.isBinderAlive,
                            modifier = Modifier.weight(1f)
                        )
                        ShizukuIpcPill(
                            label = stringResource(R.string.shizuku_ipc_perm_label),
                            value = if (shizukuState.isPermissionGranted) "Granted" else "Needed",
                            active = shizukuState.isPermissionGranted,
                            modifier = Modifier.weight(1f)
                        )
                        ShizukuIpcPill(
                            label = stringResource(R.string.shizuku_ipc_service_label),
                            value = if (shizukuState.isServiceBound) "Bound" else "Unbound",
                            active = shizukuState.isServiceBound,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (shizukuState.lastCheckedAtMs > 0L) {
                        val checkedTime = remember(shizukuState.lastCheckedAtMs) {
                            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(shizukuState.lastCheckedAtMs))
                        }
                        Text(
                            text = "Last IPC check: $checkedTime${if (shizukuState.privilegedUid >= 0) " • uid=${shizukuState.privilegedUid}" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Primary action row: Authorize via Shizuku + Open Shizuku App
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.25f),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("shizuku_authorize_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = if (shizukuState.isReadyForAdb) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                ) {
                    Icon(
                        imageVector = if (shizukuState.isReadyForAdb) Icons.Rounded.CheckCircle else Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (shizukuState.isReadyForAdb) R.string.shizuku_btn_authorized
                            else R.string.shizuku_btn_authorize
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onOpenShizukuApp,
                    modifier = Modifier
                        .height(48.dp)
                        .press3D()
                        .testTag("shizuku_open_app_button"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.shizuku_btn_open_app),
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Manual Binder & UserService Rebind Test Button (48.dp touch target)
            FilledTonalButton(
                onClick = onTestRebind,
                enabled = !shizukuState.isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .press3D()
                    .testTag("shizuku_rebind_test_button"),
                shape = MaterialTheme.shapes.medium
            ) {
                if (shizukuState.isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.shizuku_rebind_desc),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.shizuku_rebind_test_btn),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Read-Only Mode safety notice
            AnimatedVisibility(
                visible = readOnlyMode,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.shizuku_readonly_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }

            // Authorized ADB-level features panel
            AnimatedVisibility(
                visible = shizukuState.isReadyForAdb,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 1-Tap ADB Self-Boost
                    FilledTonalButton(
                        onClick = onBoostPermissions,
                        enabled = !shizukuState.isBusy && !readOnlyMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .press3D()
                            .testTag("shizuku_boost_permissions_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        if (shizukuState.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.shizuku_btn_boost),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(R.string.shizuku_boost_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Quick ADB Diagnostics chips (always safe read-only)
                    Text(
                        text = stringResource(R.string.shizuku_quick_diag_header),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = { onQuickInspect("top_activity") },
                            enabled = !shizukuState.isBusy,
                            label = { Text(stringResource(R.string.shizuku_diag_top_activity)) },
                            modifier = Modifier.testTag("shizuku_diag_top_activity_chip")
                        )
                        AssistChip(
                            onClick = { onQuickInspect("battery") },
                            enabled = !shizukuState.isBusy,
                            label = { Text(stringResource(R.string.shizuku_diag_battery)) },
                            modifier = Modifier.testTag("shizuku_diag_battery_chip")
                        )
                        AssistChip(
                            onClick = { onQuickInspect("whitelist") },
                            enabled = !shizukuState.isBusy,
                            label = { Text(stringResource(R.string.shizuku_diag_whitelist)) },
                            modifier = Modifier.testTag("shizuku_diag_whitelist_chip")
                        )
                        AssistChip(
                            onClick = { onQuickInspect("apps") },
                            enabled = !shizukuState.isBusy,
                            label = { Text(stringResource(R.string.shizuku_diag_apps)) },
                            modifier = Modifier.testTag("shizuku_diag_apps_chip")
                        )
                    }

                    // Validated ADB Shell command runner
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shizuku_shell_input"),
                            enabled = !shizukuState.isBusy && !readOnlyMode,
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.shizuku_shell_placeholder),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    val cmd = commandInput.trim()
                                    if (cmd.isNotEmpty() && !readOnlyMode && !shizukuState.isBusy) {
                                        onRunShellCommand(cmd)
                                    }
                                }
                            )
                        )
                        IconButton(
                            onClick = {
                                val cmd = commandInput.trim()
                                if (cmd.isNotEmpty()) {
                                    onRunShellCommand(cmd)
                                }
                            },
                            enabled = commandInput.isNotBlank() && !readOnlyMode && !shizukuState.isBusy,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("shizuku_run_shell_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = stringResource(R.string.shizuku_run_shell_desc),
                                tint = if (commandInput.isNotBlank() && !readOnlyMode) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                }
                            )
                        }
                    }
                }
            }

            // Output console
            val output = shizukuState.lastActionOutput
            AnimatedVisibility(
                visible = !output.isNullOrBlank(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.shizuku_output_header),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Shizuku ADB Output", output.orEmpty()))
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.shizuku_output_copied),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("shizuku_copy_output_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = stringResource(R.string.shizuku_copy_output_desc),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = onClearOutput,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("shizuku_clear_output_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.shizuku_clear_output_desc),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = output.orEmpty(),
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Discovery / MCP tools hint footer
            Text(
                text = stringResource(R.string.shizuku_authorized_apps_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ShizukuIpcPill(
    label: String,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val pillColor = if (active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, pillColor.copy(alpha = if (active) 0.45f else 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = pillColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
