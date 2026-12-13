package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DeviceDownloadEntry
import com.example.data.DeviceDownloadSource
import com.example.data.DownloadsRenderer3DConfig
import com.example.data.MountedPhoneFolder
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DEFAULT_VISIBLE_DOWNLOADS = 8

/**
 * 3D-animated dashboard card for Play-Policy-compliant Device Downloads & Phone Search.
 *
 * - Displays actual persisted & live-scanned files from the device Downloads directory
 *   (`MediaStore.Downloads`, mounted SAF subfolders, picked SAF files, and `downloads_bridge/` Vault)
 *   with crisp, non-zoomed filenames and real metadata (exact byte size, MIME/type label,
 *   last-modified timestamp, relative folder path, and source pill).
 * - Each file badge floats subtly in 3D space via draw-phase `graphicsLayer` transforms while
 *   keeping `LazyColumn` scroll performance crash-free and responsive.
 */
@Composable
fun PhoneSearchAccessCard(
    deviceDownloads: List<DeviceDownloadEntry>,
    mountedFolders: List<MountedPhoneFolder>,
    isScanningDownloads: Boolean,
    downloadsLastSyncedMs: Long,
    isSearching: Boolean,
    searchResultText: String?,
    previewFileTitle: String?,
    previewFileContent: String?,
    isLoadingPreview: Boolean,
    rendererConfig: DownloadsRenderer3DConfig,
    onRefreshDownloads: () -> Unit,
    onPickPhoneFiles: () -> Unit,
    onPreviewDownload: (DeviceDownloadEntry) -> Unit,
    onCloseFilePreview: () -> Unit,
    onRemoveDownload: (DeviceDownloadEntry) -> Unit,
    onMountPhoneFolder: () -> Unit,
    onRemovePhoneFolder: (String) -> Unit,
    onOpenSafGuide: () -> Unit,
    onRunPhoneSearch: (query: String, searchInsideApks: Boolean) -> Unit,
    onClearSearchResult: () -> Unit,
    onCommitRendererConfig: (DownloadsRenderer3DConfig) -> Unit,
    onResetRendererConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var deepApkScan by rememberSaveable { mutableStateOf(false) }
    var showAllDownloads by rememberSaveable { mutableStateOf(false) }
    var selectedRendererIndex by rememberSaveable { mutableIntStateOf(0) }
    var liveOrbitSens by remember { mutableFloatStateOf(rendererConfig.orbitSensitivity) }

    LaunchedEffect(rendererConfig.orbitSensitivity) {
        liveOrbitSens = rendererConfig.orbitSensitivity
    }
    LaunchedEffect(deviceDownloads.size) {
        if (deviceDownloads.isNotEmpty() && selectedRendererIndex >= deviceDownloads.size) {
            selectedRendererIndex = 0
        }
    }
    LaunchedEffect(previewFileTitle, deviceDownloads) {
        if (!previewFileTitle.isNullOrBlank() && deviceDownloads.isNotEmpty()) {
            val matched = deviceDownloads.indexOfFirst { it.displayName == previewFileTitle }
            if (matched >= 0) selectedRendererIndex = matched
        }
    }

    val safeRendererIndex = if (deviceDownloads.isEmpty()) 0 else selectedRendererIndex.coerceIn(0, deviceDownloads.lastIndex)
    val selectedRendererEntry = deviceDownloads.getOrNull(safeRendererIndex)

    val hasContent = deviceDownloads.isNotEmpty() || mountedFolders.isNotEmpty()
    val accentColor = if (hasContent) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .entrance3D(index = 5)
            .testTag("phone_search_access_card"),
        accentColor = accentColor,
        borderColor = accentColor.copy(alpha = 0.45f),
        borderWidth = 1.15.dp,
        tiltMultiplier = 0.45f,
        maxTiltDeg = 3.8f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SignalBeacon3D(
                    color = accentColor,
                    active = true,
                    modifier = Modifier.size(30.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.downloads_vault_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.downloads_vault_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefreshDownloads,
                    enabled = !isScanningDownloads,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("refresh_downloads_button")
                ) {
                    if (isScanningDownloads) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = accentColor
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.downloads_refresh_desc),
                            tint = accentColor
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = stringResource(R.string.downloads_vault_badge),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }

            // Downloads Directory & Vault section
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.downloads_vault_counts,
                                    deviceDownloads.size,
                                    mountedFolders.size
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (downloadsLastSyncedMs > 0L) {
                                Text(
                                    text = "Synced ${formatTimestampCompact(downloadsLastSyncedMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .press3D(pressScale = 0.94f)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onOpenSafGuide)
                                .testTag("open_saf_guide_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = stringResource(R.string.saf_guide_open_button),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.saf_guide_open_button),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onMountPhoneFolder,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .press3D()
                                .testTag("mount_phone_folder_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = stringResource(R.string.downloads_allow_folder_desc),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.downloads_allow_folder_btn),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onPickPhoneFiles,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .press3D()
                                .testTag("pick_phone_files_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileOpen,
                                contentDescription = stringResource(R.string.downloads_pick_files_desc),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.downloads_pick_files_btn),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Clickable Android 11+ privacy explanation launching the interactive SAF guide
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.36f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenSafGuide)
                            .testTag("saf_guide_banner_button")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.downloads_vault_info_banner),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.5.sp
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.saf_guide_banner_cta),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    // Mounted Subfolders (full-width crisp rows)
                    if (mountedFolders.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.downloads_mounted_folders_header),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            mountedFolders.forEach { folder ->
                                MountedFolderRow(
                                    folder = folder,
                                    onRemove = { onRemovePhoneFolder(folder.uri) }
                                )
                            }
                        }
                    }

                    // Interactive 3D Download File Renderer + Custom Lighting & Orbit Sensitivity Controls
                    DownloadsFile3DRendererView(
                        selectedEntry = selectedRendererEntry,
                        selectedIndex = safeRendererIndex,
                        totalCount = deviceDownloads.size,
                        rendererConfig = rendererConfig,
                        onSelectPrevious = {
                            if (deviceDownloads.isNotEmpty()) {
                                selectedRendererIndex =
                                    if (safeRendererIndex <= 0) deviceDownloads.lastIndex else safeRendererIndex - 1
                            }
                        },
                        onSelectNext = {
                            if (deviceDownloads.isNotEmpty()) {
                                selectedRendererIndex = (safeRendererIndex + 1) % deviceDownloads.size
                            }
                        },
                        onCommitConfig = onCommitRendererConfig,
                        onResetConfig = onResetRendererConfig,
                        onLiveOrbitSensChanged = { liveOrbitSens = it }
                    )

                    // Real Device Downloads & Vault File List (3D floating badges, crisp filenames & full metadata)
                    if (deviceDownloads.isNotEmpty()) {
                        val visibleEntries = if (showAllDownloads) {
                            deviceDownloads
                        } else {
                            deviceDownloads.take(DEFAULT_VISIBLE_DOWNLOADS)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.downloads_device_files_header),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            visibleEntries.forEachIndexed { idx, entry ->
                                DeviceDownloadFileRow(
                                    entry = entry,
                                    index = idx,
                                    orbitSensitivity = liveOrbitSens,
                                    isSelectedForPreview = previewFileTitle == entry.displayName ||
                                        selectedRendererEntry?.id == entry.id,
                                    onPreview = {
                                        selectedRendererIndex = idx
                                        onPreviewDownload(entry)
                                    },
                                    onRemove = { onRemoveDownload(entry) }
                                )
                            }
                            if (deviceDownloads.size > DEFAULT_VISIBLE_DOWNLOADS) {
                                OutlinedButton(
                                    onClick = { showAllDownloads = !showAllDownloads },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .press3D()
                                        .testTag("toggle_all_downloads_btn")
                                ) {
                                    Text(
                                        text = if (showAllDownloads) {
                                            stringResource(R.string.downloads_show_fewer_btn)
                                        } else {
                                            stringResource(R.string.downloads_show_all_btn, deviceDownloads.size)
                                        },
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    } else {
                        DownloadsEmptyOrScanningState(isScanning = isScanningDownloads)
                    }

                    // Inline file data preview drawer
                    AnimatedVisibility(
                        visible = isLoadingPreview || !previewFileTitle.isNullOrBlank(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("downloads_file_preview_box")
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.downloads_preview_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Text(
                                            text = previewFileTitle.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (!previewFileContent.isNullOrBlank()) {
                                            IconButton(
                                                onClick = {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    cm?.setPrimaryClip(ClipData.newPlainText("File Preview", previewFileContent))
                                                    Toast.makeText(context, context.getString(R.string.copied), Toast.LENGTH_SHORT).show()
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("copy_file_preview_btn")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ContentCopy,
                                                    contentDescription = stringResource(R.string.copy),
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.secondary
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = onCloseFilePreview,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .testTag("close_file_preview_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.vfs_close_desc),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                if (isLoadingPreview) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(vertical = 8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Text(
                                            text = stringResource(R.string.downloads_preview_loading),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else if (!previewFileContent.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = previewFileContent.take(4000),
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // On-device quick phone & APK search tester
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("phone_search_query_input"),
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.downloads_search_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                )
                OutlinedButton(
                    onClick = {
                        val effective = query.trim().ifEmpty { "android" }
                        onRunPhoneSearch(effective, deepApkScan)
                    },
                    enabled = !isSearching,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .press3D()
                        .testTag("run_phone_search_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
                ) {
                    if (isSearching) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.downloads_search_btn_desc),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InputChip(
                    selected = deepApkScan,
                    onClick = { deepApkScan = !deepApkScan },
                    modifier = Modifier
                        .press3D()
                        .testTag("toggle_deep_apk_scan_chip"),
                    label = {
                        Text(
                            text = if (deepApkScan) {
                                stringResource(R.string.downloads_deep_apk_on)
                            } else {
                                stringResource(R.string.downloads_deep_apk_off)
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }

            if (!searchResultText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.downloads_search_result_header),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            )
                            IconButton(
                                onClick = onClearSearchResult,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("clear_phone_search_result_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.downloads_clear_search_desc),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = searchResultText.take(2800),
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                lineHeight = 15.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsEmptyOrScanningState(isScanning: Boolean) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("downloads_empty_state")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.4.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.downloads_scanning_status),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(28.dp)
                        .floating3D(amplitudeDp = 2.dp, maxRotationDeg = 6f)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.downloads_empty_title),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.downloads_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun MountedFolderRow(
    folder: MountedPhoneFolder,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mounted_folder_row_${folder.displayName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderShared,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.downloads_folder_saf_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("remove_folder_btn_${folder.displayName}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.downloads_unmount_folder_desc, folder.displayName),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceDownloadFileRow(
    entry: DeviceDownloadEntry,
    index: Int,
    orbitSensitivity: Float,
    isSelectedForPreview: Boolean,
    onPreview: () -> Unit,
    onRemove: () -> Unit
) {
    val ext = remember(entry.displayName) {
        entry.displayName.substringAfterLast('.', "").uppercase().take(4).ifBlank { "FILE" }
    }
    val lowerName = entry.displayName.lowercase()
    val isApk = lowerName.endsWith(".apk") || entry.mimeType == "application/vnd.android.package-archive"
    val isArchive = lowerName.endsWith(".zip") || lowerName.endsWith(".tar") || lowerName.endsWith(".gz") ||
        entry.mimeType == "application/zip"
    val isPdf = lowerName.endsWith(".pdf") || entry.mimeType == "application/pdf"
    val isCode = lowerName.endsWith(".json") || lowerName.endsWith(".xml") || lowerName.endsWith(".kt") ||
        lowerName.endsWith(".sh") || lowerName.endsWith(".py") || entry.mimeType == "application/json"

    val fileIcon = when {
        isApk -> Icons.Rounded.Android
        isArchive -> Icons.Rounded.FolderZip
        isPdf -> Icons.Rounded.PictureAsPdf
        isCode -> Icons.Rounded.Code
        entry.mimeType.startsWith("text/") || lowerName.endsWith(".txt") || lowerName.endsWith(".md") ->
            Icons.Rounded.Description
        else -> Icons.Rounded.InsertDriveFile
    }

    val badgeColor = when (entry.source) {
        DeviceDownloadSource.VAULT_CACHED -> MaterialTheme.colorScheme.secondary
        DeviceDownloadSource.SAF_FOLDER -> MaterialTheme.colorScheme.tertiary
        DeviceDownloadSource.SAF_PICKED -> MaterialTheme.colorScheme.primary
        DeviceDownloadSource.DOWNLOADS_DIR -> MaterialTheme.colorScheme.primary
    }

    val borderColor = if (isSelectedForPreview) {
        MaterialTheme.colorScheme.secondary
    } else {
        badgeColor.copy(alpha = 0.34f)
    }

    val formattedSize = remember(entry.sizeBytes) { formatFileSizeExact(entry.sizeBytes) }
    val formattedDate = remember(entry.lastModifiedMs) { formatTimestampCompact(entry.lastModifiedMs) }
    val mimeLabel = remember(entry.mimeType, entry.displayName) {
        formatMimeLabel(entry.mimeType, entry.displayName)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelectedForPreview) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onPreview)
            .testTag("download_file_row_${entry.displayName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Subtle 3D floating animated file type cube badge (pure draw-phase transform)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = badgeColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.42f)),
                modifier = Modifier
                    .size(width = 42.dp, height = 44.dp)
                    .floating3D(
                        phaseOffset = (index % 8) * 0.48f,
                        amplitudeDp = (1.5f * orbitSensitivity.coerceIn(0.4f, 2.0f)).dp,
                        maxRotationDeg = (5.5f * orbitSensitivity.coerceIn(0.35f, 2.2f)),
                        durationMillis = 3400
                    )
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(2.dp)
                ) {
                    Icon(
                        imageVector = fileIcon,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = ext,
                        fontFamily = MonoFontFamily,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        maxLines = 1
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Crisp, full-width non-zoomed real filename
                Text(
                    text = entry.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                // Real metadata strip: exact byte size • MIME type • modified timestamp
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = formattedSize,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• $mimeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (formattedDate.isNotEmpty()) {
                        Text(
                            text = "• $formattedDate",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                // Folder/relative path + source pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = entry.source.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = entry.relativePath,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onPreview,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("preview_file_btn_${entry.displayName}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = stringResource(R.string.downloads_preview_file_desc, entry.displayName),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (entry.canRemove) {
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("remove_file_btn_${entry.displayName}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.downloads_remove_file_desc, entry.displayName),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun formatFileSizeExact(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> "${"%.1f".format(Locale.US, safe / 1024.0)} KB"
        safe < 1024L * 1024L * 1024L -> "${"%.2f".format(Locale.US, safe / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(Locale.US, safe / (1024.0 * 1024.0 * 1024.0))} GB"
    }
}

private fun formatTimestampCompact(timeMs: Long): String {
    if (timeMs <= 0L) return ""
    return runCatching {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(timeMs))
    }.getOrDefault("")
}

private fun formatMimeLabel(mimeType: String, fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return when {
        mimeType == "application/vnd.android.package-archive" || ext == "apk" -> "APK Package"
        mimeType == "application/json" || ext == "json" -> "JSON"
        mimeType == "application/zip" || ext == "zip" -> "ZIP Archive"
        mimeType == "application/pdf" || ext == "pdf" -> "PDF"
        mimeType == "text/markdown" || ext == "md" -> "Markdown"
        mimeType == "text/csv" || ext == "csv" -> "CSV"
        mimeType.startsWith("text/") || ext in setOf("txt", "log", "kt", "java", "py", "sh") -> "Text"
        mimeType.startsWith("image/") -> mimeType.substringAfter('/').uppercase() + " Image"
        mimeType.startsWith("video/") -> mimeType.substringAfter('/').uppercase() + " Video"
        mimeType.startsWith("audio/") -> mimeType.substringAfter('/').uppercase() + " Audio"
        ext.isNotEmpty() -> ext.uppercase()
        else -> "File"
    }
}
