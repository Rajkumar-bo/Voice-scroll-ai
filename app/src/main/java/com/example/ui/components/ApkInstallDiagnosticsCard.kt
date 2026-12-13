package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.MonoFontFamily
import com.example.update.ApkInstallDiagnostics
import com.example.update.DiagnosticHapticCue
import com.example.update.DiagnosticStageId
import com.example.update.DiagnosticStageItem
import com.example.update.DiagnosticStageStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Enhanced 3D-animated APK Install & Upgrade Diagnostics panel featuring:
 * - Live 4-stage on-device diagnostic verification with smooth spring progress transitions
 * - Floating 3D holographic orbital progress ring with glowing scanner head & rotating reticle
 * - Interactive multi-pattern haptic feedback (scan start, per-stage tick, double-pulse completion,
 *   stage inspection, key copy, and accordion taps) with an inline Haptics ON/OFF toggle chip
 * - Signing certificate SHA-256 readout, conflict troubleshooting guide, and 1-tap App Info shortcut
 */
@Composable
fun ApkInstallDiagnosticsCard(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val composeHaptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val identity = remember(context) { ApkInstallDiagnostics.inspectCurrentInstall(context) }
    var stages by remember { mutableStateOf(ApkInstallDiagnostics.initialDiagnosticStages()) }
    var isScanning by remember { mutableStateOf(false) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var hapticsEnabled by rememberSaveable { mutableStateOf(true) }
    var showTroubleshooting by rememberSaveable { mutableStateOf(false) }
    var expandedStageIndex by rememberSaveable { mutableIntStateOf(-1) }
    var activeScanHeadline by remember { mutableStateOf("Ready to verify") }

    fun fireHaptic(cue: DiagnosticHapticCue, fallbackCompose: Boolean = false) {
        if (!hapticsEnabled) return
        ApkInstallDiagnostics.playDiagnosticHaptic(context, cue, enabled = true)
        if (fallbackCompose) {
            composeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun launchLiveDiagnosticScan(triggerStartHaptic: Boolean) {
        scanJob?.cancel()
        if (triggerStartHaptic) {
            fireHaptic(DiagnosticHapticCue.CLICK, fallbackCompose = true)
        }
        scanJob = scope.launch {
            isScanning = true
            val initial = ApkInstallDiagnostics.initialDiagnosticStages()
            stages = initial
            activeScanHeadline = "Initializing scan…"
            delay(130L)

            val updated = initial.toMutableList()
            for (index in updated.indices) {
                val stage = updated[index]
                activeScanHeadline = "Checking ${stage.title}…"
                updated[index] = stage.copy(status = DiagnosticStageStatus.SCANNING)
                stages = updated.toList()

                val evaluated = withContext(Dispatchers.IO) {
                    ApkInstallDiagnostics.evaluateStage(context, stage.id, identity)
                }
                delay(180L)

                updated[index] = evaluated
                stages = updated.toList()

                if (evaluated.status == DiagnosticStageStatus.WARNING) {
                    fireHaptic(DiagnosticHapticCue.WARNING_THUD)
                } else {
                    fireHaptic(DiagnosticHapticCue.STAGE_TICK)
                }
                delay(90L)
            }

            val allVerified = updated.all { it.status == DiagnosticStageStatus.VERIFIED }
            activeScanHeadline = if (allVerified) {
                "All 4 checks passed • Ready"
            } else {
                "Scan complete • Review notices"
            }
            isScanning = false
            fireHaptic(
                if (allVerified) DiagnosticHapticCue.COMPLETE_DOUBLE_PULSE else DiagnosticHapticCue.WARNING_THUD
            )
        }
    }

    // Automatically run an initial smooth verification pass when the card enters view
    LaunchedEffect(Unit) {
        launchLiveDiagnosticScan(triggerStartHaptic = false)
    }

    val completedCount = stages.count {
        it.status == DiagnosticStageStatus.VERIFIED || it.status == DiagnosticStageStatus.WARNING
    }
    val hasWarning = stages.any { it.status == DiagnosticStageStatus.WARNING }
    val rawProgress = when {
        stages.isEmpty() -> 0f
        isScanning -> {
            val scanningBonus = if (stages.any { it.status == DiagnosticStageStatus.SCANNING }) 0.12f else 0f
            ((completedCount.toFloat() / stages.size.toFloat()) + scanningBonus).coerceIn(0.05f, 0.96f)
        }
        else -> completedCount.toFloat() / stages.size.toFloat()
    }

    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "apk_diag_progress_spring"
    )

    val cardAccent by animateColorAsState(
        targetValue = when {
            isScanning -> MaterialTheme.colorScheme.primary
            hasWarning -> MaterialTheme.colorScheme.tertiary
            completedCount == stages.size -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "apk_diag_card_accent"
    )

    fun copySigningSha() {
        fireHaptic(DiagnosticHapticCue.CLICK, fallbackCompose = true)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("APK Signing SHA-256", identity.signingCertSha256))
        Toast.makeText(context, context.getString(R.string.apk_diag_sha_copied), Toast.LENGTH_SHORT).show()
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 2)
            .testTag("apk_install_diagnostics_card"),
        accentColor = cardAccent,
        borderColor = cardAccent.copy(alpha = 0.50f),
        borderWidth = 1.15.dp,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header with Title + Inline Interactive Haptics Toggle Chip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.6f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isScanning) Icons.Rounded.Radar else Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = cardAccent,
                        modifier = Modifier
                            .size(26.dp)
                            .floating3D(amplitudeDp = 2.dp, maxRotationDeg = 7f)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.apk_diag_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.apk_diag_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Inline Haptics ON/OFF Toggle Chip
                val hapticChipBg by animateColorAsState(
                    targetValue = if (hapticsEnabled) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    animationSpec = tween(220),
                    label = "haptics_chip_bg"
                )
                val hapticChipTint by animateColorAsState(
                    targetValue = if (hapticsEnabled) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(220),
                    label = "haptics_chip_tint"
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = hapticChipBg,
                    border = BorderStroke(
                        1.dp,
                        if (hapticsEnabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .press3D(pressScale = 0.93f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            val next = !hapticsEnabled
                            hapticsEnabled = next
                            if (next) {
                                ApkInstallDiagnostics.playDiagnosticHaptic(
                                    context,
                                    DiagnosticHapticCue.CLICK,
                                    enabled = true
                                )
                                composeHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        .testTag("apk_diag_haptics_toggle_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = stringResource(R.string.apk_diag_haptics_toggle_desc),
                            tint = hapticChipTint,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(
                                if (hapticsEnabled) R.string.apk_diag_haptics_on else R.string.apk_diag_haptics_off
                            ),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = hapticChipTint
                        )
                    }
                }
            }

            // Hero 3D Orbital Progress Ring + Live Telemetry Strip
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, cardAccent.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(
                        elevationLevel = 1.85f,
                        castShadowColor = cardAccent,
                        cornerRadius = 16.dp
                    )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ApkDiagnostic3DOrbitalGauge(
                        progress = animatedProgress,
                        isScanning = isScanning,
                        accentColor = cardAccent,
                        modifier = Modifier
                            .size(92.dp)
                            .floating3D(amplitudeDp = 2.5.dp, maxRotationDeg = 6f)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = cardAccent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, cardAccent.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = when {
                                    isScanning -> stringResource(R.string.apk_diag_ring_scanning)
                                    hasWarning -> stringResource(R.string.apk_diag_ring_review)
                                    else -> stringResource(R.string.apk_diag_ring_ready)
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = cardAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        AnimatedContent3D(
                            targetState = activeScanHeadline,
                            label = "apk_diag_headline_3d"
                        ) { headline ->
                            Text(
                                text = headline,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "v${identity.versionName} (#${identity.versionCode})",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "• ${identity.signingModeLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = cardAccent,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    }
                }
            }

            // Interactive 4-Stage Diagnostic Checklist with Smooth Transitions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.25f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                stages.forEachIndexed { idx, stage ->
                    DiagnosticStageRow(
                        stage = stage,
                        isExpanded = expandedStageIndex == idx,
                        onToggleExpand = {
                            fireHaptic(DiagnosticHapticCue.STAGE_TICK, fallbackCompose = true)
                            expandedStageIndex = if (expandedStageIndex == idx) -1 else idx
                        }
                    )
                }
            }

            // Signing Certificate SHA-256 Box
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.1f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "SIGNING CERT SHA-256 (${identity.applicationId})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = ApkInstallDiagnostics.formatShortFingerprint(identity.signingCertSha256),
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = ::copySigningSha,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .press3D()
                            .testTag("apk_diag_copy_sha_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.apk_diag_copy_sha_desc),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Expandable Troubleshooting Accordion
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.38f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        fireHaptic(DiagnosticHapticCue.CLICK, fallbackCompose = true)
                        showTroubleshooting = !showTroubleshooting
                    }
                    .testTag("apk_diag_toggle_troubleshoot")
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.apk_diag_troubleshoot_header),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (showTroubleshooting) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (showTroubleshooting) "Collapse install guide" else "Expand install guide",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    AnimatedVisibility(
                        visible = showTroubleshooting,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.apk_diag_step_1),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 16.sp
                            )
                            Text(
                                text = stringResource(R.string.apk_diag_step_2),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 16.sp
                            )
                            Text(
                                text = stringResource(R.string.apk_diag_step_3),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }

            // Action Buttons: Run Live Scan + Open App Info
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.5f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { launchLiveDiagnosticScan(triggerStartHaptic = true) },
                    enabled = !isScanning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("apk_diag_run_scan_btn"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (isScanning) R.string.apk_diag_scanning_label else R.string.apk_diag_run_scan
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = {
                        fireHaptic(DiagnosticHapticCue.CLICK, fallbackCompose = true)
                        if (!ApkInstallDiagnostics.openAppInfoSettings(context)) {
                            Toast.makeText(context, "Unable to open Android App Info.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("apk_diag_open_app_info_btn"),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.apk_diag_open_app_info),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Floating 3D orbital progress gauge with spring-animated sweep arc, glowing orbiting
 * scanner particle, rotating dashed outer reticle while scanning, and percentage core.
 */
@Composable
private fun ApkDiagnostic3DOrbitalGauge(
    progress: Float,
    isScanning: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val secondaryGlow = MaterialTheme.colorScheme.primary

    val infiniteTransition = rememberInfiniteTransition(label = "apk_diag_ring_orbit")
    val reticleRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isScanning) 2400 else 9500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "apk_diag_reticle_rot"
    )
    val pulseGlow by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "apk_diag_pulse_glow"
    )

    val pct = (progress.coerceIn(0f, 1f) * 100f).roundToInt()

    Box(
        modifier = modifier.semantics {
            contentDescription = "APK diagnostic scan progress $pct percent"
        },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = (size.minDimension / 2f) - 4.dp.toPx()
            val arcRadius = outerRadius - 6.dp.toPx()
            if (outerRadius <= 2f || arcRadius <= 1f) return@Canvas

            // Ambient radial holographic glow
            val glowRadius = (outerRadius * 1.05f).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = (0.22f * pulseGlow).coerceIn(0f, 1f)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = center
            )

            // Rotating dashed outer 3D scanner reticle
            rotate(degrees = reticleRotation, pivot = center) {
                drawCircle(
                    color = accentColor.copy(alpha = if (isScanning) 0.55f else 0.28f),
                    radius = outerRadius,
                    center = center,
                    style = Stroke(
                        width = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 10f), 0f)
                    )
                )
            }

            // Base circular track
            val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
            val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            )

            // Smooth spring-interpolated sweep progress arc
            val sweepDeg = (progress.coerceIn(0f, 1f) * 360f).coerceAtLeast(4f)
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(secondaryGlow, accentColor, accentColor),
                    center = center
                ),
                startAngle = -90f,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            )

            // Glowing orbiting head particle at the arc tip
            val tipRad = ((-90f + sweepDeg) * PI / 180.0)
            val tipPos = Offset(
                x = center.x + (cos(tipRad) * arcRadius).toFloat(),
                y = center.y + (sin(tipRad) * arcRadius).toFloat()
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.32f * pulseGlow),
                radius = 7.dp.toPx(),
                center = tipPos
            )
            drawCircle(
                color = Color.White,
                radius = 3.dp.toPx(),
                center = tipPos
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$pct%",
                fontFamily = MonoFontFamily,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
            Text(
                text = if (isScanning) "SCAN" else "OK",
                fontFamily = MonoFontFamily,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DiagnosticStageRow(
    stage: DiagnosticStageItem,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val statusColor by animateColorAsState(
        targetValue = when (stage.status) {
            DiagnosticStageStatus.VERIFIED -> MaterialTheme.colorScheme.secondary
            DiagnosticStageStatus.SCANNING -> MaterialTheme.colorScheme.primary
            DiagnosticStageStatus.WARNING -> MaterialTheme.colorScheme.tertiary
            DiagnosticStageStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(260),
        label = "diag_stage_color_${stage.id}"
    )

    val containerColor by animateColorAsState(
        targetValue = when (stage.status) {
            DiagnosticStageStatus.SCANNING -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            DiagnosticStageStatus.VERIFIED -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f)
            DiagnosticStageStatus.WARNING -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)
            DiagnosticStageStatus.PENDING -> MaterialTheme.colorScheme.surfaceContainerLowest
        },
        animationSpec = tween(260),
        label = "diag_stage_bg_${stage.id}"
    )

    val iconPopScale by animateFloatAsState(
        targetValue = when (stage.status) {
            DiagnosticStageStatus.VERIFIED -> 1.08f
            DiagnosticStageStatus.SCANNING -> 1.04f
            else -> 0.96f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "diag_stage_icon_scale_${stage.id}"
    )

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = containerColor,
        border = BorderStroke(
            width = if (stage.status == DiagnosticStageStatus.SCANNING || isExpanded) 1.2.dp else 0.8.dp,
            color = statusColor.copy(alpha = if (stage.status == DiagnosticStageStatus.PENDING) 0.25f else 0.50f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .press3D(pressScale = 0.98f)
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onToggleExpand)
            .testTag("apk_diag_stage_${stage.id.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            scaleX = iconPopScale
                            scaleY = iconPopScale
                        },
                    contentAlignment = Alignment.Center
                ) {
                    when (stage.status) {
                        DiagnosticStageStatus.SCANNING -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = statusColor
                            )
                        }
                        DiagnosticStageStatus.VERIFIED -> {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Verified",
                                tint = statusColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DiagnosticStageStatus.WARNING -> {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "Warning",
                                tint = statusColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DiagnosticStageStatus.PENDING -> {
                            Icon(
                                imageVector = Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = "Pending",
                                tint = statusColor.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stage.title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stage.summary,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = when (stage.status) {
                            DiagnosticStageStatus.VERIFIED -> "OK"
                            DiagnosticStageStatus.SCANNING -> "SCAN"
                            DiagnosticStageStatus.WARNING -> "WARN"
                            DiagnosticStageStatus.PENDING -> "WAIT"
                        },
                        fontFamily = MonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Text(
                    text = stage.detail,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 29.dp, top = 2.dp)
                )
            }
        }
    }
}
