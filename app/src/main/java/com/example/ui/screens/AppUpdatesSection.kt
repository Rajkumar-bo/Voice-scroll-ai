package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.ServerConfig
import com.example.ui.components.ApkInstallDiagnosticsCard
import com.example.ui.components.Emoji3DAnimated
import com.example.ui.components.Floating3DDepthCard
import com.example.ui.components.Icon3DAnimated
import com.example.ui.components.Media3DAnimatedFrame
import com.example.ui.components.Text3DAnimated
import com.example.ui.components.card3DDepth
import com.example.ui.components.depthLayer3D
import com.example.ui.components.entrance3D
import com.example.ui.components.press3D
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.glassBorderStroke
import com.example.ui.theme.glassCardColors
import com.example.ui.theme.glassCardContainerColor
import com.example.ui.theme.glassInnerPanelColor
import com.example.ui.theme.glassPanelOverlay
import com.example.update.ApkInstallDiagnostics
import com.example.update.AppUpdateChecker
import com.example.update.GitHubReleaseInfo
import com.example.update.InstallCompatibilityStatus
import com.example.update.UpdateCheckState
import com.example.update.VersionPackageZipExporter
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import com.example.update.HotSyncStatus
import com.example.update.LiveAppHotSyncEngine
import com.example.update.OtaDownloadState
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.Color
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun AppUpdatesTab(
    config: ServerConfig,
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onSaveUpdateSettings: (repo: String, token: String, autoCheck: Boolean) -> Unit,
    onOpenUpdatePrompt: () -> Unit = {},
    onClearSkippedVersion: () -> Unit = {},
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onDownloadAndInstall: (GitHubReleaseInfo) -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onInstallApk: (File) -> Unit = {},
    onOpenInstallPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    var repoInput by remember(config.githubUpdateRepo) { mutableStateOf(config.githubUpdateRepo) }
    var tokenInput by remember(config.githubUpdateToken) { mutableStateOf(config.githubUpdateToken) }
    var autoCheck by remember(config.autoCheckUpdatesOnLaunch) { mutableStateOf(config.autoCheckUpdatesOnLaunch) }
    var showPushHelperDialog by rememberSaveable { mutableStateOf(false) }

    val normalizedPreview = remember(repoInput) { AppUpdateChecker.normalizeRepoSlug(repoInput) }
    val recentReleases = remember(updateState) {
        when (updateState) {
            is UpdateCheckState.UpdateAvailable -> updateState.recentReleases
            is UpdateCheckState.UpToDate -> updateState.recentReleases
            is UpdateCheckState.BuildInProgress -> updateState.recentReleases
            else -> emptyList()
        }
    }

    fun openGitHubUrl(url: String, fallbackError: String) {
        val opened = AppUpdateChecker.openTrustedGitHubUrl(context, url)
        if (!opened) {
            Toast.makeText(context, fallbackError, Toast.LENGTH_SHORT).show()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live Update Status Hero Card
        item {
            UpdateStatusHeroCard(
                config = config,
                updateState = updateState,
                onCheckNow = onCheckForUpdates,
                onOpenUpdatePrompt = onOpenUpdatePrompt,
                onClearSkippedVersion = onClearSkippedVersion,
                onOpenUrl = { url -> openGitHubUrl(url, "Could not open GitHub link.") },
                otaDownloadState = otaDownloadState,
                onDownloadAndInstall = onDownloadAndInstall,
                onCancelDownload = onCancelDownload,
                onInstallApk = onInstallApk,
                onOpenInstallPermission = onOpenInstallPermission
            )
        }

        // 1a. Zero-Install Live Hot-Sync Updater Card (No APK Download / Install)
        item {
            LiveHotSyncCard(
                repo = config.githubUpdateRepo,
                token = config.githubUpdateToken
            )
        }

        // 1b. 3D APK Install & Signing Diagnostics Card
        item {
            ApkInstallDiagnosticsCard()
        }

        // 1c. 3D Shield Security & Version Media Showcase
        item {
            Media3DAnimatedFrame(
                drawableResId = R.drawable.img_3d_media_shield,
                contentDescription = "3D crystal security shield for verified OTA releases",
                height = 128.dp,
                cornerRadius = 20.dp,
                accentColor = MaterialTheme.colorScheme.secondary,
                secondaryColor = MaterialTheme.colorScheme.primary
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text3DAnimated(
                            text = "Verified 3D OTA Shield",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = androidx.compose.ui.graphics.Color.White,
                            depthColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f),
                            layers = 2,
                            depthStepDp = 0.9.dp
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} • SHA-256 Verified Releases",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f)
                        )
                    }
                    Emoji3DAnimated(
                        emoji = "📦",
                        size = 34.dp,
                        fontSize = 16.sp,
                        accentColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // 1d. Version Package & ZIP Export Card
        item {
            VersionZipExportCard()
        }

        // 2. Recent GitHub Releases History (when metadata fetched)
        if (recentReleases.isNotEmpty()) {
            item {
                RecentReleasesCard(
                    releases = recentReleases,
                    onOpenUrl = { url -> openGitHubUrl(url, "Could not open GitHub release link.") },
                    onDownloadReleaseApk = onDownloadAndInstall
                )
            }
        }

        // 3. GitHub Repository Configuration Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RocketLaunch,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "GitHub Auto-Update Source",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Text(
                        text = "Enter the GitHub repository you push to from Google AI Studio. Any APK built by GitHub Actions automatically embeds its own repository here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_repo_input"),
                        label = { Text("GitHub Repository (owner/repo or URL)") },
                        placeholder = { Text("username/remote-mcp-android") },
                        singleLine = true,
                        supportingText = {
                            if (repoInput.isNotBlank()) {
                                if (normalizedPreview != null) {
                                    Text(
                                        text = "Resolved: https://github.com/$normalizedPreview/releases",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.sp
                                    )
                                } else {
                                    Text(
                                        text = "Use format owner/repo or https://github.com/owner/repo",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    )

                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_token_input"),
                        label = { Text("GitHub Token (Optional — private repos only)") },
                        placeholder = { Text("ghp_... or github_pat_...") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-check & prompt on launch",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Fetch latest GitHub Releases automatically and prompt when a newer APK is ready",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = autoCheck,
                            onCheckedChange = { autoCheck = it },
                            modifier = Modifier.testTag("auto_check_updates_switch")
                        )
                    }

                    Button(
                        onClick = {
                            onSaveUpdateSettings(repoInput, tokenInput, autoCheck)
                            Toast.makeText(context, "Update settings saved — checking GitHub...", Toast.LENGTH_SHORT).show()
                        },
                        enabled = repoInput.isBlank() || normalizedPreview != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_and_check_updates_button")
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save & Check for Updates")
                    }
                }
            }
        }

        // 4. Push-to-GitHub One-Click Pipeline & Interactive Helper Guide
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassPanelOverlay(cornerRadius = 20.dp),
                shape = MaterialTheme.shapes.large,
                colors = glassCardColors(base = MaterialTheme.colorScheme.surfaceContainerLow),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Push to GitHub & Auto-Update",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "WORKFLOW READY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Interactive Step 1 with clickable Action
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { showPushHelperDialog = true },
                        shape = MaterialTheme.shapes.medium,
                        color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surface),
                        border = glassBorderStroke(accent = MaterialTheme.colorScheme.primary, isHighlighted = true)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "1",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Push to GitHub from Google AI Studio",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Tap here if the button is blurry or disabled for instant fix & alternatives.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.HelpOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showPushHelperDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("fix_push_button")
                                ) {
                                    Text("Fix Blurry Button", fontSize = 11.5.sp)
                                }
                                Button(
                                    onClick = { openGitHubUrl("https://github.com/new", "Could not open browser") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .testTag("create_github_repo_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("New Repo", fontSize = 11.5.sp)
                                }
                            }
                        }
                    }

                    PipelineStepRow(
                        number = "2",
                        title = "GitHub Actions Builds & Publishes APK",
                        detail = "Every push auto-increments the version, builds the signed APK with SHA-256 verification, and publishes a new GitHub Release (~2–4 min)."
                    )
                    PipelineStepRow(
                        number = "3",
                        title = "Prompted Automatically on Your Phone",
                        detail = "Remote MCP checks the latest release metadata on launch and prompts you to download and install the new APK directly."
                    )
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showPushHelperDialog) {
        AlertDialog(
            onDismissRequest = { showPushHelperDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Push to GitHub Guide & Fix", style = MaterialTheme.typography.titleMedium)
                }
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "Why the AI Studio button may be blurry or unclickable:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "1. AI Studio GitHub Authorization: In Google AI Studio, ensure your GitHub account is authorized in AI Studio Settings (top right gear icon).\n" +
                                "2. APK is Already Built: If you just want the APK, it is already compiled (29 MB)! In AI Studio's top settings menu, click 'Download APK'.\n" +
                                "3. Direct Git Push: The local Git repository has been verified and committed. You can push directly using the command below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "TERMINAL PUSH COMMAND",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(4.dp))
                            val cmd = "./push-to-github.sh https://github.com/<your-username>/<your-repo>.git"
                            Text(
                                text = cmd,
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Push Command", "./push-to-github.sh https://github.com/<your-username>/<your-repo>.git"))
                        Toast.makeText(context, "Command copied to clipboard!", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy Command")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPushHelperDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun LiveHotSyncCard(
    repo: String,
    token: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by LiveAppHotSyncEngine.snapshot.collectAsState()
    val isSyncing = snapshot.status is HotSyncStatus.Syncing
    val synced = snapshot.status as? HotSyncStatus.Synced

    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("live_hot_sync_card"),
        accentColor = MaterialTheme.colorScheme.secondary,
        tiltMultiplier = 0.75f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon3DAnimated(
                        imageVector = if (synced != null) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                        contentDescription = null,
                        containerSize = 38.dp,
                        iconSize = 18.dp,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        secondaryColor = MaterialTheme.colorScheme.primary,
                        showOrbitRing = isSyncing,
                        active = snapshot.autoSyncEnabled
                    )
                    Column {
                        Text3DAnimated(
                            text = stringResource(R.string.hot_sync_card_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            layers = 2,
                            depthStepDp = 0.7.dp
                        )
                        Text(
                            text = stringResource(R.string.hot_sync_card_badge),
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
                Emoji3DAnimated(
                    emoji = "⚡",
                    size = 30.dp,
                    fontSize = 15.sp,
                    accentColor = MaterialTheme.colorScheme.secondary
                )
            }

            Text(
                text = stringResource(R.string.hot_sync_card_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                border = glassBorderStroke()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = when (val s = snapshot.status) {
                            HotSyncStatus.Syncing -> "Checking live GitHub JSON manifest…"
                            is HotSyncStatus.Synced -> "Synced • ${s.sourceLabel} • Rev ${s.config.manifestRevision} (#${s.config.contentHashShort})"
                            is HotSyncStatus.NotConfigured -> s.message
                            is HotSyncStatus.Error -> s.message
                            HotSyncStatus.Idle -> "Ready for automatic zero-install sync."
                        },
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (snapshot.appliedConfig.binaryUpdateRequired) {
                        Text(
                            text = "Note: A newer native APK release (${snapshot.appliedConfig.remoteLatestTag}) is also available above for optional binary install.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.hot_sync_auto_toggle_title),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(R.string.hot_sync_auto_toggle_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = snapshot.autoSyncEnabled,
                    onCheckedChange = { enabled ->
                        LiveAppHotSyncEngine.setAutoSyncEnabled(
                            context = context,
                            enabled = enabled,
                            repoProvider = { repo.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO } },
                            tokenProvider = { token }
                        )
                    },
                    modifier = Modifier.testTag("hot_sync_auto_switch")
                )
            }

            Button(
                onClick = {
                    scope.launch {
                        LiveAppHotSyncEngine.syncNow(context, repo, token)
                    }
                },
                enabled = !isSyncing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .press3D()
                    .testTag("hot_sync_now_button")
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.hot_sync_now_btn))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateStatusHeroCard(
    config: ServerConfig,
    updateState: UpdateCheckState,
    onCheckNow: () -> Unit,
    onOpenUpdatePrompt: () -> Unit,
    onClearSkippedVersion: () -> Unit,
    onOpenUrl: (String) -> Unit,
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onDownloadAndInstall: (GitHubReleaseInfo) -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onInstallApk: (File) -> Unit = {},
    onOpenInstallPermission: () -> Unit = {}
) {
    val context = LocalContext.current
    val borderColor = when (updateState) {
        is UpdateCheckState.UpdateAvailable -> MaterialTheme.colorScheme.secondary
        is UpdateCheckState.BuildInProgress -> MaterialTheme.colorScheme.primary
        is UpdateCheckState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 0)
            .card3DDepth(
                tiltMultiplier = 0.9f,
                cornerRadius = 20.dp,
                accentColor = borderColor
            )
            .glassPanelOverlay(cornerRadius = 20.dp, accentColor = borderColor),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(accent = borderColor),
        border = glassBorderStroke(
            accent = borderColor,
            isHighlighted = updateState is UpdateCheckState.UpdateAvailable || updateState is UpdateCheckState.BuildInProgress
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = when (updateState) {
                            is UpdateCheckState.UpdateAvailable -> Icons.Rounded.SystemUpdate
                            is UpdateCheckState.UpToDate -> Icons.Rounded.CheckCircle
                            is UpdateCheckState.Error -> Icons.Rounded.ErrorOutline
                            else -> Icons.Rounded.CloudDownload
                        },
                        contentDescription = null,
                        tint = when (updateState) {
                            is UpdateCheckState.UpdateAvailable -> MaterialTheme.colorScheme.secondary
                            is UpdateCheckState.UpToDate -> MaterialTheme.colorScheme.secondary
                            is UpdateCheckState.Error -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(26.dp)
                    )
                    Column {
                        Text(
                            text = "GitHub Releases Checker",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = onCheckNow,
                    enabled = updateState !is UpdateCheckState.Checking,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("check_updates_now_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    if (updateState is UpdateCheckState.Checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Check")
                }
            }

            if (config.skippedUpdateTag.isNotBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Launch prompt muted for ${config.skippedUpdateTag}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onClearSkippedVersion,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("clear_skipped_update_button")
                        ) {
                            Text("Unmute")
                        }
                    }
                }
            }

            when (updateState) {
                UpdateCheckState.Idle -> {
                    Text(
                        text = "Tap Check to fetch the latest GitHub Release APK metadata and live GitHub Actions workflow status.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                UpdateCheckState.NotConfigured -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Text(
                            text = "No GitHub repository linked yet. Push this project to GitHub from Google AI Studio, then enter your owner/repo below to enable automatic release checks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                UpdateCheckState.Checking -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Fetching GitHub Releases APK metadata & build status...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is UpdateCheckState.BuildInProgress -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "APK Build Running on GitHub Actions (${updateState.latestRun.status})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (updateState.latestRun.commitMessage.isNotBlank()) {
                                Text(
                                    text = "Commit: ${updateState.latestRun.commitMessage}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Your new APK will appear here automatically once the workflow finishes (~2–4 min). Tap Check to refresh.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { onOpenUrl(updateState.latestRun.htmlUrl) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Watch Build on GitHub")
                            }
                        }
                    }

                    updateState.previousRelease?.let { prev ->
                        ReleaseActionButtons(
                            release = prev,
                            primaryLabel = "Download Previous Release (${prev.tagName})",
                            isPrimaryHighlight = false,
                            onOpenUrl = onOpenUrl,
                            otaDownloadState = otaDownloadState,
                            onDownloadAndInstall = onDownloadAndInstall,
                            onCancelDownload = onCancelDownload,
                            onInstallApk = onInstallApk,
                            onOpenInstallPermission = onOpenInstallPermission
                        )
                    }
                }

                is UpdateCheckState.UpdateAvailable -> {
                    val rel = updateState.release
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = glassInnerPanelColor(
                            base = MaterialTheme.colorScheme.secondaryContainer,
                            accent = MaterialTheme.colorScheme.secondary
                        ),
                        border = glassBorderStroke(accent = MaterialTheme.colorScheme.secondary, isHighlighted = true)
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
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.secondary
                                ) {
                                    Text(
                                        text = "NEW UPDATE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = rel.releaseName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            ReleaseMetadataPanel(release = rel, context = context)

                            val compat = remember(context, rel) {
                                ApkInstallDiagnostics.checkReleaseCompatibility(context, rel)
                            }
                            if (compat.status != InstallCompatibilityStatus.UNKNOWN) {
                                val compatColor = when (compat.status) {
                                    InstallCompatibilityStatus.VERIFIED_COMPATIBLE -> MaterialTheme.colorScheme.secondary
                                    else -> MaterialTheme.colorScheme.error
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (compat.status == InstallCompatibilityStatus.VERIFIED_COMPATIBLE) {
                                            Icons.Rounded.VerifiedUser
                                        } else {
                                            Icons.Rounded.WarningAmber
                                        },
                                        contentDescription = null,
                                        tint = compatColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = compat.headline,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = compatColor
                                    )
                                }
                            }

                            if (rel.releaseNotes.isNotBlank()) {
                                Text(
                                    text = rel.releaseNotes.take(360),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 6,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    ReleaseActionButtons(
                        release = rel,
                        primaryLabel = "Download & Install v${rel.versionName}",
                        isPrimaryHighlight = true,
                        onOpenUrl = onOpenUrl,
                        onOpenPrompt = onOpenUpdatePrompt,
                        otaDownloadState = otaDownloadState,
                        onDownloadAndInstall = onDownloadAndInstall,
                        onCancelDownload = onCancelDownload,
                        onInstallApk = onInstallApk,
                        onOpenInstallPermission = onOpenInstallPermission
                    )
                }

                is UpdateCheckState.UpToDate -> {
                    val rel = updateState.release
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = glassInnerPanelColor(base = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = glassBorderStroke()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (rel != null) {
                                    "You are up to date (${rel.tagName} is the latest release on ${updateState.repoSlug})."
                                } else {
                                    "Connected to ${updateState.repoSlug}, but no APK release has been published yet. Click Push to GitHub in AI Studio to trigger the first build."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (rel != null) {
                                ReleaseMetadataPanel(release = rel, context = context)
                            }
                            updateState.latestRun?.let { run ->
                                if (run.isFailure) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "Latest GitHub Action failed: ${run.name} (${run.conclusion ?: run.status})",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                            if (run.commitMessage.isNotBlank()) {
                                                Text(
                                                    text = "Commit: ${run.commitMessage}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                com.example.ui.components.CopyErrorButton(
                                                    title = "GitHub Actions Workflow Error",
                                                    message = "${run.name} ended with ${run.conclusion ?: run.status} (${run.htmlUrl})",
                                                    source = "GitHubActions",
                                                    testTag = "updates_workflow_copy_error_btn"
                                                )
                                                OutlinedButton(
                                                    onClick = { onOpenUrl(run.htmlUrl) },
                                                    modifier = Modifier.height(48.dp)
                                                ) {
                                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Open Run")
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Last GitHub Action: ${run.name} (${run.conclusion ?: run.status})",
                                        fontFamily = MonoFontFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (rel != null) {
                        ReleaseActionButtons(
                            release = rel,
                            primaryLabel = "Re-download & Install (${rel.tagName})",
                            isPrimaryHighlight = false,
                            onOpenUrl = onOpenUrl,
                            otaDownloadState = otaDownloadState,
                            onDownloadAndInstall = onDownloadAndInstall,
                            onCancelDownload = onCancelDownload,
                            onInstallApk = onInstallApk,
                            onOpenInstallPermission = onOpenInstallPermission
                        )
                    } else {
                        OutlinedButton(
                            onClick = { onOpenUrl("https://github.com/${updateState.repoSlug}/actions") },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open GitHub Actions")
                        }
                    }
                }

                is UpdateCheckState.Error -> {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = updateState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                com.example.ui.components.CopyErrorButton(
                                    title = "App Update Check Error",
                                    message = updateState.message,
                                    source = "AppUpdates",
                                    testTag = "updates_copy_error_btn"
                                )
                                updateState.actionsUrl?.let { url ->
                                    OutlinedButton(
                                        onClick = { onOpenUrl(url) },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open Actions")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseMetadataPanel(
    release: GitHubReleaseInfo,
    context: Context
) {
    val sizeLabel = AppUpdateChecker.formatBytesMb(release.apkSizeBytes)
    val dateLabel = AppUpdateChecker.formatPublishedDate(release.publishedAt)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!release.apkAssetName.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Inventory2,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = release.apkAssetName,
                    fontFamily = MonoFontFamily,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = buildString {
                    append("v${release.versionName}")
                    release.remoteVersionCode?.let { append(" (#$it)") }
                },
                fontFamily = MonoFontFamily,
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (sizeLabel != null) {
                Text(
                    text = "• $sizeLabel",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (dateLabel.isNotBlank()) {
                Text(
                    text = "• $dateLabel",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (release.apkDownloadCount > 0) {
                Text(
                    text = "• ${release.apkDownloadCount} downloads",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!release.apkSha256.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "SHA-256: ${release.apkSha256.take(14)}…${release.apkSha256.takeLast(10)}",
                        fontFamily = MonoFontFamily,
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("APK SHA-256", release.apkSha256))
                        Toast.makeText(context, "SHA-256 hash copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("copy_release_sha256_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy SHA-256 checksum",
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentReleasesCard(
    releases: List<GitHubReleaseInfo>,
    onOpenUrl: (String) -> Unit,
    onDownloadReleaseApk: ((GitHubReleaseInfo) -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanelOverlay(cornerRadius = 20.dp),
        shape = MaterialTheme.shapes.large,
        colors = glassCardColors(),
        border = glassBorderStroke()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Recent GitHub Releases (${releases.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            releases.forEachIndexed { idx, rel ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                val sizeLabel = AppUpdateChecker.formatBytesMb(rel.apkSizeBytes)
                val dateLabel = AppUpdateChecker.formatPublishedDate(rel.publishedAt)
                val downloadTarget = rel.apkDownloadUrl ?: rel.htmlUrl
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = rel.tagName.ifBlank { rel.releaseName },
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                            rel.remoteVersionCode?.let { code ->
                                Text(
                                    text = "#$code",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (rel.isPrerelease) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Text(
                                        text = "PRE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = buildList {
                                if (sizeLabel != null) add(sizeLabel)
                                if (dateLabel.isNotBlank()) add(dateLabel)
                                if (rel.apkDownloadCount > 0) add("${rel.apkDownloadCount} dl")
                            }.joinToString(" • ").ifBlank { rel.releaseName },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (downloadTarget.isNotBlank()) {
                        IconButton(
                            onClick = {
                                if (rel.apkDownloadUrl != null && onDownloadReleaseApk != null) {
                                    onDownloadReleaseApk(rel)
                                } else {
                                    onOpenUrl(downloadTarget)
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("recent_release_download_${rel.tagName}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = "Download ${rel.tagName} APK",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseActionButtons(
    release: GitHubReleaseInfo,
    primaryLabel: String,
    isPrimaryHighlight: Boolean,
    onOpenUrl: (String) -> Unit,
    onOpenPrompt: (() -> Unit)? = null,
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onDownloadAndInstall: ((GitHubReleaseInfo) -> Unit)? = null,
    onCancelDownload: () -> Unit = {},
    onInstallApk: (File) -> Unit = {},
    onOpenInstallPermission: () -> Unit = {}
) {
    val targetUrl = release.apkDownloadUrl ?: release.htmlUrl
    val sizeLabel = AppUpdateChecker.formatBytesMb(release.apkSizeBytes)
    val triggerDownloadOrOpen: () -> Unit = {
        if (release.apkDownloadUrl != null && onDownloadAndInstall != null) {
            onDownloadAndInstall(release)
        } else {
            onOpenUrl(targetUrl)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (otaDownloadState) {
            is OtaDownloadState.Downloading -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Downloading ${otaDownloadState.fileName}...",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(otaDownloadState.progress * 100).toInt()}%",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { otaDownloadState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val downloadedMb = AppUpdateChecker.formatBytesMb(otaDownloadState.downloadedBytes) ?: "0.0 MB"
                            val totalMb = AppUpdateChecker.formatBytesMb(otaDownloadState.totalBytes) ?: sizeLabel ?: "? MB"
                            val speedMb = AppUpdateChecker.formatBytesMb(otaDownloadState.speedBytesPerSec) ?: "0.0 MB"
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
                                .height(48.dp)
                                .testTag("cancel_update_download_button")
                        ) {
                            Text("Cancel Download")
                        }
                    }
                }
            }

            is OtaDownloadState.VerifyingChecksum -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Verifying APK SHA-256 checksum...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            is OtaDownloadState.ReadyToInstall -> {
                Button(
                    onClick = { onInstallApk(otaDownloadState.apkFile) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("download_update_apk_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                ) {
                    Icon(Icons.Rounded.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Install Verified APK v${otaDownloadState.versionName}", fontWeight = FontWeight.Bold)
                }
            }

            is OtaDownloadState.PermissionRequired -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = otaDownloadState.message,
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
                            .testTag("updates_allow_unknown_apps_button")
                    ) {
                        Text("Allow Installs", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { onInstallApk(otaDownloadState.apkFile) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("download_update_apk_button")
                    ) {
                        Text("Install v${otaDownloadState.versionName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            is OtaDownloadState.Error -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = otaDownloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        com.example.ui.components.CopyErrorButton(
                            title = "OTA Download Error",
                            message = otaDownloadState.message,
                            source = "AppUpdates",
                            testTag = "updates_download_copy_error_btn"
                        )
                    }
                }
                Button(
                    onClick = triggerDownloadOrOpen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("download_update_apk_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Retry In-App Download")
                }
            }

            OtaDownloadState.Idle -> {
                if (isPrimaryHighlight) {
                    Button(
                        onClick = triggerDownloadOrOpen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("download_update_apk_button")
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(primaryLabel)
                    }
                } else {
                    OutlinedButton(
                        onClick = triggerDownloadOrOpen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("download_update_apk_button")
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(primaryLabel)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (onOpenPrompt != null) {
                OutlinedButton(
                    onClick = onOpenPrompt,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_update_prompt_button")
                ) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Install Prompt", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (release.htmlUrl.isNotBlank() && release.htmlUrl != targetUrl) {
                OutlinedButton(
                    onClick = { onOpenUrl(release.htmlUrl) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Release Page", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PipelineStepRow(
    number: String,
    title: String,
    detail: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(24.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DashboardAppUpdateCard(
    config: ServerConfig,
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onOpenUpdatesSection: () -> Unit,
    onOpenUpdatePrompt: () -> Unit = {},
    otaDownloadState: OtaDownloadState = OtaDownloadState.Idle,
    onInstallApk: (File) -> Unit = {}
) {
    val isAvailable = updateState is UpdateCheckState.UpdateAvailable
    val isBuilding = updateState is UpdateCheckState.BuildInProgress

    Floating3DDepthCard(
        modifier = Modifier
            .fillMaxWidth()
            .entrance3D(index = 7),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = if (isAvailable) {
            glassCardContainerColor(
                base = MaterialTheme.colorScheme.secondaryContainer,
                accent = MaterialTheme.colorScheme.secondary
            )
        } else {
            glassCardContainerColor()
        },
        borderColor = when {
            isAvailable -> MaterialTheme.colorScheme.secondary
            isBuilding -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        accentColor = if (isAvailable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        tiltMultiplier = 0.9f,
        maxTiltDeg = 7.5f
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isAvailable) Icons.Rounded.SystemUpdate else Icons.Rounded.CloudDownload,
                        contentDescription = null,
                        tint = if (isAvailable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.depthLayer3D(elevationLevel = 2.4f)
                    )
                    Column(modifier = Modifier.depthLayer3D(elevationLevel = 1.5f)) {
                        Text(
                            text = when (updateState) {
                                is UpdateCheckState.UpdateAvailable -> "Update Available: v${updateState.release.versionName}"
                                is UpdateCheckState.BuildInProgress -> "Building New APK on GitHub..."
                                is UpdateCheckState.UpToDate -> "App Up to Date (v${BuildConfig.VERSION_NAME})"
                                else -> "GitHub Auto-Updates (v${BuildConfig.VERSION_NAME})"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when {
                                otaDownloadState is OtaDownloadState.ReadyToInstall && isAvailable ->
                                    "Verified APK v${otaDownloadState.versionName} downloaded & ready for 1-tap install."
                                otaDownloadState is OtaDownloadState.Downloading && isAvailable ->
                                    "Auto-downloading APK (${(otaDownloadState.progress * 100).toInt()}%)..."
                                updateState is UpdateCheckState.UpdateAvailable -> {
                                    val sz = AppUpdateChecker.formatBytesMb(updateState.release.apkSizeBytes)
                                    val extra = if (sz != null) " ($sz)" else ""
                                    "New GitHub Release APK ready$extra. Tap Review & Update to install."
                                }
                                updateState is UpdateCheckState.BuildInProgress -> "GitHub Actions is building your latest push right now."
                                updateState is UpdateCheckState.UpToDate -> updateState.repoSlug
                                updateState is UpdateCheckState.Checking -> "Checking GitHub Releases..."
                                updateState is UpdateCheckState.Error -> updateState.message
                                else -> config.githubUpdateRepo.ifBlank { "Link your GitHub repo for one-tap APK updates" }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .depthLayer3D(elevationLevel = 1.7f),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (updateState is UpdateCheckState.UpdateAvailable) {
                    val readyDownload = otaDownloadState as? OtaDownloadState.ReadyToInstall
                    Button(
                        onClick = {
                            if (readyDownload != null) {
                                onInstallApk(readyDownload.apkFile)
                            } else {
                                onOpenUpdatePrompt()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("dashboard_update_now_button")
                    ) {
                        Icon(
                            if (readyDownload != null) Icons.Rounded.DownloadDone else Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (readyDownload != null) "Install Ready v${readyDownload.versionName}" else "Review & Update")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            if (config.githubUpdateRepo.isBlank() && BuildConfig.DEFAULT_GITHUB_REPO.isBlank()) {
                                onOpenUpdatesSection()
                            } else {
                                onCheckForUpdates()
                            }
                        },
                        enabled = updateState !is UpdateCheckState.Checking,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .press3D()
                            .testTag("dashboard_check_updates_button")
                    ) {
                        if (updateState is UpdateCheckState.Checking) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Check Updates")
                    }
                }

                OutlinedButton(
                    onClick = onOpenUpdatesSection,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("dashboard_open_updates_section_button")
                ) {
                    Text("Updates")
                }
            }
        }
    }
}

@Composable
fun VersionZipExportCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExporting by remember { mutableStateOf(false) }
    var exportedBundle by remember { mutableStateOf<VersionPackageZipExporter.ExportedVersionBundle?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Floating3DDepthCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("version_zip_export_card"),
        shape = MaterialTheme.shapes.large,
        cornerRadius = 20.dp,
        containerColor = glassCardContainerColor(),
        borderColor = if (exportedBundle != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        accentColor = if (exportedBundle != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
        tiltMultiplier = 0.85f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = null,
                        containerSize = 38.dp,
                        iconSize = 20.dp,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        secondaryColor = MaterialTheme.colorScheme.primary,
                        showOrbitRing = isExporting,
                        active = true
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text3DAnimated(
                                text = "Version ZIP Bundler",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                layers = 2,
                                depthStepDp = 0.8.dp
                            )
                            Emoji3DAnimated(
                                emoji = "🚀",
                                size = 24.dp,
                                fontSize = 12.sp,
                                accentColor = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Text(
                            text = "Remote MCP v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "APK + ZIP",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = "Push the active app APK into a standalone version ZIP archive containing base.apk, version_manifest.json, and SHA-256 integrity checksums for version distribution.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            exportedBundle?.let { bundle ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Archive Ready: ${bundle.zipFile.name}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Text(
                            text = "Size: ${AppUpdateChecker.formatBytesMb(bundle.sizeBytes)} • SHA-256: ${bundle.sha256Checksum.take(16)}...",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        isExporting = true
                        errorMessage = null
                        scope.launch {
                            val res = VersionPackageZipExporter.createCurrentVersionZip(context)
                            isExporting = false
                            res.onSuccess { bundle ->
                                exportedBundle = bundle
                                Toast.makeText(context, "Version ZIP created successfully!", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                errorMessage = "Export failed: ${err.message}"
                            }
                        }
                    },
                    enabled = !isExporting,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .press3D()
                        .testTag("export_version_zip_button")
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Zipping APK...")
                    } else {
                        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (exportedBundle == null) "Push APK to Version ZIP" else "Re-build ZIP")
                    }
                }

                if (exportedBundle != null) {
                    OutlinedButton(
                        onClick = {
                            exportedBundle?.zipFile?.let { zip ->
                                VersionPackageZipExporter.shareVersionZip(context, zip)
                            }
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .press3D()
                            .testTag("share_version_zip_button")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share ZIP")
                    }
                }
            }
        }
    }
}

