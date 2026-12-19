package com.example.playbook

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.LocalTilt3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily

/**
 * Compact live animated miniature 3D node-hop visualization drawn inside each
 * template card showing glowing app nodes connected by racing energy pulses.
 */
@Composable
fun MiniPlaybookFlowPreview3D(
    nodeCount: Int,
    accentColor: Color,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val safeCount = nodeCount.coerceIn(2, 6)
    val transition = rememberInfiniteTransition(label = "mini_flow_$safeCount")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 1400 else 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "mini_flow_pulse"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 8f || h <= 4f) return@Canvas

        val padX = 12f
        val usableW = (w - padX * 2f).coerceAtLeast(1f)
        val midY = h * 0.5f
        val ampY = (h * 0.24f).coerceAtLeast(2f)

        val points = List(safeCount) { idx ->
            val frac = idx.toFloat() / (safeCount - 1).coerceAtLeast(1)
            val yOffset = if (idx % 2 == 0) -ampY * 0.6f else ampY * 0.6f
            Offset(padX + frac * usableW, midY + yOffset)
        }

        // Glow connecting lines
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            drawLine(
                color = accentColor.copy(alpha = 0.26f),
                start = a,
                end = b,
                strokeWidth = 6f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = accentColor.copy(alpha = 0.78f),
                start = a,
                end = b,
                strokeWidth = 2f,
                cap = StrokeCap.Round
            )
        }

        // Animated traveling energy pulse across the entire mini chain
        val totalSeg = (points.size - 1).coerceAtLeast(1)
        val pos = pulse * totalSeg
        val segIdx = pos.toInt().coerceIn(0, totalSeg - 1)
        val segT = (pos - segIdx).coerceIn(0f, 1f)
        val pa = points[segIdx]
        val pb = points[segIdx + 1]
        val pulseX = pa.x + (pb.x - pa.x) * segT
        val pulseY = pa.y + (pb.y - pa.y) * segT
        drawCircle(
            color = accentColor.copy(alpha = 0.45f),
            radius = 9f,
            center = Offset(pulseX, pulseY)
        )
        drawCircle(
            color = Color.White,
            radius = 3.5f,
            center = Offset(pulseX, pulseY)
        )

        // App hop orbs
        points.forEachIndexed { idx, pt ->
            val activeOrb = idx == segIdx || (idx == segIdx + 1 && segT > 0.65f)
            drawCircle(
                color = accentColor.copy(alpha = if (activeOrb) 0.55f else 0.25f),
                radius = if (activeOrb) 8.5f else 6f,
                center = pt
            )
            drawCircle(
                color = if (activeOrb) Color.White else accentColor,
                radius = if (activeOrb) 4.2f else 3.2f,
                center = pt
            )
        }
    }
}

/**
 * 3D animated tilt-parallax card representing a pre-built multi-app workflow template.
 */
@Composable
fun PlaybookTemplate3DCard(
    playbook: Playbook,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onQuickRun: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = remember(playbook.accentColorHex) { Color(playbook.accentColorHex) }
    val tilt = LocalTilt3D.current

    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isSelected) 1.8.dp else 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    accent.copy(alpha = if (isSelected) 0.95f else 0.45f),
                    MaterialTheme.colorScheme.primary.copy(alpha = if (isSelected) 0.72f else 0.24f)
                )
            )
        ),
        shadowElevation = if (isSelected) 8.dp else 3.dp,
        modifier = modifier
            .graphicsLayer {
                rotationX = (-tilt.pitch * 4.5f).coerceIn(-6f, 6f)
                rotationY = (tilt.roll * 4.5f).coerceIn(-6f, 6f)
                cameraDistance = 12f * density
            }
            .press3D()
            .testTag("playbook_select_${playbook.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Top row: 3D emoji, title, multi-app badge, quick run button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Emoji3DAnimated(
                    emoji = playbook.emoji,
                    size = 34.dp,
                    fontSize = 16.sp,
                    accentColor = accent
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playbook.name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (playbook.isMultiApp) "Multi-App" else playbook.category,
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                        Text(
                            text = "• ${playbook.nodes.size} nodes • ~${playbook.estimatedDurationSec}s",
                            fontFamily = MonoFontFamily,
                            fontSize = 9.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onQuickRun,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("playbook_quick_run_${playbook.id}")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = accent.copy(alpha = 0.20f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.72f)),
                        modifier = Modifier.size(30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.playbook_run_template_desc, playbook.name),
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Live animated 3D mini node-hop preview track
            MiniPlaybookFlowPreview3D(
                nodeCount = playbook.nodes.size,
                accentColor = accent,
                isActive = isSelected,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            )

            // App chain badges row (Calendar -> Weather -> Maps -> Music)
            if (playbook.appBadges.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    playbook.appBadges.forEachIndexed { idx, app ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = accent.copy(alpha = 0.14f),
                            border = BorderStroke(0.6.dp, accent.copy(alpha = 0.42f))
                        ) {
                            Text(
                                text = app,
                                fontFamily = MonoFontFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                maxLines = 1
                            )
                        }
                        if (idx < playbook.appBadges.lastIndex) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = accent.copy(alpha = 0.75f),
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Horizontal scrollable 3D animated template strip displayed above the flowchart canvas.
 */
@Composable
fun PlaybookTemplateGalleryStrip(
    playbooks: List<Playbook>,
    activePlaybookId: String,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    onSelectPlaybook: (Playbook) -> Unit,
    onQuickRunPlaybook: (Playbook) -> Unit,
    onOpenBrowseAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.playbook_templates_title, playbooks.size),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            TextButton(
                onClick = onOpenBrowseAll,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("playbook_browse_all_templates_btn"),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.playbook_browse_all_btn),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Scrollable category chips
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(end = 6.dp)
        ) {
            items(SamplePlaybooks.CATEGORIES, key = { it }) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { onCategorySelected(cat) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("playbook_cat_${cat.lowercase()}"),
                    label = {
                        Text(
                            text = cat,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        // Horizontal 3D animated template cards
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            items(playbooks, key = { it.id }) { pb ->
                PlaybookTemplate3DCard(
                    playbook = pb,
                    isSelected = pb.id == activePlaybookId,
                    onSelect = { onSelectPlaybook(pb) },
                    onQuickRun = { onQuickRunPlaybook(pb) },
                    modifier = Modifier.width(248.dp)
                )
            }
        }
    }
}

/**
 * Full-screen-height modal bottom sheet displaying all 3D animated multi-app
 * workflow templates with descriptions, category filters, and 1-tap launch.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaybookTemplatesBottomSheet(
    selectedCategory: String,
    activePlaybookId: String,
    onCategorySelected: (String) -> Unit,
    onSelectAndClose: (Playbook) -> Unit,
    onRunAndClose: (Playbook) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val filtered = remember(selectedCategory) { SamplePlaybooks.filterByCategory(selectedCategory) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.testTag("playbook_templates_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.playbook_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.playbook_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.playbook_close_sheet_desc)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SamplePlaybooks.CATEGORIES.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onCategorySelected(cat) },
                        label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filtered, key = { it.id }) { pb ->
                    val accent = remember(pb.accentColorHex) { Color(pb.accentColorHex) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PlaybookTemplate3DCard(
                            playbook = pb,
                            isSelected = pb.id == activePlaybookId,
                            onSelect = { onSelectAndClose(pb) },
                            onQuickRun = { onRunAndClose(pb) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = accent.copy(alpha = 0.8f),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = pb.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
