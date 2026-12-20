package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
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
import com.example.data.OAuthAuthorizedClient
import com.example.data.OAuthSecurityPolicy
import com.example.security.OAuthTokenCountdownSnapshot
import com.example.security.OAuthTokenLifecycleHelper
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dynamic glassmorphic OAuth 2.1 Token Expiration Countdown Timer and Auto-Refresh panel.
 *
 * Displays:
 * - Real-time 1-second countdown ring & progress bar tracking the soonest-to-expire or selected session
 * - Lead-window trigger marker along the animated progress bar and ring
 * - Live Auto-Refresh Token toggle synced with [OAuthSecurityPolicy.autoRotateExpiringTokens]
 * - Quick lead-window presets (5m / 15m / 30m) and one-tap Refresh / Demo 90s TTL controls
 *
 * Security: Displays only masked fingerprints (`arc_at_••••xxxxxx`) and metadata — never raw tokens.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OAuthTokenCountdownCard(
    activeSessions: List<OAuthAuthorizedClient>,
    policy: OAuthSecurityPolicy,
    onToggleAutoRefresh: (Boolean) -> Unit,
    onSelectLeadMinutes: (Int) -> Unit,
    onRefreshSession: (String) -> Unit,
    onRotateSession: (String) -> Unit = onRefreshSession,
    onTriggerDemoExpiry: () -> Unit,
    onOpenSecuritySessions: (() -> Unit)? = null,
    lastAutoRefreshAtMs: Long? = null,
    nowMsOverride: Long? = null,
    modifier: Modifier = Modifier
) {
    var selectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var liveNowMs by remember {
        mutableLongStateOf(nowMsOverride ?: System.currentTimeMillis())
    }
    LaunchedEffect(nowMsOverride, activeSessions) {
        if (nowMsOverride != null) {
            liveNowMs = nowMsOverride
        } else {
            while (true) {
                liveNowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val effectiveNowMs = nowMsOverride ?: liveNowMs

    val trackedSession = remember(activeSessions, selectedSessionId) {
        OAuthTokenLifecycleHelper.selectTrackedSession(
            sessions = activeSessions,
            preferredSessionId = selectedSessionId
        )
    }
    val snapshot = remember(trackedSession, policy, effectiveNowMs) {
        trackedSession?.let {
            OAuthTokenLifecycleHelper.computeSnapshot(
                session = it,
                policy = policy,
                nowMs = effectiveNowMs
            )
        }
    }

    val statusAccent = when {
        snapshot == null -> MaterialTheme.colorScheme.primary
        snapshot.isExpired -> MaterialTheme.colorScheme.error
        snapshot.isInWarningWindow -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 22.dp, accentColor = statusAccent)
            .testTag("oauth_token_countdown_card"),
        shape = MaterialTheme.shapes.extraLarge,
        colors = glassCardColors(accent = statusAccent),
        border = glassBorderStroke(
            accent = statusAccent,
            isHighlighted = snapshot?.isInWarningWindow == true || snapshot?.isExpired == true,
            width = if (snapshot?.isExpired == true || snapshot?.isInWarningWindow == true) 1.4.dp else 1.dp
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon3DAnimated(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = stringResource(R.string.oauth_countdown_icon_desc),
                    containerSize = 36.dp,
                    iconSize = 20.dp,
                    accentColor = statusAccent,
                    secondaryColor = MaterialTheme.colorScheme.primary,
                    showOrbitRing = snapshot != null && !snapshot.isExpired,
                    active = snapshot != null && !snapshot.isExpired
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.oauth_countdown_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.oauth_countdown_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (activeSessions.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusAccent.copy(alpha = 0.18f),
                        border = BorderStroke(0.9.dp, statusAccent.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = "${activeSessions.size} LIVE",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = statusAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Session Switcher (when multiple active sessions exist)
            if (activeSessions.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activeSessions.forEach { session ->
                        val isSelected = session.sessionId == trackedSession?.sessionId
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedSessionId = session.sessionId },
                            label = {
                                Text(
                                    text = "${session.clientName} (${session.tokenFingerprint.takeLast(6)})",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.5.sp,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.testTag("oauth_countdown_session_chip_${session.sessionId}")
                        )
                    }
                }
            }

            // Live Countdown Ring + Progress Details (or informative ready state)
            if (snapshot != null) {
                OAuthCountdownHeroContent(
                    snapshot = snapshot,
                    policy = policy,
                    statusAccent = statusAccent,
                    lastAutoRefreshAtMs = lastAutoRefreshAtMs,
                    timeFmt = timeFmt
                )
            } else {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(),
                    border = glassBorderStroke()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OAuthCountdownRingGauge(
                            progressFraction = 0f,
                            leadThresholdFraction = 0.25f,
                            accentColor = MaterialTheme.colorScheme.primary,
                            countdownText = "--:--",
                            percentLabel = "IDLE",
                            pulseActive = policy.autoRotateExpiringTokens,
                            modifier = Modifier.size(78.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.oauth_countdown_empty_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.oauth_countdown_empty_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Auto-Refresh Token Toggle + Lead Window Selector
            OAuthAutoRefreshControlPanel(
                autoRotateEnabled = policy.autoRotateExpiringTokens,
                rotationLeadMinutes = policy.rotationLeadMinutes,
                accentColor = statusAccent,
                onToggleAutoRefresh = onToggleAutoRefresh,
                onSelectLeadMinutes = onSelectLeadMinutes
            )

            // Action Controls Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (snapshot != null) {
                    Button(
                        onClick = {
                            if (snapshot.hasValidRefresh) {
                                onRefreshSession(snapshot.session.sessionId)
                            } else {
                                onRotateSession(snapshot.session.sessionId)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = statusAccent,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .press3D()
                            .testTag("oauth_countdown_refresh_now")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(
                                if (snapshot.hasValidRefresh) R.string.oauth_countdown_refresh_now
                                else R.string.oauth_countdown_rotate_now
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }

                OutlinedButton(
                    onClick = onTriggerDemoExpiry,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .press3D()
                        .testTag("oauth_countdown_demo_ttl")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.oauth_countdown_demo_ttl),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1
                    )
                }

                if (onOpenSecuritySessions != null) {
                    OutlinedButton(
                        onClick = onOpenSecuritySessions,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .press3D()
                            .testTag("oauth_countdown_open_sessions")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = stringResource(R.string.oauth_countdown_open_sessions),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OAuthCountdownHeroContent(
    snapshot: OAuthTokenCountdownSnapshot,
    policy: OAuthSecurityPolicy,
    statusAccent: Color,
    lastAutoRefreshAtMs: Long?,
    timeFmt: SimpleDateFormat
) {
    val countdownLabel = OAuthTokenLifecycleHelper.formatDetailedCountdown(snapshot.remainingMs)
    val percentInt = (snapshot.progressFraction * 100f).roundToInt().coerceIn(0, 100)
    val statusBadgeText = when {
        snapshot.isExpired -> stringResource(R.string.oauth_countdown_status_expired)
        snapshot.autoRefreshArmed && snapshot.isInsideLeadWindow -> stringResource(R.string.oauth_countdown_status_lead)
        snapshot.autoRefreshArmed -> stringResource(R.string.oauth_countdown_status_armed)
        !snapshot.hasValidRefresh -> stringResource(R.string.oauth_countdown_status_reauth)
        else -> stringResource(R.string.oauth_countdown_status_manual)
    }
    val subStatusText = when {
        snapshot.isExpired -> "Token expired — refresh or re-authenticate"
        snapshot.autoRefreshArmed && snapshot.msUntilAutoRefresh > 0L -> stringResource(
            R.string.oauth_countdown_triggers_in,
            OAuthTokenLifecycleHelper.formatDetailedCountdown(snapshot.msUntilAutoRefresh)
        )
        snapshot.autoRefreshArmed -> "Inside ${policy.rotationLeadMinutes}m lead window — auto-refreshing"
        !snapshot.hasValidRefresh -> "No offline_access refresh token granted"
        else -> "Auto-refresh paused • manual refresh before 00:00"
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = glassInnerPanelColor(),
        border = glassBorderStroke(accent = statusAccent, isHighlighted = snapshot.isInWarningWindow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OAuthCountdownRingGauge(
                    progressFraction = snapshot.progressFraction,
                    leadThresholdFraction = snapshot.leadThresholdFraction,
                    accentColor = statusAccent,
                    countdownText = countdownLabel,
                    percentLabel = stringResource(R.string.oauth_countdown_ttl_percent, percentInt),
                    pulseActive = snapshot.autoRefreshArmed || snapshot.isInWarningWindow,
                    modifier = Modifier.size(92.dp)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusAccent.copy(alpha = 0.20f),
                        border = BorderStroke(0.8.dp, statusAccent.copy(alpha = 0.65f))
                    ) {
                        Text(
                            text = statusBadgeText,
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = statusAccent,
                            maxLines = 1,
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("oauth_countdown_status_badge")
                        )
                    }

                    Text(
                        text = snapshot.session.clientName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("oauth_countdown_client_name")
                    )

                    Text(
                        text = "${snapshot.session.tokenFingerprint} • ${snapshot.session.grantType}",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = subStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (snapshot.isInWarningWindow || snapshot.isExpired) statusAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("oauth_countdown_substatus")
                    )

                    if (lastAutoRefreshAtMs != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.oauth_countdown_last_auto,
                                    timeFmt.format(Date(lastAutoRefreshAtMs))
                                ),
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            AnimatedTokenTtlProgressBar(
                progressFraction = snapshot.progressFraction,
                leadThresholdFraction = snapshot.leadThresholdFraction,
                showLeadMarker = snapshot.autoRefreshArmed,
                accentColor = statusAccent,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("oauth_countdown_progress_bar")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Issued ${timeFmt.format(Date(snapshot.session.grantedAtMs))}",
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (snapshot.autoRefreshArmed) {
                        "Lead marker @ ${policy.rotationLeadMinutes}m • $percentInt%"
                    } else {
                        "Expires ${timeFmt.format(Date(snapshot.session.expiresAtMs))} • $percentInt%"
                    },
                    fontFamily = MonoFontFamily,
                    fontSize = 10.sp,
                    color = statusAccent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
internal fun OAuthCountdownRingGauge(
    progressFraction: Float,
    leadThresholdFraction: Float,
    accentColor: Color,
    countdownText: String,
    percentLabel: String,
    pulseActive: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "oauth_ring_progress"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
    val markerColor = MaterialTheme.colorScheme.tertiary

    val infinite = rememberInfiniteTransition(label = "oauth_ring_orbit")
    val orbitAngle by infinite.animateFloat(
        initialValue = -90f,
        targetValue = 270f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "oauth_ring_orbit_angle"
    )
    val haloAlpha by infinite.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "oauth_ring_halo_alpha"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val minSide = size.minDimension
            if (minSide <= 2f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val strokePx = 6.5.dp.toPx()
            val inset = strokePx * 1.15f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val arcTopLeft = Offset(inset, inset)

            if (pulseActive) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = haloAlpha),
                            accentColor.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = minSide * 0.56f
                    ),
                    radius = minSide * 0.56f,
                    center = center
                )
            }

            // Recessed track circle
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Lead-window threshold notch on ring
            val leadSweep = (leadThresholdFraction.coerceIn(0.04f, 0.90f)) * 360f
            val leadRad = ((-90f + leadSweep) * PI / 180.0)
            val ringRadius = arcSize.minDimension / 2f
            val notchInner = ringRadius - strokePx * 0.65f
            val notchOuter = ringRadius + strokePx * 0.65f
            drawLine(
                color = markerColor.copy(alpha = 0.85f),
                start = Offset(
                    center.x + (cos(leadRad) * notchInner).toFloat(),
                    center.y + (sin(leadRad) * notchInner).toFloat()
                ),
                end = Offset(
                    center.x + (cos(leadRad) * notchOuter).toFloat(),
                    center.y + (sin(leadRad) * notchOuter).toFloat()
                ),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Active countdown progress sweep
            val sweepAngle = (animatedProgress * 360f).coerceIn(0f, 360f)
            if (sweepAngle > 0.5f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(accentColor, primaryColor, accentColor),
                        center = center
                    ),
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }

            // Subtle rotating bead when auto-refresh is armed
            if (pulseActive) {
                val orbRad = (orbitAngle * PI / 180.0)
                val beadCenter = Offset(
                    center.x + (cos(orbRad) * (ringRadius + strokePx * 0.05f)).toFloat(),
                    center.y + (sin(orbRad) * (ringRadius + strokePx * 0.05f)).toFloat()
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = 2.4.dp.toPx(),
                    center = beadCenter
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = countdownText,
                fontFamily = MonoFontFamily,
                fontSize = if (countdownText.length > 5) 12.sp else 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.testTag("oauth_countdown_timer_text")
            )
            Text(
                text = percentLabel,
                fontFamily = MonoFontFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Reusable smooth animated horizontal progress bar for OAuth 2.1 token TTL.
 */
@Composable
fun AnimatedTokenTtlProgressBar(
    progressFraction: Float,
    leadThresholdFraction: Float = 0.25f,
    showLeadMarker: Boolean = true,
    accentColor: Color = MaterialTheme.colorScheme.secondary,
    modifier: Modifier = Modifier
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "oauth_linear_ttl_progress"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
    val leadColor = MaterialTheme.colorScheme.tertiary
    val primaryColor = MaterialTheme.colorScheme.primary

    Canvas(
        modifier = modifier
            .height(9.dp)
            .clip(RoundedCornerShape(50))
    ) {
        val barHeight = size.height
        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)

        // Track
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = radius
        )

        // Animated gradient fill
        val fillWidth = (size.width * animatedProgress).coerceIn(0f, size.width)
        if (fillWidth > 1f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(primaryColor, accentColor),
                    startX = 0f,
                    endX = fillWidth.coerceAtLeast(1f)
                ),
                topLeft = Offset.Zero,
                size = Size(fillWidth, barHeight),
                cornerRadius = radius
            )
            // Bright specular cap on progress tip
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = (barHeight * 0.36f),
                center = Offset((fillWidth - barHeight * 0.45f).coerceAtLeast(barHeight * 0.5f), barHeight / 2f)
            )
        }

        // Auto-refresh lead window threshold marker
        if (showLeadMarker) {
            val markerX = (size.width * leadThresholdFraction.coerceIn(0.04f, 0.90f))
            drawLine(
                color = leadColor.copy(alpha = 0.92f),
                start = Offset(markerX, 0f),
                end = Offset(markerX, barHeight),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OAuthAutoRefreshControlPanel(
    autoRotateEnabled: Boolean,
    rotationLeadMinutes: Int,
    accentColor: Color,
    onToggleAutoRefresh: (Boolean) -> Unit,
    onSelectLeadMinutes: (Int) -> Unit
) {
    val spinTransition = rememberInfiniteTransition(label = "auto_refresh_spin")
    val iconAngle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "auto_refresh_icon_angle"
    )

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = glassInnerPanelColor(),
        border = glassBorderStroke(
            accent = if (autoRotateEnabled) accentColor else MaterialTheme.colorScheme.outlineVariant,
            isHighlighted = autoRotateEnabled
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = (if (autoRotateEnabled) accentColor else MaterialTheme.colorScheme.surfaceContainerHigh).copy(alpha = 0.22f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Autorenew,
                            contentDescription = stringResource(R.string.oauth_countdown_auto_icon_desc),
                            tint = if (autoRotateEnabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(19.dp)
                                .rotate(if (autoRotateEnabled) iconAngle else 0f)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.oauth_countdown_auto_refresh_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (autoRotateEnabled) {
                            stringResource(R.string.oauth_countdown_auto_refresh_on, rotationLeadMinutes)
                        } else {
                            stringResource(R.string.oauth_countdown_auto_refresh_off)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoRotateEnabled,
                    onCheckedChange = onToggleAutoRefresh,
                    modifier = Modifier.testTag("oauth_auto_refresh_toggle")
                )
            }

            AnimatedVisibility(
                visible = autoRotateEnabled,
                enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.oauth_countdown_lead_window_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(5, 15, 30).forEach { mins ->
                            FilterChip(
                                selected = rotationLeadMinutes == mins,
                                onClick = { onSelectLeadMinutes(mins) },
                                label = {
                                    Text(
                                        text = stringResource(R.string.oauth_countdown_lead_chip, mins),
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.sp
                                    )
                                },
                                modifier = Modifier.testTag("oauth_countdown_lead_$mins")
                            )
                        }
                    }
                }
            }
        }
    }
}
