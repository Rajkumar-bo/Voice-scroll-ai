package com.example.update

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val TAG = "LiveAppHotSyncEngine"
private const val PREFS_NAME = "live_hot_sync_prefs"
private const val KEY_AUTO_SYNC_ENABLED = "auto_sync_enabled"
private const val KEY_LAST_SYNC_MS = "last_sync_ms"
private const val KEY_MANIFEST_REVISION = "manifest_revision"
private const val KEY_MANIFEST_HASH = "manifest_hash"
private const val KEY_REMOTE_LATEST_TAG = "remote_latest_tag"
private const val KEY_REMOTE_CHANGELOG = "remote_changelog"
private const val KEY_BINARY_UPDATE_DETECTED = "binary_update_detected"
private const val KEY_APPLIED_RELAY_HINT = "applied_relay_hint"
private const val KEY_APPLIED_PRESET_COUNT = "applied_preset_count"

/**
 * Play-Policy & Android-OS compliant data-only update manifest.
 * Strictly contains declarative JSON metadata (no DEX/JAR/SO executable code).
 */
data class HotSyncAppliedConfig(
    val manifestRevision: String = "local-${BuildConfig.VERSION_NAME}",
    val contentHashShort: String = "base",
    val remoteLatestTag: String = "v${BuildConfig.VERSION_NAME}",
    val changelogSummary: String = "",
    val preferredRelayHost: String? = null,
    val recommendedWsWarnMs: Long? = null,
    val syncedPlaybookPresetTitles: List<String> = emptyList(),
    val binaryUpdateRequired: Boolean = false
)

sealed class HotSyncStatus {
    data object Idle : HotSyncStatus()
    data object Syncing : HotSyncStatus()
    data class Synced(
        val config: HotSyncAppliedConfig,
        val syncedAtMs: Long,
        val changedSinceLastSync: Boolean,
        val sourceLabel: String
    ) : HotSyncStatus()

    data class NotConfigured(val message: String) : HotSyncStatus()
    data class Error(val message: String, val lastKnownConfig: HotSyncAppliedConfig?) : HotSyncStatus()
}

data class LiveHotSyncSnapshot(
    val autoSyncEnabled: Boolean = true,
    val status: HotSyncStatus = HotSyncStatus.Idle,
    val appliedConfig: HotSyncAppliedConfig = HotSyncAppliedConfig(),
    val lastSyncAtMs: Long = 0L,
    val syncCount: Int = 0
)

/**
 * Automatic **zero-install, zero-download-prompt** live configuration & content updater.
 *
 * Android OS security forbids silently replacing executable APK/DEX/SO binaries without
 * the system Package Installer. To keep the app continuously updated automatically without
 * downloading or installing a new APK, this engine polls lightweight declarative JSON
 * metadata from GitHub Releases (and optional `hot-sync-manifest.json` in the repo root)
 * and applies updates to:
 *  - Latest version badges & changelog notes
 *  - Recommended MCP relay profiles & latency threshold presets
 *  - Playbook preset titles/descriptions (JSON data only)
 *  - Detection flag indicating when a separate native binary APK update exists
 */
object LiveAppHotSyncEngine {

    private val _snapshot = MutableStateFlow(LiveHotSyncSnapshot())
    val snapshot: StateFlow<LiveHotSyncSnapshot> = _snapshot.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var initialized = false

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoEnabled = prefs.getBoolean(KEY_AUTO_SYNC_ENABLED, true)
        val lastSyncMs = prefs.getLong(KEY_LAST_SYNC_MS, 0L)
        val revision = prefs.getString(KEY_MANIFEST_REVISION, "local-${BuildConfig.VERSION_NAME}").orEmpty()
        val hash = prefs.getString(KEY_MANIFEST_HASH, "base").orEmpty()
        val tag = prefs.getString(KEY_REMOTE_LATEST_TAG, "v${BuildConfig.VERSION_NAME}").orEmpty()
        val changelog = prefs.getString(KEY_REMOTE_CHANGELOG, "").orEmpty()
        val binaryNeeded = prefs.getBoolean(KEY_BINARY_UPDATE_DETECTED, false)
        val relayHint = prefs.getString(KEY_APPLIED_RELAY_HINT, null)?.takeIf { it.isNotBlank() }
        val presetCount = prefs.getInt(KEY_APPLIED_PRESET_COUNT, 0)

        val restoredConfig = HotSyncAppliedConfig(
            manifestRevision = revision,
            contentHashShort = hash,
            remoteLatestTag = tag,
            changelogSummary = changelog,
            preferredRelayHost = relayHint,
            syncedPlaybookPresetTitles = if (presetCount > 0) List(presetCount) { "Synced Preset #${it + 1}" } else emptyList(),
            binaryUpdateRequired = binaryNeeded
        )

