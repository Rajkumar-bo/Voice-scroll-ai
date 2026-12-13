package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MountedPhoneFile
import com.example.data.MountedPhoneFolder
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch

private const val TOTAL_SAF_GUIDE_STEPS = 4

private data class SimulatedSafFolder(
    val id: String,
    val path: String,
    val subtitle: String,
    val isRestricted: Boolean,
    val feedbackTitle: String,
    val feedbackDetail: String
)

private val SIMULATED_SAF_FOLDERS = listOf(
    SimulatedSafFolder(
        id = "root_downloads",
        path = "Internal Storage / Download",
        subtitle = "Top-level Downloads root",
        isRestricted = true,
        feedbackTitle = "Blocked by Android 11+ Privacy Policy",
        feedbackDetail = "Android blocks OpenDocumentTree on root Download. Use 'Pick Files / APKs' to select items inside Downloads, or mount a subfolder."
    ),
    SimulatedSafFolder(
        id = "android_data",
        path = "Internal Storage / Android / data",
        subtitle = "Protected system app data",
        isRestricted = true,
        feedbackTitle = "Blocked by Scoped Storage",
        feedbackDetail = "Android never grants folder-tree access to Android/data or Android/obb. Use installed APK search or the built-in Sandboxed VFS instead."
    ),
    SimulatedSafFolder(
        id = "downloads_sub",
        path = "Download / AI_Shared",
        subtitle = "Subfolder inside Downloads",
        isRestricted = false,
        feedbackTitle = "Allowed — Zero Security Warning!",
        feedbackDetail = "Creating or choosing a subfolder inside Downloads works cleanly with 'USE THIS FOLDER' and persists across reboots."
    ),
    SimulatedSafFolder(
        id = "documents_sub",
        path = "Documents / MCP_Files",
        subtitle = "Custom subfolder in Documents",
        isRestricted = false,
        feedbackTitle = "Allowed — Instant Folder Search!",
        feedbackDetail = "Subfolders inside Documents can be mounted safely so Claude & AI clients can search all files and APKs inside."
    )
)

