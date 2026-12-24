package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.service.HealthAlertAction
import com.example.service.HealthAlertSeverity
import com.example.service.LiveHealthAlert
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassInnerPanelColor

/**
 * Compact live health banner with 1-tap fixes, shown only when an active issue
 * (low RAM pressure, Chrome HTTPS upgrade, tunnel drop, Termux offline, or battery restriction)
 * needs attention — zero vertical clutter when healthy.
 */
@Composable
fun LiveHealthAlertBanner(
    alerts: List<LiveHealthAlert>,
    onExecuteAction: (HealthAlertAction) -> Unit,
    onDismissAlert: (String) -> Unit,
    onOpenChecklist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = alerts.firstOrNull()
    AnimatedVisibility(
        visible = active != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        if (active == null) return@AnimatedVisibility
        val accent = when (active.severity) {
            HealthAlertSeverity.CRITICAL -> MaterialTheme.colorScheme.error
            HealthAlertSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
            HealthAlertSeverity.INFO -> MaterialTheme.colorScheme.primary
        }
        val extraCount = (alerts.size - 1).coerceAtLeast(0)

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("live_health_alert_banner"),
            shape = RoundedCornerShape(16.dp),
            color = glassInnerPanelColor(base = accent.copy(alpha = 0.14f)),
            border = glassBorderStroke(accent = accent)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Emoji3DAnimated(
                        emoji = active.emoji,
                        size = 26.dp,
                        fontSize = 13.sp,
                        accentColor = accent
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = active.title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (extraCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = accent.copy(alpha = 0.18f),
                                    onClick = onOpenChecklist,
                                    modifier = Modifier.testTag("live_health_extra_count_chip")
                                ) {
                                    Text(
                                        text = stringResource(R.string.health_banner_more_count, extraCount),
                                        fontFamily = MonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = active.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    CopyErrorIconButton(
                        title = active.title,
                        message = active.copyableDetail,
                        source = "LiveHealthAlertBanner",
                        tint = accent,
                        testTag = "live_health_copy_error_btn"
                    )

                    IconButton(
                        onClick = { onDismissAlert(active.id) },
                        modifier = Modifier.testTag("live_health_dismiss_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.health_banner_dismiss_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onExecuteAction(active.primaryAction) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .press3D()
                            .testTag("live_health_primary_action_btn")
                    ) {
                        Text(
                            text = active.primaryActionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    val secLabel = active.secondaryActionLabel
                    val secAction = active.secondaryAction
                    if (!secLabel.isNullOrBlank() && secAction != null) {
                        OutlinedButton(
                            onClick = { onExecuteAction(secAction) },
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_health_secondary_action_btn")
                        ) {
                            Text(
                                text = secLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = accent,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
