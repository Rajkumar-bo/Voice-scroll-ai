package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

private const val TAG = "AppUpdateChecker"

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val versionName: String,
    val remoteVersionCode: Int?,
    val publishedAt: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAssetName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val apkSha256: String? = null,
    val signingCertSha256: String? = null,
    val zipAssetName: String? = null,
    val zipDownloadUrl: String? = null,
    val apkDownloadCount: Int = 0,
    val isPrerelease: Boolean = false,
    val apkApiAssetUrl: String? = null
)

data class GitHubWorkflowRun(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String,
    val updatedAt: String,
    val commitMessage: String
) {
    val isInProgress: Boolean
        get() = status.equals("queued", ignoreCase = true) ||
            status.equals("in_progress", ignoreCase = true) ||
            status.equals("waiting", ignoreCase = true) ||
            status.equals("pending", ignoreCase = true)

    val isFailure: Boolean
        get() = conclusion.equals("failure", ignoreCase = true) ||
            conclusion.equals("timed_out", ignoreCase = true) ||
            conclusion.equals("startup_failure", ignoreCase = true) ||
            conclusion.equals("action_required", ignoreCase = true)
}

sealed class UpdateCheckState {
    data object Idle : UpdateCheckState()
    data object NotConfigured : UpdateCheckState()
    data object Checking : UpdateCheckState()
    data class BuildInProgress(
        val repoSlug: String,
        val latestRun: GitHubWorkflowRun,
        val previousRelease: GitHubReleaseInfo?,
        val recentReleases: List<GitHubReleaseInfo> = emptyList()
    ) : UpdateCheckState()

    data class UpdateAvailable(
        val repoSlug: String,
        val release: GitHubReleaseInfo,
        val latestRun: GitHubWorkflowRun?,
        val recentReleases: List<GitHubReleaseInfo> = emptyList()
    ) : UpdateCheckState()

    data class UpToDate(
        val repoSlug: String,
        val release: GitHubReleaseInfo?,
        val latestRun: GitHubWorkflowRun?,
        val recentReleases: List<GitHubReleaseInfo> = emptyList()
    ) : UpdateCheckState()

    data class Error(
        val message: String,
        val repoSlug: String?,
        val actionsUrl: String?
    ) : UpdateCheckState()
}

/**
 * Checks a GitHub repository's Actions workflow runs and Releases for newer APK versions.
 *
 * Google Play compliant design:
 * - Only fetches lightweight JSON release/workflow metadata over HTTPS from api.github.com.
 * - Never downloads executable APK binaries inside the app or requests REQUEST_INSTALL_PACKAGES.
 * - Opens verified HTTPS GitHub Release/APK links in the system browser via Intent.ACTION_VIEW.
 */
object AppUpdateChecker {

    const val ROLLING_DEV_TAG = "latest-dev"

