package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.OAuthTokenAlert
import com.example.data.OAuthTokenAlertSeverity
import com.example.security.OAuthTokenLifecycleHelper
import com.example.ui.theme.MonoFontFamily

/**
 * Persistent 3D-animated visual notification banner stack alerting the user whenever
 * OAuth 2.1 access tokens are nearing expiration or require manual re-authentication.
 *
 * Security: Displays only non-sensitive metadata (client name, masked fingerprint,
 * remaining TTL, and reason) — never raw access or refresh tokens.
 */
@Composable
fun OAuthTokenAlertBannerStack(
    alerts: List<OAuthTokenAlert>,
    autoRefreshEnabled: Boolean = true,
    onToggleAutoRefresh: ((Boolean) -> Unit)? = null,
    onRefreshSession: (String) -> Unit,
    onExtendSession: ((String) -> Unit)? = null,
    onReauthenticateClient: (clientId: String, clientName: String) -> Unit,
    onOpenSecuritySessions: () -> Unit,
    onDismissAlert: (OAuthTokenAlert) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedAll by rememberSaveable { mutableStateOf(false) }

    AnimatedVisibility(
        visible = alerts.isNotEmpty(),
        enter = expandVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        ) + fadeIn(tween(220)),
        exit = shrinkVertically(tween(200)) + fadeOut(tween(180)),
        modifier = modifier
    ) {
        val visibleAlerts = if (expandedAll || alerts.size <= 1) alerts else alerts.take(1)
        val hiddenCount = (alerts.size - visibleAlerts.size).coerceAtLeast(0)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("oauth_token_alert_banner_stack"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            visibleAlerts.forEachIndexed { index, alert ->
                OAuthTokenAlertBannerCard(
                    alert = alert,
                    autoRefreshEnabled = autoRefreshEnabled,
                    onToggleAutoRefresh = onToggleAutoRefresh,
                    extraAlertsCount = if (index == 0) hiddenCount else 0,
                    isStackExpanded = expandedAll,
                    showCollapseToggle = index == 0 && alerts.size > 1,
                    onToggleExpandStack = { expandedAll = !expandedAll },
                    onRefreshSession = onRefreshSession,
                    onExtendSession = onExtendSession,
                    onReauthenticateClient = onReauthenticateClient,
                    onOpenSecuritySessions = onOpenSecuritySessions,
                    onDismiss = { onDismissAlert(alert) }
                )
            }
        }
    }
}

