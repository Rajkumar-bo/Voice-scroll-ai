package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.playbook.FlowchartAudioEngine
import com.example.ui.theme.MonoFontFamily
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppStateRegistry
import com.example.playbook.PlaybookExecutionEngine
import com.example.playbook.SamplePlaybooks
import com.example.service.FloatingHolographicHudService

/**
 * Control Dashboard Card providing quick access to the 3D Flowchart Playbook Runner
 * and the Floating 3D Holographic HUD overlay.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybookQuickLauncherCard(
    onOpenFlowchart: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activePlaybook by PlaybookExecutionEngine.activePlaybook.collectAsState()
    val isFloatingHudActive by AppStateRegistry.isFloatingHudActive.collectAsState()
    val activeThought by AppStateRegistry.activeHudThought.collectAsState()
    val isPaused by AppStateRegistry.isAutomationPaused.collectAsState()

    val currentPlaybook = activePlaybook ?: SamplePlaybooks.FOOD_DELIVERY

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("playbook_quick_launcher_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        borderColor = if (currentPlaybook.isRunning) {
            MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        accentColor = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        tiltMultiplier = 0.9f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon3DAnimated(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        containerSize = 40.dp,
                        iconSize = 20.dp,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        secondaryColor = MaterialTheme.colorScheme.primary,
                        showOrbitRing = currentPlaybook.isRunning,
                        active = true
                    )

                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text3DAnimated(
                                text = "3D Flowchart Playbooks",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                layers = 2,
                                depthStepDp = 0.8.dp
                            )
                            Emoji3DAnimated(
                                emoji = "🤖",
                                size = 24.dp,
                                fontSize = 12.sp,
                                accentColor = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Text(
                            text = "${currentPlaybook.name} (${currentPlaybook.nodes.size} nodes)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (currentPlaybook.isRunning) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (currentPlaybook.isRunning) Icons.Rounded.Sensors else Icons.Rounded.Layers,
                            contentDescription = null,
                            tint = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (currentPlaybook.isRunning) {
                                "RUNNING"
                            } else {
                                "${SamplePlaybooks.ALL.size} TEMPLATES"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (currentPlaybook.isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Floating HUD Banner / Status
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureInPicture,
                                contentDescription = null,
                                tint = if (isFloatingHudActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Floating Holographic HUD",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        val thoughtText = when {
                            isPaused -> "Paused via HUD button"
                            isFloatingHudActive -> activeThought ?: "Monitoring live screen & gestures..."
                            else -> "Mini 3D beacon floats over third-party apps"
                        }
                        Text(
                            text = thoughtText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    FilterChip(
                        selected = isFloatingHudActive,
                        onClick = {
                            if (isFloatingHudActive) {
                                FloatingHolographicHudService.stop(context)
                            } else {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                                    FloatingHolographicHudService.requestOverlayPermission(context)
                                } else {
                                    FloatingHolographicHudService.start(context)
                                }
                            }
                        },
                        modifier = Modifier
                            .press3D()
                            .testTag("toggle_floating_hud_button"),
                        label = {
                            Text(
                                if (isFloatingHudActive) "Overlay Active" else "Enable HUD",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }
            }

            // Flowchart Sound Pack Status & Quick Audition Row
            val config by AppStateRegistry.config.collectAsState()
            val pack = config.flowchartSoundPack
            val packColor = Color(pack.accentColorHex)

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (config.flowchartAudioEnabled && pack.isAudible) {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            contentDescription = null,
                            tint = if (config.flowchartAudioEnabled && pack.isAudible) packColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.flowchart_audio_title),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${pack.emoji} ${pack.displayName} (${pack.shortBadge})",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = if (config.flowchartAudioEnabled && pack.isAudible) packColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (config.flowchartAudioEnabled && pack.isAudible) {
                        IconButton(
                            onClick = {
                                FlowchartAudioEngine.auditionSoundPack(
                                    context = context,
                                    pack = pack,
                                    config = config.toFlowchartAudioConfig()
                                )
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("quick_launcher_audition_pack_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Audition Sound Pack",
                                tint = packColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Action Buttons Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenFlowchart,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("open_3d_flowchart_canvas_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("3D Flowchart Canvas")
                }

                if (currentPlaybook.isRunning) {
                    OutlinedButton(
                        onClick = { PlaybookExecutionEngine.stopExecution() },
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("quick_stop_playbook_button"),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Stop")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            PlaybookExecutionEngine.startExecution(context) { node ->
                                AppStateRegistry.setHudThought("Executing: ${node.title}")
                            }
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("quick_run_playbook_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Quick Run")
                    }
                }
            }
        }
    }
}