    private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val VERSION_CODE_REGEX = Regex("""Version Code:\*\*\s*(\d+)|Version Code:\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val VERSION_NAME_REGEX = Regex("""Version Name:\*\*\s*([^\s\r\n]+)|Version Name:\s*([^\s\r\n]+)""", RegexOption.IGNORE_CASE)
    private val APK_SHA256_REGEX = Regex("""APK SHA-?256:\*\*\s*`?([a-fA-F0-9]{64})`?|APK SHA-?256:\s*`?([a-fA-F0-9]{64})`?""", RegexOption.IGNORE_CASE)
    private val SHA256_REGEX = Regex("""SHA-?256:\*\*\s*`?([a-fA-F0-9]{64})`?|SHA-?256:\s*`?([a-fA-F0-9]{64})`?""", RegexOption.IGNORE_CASE)
    private val SIGNING_CERT_SHA256_REGEX = Regex(
        """Signing Cert SHA-?256:\*\*\s*`?([A-Fa-f0-9:]{64,95})`?|Signing Cert SHA-?256:\s*`?([A-Fa-f0-9:]{64,95})`?""",
        RegexOption.IGNORE_CASE
    )
    private val TRUSTED_GITHUB_HOSTS = setOf(
        "github.com",
        "www.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "uploads.github.com"
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Normalizes inputs like "owner/repo", "https://github.com/owner/repo",
     * or "https://github.com/owner/repo.git" into a validated "owner/repo" slug.
     */
    fun normalizeRepoSlug(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val host = uri.host?.lowercase().orEmpty()
            if (host != "github.com" && host != "www.github.com") return null
            val segments = uri.path.orEmpty()
                .trim('/')
                .split('/')
                .filter { it.isNotBlank() }
            if (segments.size < 2) return null
            "${segments[0]}/${segments[1]}"
        } else {
            trimmed.trim('/')
        }.removeSuffix(".git")

        if (candidate.contains("..")) return null
        return candidate.takeIf { REPO_SLUG_REGEX.matches(it) }
    }

    fun isTrustedGitHubHttpsUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return scheme == "https" && host in TRUSTED_GITHUB_HOSTS
    }

    fun isTrustedGitHubApiAssetUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path.orEmpty()
        return scheme == "https" &&
            host == "api.github.com" &&
            path.startsWith("/repos/") &&
            path.contains("/releases/assets/")
    }

    fun isTrustedGitHubDownloadUrl(rawUrl: String): Boolean {
        return isTrustedGitHubHttpsUrl(rawUrl) || isTrustedGitHubApiAssetUrl(rawUrl)
    }

    fun releaseIdentityKey(release: GitHubReleaseInfo): String {
        val tag = release.tagName.trim().ifBlank { release.releaseName.trim() }
        val versionPart = release.remoteVersionCode?.toString() ?: release.versionName.trim()
        return "$tag#$versionPart"
    }

    fun openTrustedGitHubUrl(context: Context, rawUrl: String): Boolean {
        if (!isTrustedGitHubHttpsUrl(rawUrl)) {
            Log.w(TAG, "Blocked untrusted update URL: $rawUrl")
            return false
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse { err ->
            Log.w(TAG, "Failed to open update URL", err)
            false
        }
    }

    fun formatBytesMb(bytes: Long): String? {
        if (bytes <= 0L) return null
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    fun formatPublishedDate(isoTimestamp: String): String {
        val clean = isoTimestamp.trim()
        if (clean.isEmpty()) return ""
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed = parser.parse(clean) ?: return clean.substringBefore('T')
            val formatter = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US)
            formatter.format(parsed)
        }.getOrElse {
            clean.substringBefore('T')
        }
    }

    suspend fun checkForUpdates(
        repoInput: String,
        githubToken: String = ""
    ): UpdateCheckState = withContext(Dispatchers.IO) {
        val effectiveInput = repoInput.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
        if (effectiveInput.isBlank()) {
            return@withContext UpdateCheckState.NotConfigured
        }

        val slug = normalizeRepoSlug(effectiveInput)
            ?: return@withContext UpdateCheckState.Error(
                message = "Invalid GitHub repository format. Enter owner/repo or https://github.com/owner/repo.",
                repoSlug = null,
                actionsUrl = null
            )

        val actionsPageUrl = "https://github.com/$slug/actions"
        val cleanToken = githubToken.trim()

        val latestRun = fetchLatestWorkflowRun(slug, cleanToken)
        val releasesResult = fetchRecentReleases(slug, cleanToken)

        val rawReleases = releasesResult.getOrElse { err ->
            if (latestRun != null && latestRun.isInProgress) {
                return@withContext UpdateCheckState.BuildInProgress(
                    repoSlug = slug,
                    latestRun = latestRun,
                    previousRelease = null,
                    recentReleases = emptyList()
                )
            }
            return@withContext UpdateCheckState.Error(
                message = err.message ?: "Unable to reach GitHub Releases for $slug.",
                repoSlug = slug,
                actionsUrl = actionsPageUrl
            )
        }

        // Ensure both GitHub's official Latest release endpoint and rolling `latest-dev` are always
        // included and deduplicated cleanly, even if pushed beyond recent page limits.
        val officialLatest = fetchLatestRelease(slug, cleanToken)
        val rollingDevRelease = fetchReleaseByTag(slug, cleanToken, ROLLING_DEV_TAG)
        val mergedByTag = linkedMapOf<String, GitHubReleaseInfo>()
        fun mergeRelease(candidate: GitHubReleaseInfo?) {
            if (candidate == null) return
            val key = candidate.tagName.ifBlank { candidate.releaseName }.lowercase(Locale.US)
            val existing = mergedByTag[key]
            if (existing == null ||
                (existing.apkDownloadUrl == null && candidate.apkDownloadUrl != null) ||
                ((candidate.remoteVersionCode ?: Int.MIN_VALUE) > (existing.remoteVersionCode ?: Int.MIN_VALUE))
            ) {
                mergedByTag[key] = candidate
            }
        }
        mergeRelease(officialLatest)
        rawReleases.forEach(::mergeRelease)
        mergeRelease(rollingDevRelease)

        val recentReleases = mergedByTag.values.sortedWith(
            compareByDescending<GitHubReleaseInfo> { it.remoteVersionCode ?: Int.MIN_VALUE }
                .thenByDescending { !it.isPrerelease }
                .thenByDescending { it.publishedAt }
        )

        val release = selectBestRelease(recentReleases)

        if (latestRun != null && latestRun.isInProgress) {
            return@withContext UpdateCheckState.BuildInProgress(
                repoSlug = slug,
                latestRun = latestRun,
                previousRelease = release,
                recentReleases = recentReleases
            )
        }

        if (release == null) {
            return@withContext UpdateCheckState.UpToDate(
                repoSlug = slug,
                release = null,
                latestRun = latestRun,
                recentReleases = emptyList()
            )
        }

        val hasNewerVersion = isRemoteVersionNewer(
            localVersionCode = BuildConfig.VERSION_CODE,
            localVersionName = BuildConfig.VERSION_NAME,
            remoteVersionCode = release.remoteVersionCode,
            remoteVersionName = release.versionName
        )

        if (hasNewerVersion) {
            UpdateCheckState.UpdateAvailable(
                repoSlug = slug,
                release = release,
                latestRun = latestRun,
                recentReleases = recentReleases
            )
        } else {
            UpdateCheckState.UpToDate(
                repoSlug = slug,
                release = release,
                latestRun = latestRun,
                recentReleases = recentReleases
            )
        }
    }

    private fun buildApiRequest(url: String, token: String): Request {
        return Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("User-Agent", "RemoteMCP-Android/${BuildConfig.VERSION_NAME}")
            .apply {
                if (token.isNotEmpty()) {
                    header("Authorization", "Bearer $token")
                }
            }
            .get()
            .build()
    }

    private fun fetchRecentReleases(slug: String, token: String): Result<List<GitHubReleaseInfo>> {
        return runCatching {
            val listUrl = "https://api.github.com/repos/$slug/releases?per_page=15"
            httpClient.newCall(buildApiRequest(listUrl, token)).execute().use { resp ->
                when (resp.code) {
                    200 -> {
                        val arr = JSONArray(resp.body?.string().orEmpty())
                        buildList {
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                if (obj.optBoolean("draft", false)) continue
                                add(parseReleaseJson(obj))
                            }
                        }
                    }
                    404 -> throw IllegalStateException(
                        "Repository '$slug' was not found (or is private). Push from AI Studio first, or add a GitHub token for private repos."
                    )
                    401 -> throw IllegalStateException("GitHub authentication failed. Check your optional GitHub token.")
                    403 -> throw IllegalStateException("GitHub API rate limit or permission denied. Wait a minute or add a GitHub token.")
                    else -> throw IllegalStateException("GitHub returned HTTP ${resp.code} while checking releases.")
                }
            }
        }
    }

    private fun fetchLatestRelease(slug: String, token: String): GitHubReleaseInfo? {
        return runCatching {
            val url = "https://api.github.com/repos/$slug/releases/latest"
            httpClient.newCall(buildApiRequest(url, token)).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                if (obj.optBoolean("draft", false)) return@use null
                parseReleaseJson(obj)
            }
        }.getOrNull()
    }

    private fun fetchReleaseByTag(slug: String, token: String, tag: String): GitHubReleaseInfo? {
        return runCatching {
            val url = "https://api.github.com/repos/$slug/releases/tags/$tag"
            httpClient.newCall(buildApiRequest(url, token)).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                if (obj.optBoolean("draft", false)) return@use null
                parseReleaseJson(obj)
            }
        }.getOrNull()
    }

    internal fun selectBestRelease(releases: List<GitHubReleaseInfo>): GitHubReleaseInfo? {
        if (releases.isEmpty()) return null
        return releases.maxWithOrNull(
            compareBy<GitHubReleaseInfo>(
                { it.apkDownloadUrl != null },
                { it.remoteVersionCode ?: Int.MIN_VALUE },
                { !it.isPrerelease }
            )
        )
    }

    private fun fetchLatestWorkflowRun(slug: String, token: String): GitHubWorkflowRun? {
        return runCatching {
            val runsUrl = "https://api.github.com/repos/$slug/actions/runs?per_page=1"
            httpClient.newCall(buildApiRequest(runsUrl, token)).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string().orEmpty())
                val runs = root.optJSONArray("workflow_runs") ?: return@use null
                if (runs.length() == 0) return@use null
                val runObj = runs.getJSONObject(0)
                val headCommit = runObj.optJSONObject("head_commit")
                val commitMsg = headCommit?.optString("message", "")
                    ?.lineSequence()
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                GitHubWorkflowRun(
                    id = runObj.optLong("id", 0L),
                    name = runObj.optString("name", "Build & Release Android APK"),
                    status = runObj.optString("status", "unknown"),
                    conclusion = runObj.optString("conclusion", "").takeIf { it.isNotBlank() && it != "null" },
                    htmlUrl = runObj.optString("html_url", "https://github.com/$slug/actions"),
                    updatedAt = runObj.optString("updated_at", ""),
                    commitMessage = commitMsg
                )
            }
        }.getOrNull()
    }

    internal fun parseReleaseJson(obj: JSONObject): GitHubReleaseInfo {
        val tag = obj.optString("tag_name", "").trim()
        val releaseName = obj.optString("name", tag).ifBlank { tag }
        val notes = obj.optString("body", "").trim()
        val htmlUrl = obj.optString("html_url", "").trim()
        val publishedAt = obj.optString("published_at", "").trim()
        val isPrerelease = obj.optBoolean("prerelease", false)
        val parsedVersionName = VERSION_NAME_REGEX.find(notes)?.let { match ->
            (match.groupValues[1].ifBlank { match.groupValues[2] }).trim().removePrefix("v").removePrefix("V")
        }?.takeIf { it.isNotBlank() }
        val versionName = parsedVersionName
            ?: tag.removePrefix("v").removePrefix("V").ifBlank { releaseName }

        val parsedCode = VERSION_CODE_REGEX.find(notes)?.let { match ->
            (match.groupValues[1].ifBlank { match.groupValues[2] }).toIntOrNull()
        }
        val parsedSha256 = (APK_SHA256_REGEX.find(notes) ?: SHA256_REGEX.find(notes))?.let { match ->
            (match.groupValues[1].ifBlank { match.groupValues[2] }).lowercase(Locale.US)
        }
        val parsedSigningCert = SIGNING_CERT_SHA256_REGEX.find(notes)?.let { match ->
            (match.groupValues[1].ifBlank { match.groupValues[2] }).trim().uppercase(Locale.US)
        }?.takeIf { it.replace(":", "").length == 64 }

        var apkName: String? = null
        var apkUrl: String? = null
        var apkApiUrl: String? = null
        var apkSize = 0L
        var apkDownloads = 0
        var zipName: String? = null
        var zipUrl: String? = null

        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                val downloadUrl = asset.optString("browser_download_url", "")
                val apiUrl = asset.optString("url", "").takeIf { isTrustedGitHubApiAssetUrl(it) }
                if (!isTrustedGitHubHttpsUrl(downloadUrl)) continue
                val isInstallableApk = name.endsWith(".apk", ignoreCase = true) &&
                    !name.contains("unsigned", ignoreCase = true) &&
                    !name.contains("androidTest", ignoreCase = true)
                if (apkUrl == null && isInstallableApk) {
                    apkName = name
                    apkUrl = downloadUrl
                    apkApiUrl = apiUrl
                    apkSize = asset.optLong("size", 0L)
                    apkDownloads = asset.optInt("download_count", 0)
                } else if (zipUrl == null && name.endsWith(".zip", ignoreCase = true)) {
                    zipName = name
                    zipUrl = downloadUrl
                }
            }
        }

        return GitHubReleaseInfo(
            tagName = tag,
            releaseName = releaseName,
            versionName = versionName,
            remoteVersionCode = parsedCode,
            publishedAt = publishedAt,
            releaseNotes = notes,
            htmlUrl = htmlUrl,
            apkAssetName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            apkSha256 = parsedSha256,
            signingCertSha256 = parsedSigningCert,
            zipAssetName = zipName,
            zipDownloadUrl = zipUrl,
            apkDownloadCount = apkDownloads,
            isPrerelease = isPrerelease,
            apkApiAssetUrl = apkApiUrl
        )
    }

    /**
     * Strictly honors Android's monotonic versionCode requirement when remoteVersionCode is known.
     * Never falls back to versionName when remoteVersionCode <= localVersionCode, preventing the app
     * from prompting users to download an APK that Android Package Installer will reject with
     * INSTALL_FAILED_VERSION_DOWNGRADE.
     */
    internal fun isRemoteVersionNewer(
        localVersionCode: Int,
        localVersionName: String,
        remoteVersionCode: Int?,
        remoteVersionName: String
    ): Boolean {
        if (remoteVersionCode != null) {
            return remoteVersionCode > localVersionCode
        }
        val localParts = parseSemverParts(localVersionName)
        val remoteParts = parseSemverParts(remoteVersionName)
        val maxLen = maxOf(localParts.size, remoteParts.size)
        for (i in 0 until maxLen) {
            val l = localParts.getOrElse(i) { 0 }
            val r = remoteParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun parseSemverParts(version: String): List<Int> {
        return version
            .removePrefix("v")
            .removePrefix("V")
            .split('.', '-', '_')
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
    }
}