/**
 * 3D-animated interactive step-by-step walkthrough explaining Android's Storage Access
 * Framework (SAF) directory picker permissions so users can safely share files from
 * Downloads or mount subfolders without encountering Android's security hazard warning.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafPermissionGuideSheet(
    mountedFolders: List<MountedPhoneFolder>,
    mountedFiles: List<MountedPhoneFile>,
    onPickPhoneFiles: () -> Unit,
    onMountPhoneFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentStep by rememberSaveable { mutableIntStateOf(0) }

    val stepTabLabels = listOf(
        stringResource(R.string.saf_step1_tab),
        stringResource(R.string.saf_step2_tab),
        stringResource(R.string.saf_step3_tab),
        stringResource(R.string.saf_step4_tab)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("saf_permission_guide_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row with 3D floating shield emblem
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .size(44.dp)
                        .floating3D(amplitudeDp = 2.5.dp, maxRotationDeg = 8f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.saf_guide_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.saf_guide_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .press3D()
                        .testTag("saf_guide_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.saf_guide_close_desc)
                    )
                }
            }

            // Interactive 4-step progress pill selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                stepTabLabels.forEachIndexed { index, label ->
                    val isActive = index == currentStep
                    val isCompleted = index < currentStep
                    val pillColor by animateColorAsState(
                        targetValue = when {
                            isActive -> MaterialTheme.colorScheme.primary
                            isCompleted -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        animationSpec = tween(220),
                        label = "saf_step_pill_color"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = when {
                            isActive -> MaterialTheme.colorScheme.onPrimary
                            isCompleted -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(220),
                        label = "saf_step_pill_text"
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = pillColor,
                        border = BorderStroke(
                            width = 1.dp,
                            color = when {
                                isActive -> MaterialTheme.colorScheme.primary
                                isCompleted -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .press3D(pressScale = 0.94f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { currentStep = index }
                            .testTag("saf_guide_step_tab_$index")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${index + 1}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = contentColor
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Scrollable 3D-animated step stage
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnimatedContent3D(
                    targetState = currentStep,
                    directionOf = { initial, target -> target.compareTo(initial) },
                    label = "saf_guide_step_3d"
                ) { step ->
                    when (step) {
                        0 -> SafStepWhyBlocked()
                        1 -> SafStepPickFiles(
                            mountedFileCount = mountedFiles.size,
                            onPickPhoneFiles = onPickPhoneFiles
                        )
                        2 -> SafStepMountSubfolder(
                            mountedFolderCount = mountedFolders.size,
                            onMountPhoneFolder = onMountPhoneFolder
                        )
                        else -> SafStepVerifyAccess(
                            mountedFiles = mountedFiles,
                            mountedFolders = mountedFolders,
                            onPickPhoneFiles = onPickPhoneFiles,
                            onMountPhoneFolder = onMountPhoneFolder
                        )
                    }
                }
            }

            // Bottom step controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentStep > 0) {
                    OutlinedButton(
                        onClick = { currentStep = (currentStep - 1).coerceAtLeast(0) },
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("saf_guide_back_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.saf_guide_back))
                    }
                } else {
                    Text(
                        text = stringResource(R.string.saf_guide_step_indicator, currentStep + 1, TOTAL_SAF_GUIDE_STEPS),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                if (currentStep < TOTAL_SAF_GUIDE_STEPS - 1) {
                    Button(
                        onClick = { currentStep = (currentStep + 1).coerceAtMost(TOTAL_SAF_GUIDE_STEPS - 1) },
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("saf_guide_next_button"),
                        contentPadding = PaddingValues(horizontal = 18.dp)
                    ) {
                        Text(stringResource(R.string.saf_guide_next))
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("saf_guide_done_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.saf_guide_done))
                    }
                }
            }
        }
    }
}

// ── Step 1: Interactive 3D Restricted vs Allowed Folder Simulator ────────────

@Composable
private fun SafStepWhyBlocked() {
    var selectedFolderId by rememberSaveable { mutableStateOf("root_downloads") }
    val selectedFolder = remember(selectedFolderId) {
        SIMULATED_SAF_FOLDERS.firstOrNull { it.id == selectedFolderId } ?: SIMULATED_SAF_FOLDERS.first()
    }
    val shakeOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    val accent = if (selectedFolder.isRestricted) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.secondary
    }

    Floating3DDepthCard(
        accentColor = accent,
        borderColor = accent.copy(alpha = 0.50f),
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.saf_step1_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.depthLayer3D(1.5f)
            )
            Text(
                text = stringResource(R.string.saf_step1_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            // Interactive 3D Android SAF Picker Simulator
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.2f)
                    .graphicsLayer { translationX = shakeOffset.value }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TouchApp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "INTERACTIVE FOLDER SIMULATOR — TAP ANY PATH",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    SIMULATED_SAF_FOLDERS.forEach { folder ->
                        val isSelected = folder.id == selectedFolder.id
                        val rowTint = if (folder.isRestricted) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                rowTint.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.3.dp else 0.8.dp,
                                color = if (isSelected) rowTint.copy(alpha = 0.75f) else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .press3D(pressScale = 0.97f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedFolderId = folder.id
                                    if (folder.isRestricted) {
                                        scope.launch {
                                            shakeOffset.snapTo(0f)
                                            shakeOffset.animateTo(12f, tween(45))
                                            shakeOffset.animateTo(-12f, tween(45))
                                            shakeOffset.animateTo(8f, tween(40))
                                            shakeOffset.animateTo(0f, spring(stiffness = Spring.StiffnessHigh))
                                        }
                                    }
                                }
                                .testTag("saf_sim_folder_${folder.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (folder.isRestricted) Icons.Rounded.FolderOff else Icons.Rounded.FolderShared,
                                    contentDescription = null,
                                    tint = rowTint,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.path,
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = folder.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = rowTint.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = if (folder.isRestricted) "BLOCKED" else "SAFE",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = rowTint,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Simulated Android response banner
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selectedFolder.isRestricted) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (selectedFolder.isRestricted) Icons.Rounded.Block else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (selectedFolder.isRestricted) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = selectedFolder.feedbackTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selectedFolder.isRestricted) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                                Text(
                                    text = selectedFolder.feedbackDetail,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = if (selectedFolder.isRestricted) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Step 2: Pick Files & APKs Directly Inside Downloads ────────────────────

@Composable
private fun SafStepPickFiles(
    mountedFileCount: Int,
    onPickPhoneFiles: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "saf_file_pulse")
    val highlightPhase by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "saf_file_alpha"
    )
    var demoApkSelected by rememberSaveable { mutableStateOf(true) }
    var demoPdfSelected by rememberSaveable { mutableStateOf(true) }
    var demoZipSelected by rememberSaveable { mutableStateOf(false) }

    Floating3DDepthCard(
        accentColor = MaterialTheme.colorScheme.primary,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.50f),
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.saf_step2_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .weight(1f)
                        .depthLayer3D(1.5f)
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "RECOMMENDED",
                        fontFamily = MonoFontFamily,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.saf_step2_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            // Interactive 3D Downloads Multi-File Preview
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.2f)
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Downloads  •  OpenMultipleDocuments",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val demoCount = listOf(demoApkSelected, demoPdfSelected, demoZipSelected).count { it }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f + 0.15f * highlightPhase)
                        ) {
                            Text(
                                text = "SELECT ($demoCount)",
                                fontFamily = MonoFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    DemoPickableFileRow(
                        icon = Icons.Rounded.Android,
                        name = "app-release.apk",
                        meta = "APK archive • searchable manifest & classes",
                        selected = demoApkSelected,
                        onToggle = { demoApkSelected = !demoApkSelected }
                    )
                    DemoPickableFileRow(
                        icon = Icons.Rounded.Description,
                        name = "project-notes.pdf",
                        meta = "Document • readable via read_phone_file",
                        selected = demoPdfSelected,
                        onToggle = { demoPdfSelected = !demoPdfSelected }
                    )
                    DemoPickableFileRow(
                        icon = Icons.Rounded.Description,
                        name = "backup-config.json",
                        meta = "Config • instant MCP search & fetch",
                        selected = demoZipSelected,
                        onToggle = { demoZipSelected = !demoZipSelected }
                    )
                }
            }

            SafNumberedInstruction(
                number = "1",
                text = "Tap 'Launch File & APK Picker' below."
            )
            SafNumberedInstruction(
                number = "2",
                text = "Open Downloads from the top-left menu or recents."
            )
            SafNumberedInstruction(
                number = "3",
                text = "Tap any file, or long-press to select multiple APKs/files, then tap Select."
            )

            Button(
                onClick = onPickPhoneFiles,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .depthLayer3D(1.8f)
                    .press3D()
                    .testTag("saf_guide_launch_file_picker_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FileOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (mountedFileCount > 0) {
                        "${stringResource(R.string.saf_step2_action)} ($mountedFileCount shared)"
                    } else {
                        stringResource(R.string.saf_step2_action)
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun DemoPickableFileRow(
    icon: ImageVector,
    name: String,
    meta: String,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val activeColor = MaterialTheme.colorScheme.secondary
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) activeColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (selected) 1.2.dp else 0.8.dp,
            color = if (selected) activeColor.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .press3D(pressScale = 0.97f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    fontFamily = MonoFontFamily,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (selected) activeColor else MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ── Step 3: Create or Pick a Subfolder Inside Downloads ────────────────────

@Composable
private fun SafStepMountSubfolder(
    mountedFolderCount: Int,
    onMountPhoneFolder: () -> Unit
) {
    var simulatedInsideSubfolder by rememberSaveable { mutableStateOf(false) }

    val pulseTransition = rememberInfiniteTransition(label = "saf_subfolder_pulse")
    val beaconScale by pulseTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "saf_beacon_scale"
    )

    val accent = if (simulatedInsideSubfolder) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.tertiary
    }

    Floating3DDepthCard(
        accentColor = accent,
        borderColor = accent.copy(alpha = 0.50f),
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.saf_step3_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.depthLayer3D(1.5f)
            )
            Text(
                text = stringResource(R.string.saf_step3_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            // Interactive 3D Subfolder Walkthrough Mock
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.2f)
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Mock Android SAF top bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (simulatedInsideSubfolder) "Downloads / AI_Shared" else "Downloads (root)",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // Interactive "+ New Folder" toggle button
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (!simulatedInsideSubfolder) {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (!simulatedInsideSubfolder) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .graphicsLayer {
                                    if (!simulatedInsideSubfolder) {
                                        scaleX = beaconScale
                                        scaleY = beaconScale
                                    }
                                }
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { simulatedInsideSubfolder = !simulatedInsideSubfolder }
                                .testTag("saf_sim_toggle_subfolder_btn")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = "Simulate entering subfolder",
                                    tint = if (!simulatedInsideSubfolder) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (!simulatedInsideSubfolder) "Tap + AI_Shared" else "Back to Root",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Simulated USE THIS FOLDER button state
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (simulatedInsideSubfolder) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.20f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (simulatedInsideSubfolder) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (simulatedInsideSubfolder) {
                                    "USE THIS FOLDER  →  ALLOW (Safe!)"
                                } else {
                                    "Can't use root Downloads — tap + AI_Shared above"
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (simulatedInsideSubfolder) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                            Icon(
                                imageVector = if (simulatedInsideSubfolder) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = if (simulatedInsideSubfolder) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                },
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            SafNumberedInstruction(
                number = "1",
                text = "Tap 'Launch Subfolder Picker' below — Remote MCP auto-creates Download/RemoteMCP and opens directly inside it."
            )
            SafNumberedInstruction(
                number = "2",
                text = "Just tap 'USE THIS FOLDER' at the bottom, then tap 'ALLOW' — zero security warning and saved permanently for Claude."
            )
            SafNumberedInstruction(
                number = "3",
                text = "You can also Share any file from Chrome or Files -> Remote MCP to make it searchable by Claude instantly."
            )

            OutlinedButton(
                onClick = onMountPhoneFolder,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .depthLayer3D(1.8f)
                    .press3D()
                    .testTag("saf_guide_launch_folder_picker_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (mountedFolderCount > 0) {
                        "${stringResource(R.string.saf_step3_action)} ($mountedFolderCount mounted)"
                    } else {
                        stringResource(R.string.saf_step3_action)
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

// ── Step 4: Live Verification & Privacy Guarantees ─────────────────────────

@Composable
private fun SafStepVerifyAccess(
    mountedFiles: List<MountedPhoneFile>,
    mountedFolders: List<MountedPhoneFolder>,
    onPickPhoneFiles: () -> Unit,
    onMountPhoneFolder: () -> Unit
) {
    val hasSharedItems = mountedFiles.isNotEmpty() || mountedFolders.isNotEmpty()
    val accent = if (hasSharedItems) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val primaryColor = MaterialTheme.colorScheme.primary

    Floating3DDepthCard(
        accentColor = accent,
        borderColor = accent.copy(alpha = 0.50f),
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Mini 3D holographic shield status canvas
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .floating3D(amplitudeDp = 2.dp, maxRotationDeg = 7f),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(44.dp)) {
                        if (size.width <= 1f || size.height <= 1f) return@Canvas
                        val r = (size.minDimension / 2f).coerceAtLeast(1f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    (if (hasSharedItems) secondaryColor else primaryColor).copy(alpha = 0.35f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width / 2f, size.height / 2f),
                                radius = r
                            ),
                            radius = r
                        )
                    }
                    Icon(
                        imageVector = if (hasSharedItems) Icons.Rounded.VerifiedUser else Icons.Rounded.GppGood,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.saf_step4_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (hasSharedItems) {
                            "Ready! Claude & AI clients can now search your shared items."
                        } else {
                            "Installed APKs & VFS are already searchable. Add files/subfolders anytime."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = accent
                    )
                }
            }

            Text(
                text = stringResource(R.string.saf_step4_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )

            // Live 3D counters
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.4f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SafLiveStatTile(
                    label = "PICKED FILES",
                    value = mountedFiles.size.toString(),
                    accent = if (mountedFiles.isNotEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                SafLiveStatTile(
                    label = "SUBFOLDERS",
                    value = mountedFolders.size.toString(),
                    accent = if (mountedFolders.isNotEmpty()) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
                SafLiveStatTile(
                    label = "APK & VFS",
                    value = "ON",
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Show active shared list preview if any
            AnimatedVisibility(
                visible = hasSharedItems,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "CURRENTLY SHARED WITH MCP",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        mountedFolders.take(3).forEach { folder ->
                            Text(
                                text = "• Folder: ${folder.displayName}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        mountedFiles.take(4).forEach { file ->
                            Text(
                                text = "• File: ${file.displayName}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val extra = (mountedFolders.size - 3).coerceAtLeast(0) + (mountedFiles.size - 4).coerceAtLeast(0)
                        if (extra > 0) {
                            Text(
                                text = "+ $extra more items",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Quick launch actions right from verify step
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPickPhoneFiles,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("saf_guide_verify_pick_files_btn"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("Pick Files", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onMountPhoneFolder,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("saf_guide_verify_mount_folder_btn"),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("Subfolder", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun SafLiveStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 9.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                fontFamily = MonoFontFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
    }
}

@Composable
private fun SafNumberedInstruction(
    number: String,
    text: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                fontFamily = MonoFontFamily,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 16.sp,
            modifier = Modifier.weight(1f)
        )
    }
}
