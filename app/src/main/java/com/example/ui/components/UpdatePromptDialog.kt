package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassChromeContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import com.example.update.ApkInstallDiagnostics
import com.example.update.AppUpdateChecker
import com.example.update.GitHubReleaseInfo
import com.example.update.InstallCompatibilityStatus
import com.example.update.OtaDownloadState
import com.example.update.UpdateCheckState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Color
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdatePromptDialog(
    updateAvailable: UpdateCheckState.UpdateAvailable,
    onDismissLater: () -> Unit,
    onSkipVersion: (String) -> Unit,
    onViewAllUpdates: () -> Unit,
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onDownloadAndInstall: (GitHubReleaseInfo) -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onInstallApk: (File) -> Unit = {},
    onOpenInstallPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    val release = updateAvailable.release
    val targetUrl = release.apkDownloadUrl ?: release.htmlUrl
    val sizeLabel = AppUpdateChecker.formatBytesMb(release.apkSizeBytes)
    val publishedLabel = AppUpdateChecker.formatPublishedDate(release.publishedAt)
    val compatibility = remember(context, release) {
        ApkInstallDiagnostics.checkReleaseCompatibility(context, release)
    }

    Dialog(
        onDismissRequest = onDismissLater,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .glassPanelOverlay(cornerRadius = 24.dp, accentColor = MaterialTheme.colorScheme.secondary)
                .testTag("update_available_prompt_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = glassChromeContainerColor(base = MaterialTheme.colorScheme.surfaceContainerHigh),
            tonalElevation = 8.dp,
            border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary, isHighlighted = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = "New App Update",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Update Available",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                if (release.isPrerelease) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.tertiaryContainer
                                    ) {
                                        Text(
                                            text = "PRE",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = updateAvailable.repoSlug,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismissLater,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("update_dialog_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close update dialog"
                        )
                    }
                }

                // Version Delta Banner
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(
                        base = MaterialTheme.colorScheme.secondaryContainer,
                        accent = MaterialTheme.colorScheme.secondary
                    ),
                    border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary, isHighlighted = true),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Installed",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "Latest GitHub Release",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = buildString {
                                    append("v${release.versionName}")
                                    release.remoteVersionCode?.let { append(" (#$it)") }
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // APK Asset Metadata Card
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = glassBorderStroke(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Inventory2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = release.apkAssetName ?: release.releaseName,
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (sizeLabel != null) {
                                MetadataBadgeChip(
                                    icon = Icons.Rounded.CloudDownload,
                                    label = sizeLabel
                                )
                            }
                            if (publishedLabel.isNotBlank()) {
                                MetadataBadgeChip(
                                    icon = Icons.Rounded.CalendarToday,
                                    label = publishedLabel
                                )
                            }
                            if (release.apkDownloadCount > 0) {
                                MetadataBadgeChip(
                                    icon = Icons.Rounded.DownloadDone,
                                    label = "${release.apkDownloadCount} downloads"
                                )
                            }
                        }

                        if (!release.apkSha256.isNullOrBlank()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "APK SHA-256",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "${release.apkSha256.take(16)}…${release.apkSha256.takeLast(12)}",
                                            fontFamily = MonoFontFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("APK SHA-256", release.apkSha256))
                                        Toast.makeText(context, "SHA-256 hash copied", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("update_dialog_copy_sha256_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy APK SHA-256 checksum",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Release Notes Box
                if (release.releaseNotes.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "What's in ${release.tagName}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 150.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = release.releaseNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Real-time Signing & Version Code Compatibility Banner
                val isVerifiedCompatible = compatibility.status == InstallCompatibilityStatus.VERIFIED_COMPATIBLE
                val isBlockedOrMismatch = compatibility.status == InstallCompatibilityStatus.DOWNGRADE_BLOCKED ||
                    compatibility.status == InstallCompatibilityStatus.SIGNING_KEY_MISMATCH
                val compatContainer = when {
                    isVerifiedCompatible -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                    isBlockedOrMismatch -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.42f)
                    else -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                }
                val compatBorder = when {
                    isVerifiedCompatible -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                    isBlockedOrMismatch -> MaterialTheme.colorScheme.error.copy(alpha = 0.50f)
                    else -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.38f)
                }
                val compatTint = when {
                    isVerifiedCompatible -> MaterialTheme.colorScheme.secondary
                    isBlockedOrMismatch -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.tertiary
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = compatContainer,
                    border = BorderStroke(1.dp, compatBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("update_dialog_compatibility_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (isVerifiedCompatible) Icons.Rounded.VerifiedUser else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = compatTint,
                                modifier = Modifier.size(16.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = compatibility.headline,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (compatibility.status == InstallCompatibilityStatus.UNKNOWN) {
                                        stringResource(R.string.update_dialog_conflict_tip)
                                    } else {
                                        compatibility.detail
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (!isVerifiedCompatible) {
                            TextButton(
                                onClick = {
                                    if (!ApkInstallDiagnostics.openAppInfoSettings(context)) {
                                        Toast.makeText(context, "Unable to open Android App Info.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .height(48.dp)
                                    .testTag("update_dialog_open_app_info_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.apk_diag_open_app_info))
                            }
                        }
                    }
                }

                // Primary Download & Install CTA
                when (val dState = otaDownloadState) {
                    is OtaDownloadState.Downloading -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Downloading v${release.versionName}...",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${(dState.progress * 100).toInt()}%",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { dState.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val downloadedMb = AppUpdateChecker.formatBytesMb(dState.downloadedBytes) ?: "0 MB"
                                    val totalMb = AppUpdateChecker.formatBytesMb(dState.totalBytes) ?: sizeLabel ?: "? MB"
                                    val speedMb = AppUpdateChecker.formatBytesMb(dState.speedBytesPerSec) ?: "0 KB"
                                    Text(
                                        text = "$downloadedMb / $totalMb",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "$speedMb/s",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                OutlinedButton(
                                    onClick = onCancelDownload,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(36.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Text("Cancel Download", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    is OtaDownloadState.VerifyingChecksum -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                Text(
                                    text = "Verifying cryptographic SHA-256 signature...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }

                    is OtaDownloadState.ReadyToInstall -> {
                        Button(
                            onClick = { onInstallApk(dState.apkFile) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("update_dialog_install_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981)
                            )
                        ) {
                            Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Ready! Tap to Install v${dState.versionName}", fontWeight = FontWeight.Bold)
                        }
                    }

                    is OtaDownloadState.PermissionRequired -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = dState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenInstallPermission,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("update_dialog_permission_button")
                                ) {
                                    Text("Allow Installs", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = { onInstallApk(dState.apkFile) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("update_dialog_retry_install_button")
                                ) {
                                    Text("Install v${dState.versionName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    is OtaDownloadState.Error -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = dState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Button(
                                onClick = { onDownloadAndInstall(release) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Retry In-App Download")
                            }
                        }
                    }

                    OtaDownloadState.Idle -> {
                        Button(
                            onClick = {
                                if (release.apkDownloadUrl != null) {
                                    onDownloadAndInstall(release)
                                } else {
                                    AppUpdateChecker.openTrustedGitHubUrl(context, targetUrl)
                                    onDismissLater()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("update_dialog_download_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (release.apkDownloadUrl != null) {
                                    "Download & Install v${release.versionName}"
                                } else {
                                    "Open Release v${release.versionName}"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Secondary Actions Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismissLater,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("update_dialog_later_button")
                    ) {
                        Text("Later")
                    }
                    OutlinedButton(
                        onClick = { onSkipVersion(AppUpdateChecker.releaseIdentityKey(release)) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("update_dialog_skip_button")
                    ) {
                        Text("Skip Version")
                    }
                }

                // Footer Links
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            onDismissLater()
                            onViewAllUpdates()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Updates Settings")
                    }

                    if (release.htmlUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                if (!AppUpdateChecker.openTrustedGitHubUrl(context, release.htmlUrl)) {
                                    Toast.makeText(context, "Unable to open GitHub release page.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Release Page")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataBadgeChip(
    icon: ImageVector,
    label: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