@Composable
private fun OAuthTokenAlertBannerCard(
    alert: OAuthTokenAlert,
    autoRefreshEnabled: Boolean,
    onToggleAutoRefresh: ((Boolean) -> Unit)?,
    extraAlertsCount: Int,
    isStackExpanded: Boolean,
    showCollapseToggle: Boolean,
    onToggleExpandStack: () -> Unit,
    onRefreshSession: (String) -> Unit,
    onExtendSession: ((String) -> Unit)?,
    onReauthenticateClient: (clientId: String, clientName: String) -> Unit,
    onOpenSecuritySessions: () -> Unit,
    onDismiss: () -> Unit
) {
    val isCritical = alert.severity == OAuthTokenAlertSeverity.REAUTH_REQUIRED
    val accent = if (isCritical) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
    val onAccent = if (isCritical) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onTertiary
    val containerBg = if (isCritical) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.88f)
    }
    val onContainer = if (isCritical) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }

    val pulseTransition = rememberInfiniteTransition(label = "oauth_alert_pulse_${alert.alertId}")
    val borderGlowAlpha by pulseTransition.animateFloat(
        initialValue = if (isCritical) 0.45f else 0.35f,
        targetValue = if (isCritical) 0.95f else 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isCritical) 850 else 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "oauth_alert_border_glow"
    )

    val rawProgress = if (isCritical || alert.totalTtlMs <= 0L) {
        0f
    } else {
        (alert.remainingMs.toFloat() / alert.totalTtlMs.toFloat()).coerceIn(0f, 1f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "oauth_ttl_progress"
    )

    val countdownText = OAuthTokenLifecycleHelper.formatDetailedCountdown(alert.remainingMs)
    val badgeTitle = if (isCritical) {
        stringResource(R.string.oauth_banner_badge_reauth)
    } else {
        stringResource(R.string.oauth_banner_badge_expiring)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .card3DDepth(
                tiltMultiplier = 0.85f,
                maxTiltDeg = 4.2f,
                cornerRadius = 18.dp,
                accentColor = accent,
                enableSpecular = true
            )
            .testTag("oauth_token_banner_${alert.alertId}"),
        shape = RoundedCornerShape(18.dp),
        color = containerBg,
        tonalElevation = 6.dp,
        border = BorderStroke(1.3.dp, accent.copy(alpha = borderGlowAlpha))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.22f),
                            Color.Transparent,
                            accent.copy(alpha = 0.12f)
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Header Row: 3D Animated Countdown Orb + Client Info + Live Countdown + Dismiss
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TokenExpiry3DOrb(
                        accentColor = accent,
                        isCritical = isCritical,
                        progress = animatedProgress,
                        modifier = Modifier.size(40.dp)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accent.copy(alpha = 0.24f),
                                border = BorderStroke(0.8.dp, accent.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = badgeTitle,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accent,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                            ) {
                                Text(
                                    text = if (isCritical) {
                                        stringResource(R.string.oauth_banner_status_expired)
                                    } else {
                                        stringResource(R.string.oauth_banner_countdown_left, countdownText)
                                    },
                                    fontFamily = MonoFontFamily,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                                )
                            }
                        }

                        Text(
                            text = "${alert.clientName}  •  ${alert.tokenFingerprint}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = onContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = alert.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = onContainer.copy(alpha = 0.86f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(36.dp)
                            .testTag("oauth_banner_dismiss_${alert.alertId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.oauth_banner_dismiss_desc),
                            tint = onContainer.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Animated Remaining TTL Bar (shown for expiring tokens)
                if (!isCritical) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedProgress.coerceAtLeast(0.03f))
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            accent,
                                            MaterialTheme.colorScheme.error.copy(alpha = if (animatedProgress < 0.15f) 0.9f else 0.35f)
                                        )
                                    )
                                )
                        )
                    }
                }

                // Action Row: Primary Refresh / Re-Auth + Sessions Vault + Multi-Alert Stack Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val canRefreshDirectly = alert.canRefresh && alert.sessionId != null
                    Button(
                        onClick = {
                            if (canRefreshDirectly) {
                                onRefreshSession(alert.sessionId!!)
                            } else {
                                onReauthenticateClient(alert.clientId, alert.clientName)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = onAccent
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .press3D()
                            .testTag(
                                if (canRefreshDirectly) "oauth_banner_refresh_${alert.alertId}"
                                else "oauth_banner_reauth_${alert.alertId}"
                            )
                    ) {
                        Icon(
                            imageVector = if (canRefreshDirectly) Icons.Rounded.Refresh else Icons.Rounded.VpnKey,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (canRefreshDirectly) {
                                stringResource(R.string.oauth_banner_action_refresh)
                            } else {
                                stringResource(R.string.oauth_banner_action_reauth)
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    val activeSessionId = alert.sessionId
                    if (activeSessionId != null && onExtendSession != null) {
                        OutlinedButton(
                            onClick = { onExtendSession(activeSessionId) },
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .height(38.dp)
                                .press3D()
                                .testTag("oauth_banner_extend_${alert.alertId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = onContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.oauth_banner_action_extend),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = onContainer,
                                maxLines = 1
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenSecuritySessions,
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .press3D()
                            .testTag("oauth_banner_open_vault_${alert.alertId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = onContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.oauth_banner_action_vault),
                            fontSize = 11.5.sp,
                            color = onContainer,
                            maxLines = 1
                        )
                    }

                    if (alert.canRefresh && onToggleAutoRefresh != null) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (autoRefreshEnabled) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                            },
                            border = BorderStroke(
                                0.9.dp,
                                if (autoRefreshEnabled) MaterialTheme.colorScheme.secondary else accent.copy(alpha = 0.45f)
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .clickable { onToggleAutoRefresh(!autoRefreshEnabled) }
                                .testTag("oauth_banner_auto_refresh_${alert.alertId}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Autorenew,
                                    contentDescription = stringResource(R.string.oauth_banner_auto_refresh_desc),
                                    tint = if (autoRefreshEnabled) MaterialTheme.colorScheme.secondary else onContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(
                                        if (autoRefreshEnabled) R.string.oauth_banner_auto_refresh_on
                                        else R.string.oauth_banner_auto_refresh_off
                                    ),
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (autoRefreshEnabled) MaterialTheme.colorScheme.secondary else onContainer,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (showCollapseToggle) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                            border = BorderStroke(0.8.dp, accent.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onToggleExpandStack)
                                .testTag("oauth_banner_expand_stack")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (isStackExpanded) {
                                        stringResource(R.string.oauth_banner_stack_hide)
                                    } else {
                                        stringResource(R.string.oauth_banner_stack_more, extraAlertsCount)
                                    },
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = onContainer
                                )
                                Icon(
                                    imageVector = if (isStackExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = stringResource(R.string.oauth_banner_stack_toggle_desc),
                                    tint = onContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TokenExpiry3DOrb(
    accentColor: Color,
    isCritical: Boolean,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "token_orb_3d")
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isCritical) 2200 else 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "token_orb_angle"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isCritical) 750 else 1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "token_orb_pulse"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val diameter = size.minDimension
            if (diameter <= 1f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = diameter * 0.46f

            // Ambient 3D halo glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.34f * pulse),
                        accentColor.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = diameter * 0.56f
                ),
                radius = diameter * 0.56f,
                center = center
            )

            // Recessed track ring
            val strokePx = 2.6.dp.toPx()
            val arcInset = strokePx * 1.4f
            val arcSize = Size(size.width - arcInset * 2f, size.height - arcInset * 2f)
            val arcTopLeft = Offset(arcInset, arcInset)

            drawArc(
                color = accentColor.copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Active rotating / countdown orbital ring
            val sweep = if (isCritical) 115f else (progress * 360f).coerceIn(28f, 360f)
            val startAngle = if (isCritical) orbitAngle else -90f
            drawArc(
                color = accentColor.copy(alpha = 0.92f),
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            if (isCritical) {
                drawArc(
                    color = accentColor.copy(alpha = 0.48f),
                    startAngle = orbitAngle + 180f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx * 0.75f, cap = StrokeCap.Round)
                )
            }
        }

        Surface(
            shape = CircleShape,
            color = accentColor.copy(alpha = 0.20f),
            modifier = Modifier.size(26.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isCritical) Icons.Rounded.KeyOff else Icons.Rounded.Schedule,
                    contentDescription = if (isCritical) {
                        stringResource(R.string.oauth_banner_icon_reauth_desc)
                    } else {
                        stringResource(R.string.oauth_banner_icon_expiring_desc)
                    },
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

internal fun formatTokenCountdown(remainingMs: Long): String {
    val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return when {
        hours > 0L -> "%dh %02dm".format(hours, mins)
        mins > 0L -> "%d:%02d".format(mins, secs)
        else -> "${secs}s"
    }
}
