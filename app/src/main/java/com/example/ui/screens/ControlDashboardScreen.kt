package com.example.ui.screens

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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import com.example.data.AutonomousWorkflowRun
import com.example.data.DeviceReadiness
import com.example.data.OAuthPendingApproval
import com.example.data.ServerConfig
import com.example.data.ServerRuntimeStats
import com.example.data.TokenOptimizationLevel
import com.example.data.TunnelMode
import com.example.data.TunnelStatus
import com.example.ui.components.AutonomousWorkflowCard
import com.example.ui.components.VfsExplorerCard
import com.example.ui.theme.MonoFontFamily
import com.example.update.UpdateCheckState
import com.example.vfs.VfsEntry
import com.example.vfs.VfsTelemetryState

@Composable
fun ControlDashboardScreen(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    readiness: DeviceReadiness,
    pendingApprovals: List<OAuthPendingApproval>,
    isSignedIn: Boolean,
    isSigningIn: Boolean,
    userDisplayName: String,
    userEmail: String,
    cloudSyncError: String?,
    authError: String?,
    onDismissCloudError: () -> Unit,
    onDismissAuthError: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onToggleServer: () -> Unit,
    onStartTunnel: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestPostNotifications: () -> Unit,
    onApproveOAuth: (String) -> Unit,
    onDenyOAuth: (String) -> Unit,
    onToggleReadOnly: (Boolean) -> Unit,
    onTogglePrivacy: (Boolean) -> Unit,
    onSelectTokenOptimization: (TokenOptimizationLevel) -> Unit,
    onOpenConnectTab: () -> Unit,
    accessibilityTelemetry: com.example.service.AccessibilityTelemetry,
    onOpenAccessibilityInspector: () -> Unit,
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onOpenUpdatesSection: () -> Unit,
    onOpenUpdatePrompt: () -> Unit,
    workflowRuns: List<AutonomousWorkflowRun>,
    onLaunchAutonomousWorkflow: (goal: String, dryRun: Boolean) -> Unit,
    onCancelAutonomousWorkflow: (runId: String?) -> Unit,
    onClearFinishedWorkflows: () -> Unit,
    vfsState: VfsTelemetryState,
    vfsCurrentPath: String,
    vfsEntries: List<VfsEntry>,
    vfsPreviewFile: Pair<String, String>?,
    vfsFeedback: String?,
    onRefreshVfs: () -> Unit,
    onSelectVfsPath: (String) -> Unit,
    onNavigateVfsUp: () -> Unit,
    onOpenVfsPreview: (String) -> Unit,
    onCloseVfsPreview: () -> Unit,
    onCreateVfsSnapshot: (String) -> Unit,
    onRestoreVfsSnapshot: (String) -> Unit,
    onDeleteVfsSnapshot: (String) -> Unit,
    onExportVfsZip: (String) -> Unit,
    onClearVfsScratch: () -> Unit,
    onDismissVfsFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val endpoint = config.mcpEndpoint(stats.localIp, stats.liveTunnelUrl)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                AccountStatusBar(
                    isSignedIn = isSignedIn,
                    isSigningIn = isSigningIn,
                    displayName = userDisplayName,
                    email = userEmail,
                    cloudSyncError = cloudSyncError,
                    authError = authError,
                    onDismissCloudError = onDismissCloudError,
                    onDismissAuthError = onDismissAuthError,
                    onSignInWithGoogle = onSignInWithGoogle,
                    onSignOut = onSignOut
                )
            }

            item {
                ServerPowerHeroCard(
                    config = config,
                    stats = stats,
                    endpoint = endpoint,
                    onToggleServer = onToggleServer,
                    onStartTunnel = onStartTunnel,
                    onCopyEndpoint = { copyText(context, "MCP Tunnel URL", endpoint) },
                    onCopyBearerToken = { copyText(context, "Bearer Token", config.bearerToken) },
                    onCopyAuthenticatedUrl = {
                        val authUrl = if (config.authMode == AuthMode.OPEN_LAN) endpoint else "$endpoint?token=${config.bearerToken}"
                        copyText(context, "Authenticated MCP URL", authUrl)
                    },
                    onOpenConnectTab = onOpenConnectTab
                )
            }

            item {
                AnimatedVisibility(
                    visible = pendingApprovals.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        pendingApprovals.forEach { approval ->
                            OAuthApprovalBanner(
                                approval = approval,
                                onApprove = { onApproveOAuth(approval.requestId) },
                                onDeny = { onDenyOAuth(approval.requestId) }
                            )
                        }
                    }
                }
            }

            item {
                MetricsStrip(stats = stats, config = config)
            }

            item {
                AutonomousWorkflowCard(
                    workflowRuns = workflowRuns,
                    readOnlyMode = config.readOnlyMode,
                    onLaunchWorkflow = onLaunchAutonomousWorkflow,
                    onCancelWorkflow = onCancelAutonomousWorkflow,
                    onClearFinished = onClearFinishedWorkflows
                )
            }

            item {
                VfsExplorerCard(
                    vfsState = vfsState,
                    currentPath = vfsCurrentPath,
                    entries = vfsEntries,
                    previewFile = vfsPreviewFile,
                    feedbackMessage = vfsFeedback,
                    onRefresh = onRefreshVfs,
                    onSelectPath = onSelectVfsPath,
                    onNavigateUp = onNavigateVfsUp,
                    onOpenFilePreview = onOpenVfsPreview,
                    onCloseFilePreview = onCloseVfsPreview,
                    onCreateSnapshot = onCreateVfsSnapshot,
                    onRestoreSnapshot = onRestoreVfsSnapshot,
                    onDeleteSnapshot = onDeleteVfsSnapshot,
                    onExportZip = onExportVfsZip,
                    onClearScratch = onClearVfsScratch,
                    onDismissFeedback = onDismissVfsFeedback
                )
            }

            item {
                ReadinessChecklistCard(
                    readiness = readiness,
                    accessibilityTelemetry = accessibilityTelemetry,
                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                    onOpenAccessibilityInspector = onOpenAccessibilityInspector,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onRequestPostNotifications = onRequestPostNotifications
                )
            }

            item {
                QuickGuardrailsCard(
                    config = config,
                    onToggleReadOnly = onToggleReadOnly,
                    onTogglePrivacy = onTogglePrivacy,
                    onSelectTokenOptimization = onSelectTokenOptimization
                )
            }

            item {
                DashboardAppUpdateCard(
                    config = config,
                    updateState = updateState,
                    onCheckForUpdates = onCheckForUpdates,
                    onOpenUpdatesSection = onOpenUpdatesSection,
                    onOpenUpdatePrompt = onOpenUpdatePrompt
                )
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun ServerPowerHeroCard(
    config: ServerConfig,
    stats: ServerRuntimeStats,
    endpoint: String,
    onToggleServer: () -> Unit,
    onStartTunnel: () -> Unit,
    onCopyEndpoint: () -> Unit,
    onCopyBearerToken: () -> Unit,
    onCopyAuthenticatedUrl: () -> Unit,
    onOpenConnectTab: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "server_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val glowColor = if (stats.isRunning) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (stats.isRunning) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glowColor.copy(alpha = if (stats.isRunning) 0.18f else 0.10f),
                                glowColor.copy(alpha = 0f)
                            ),
                            center = Offset(size.width * 0.88f, size.height * 0.18f),
                            radius = size.width * 0.65f
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.18f),
                        radius = size.width * 0.65f
                    )
                }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                if (stats.isRunning) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = pulseAlpha)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                }
                            )
                    )
                    Text(
                        text = stringResource(
                            if (stats.isRunning) R.string.server_status_online else R.string.server_status_offline
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (stats.isRunning) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (config.hasPublicHttpsUrl(stats.liveTunnelUrl)) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Text(
                        text = when {
                            config.hasPublicHttpsUrl(stats.liveTunnelUrl) -> "HTTPS TUNNEL LIVE"
                            stats.tunnelStatus == TunnelStatus.CONNECTING -> "TUNNELING..."
                            else -> config.authMode.label
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (config.hasPublicHttpsUrl(stats.liveTunnelUrl)) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Android Remote Control MCP",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Standalone on-device MCP server with built-in HTTPS tunnel for Claude, ChatGPT & Gemini.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val isHttpsLive = config.hasPublicHttpsUrl(stats.liveTunnelUrl)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onCopyEndpoint),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    1.dp,
                    if (isHttpsLive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isHttpsLive -> "PUBLIC HTTPS TUNNEL URL (CLAUDE / GEMINI / CHATGPT)"
                                stats.tunnelStatus == TunnelStatus.CONNECTING -> "CREATING PUBLIC HTTPS TUNNEL URL..."
                                config.tunnelMode == TunnelMode.BUILT_IN_HTTPS -> "LOCAL URL (START SERVER FOR HTTPS TUNNEL)"
                                else -> "MCP ENDPOINT (${config.tunnelMode.label.uppercase()})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(2.dp))
                        if (stats.tunnelStatus == TunnelStatus.CONNECTING) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "Negotiating https://*.loca.lt/mcp...",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Text(
                                text = endpoint,
                                fontFamily = MonoFontFamily,
                                fontSize = 13.sp,
                                color = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onCopyEndpoint,
                        modifier = Modifier.testTag("copy_endpoint_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy MCP tunnel URL",
                            tint = if (isHttpsLive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (config.authMode != AuthMode.OPEN_LAN) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "AUTH TOKEN (${config.authMode.label.uppercase()})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = config.bearerToken,
                            fontFamily = MonoFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onCopyBearerToken,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("copy_bearer_token_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Token", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = onCopyAuthenticatedUrl,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("copy_auth_url_button"),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Copy ?token URL", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            if (stats.tunnelStatus == TunnelStatus.ERROR && !stats.tunnelError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Tunnel error: ${stats.tunnelError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onStartTunnel,
                            modifier = Modifier.padding(start = 8.dp)
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }

            stats.lastError?.let { err ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onToggleServer,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("server_toggle_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = if (stats.isRunning) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                ) {
                    Icon(
                        imageVector = if (stats.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(if (stats.isRunning) R.string.server_stop else R.string.server_start),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onOpenConnectTab,
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("open_connect_guide_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text("Setup")
                }
            }
        }
    }
}

@Composable
private fun OAuthApprovalBanner(
    approval: OAuthPendingApproval,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(26.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.oauth_approval_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "${approval.clientName} wants MCP access to this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Text(
                        text = approval.verificationCode,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        letterSpacing = 4.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.oauth_approval_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("deny_oauth_button")
                ) {
                    Text(stringResource(R.string.deny))
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("approve_oauth_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Text(stringResource(R.string.approve))
                }
            }
        }
    }
}

@Composable
private fun MetricsStrip(stats: ServerRuntimeStats, config: ServerConfig) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MetricTile(
            label = "MCP CALLS",
            value = stats.totalRequests.toString(),
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            label = "TOKENS SAVED",
            value = if (stats.totalTokensSaved >= 1000) {
                "${"%.1f".format(stats.totalTokensSaved / 1000f)}k"
            } else {
                stats.totalTokensSaved.toString()
            },
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f)
        )
        MetricTile(
            label = "PII MASKED",
            value = if (config.privacy.enabled) stats.totalPiiRedactions.toString() else "OFF",
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = MonoFontFamily,
                color = accent
            )
        }
    }
}

@Composable
private fun ReadinessChecklistCard(
    readiness: DeviceReadiness,
    accessibilityTelemetry: com.example.service.AccessibilityTelemetry,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAccessibilityInspector: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRequestPostNotifications: () -> Unit
) {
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.readiness_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedButton(
                    onClick = onOpenAccessibilityInspector,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("open_a11y_inspector_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.a11y_inspect_button),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            val a11ySubtitle = if (readiness.accessibilityEnabled && accessibilityTelemetry.screenWidth > 0) {
                "${accessibilityTelemetry.screenWidth}x${accessibilityTelemetry.screenHeight} • ${accessibilityTelemetry.cachedNodeCount} nodes • ${accessibilityTelemetry.gesturesDispatched} gestures"
            } else {
                stringResource(R.string.accessibility_subtitle)
            }

            ReadinessRow(
                icon = Icons.Rounded.AccessibilityNew,
                title = stringResource(R.string.accessibility_title),
                subtitle = a11ySubtitle,
                isReady = readiness.accessibilityEnabled,
                required = true,
                onClick = if (readiness.accessibilityEnabled) onOpenAccessibilityInspector else onOpenAccessibilitySettings,
                tag = "readiness_accessibility_row"
            )
            ReadinessRow(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.notifications_title),
                subtitle = stringResource(R.string.notifications_subtitle),
                isReady = readiness.notificationListenerEnabled,
                required = false,
                onClick = onOpenNotificationSettings,
                tag = "readiness_notifications_row"
            )
            ReadinessRow(
                icon = Icons.Rounded.BatteryChargingFull,
                title = stringResource(R.string.battery_title),
                subtitle = stringResource(R.string.battery_subtitle),
                isReady = readiness.batteryOptimizationIgnored,
                required = false,
                onClick = onOpenBatterySettings,
                tag = "readiness_battery_row"
            )
            if (!readiness.postNotificationsGranted) {
                ReadinessRow(
                    icon = Icons.Rounded.NotificationsNone,
                    title = stringResource(R.string.post_notifications_title),
                    subtitle = stringResource(R.string.post_notifications_subtitle),
                    isReady = false,
                    required = false,
                    onClick = onRequestPostNotifications,
                    tag = "readiness_post_notifications_row"
                )
            }
        }
    }
}

