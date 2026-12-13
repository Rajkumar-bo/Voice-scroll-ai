package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

/**
 * 3D-animated dashboard card for Play-Policy-compliant Android SAF file/APK picking
 * (OpenMultipleDocuments — works directly inside Downloads with zero OS privacy block)
 * and subfolder mounting (OpenDocumentTree), plus an on-device Phone & APK MCP search tester.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneSearchAccessCard(
    mountedFolders: List<MountedPhoneFolder>,
    mountedFiles: List<MountedPhoneFile>,
    isSearching: Boolean,
    searchResultText: String?,
    onPickPhoneFiles: () -> Unit,
    onRemovePhoneFile: (String) -> Unit,
    onMountPhoneFolder: () -> Unit,
    onRemovePhoneFolder: (String) -> Unit,
    onOpenSafGuide: () -> Unit,
    onRunPhoneSearch: (query: String, searchInsideApks: Boolean) -> Unit,
    onClearSearchResult: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    var deepApkScan by rememberSaveable { mutableStateOf(false) }

    val hasMounts = mountedFolders.isNotEmpty() || mountedFiles.isNotEmpty()
    val accentColor = if (hasMounts) {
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
        maxTiltDeg = 7.5f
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
                    .depthLayer3D(1.8f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SignalBeacon3D(
                    color = accentColor,
                    active = true,
                    modifier = Modifier.size(30.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Phone & APK Search Bridge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Claude & AI clients can search installed APKs, APK archives, VFS, notifications, screen, and your picked files/folders.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "MCP READY",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accentColor
                    )
                }
            }

            // Pick Files / APKs & Mount Subfolder section
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.1f),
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
                        Text(
                            text = "Shared Files & Subfolders (${mountedFiles.size} • ${mountedFolders.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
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
                                .press3D()
                                .testTag("mount_phone_folder_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "Allow Downloads RemoteMCP subfolder for Claude",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Allow Downloads", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onPickPhoneFiles,
                            modifier = Modifier
                                .weight(1f)
                                .press3D()
                                .testTag("pick_phone_files_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileOpen,
                                contentDescription = "Pick files or APKs directly inside Downloads",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Files / APKs", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }

                    // Clickable Android 11+ privacy explanation launching the interactive SAF guide
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.40f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.38f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .press3D(pressScale = 0.98f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenSafGuide)
                            .testTag("saf_guide_banner_button")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                    text = "Tap 'Allow Downloads' to open Download/RemoteMCP directly (tap USE THIS FOLDER -> ALLOW with zero warning), 'Pick Files / APKs' to select items directly in Downloads, or Share any file -> Remote MCP for instant Claude access.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp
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

                    if (mountedFolders.isNotEmpty() || mountedFiles.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            mountedFolders.forEach { folder ->
                                InputChip(
                                    selected = true,
                                    onClick = { onRemovePhoneFolder(folder.uri) },
                                    modifier = Modifier
                                        .press3D()
                                        .testTag("mounted_folder_chip_${folder.displayName}"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderShared,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Unmount ${folder.displayName}",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = folder.displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                            mountedFiles.forEach { file ->
                                InputChip(
                                    selected = true,
                                    onClick = { onRemovePhoneFile(file.uri) },
                                    modifier = Modifier
                                        .press3D()
                                        .testTag("mounted_file_chip_${file.displayName}"),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Description,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove ${file.displayName}",
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = file.displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // On-device quick phone & APK search tester
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(1.3f),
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
                        Text("Search APKs, files, apps...", style = MaterialTheme.typography.bodySmall)
                    }
                )
                OutlinedButton(
                    onClick = {
                        val effective = query.trim().ifEmpty { "android" }
                        onRunPhoneSearch(effective, deepApkScan)
                    },
                    enabled = !isSearching,
                    modifier = Modifier
                        .press3D()
                        .testTag("run_phone_search_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
                ) {
                    if (isSearching) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search phone and APKs",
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
                            text = if (deepApkScan) "Deep APK Archive Scan: ON" else "Deep APK Archive Scan: OFF",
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .depthLayer3D(1.0f)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "LIVE MCP SEARCH RESULT",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = accentColor
                            )
                            IconButton(
                                onClick = onClearSearchResult,
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("clear_phone_search_result_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear search output",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = searchResultText.take(2800),
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }
    }
}