        _snapshot.value = LiveHotSyncSnapshot(
            autoSyncEnabled = autoEnabled,
            status = if (lastSyncMs > 0L) {
                HotSyncStatus.Synced(
                    config = restoredConfig,
                    syncedAtMs = lastSyncMs,
                    changedSinceLastSync = false,
                    sourceLabel = "Cached Manifest"
                )
            } else {
                HotSyncStatus.Idle
            },
            appliedConfig = restoredConfig,
            lastSyncAtMs = lastSyncMs
        )
    }

    fun setAutoSyncEnabled(
        context: Context,
        enabled: Boolean,
        repoProvider: () -> String,
        tokenProvider: () -> String
    ) {
        initialize(context)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SYNC_ENABLED, enabled)
            .apply()

        _snapshot.value = _snapshot.value.copy(autoSyncEnabled = enabled)
        if (enabled) {
            startAutoPolling(context, repoProvider, tokenProvider)
        } else {
            stopAutoPolling()
        }
    }

    fun startAutoPolling(
        context: Context,
        repoProvider: () -> String,
        tokenProvider: () -> String,
        intervalMs: Long = 5 * 60 * 1000L
    ) {
        initialize(context)
        if (!_snapshot.value.autoSyncEnabled) return
        pollingJob?.cancel()
        val appCtx = context.applicationContext
        pollingJob = scope.launch {
            while (isActive) {
                val repo = repoProvider().ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
                val token = tokenProvider()
                if (repo.isNotBlank()) {
                    syncNowInternal(appCtx, repo, token)
                } else {
                    _snapshot.value = _snapshot.value.copy(
                        status = HotSyncStatus.NotConfigured(
                            "Link a GitHub repo to auto-sync live configs, playbooks & release feeds with zero APK download."
                        )
                    )
                }
                delay(intervalMs.coerceAtLeast(30_000L))
            }
        }
    }

    fun stopAutoPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    suspend fun syncNow(
        context: Context,
        repoInput: String,
        githubToken: String = ""
    ): HotSyncStatus = withContext(Dispatchers.IO) {
        initialize(context)
        syncNowInternal(context.applicationContext, repoInput, githubToken)
    }

    private fun syncNowInternal(
        appContext: Context,
        repoInput: String,
        githubToken: String
    ): HotSyncStatus {
        val effectiveInput = repoInput.ifBlank { BuildConfig.DEFAULT_GITHUB_REPO }
        if (effectiveInput.isBlank()) {
            val status = HotSyncStatus.NotConfigured(
                "No GitHub repo configured yet. Add owner/repo in Updates to enable silent live hot-sync."
            )
            _snapshot.value = _snapshot.value.copy(status = status)
            return status
        }

        val slug = AppUpdateChecker.normalizeRepoSlug(effectiveInput)
        if (slug == null) {
            val status = HotSyncStatus.Error(
                message = "Invalid GitHub repo format. Expected owner/repo.",
                lastKnownConfig = _snapshot.value.appliedConfig
            )
            _snapshot.value = _snapshot.value.copy(status = status)
            return status
        }

        _snapshot.value = _snapshot.value.copy(status = HotSyncStatus.Syncing)
        val cleanToken = githubToken.trim()

        return runCatching {
            // 1. Attempt declarative hot-sync-manifest.json first (tiny < 4KB JSON)
            val manifestResult = fetchOptionalManifestJson(slug, cleanToken)
            // 2. Also fetch latest GitHub Release metadata (data-only, no binary download)
            val latestRelease = fetchLatestReleaseSummary(slug, cleanToken)

            if (manifestResult == null && latestRelease == null) {
                throw IllegalStateException("No live manifest or release metadata found on $slug yet.")
            }

            val rawDigestInput = buildString {
                append(manifestResult?.toString().orEmpty())
                append("|")
                append(latestRelease?.tag.orEmpty())
                append("|")
                append(latestRelease?.notes.orEmpty())
            }
            val newHash = shortSha256(rawDigestInput)
            val previousHash = _snapshot.value.appliedConfig.contentHashShort
            val changed = newHash != previousHash

            val presetTitles = manifestResult?.optJSONArray("playbook_presets")?.let { arr ->
                buildList {
                    for (i in 0 until arr.length().coerceAtMost(8)) {
                        val item = arr.optString(i, "").trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }.orEmpty()

            val relayHost = manifestResult?.optString("preferred_relay_host", "")
                ?.trim()
                ?.takeIf { it.startsWith("https://") }

            val wsWarnMs = manifestResult?.optLong("ws_ping_warn_ms", -1L)
                ?.takeIf { it in 100L..3000L }

            val remoteTag = latestRelease?.tag
                ?: manifestResult?.optString("latest_version", "")?.takeIf { it.isNotBlank() }
                ?: "v${BuildConfig.VERSION_NAME}"

            val binaryUpdateRequired = latestRelease?.let {
                AppUpdateChecker.isRemoteVersionNewer(
                    localVersionCode = BuildConfig.VERSION_CODE,
                    localVersionName = BuildConfig.VERSION_NAME,
                    remoteVersionCode = it.versionCode,
                    remoteVersionName = it.versionName
                )
            } ?: false

            val revision = manifestResult?.optString("revision", "")
                ?.takeIf { it.isNotBlank() }
                ?: "gh-$remoteTag"

            val changelog = (manifestResult?.optString("changelog", "").orEmpty())
                .ifBlank { latestRelease?.notes.orEmpty() }
                .take(260)

            val applied = HotSyncAppliedConfig(
                manifestRevision = revision,
                contentHashShort = newHash,
                remoteLatestTag = remoteTag,
                changelogSummary = changelog,
                preferredRelayHost = relayHost,
                recommendedWsWarnMs = wsWarnMs,
                syncedPlaybookPresetTitles = presetTitles,
                binaryUpdateRequired = binaryUpdateRequired
            )

            val nowMs = System.currentTimeMillis()
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_SYNC_MS, nowMs)
                .putString(KEY_MANIFEST_REVISION, applied.manifestRevision)
                .putString(KEY_MANIFEST_HASH, applied.contentHashShort)
                .putString(KEY_REMOTE_LATEST_TAG, applied.remoteLatestTag)
                .putString(KEY_REMOTE_CHANGELOG, applied.changelogSummary)
                .putBoolean(KEY_BINARY_UPDATE_DETECTED, applied.binaryUpdateRequired)
                .putString(KEY_APPLIED_RELAY_HINT, applied.preferredRelayHost.orEmpty())
                .putInt(KEY_APPLIED_PRESET_COUNT, applied.syncedPlaybookPresetTitles.size)
                .apply()

            val sourceLabel = if (manifestResult != null && latestRelease != null) {
                "Manifest + Release Feed"
            } else if (manifestResult != null) {
                "hot-sync-manifest.json"
            } else {
                "GitHub Release Feed"
            }

            val synced = HotSyncStatus.Synced(
                config = applied,
                syncedAtMs = nowMs,
                changedSinceLastSync = changed,
                sourceLabel = sourceLabel
            )
            _snapshot.value = _snapshot.value.copy(
                status = synced,
                appliedConfig = applied,
                lastSyncAtMs = nowMs,
                syncCount = _snapshot.value.syncCount + 1
            )
            synced
        }.getOrElse { err ->
            Log.w(TAG, "Live hot-sync check failed", err)
            val status = HotSyncStatus.Error(
                message = err.message ?: "Unable to reach GitHub for zero-install hot-sync.",
                lastKnownConfig = _snapshot.value.appliedConfig
            )
            _snapshot.value = _snapshot.value.copy(status = status)
            status
        }
    }

    private data class ReleaseSummary(
        val tag: String,
        val versionName: String,
        val versionCode: Int?,
        val notes: String
    )

    private fun fetchOptionalManifestJson(slug: String, token: String): JSONObject? {
        return runCatching {
            val url = "https://raw.githubusercontent.com/$slug/main/hot-sync-manifest.json"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "RemoteMCP-HotSync/${BuildConfig.VERSION_NAME}")
                .apply {
                    if (token.isNotEmpty()) header("Authorization", "Bearer $token")
                }
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bodyStr = resp.body?.string().orEmpty()
                if (bodyStr.length > 64 * 1024) return@use null // safety cap: 64KB max declarative JSON
                JSONObject(bodyStr)
            }
        }.getOrNull()
    }

    private fun fetchLatestReleaseSummary(slug: String, token: String): ReleaseSummary? {
        val stable = fetchSingleReleaseSummary(
            url = "https://api.github.com/repos/$slug/releases/latest",
            token = token
        )
        val rollingDev = fetchSingleReleaseSummary(
            url = "https://api.github.com/repos/$slug/releases/tags/${AppUpdateChecker.ROLLING_DEV_TAG}",
            token = token
        )
        return listOfNotNull(stable, rollingDev).maxWithOrNull(
            compareBy<ReleaseSummary>(
                { it.versionCode ?: Int.MIN_VALUE },
                { !it.tag.equals(AppUpdateChecker.ROLLING_DEV_TAG, ignoreCase = true) }
            )
        )
    }

    private fun fetchSingleReleaseSummary(url: String, token: String): ReleaseSummary? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "RemoteMCP-HotSync/${BuildConfig.VERSION_NAME}")
                .apply {
                    if (token.isNotEmpty()) header("Authorization", "Bearer $token")
                }
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val tag = obj.optString("tag_name", "").trim()
                if (tag.isEmpty()) return@use null
                val notes = obj.optString("body", "").trim()
                val versionCodeRegex = Regex("""Version Code:\*\*\s*(\d+)|Version Code:\s*(\d+)""", RegexOption.IGNORE_CASE)
                val parsedCode = versionCodeRegex.find(notes)?.let { m ->
                    (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
                }
                val versionNameRegex = Regex("""Version Name:\*\*\s*([^\s\r\n]+)|Version Name:\s*([^\s\r\n]+)""", RegexOption.IGNORE_CASE)
                val parsedName = versionNameRegex.find(notes)?.let { m ->
                    (m.groupValues[1].ifBlank { m.groupValues[2] }).trim().removePrefix("v").removePrefix("V")
                }?.takeIf { it.isNotBlank() }
                ReleaseSummary(
                    tag = tag,
                    versionName = parsedName ?: tag.removePrefix("v").removePrefix("V"),
                    versionCode = parsedCode,
                    notes = notes
                )
            }
        }.getOrNull()
    }

    private fun shortSha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(4).joinToString("") { "%02x".format(it) }
    }
}
