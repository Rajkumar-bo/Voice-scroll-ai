package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.HealthWatchdogState
import com.example.service.HealthWatchdogHelper
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor

/**
 * 3D Blender-styled status panel displaying the live Foreground Service, PARTIAL_WAKE_LOCK,
 * and /health self-watchdog status guarding port 3080 against HyperOS background kills.
 * Supports one-tap or long-press copying of any error/diagnostic report.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HyperOsWatchdogGuardCard(
    isServerRunning: Boolean,
    watchedPort: Int,
    watchdog: HealthWatchdogState,
    serverLastError: String?,
    onRunHealthCheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val effectivePort = watchdog.watchedPort.takeIf { it in 1..65535 } ?: watchedPort
    val activeError = watchdog.lastError?.takeIf { it.isNotBlank() }
        ?: serverLastError?.takeIf { it.isNotBlank() }

    val allGuarded = isServerRunning && watchdog.foregroundActive && watchdog.wakeLockHeld && watchdog.healthy
    val accentColor = when {
        !activeError.isNullOrBlank() -> MaterialTheme.colorScheme.error
        allGuarded -> MaterialTheme.colorScheme.secondary
        isServerRunning -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }

    val copyReportText = HealthWatchdogHelper.buildErrorReport(
        watchdog.copy(
            watchedPort = effectivePort,
            lastError = activeError
        )
    )

    fun copyGuardReport(customText: String = copyReportText) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("HyperOS Port $effectivePort Guard Report", customText))
        Toast.makeText(
            context,
            context.getString(R.string.watchdog_guard_copied_toast),
            Toast.LENGTH_SHORT
        ).show()
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hyperos_watchdog_guard_card"),
        shape = RoundedCornerShape(20.dp),
        cornerRadius = 20.dp,
        containerColor = glassCardContainerColor(accent = accentColor),
        borderColor = accentColor.copy(alpha = 0.55f),
        accentColor = accentColor,
        tiltMultiplier = 1.0f,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = { copyGuardReport() },
                        onLongClick = { copyGuardReport() }
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Emoji3DAnimated(
                    emoji = if (allGuarded) "🛡️" else if (!activeError.isNullOrBlank()) "⚠️" else "🔋",
                    size = 36.dp,
                    fontSize = 18.sp,
                    accentColor = accentColor
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text3DAnimated(
                        text = stringResource(R.string.watchdog_guard_title, effectivePort),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        depthColor = accentColor.copy(alpha = 0.25f),
                        layers = 2,
                        depthStepDp = 0.6.dp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.watchdog_guard_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GuardStatusChip(
                        emoji = "⚡",
                        label = stringResource(
                            if (watchdog.foregroundActive) R.string.watchdog_guard_fgs_active
                            else R.string.watchdog_guard_fgs_idle
                        ),
                        active = watchdog.foregroundActive,
                        activeColor = MaterialTheme.colorScheme.secondary,
                        tag = "watchdog_chip_fgs"
                    )
                    GuardStatusChip(
                        emoji = "🔒",
                        label = stringResource(
                            if (watchdog.wakeLockHeld) R.string.watchdog_guard_wakelock_held
                            else R.string.watchdog_guard_wakelock_idle
                        ),
                        active = watchdog.wakeLockHeld,
                        activeColor = MaterialTheme.colorScheme.secondary,
                        tag = "watchdog_chip_wakelock"
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GuardStatusChip(
                        emoji = "💓",
                        label = when {
                            !isServerRunning -> stringResource(R.string.watchdog_guard_health_standby, effectivePort)
                            watchdog.healthy -> stringResource(R.string.watchdog_guard_health_ok, effectivePort)
                            else -> stringResource(R.string.watchdog_guard_health_failing, effectivePort)
                        },
                        active = isServerRunning && watchdog.healthy,
                        activeColor = if (!isServerRunning || watchdog.healthy) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        tag = "watchdog_chip_health"
                    )
                    if (watchdog.wifiLockHeld) {
                        GuardStatusChip(
                            emoji = "📶",
                            label = stringResource(R.string.watchdog_guard_wifi_held),
                            active = true,
                            activeColor = MaterialTheme.colorScheme.primary,
                            tag = "watchdog_chip_wifilock"
                        )
                    }
                }
            }

            val latencyText = watchdog.lastLatencyMs?.let { "${it}ms" } ?: "--"
            Text(
                text = stringResource(
                    R.string.watchdog_guard_metrics_line,
                    watchdog.totalChecks,
                    watchdog.healRestartCount,
                    latencyText
                ),
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("watchdog_guard_metrics_text")
            )

            if (!activeError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(
                            onClick = { copyGuardReport("$activeError\n\n$copyReportText") },
                            onLongClick = { copyGuardReport("$activeError\n\n$copyReportText") }
                        )
                        .testTag("watchdog_guard_error_box")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = activeError,
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "📋 ${stringResource(R.string.watchdog_guard_error_hint)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        onRunHealthCheck()
                        Toast.makeText(
                            context,
                            context.getString(R.string.watchdog_guard_check_toast, effectivePort),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("watchdog_run_health_check_btn"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HealthAndSafety,
                        contentDescription = stringResource(R.string.watchdog_guard_check_btn),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.watchdog_guard_check_btn),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { copyGuardReport() },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("watchdog_copy_report_btn"),
                    border = glassBorderStroke(accent = accentColor),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.watchdog_guard_copy_report_btn),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.watchdog_guard_copy_report_btn),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun GuardStatusChip(
    emoji: String,
    label: String,
    active: Boolean,
    activeColor: Color,
    tag: String
) {
    val bgColor = if (active) {
        activeColor.copy(alpha = 0.16f)
    } else {
        glassInnerPanelColor()
    }
    val borderColor = if (active) {
        activeColor.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val textColor = if (active) {
        activeColor
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = emoji, fontSize = 11.sp)
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