@Composable
private fun ReadinessRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isReady: Boolean,
    required: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isReady) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else if (required) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isReady) {
                            MaterialTheme.colorScheme.secondary
                        } else if (required) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isReady) "ACTIVE" else if (required) "REQUIRED" else "OPTIONAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isReady) {
                            MaterialTheme.colorScheme.secondary
                        } else if (required) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Icon(
                imageVector = if (isReady) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = if (isReady) "Active" else "Open Android settings",
                tint = if (isReady) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun QuickGuardrailsCard(
    config: ServerConfig,
    onToggleReadOnly: (Boolean) -> Unit,
    onTogglePrivacy: (Boolean) -> Unit,
    onSelectTokenOptimization: (TokenOptimizationLevel) -> Unit
) {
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
            Text(
                text = "Runtime Guardrails & Token Mode",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Column {
                        Text("Privacy Mode (PII Redaction)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Pseudonymizes emails, phones, cards & OTPs locally",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = config.privacy.enabled,
                    onCheckedChange = onTogglePrivacy,
                    modifier = Modifier.testTag("dashboard_privacy_switch")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text("Read-Only Safety Lock", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Allows screen reading & telemetry, blocks taps and typing",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = config.readOnlyMode,
                    onCheckedChange = onToggleReadOnly,
                    modifier = Modifier.testTag("dashboard_readonly_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Screen Tree Token Optimization",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TokenOptimizationLevel.entries.forEach { level ->
                        FilterChip(
                            selected = config.tokenOptimization == level,
                            onClick = { onSelectTokenOptimization(level) },
                            label = { Text(level.label, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    text = config.tokenOptimization.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AccountStatusBar(
    isSignedIn: Boolean,
    isSigningIn: Boolean,
    displayName: String,
    email: String,
    cloudSyncError: String?,
    authError: String?,
    onDismissCloudError: () -> Unit,
    onDismissAuthError: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOut: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            text = if (isSignedIn) {
                                displayName.ifBlank { "Google Operator" }
                            } else {
                                "Local Mode"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isSignedIn) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = if (isSignedIn) "CLOUD SYNC" else "DEVICE ONLY",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSignedIn) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isSignedIn) {
                            email.ifBlank { "Synced with Firebase Firestore" }
                        } else {
                            "Sign in anytime to sync macros & audit logs"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                if (isSignedIn) {
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("sign_out_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("Sign out", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Button(
                        onClick = onSignInWithGoogle,
                        enabled = !isSigningIn,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("dashboard_sign_in_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        if (isSigningIn) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text("Sign in", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (isSignedIn && !cloudSyncError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismissCloudError)
                ) {
                    Text(
                        text = "Cloud Sync: $cloudSyncError (tap to dismiss)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            if (!isSignedIn && !authError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onDismissAuthError)
                ) {
                    Text(
                        text = "Sign-in: $authError (tap to dismiss)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
    }
}

internal fun copyText(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
