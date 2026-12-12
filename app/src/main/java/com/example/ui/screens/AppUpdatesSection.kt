package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.ServerConfig
import com.example.ui.theme.MonoFontFamily
import com.example.update.AppUpdateChecker
import com.example.update.GitHubReleaseInfo
import com.example.update.UpdateCheckState
import java.util.Locale

@Composable
fun AppUpdatesTab(
    config: ServerConfig,
    updateState: UpdateCheckState,
    onCheckForUpdates: () -> Unit,
    onSaveUpdateSettings: (repo: String, token: String, autoCheck: Boolean) -> Unit
) {
    val context = LocalContext.current
    var repoInput by remember(config.githubUpdateRepo) { mutableStateOf(config.githubUpdateRepo) }
    var tokenInput by remember(config.githubUpdateToken) { mutableStateOf(config.githubUpdateToken) }
    var autoCheck by remember(config.autoCheckUpdatesOnLaunch) { mutableStateOf(config.autoCheckUpdatesOnLaunch) }

    val normalizedPreview = remember(repoInput) { AppUpdateChecker.normalizeRepoSlug(repoInput) }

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
                updateState = updateState,
                onCheckNow = onCheckForUpdates,
                onOpenUrl = { url -> openGitHubUrl(url, "Could not open GitHub link.") }
            )
        }

        // 2. GitHub Repository Configuration Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                                text = "Auto-check on app launch",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Check GitHub Releases automatically whenever you open Remote MCP",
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

        // 3. Push-to-GitHub One-Click Pipeline Guide
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "How Push-to-GitHub Auto-Update Works",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    PipelineStepRow(
                        number = "1",
                        title = "Push to GitHub from Google AI Studio",
                        detail = "The project includes .github/workflows/build-and-release-apk.yml automatically."
                    )
                    PipelineStepRow(
                        number = "2",
                        title = "GitHub Actions Builds & Publishes APK",
                        detail = "Every push auto-increments the version, builds the signed APK, and publishes a new GitHub Release (~2–4 min)."
                    )
                    PipelineStepRow(
                        number = "3",
                        title = "Tap Update on Your Phone",
                        detail = "Open this Updates tab (or the Dashboard banner) and tap Update App to download and install the latest APK."
                    )
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun UpdateStatusHeroCard(
    updateState: UpdateCheckState,
    onCheckNow: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val borderColor = when (updateState) {
        is UpdateCheckState.UpdateAvailable -> MaterialTheme.colorScheme.secondary
        is UpdateCheckState.BuildInProgress -> MaterialTheme.colorScheme.primary
        is UpdateCheckState.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor)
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
                            text = "App Updates",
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
                        .height(44.dp)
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

            when (updateState) {
                UpdateCheckState.Idle -> {
                    Text(
                        text = "Tap Check to query your GitHub Releases and live GitHub Actions workflow status.",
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
                            text = "No GitHub repository linked yet. Push this project to GitHub from Google AI Studio, then enter your owner/repo below to enable one-tap updates.",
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
                            text = "Checking GitHub Actions & latest APK release...",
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
                                modifier = Modifier.height(44.dp)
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
                            onOpenUrl = onOpenUrl
                        )
                    }
                }

                is UpdateCheckState.UpdateAvailable -> {
                    val rel = updateState.release
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))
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
                            val sizeLabel = formatBytesMb(rel.apkSizeBytes)
                            Text(
                                text = buildString {
                                    append("Version ${rel.versionName}")
                                    rel.remoteVersionCode?.let { append(" (Build $it)") }
                                    if (sizeLabel != null) append(" • $sizeLabel")
                                },
                                fontFamily = MonoFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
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
                        primaryLabel = "Update to v${rel.versionName} (Download APK)",
                        isPrimaryHighlight = true,
                        onOpenUrl = onOpenUrl
                    )
                }

                is UpdateCheckState.UpToDate -> {
                    val rel = updateState.release
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                            updateState.latestRun?.let { run ->
                                Text(
                                    text = "Last GitHub Action: ${run.name} (${run.conclusion ?: run.status})",
                                    fontFamily = MonoFontFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (rel != null) {
                        ReleaseActionButtons(
                            release = rel,
                            primaryLabel = "Re-download APK (${rel.tagName})",
                            isPrimaryHighlight = false,
                            onOpenUrl = onOpenUrl
                        )
                    } else {
                        OutlinedButton(
                            onClick = { onOpenUrl("https://github.com/${updateState.repoSlug}/actions") },
                            modifier = Modifier.height(44.dp)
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
                            updateState.actionsUrl?.let { url ->
                                OutlinedButton(
                                    onClick = { onOpenUrl(url) },
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open Repository Actions")
                                }
                            }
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
    onOpenUrl: (String) -> Unit
) {
    val targetUrl = release.apkDownloadUrl ?: release.htmlUrl
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isPrimaryHighlight) {
            Button(
                onClick = { onOpenUrl(targetUrl) },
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
                onClick = { onOpenUrl(targetUrl) },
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

        if (release.htmlUrl.isNotBlank() && release.htmlUrl != targetUrl) {
            OutlinedButton(
                onClick = { onOpenUrl(release.htmlUrl) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("View GitHub Release Page")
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
    onOpenUpdatesSection: () -> Unit
) {
    val context = LocalContext.current
    val isAvailable = updateState is UpdateCheckState.UpdateAvailable
    val isBuilding = updateState is UpdateCheckState.BuildInProgress

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (isAvailable) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isAvailable -> MaterialTheme.colorScheme.secondary
                isBuilding -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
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
                        tint = if (isAvailable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                    )
                    Column {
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
                            text = when (updateState) {
                                is UpdateCheckState.UpdateAvailable -> "Tap Update Now to download the latest APK built from GitHub."
                                is UpdateCheckState.BuildInProgress -> "GitHub Actions is building your latest push right now."
                                is UpdateCheckState.UpToDate -> updateState.repoSlug
                                is UpdateCheckState.Checking -> "Checking GitHub Releases..."
                                is UpdateCheckState.Error -> updateState.message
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (updateState is UpdateCheckState.UpdateAvailable) {
                    val targetUrl = updateState.release.apkDownloadUrl ?: updateState.release.htmlUrl
                    Button(
                        onClick = {
                            if (!AppUpdateChecker.openTrustedGitHubUrl(context, targetUrl)) {
                                Toast.makeText(context, "Unable to open GitHub APK link.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("dashboard_update_now_button")
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Update Now")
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
                            .height(44.dp)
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
                        .height(44.dp)
                        .testTag("dashboard_open_updates_section_button")
                ) {
                    Text("Updates")
                }
            }
        }
    }
}

private fun formatBytesMb(bytes: Long): String? {
    if (bytes <= 0L) return null
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
