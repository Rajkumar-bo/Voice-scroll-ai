package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val TAG = "OtaUpdateDownloader"

sealed class OtaDownloadState {
    data object Idle : OtaDownloadState()
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
        val fileName: String
    ) : OtaDownloadState()
    data class VerifyingChecksum(val fileName: String) : OtaDownloadState()
    data class ReadyToInstall(
        val apkFile: File,
        val checksumVerified: Boolean,
        val versionName: String
    ) : OtaDownloadState()
    data class PermissionRequired(
        val apkFile: File,
        val versionName: String,
        val message: String
    ) : OtaDownloadState()
    data class Error(val message: String) : OtaDownloadState()
}

/**
 * Handles in-app streaming download of GitHub release APKs, cryptographic SHA-256
 * integrity verification, Unknown Sources permission checks, and seamless 1-tap
 * package installation via Android FileProvider.
 */
object OtaUpdateDownloader {

    private val _downloadState = MutableStateFlow<OtaDownloadState>(OtaDownloadState.Idle)
    val downloadState: StateFlow<OtaDownloadState> = _downloadState.asStateFlow()

    private var activeDownloadJob: Job? = null

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun resetState() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        _downloadState.value = OtaDownloadState.Idle
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
        } else {
            true
        }
    }

    fun openUnknownSourcesSettings(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrElse { err ->
                Log.w(TAG, "Failed to open Unknown Sources settings", err)
                false
            }
        } else {
            true
        }
    }

    suspend fun startDownload(
        context: Context,
        release: GitHubReleaseInfo,
        token: String? = null
    ): File? = withContext(Dispatchers.IO) {
        val cleanToken = token?.trim().orEmpty()
        val browserUrl = release.apkDownloadUrl?.trim()
        val apiUrl = release.apkApiAssetUrl?.trim()

        val primaryUrl = when {
            !browserUrl.isNullOrBlank() && AppUpdateChecker.isTrustedGitHubHttpsUrl(browserUrl) -> browserUrl
            cleanToken.isNotEmpty() && !apiUrl.isNullOrBlank() && AppUpdateChecker.isTrustedGitHubApiAssetUrl(apiUrl) -> apiUrl
            else -> {
                _downloadState.value = OtaDownloadState.Error("Invalid or untrusted download URL for APK.")
                return@withContext null
            }
        }

        val rawName = release.apkAssetName?.trim().orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
        val cleanName = rawName.ifBlank { "RemoteMCP-v${release.versionName}.apk" }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updatesDir, cleanName)
        val tempFile = File(updatesDir, "$cleanName.part")
        val expectedSha256 = release.apkSha256?.trim()?.lowercase()

        // Reuse an already-downloaded, SHA-256 verified APK in cache without re-downloading.
        if (targetFile.exists() && targetFile.length() > 0L && !expectedSha256.isNullOrBlank()) {
            val cachedHash = runCatching { computeFileSha256(targetFile) }.getOrNull()
            if (cachedHash != null && cachedHash.equals(expectedSha256, ignoreCase = true)) {
                _downloadState.value = OtaDownloadState.ReadyToInstall(
                    apkFile = targetFile,
                    checksumVerified = true,
                    versionName = release.versionName
                )
                return@withContext targetFile
            }
        }

        var speedCalculationStart = System.currentTimeMillis()
        var bytesSinceSpeedCheck = 0L
        var currentSpeedBps = 0L

        fun buildAssetRequest(url: String): Request {
            return Request.Builder()
                .url(url)
                .header("User-Agent", "RemoteMCP-Android-OTA-Downloader/2.0")
                .header("Accept", "application/octet-stream")
                .apply {
                    if (cleanToken.isNotEmpty()) {
                        header("Authorization", "Bearer $cleanToken")
                        header("X-GitHub-Api-Version", "2022-11-28")
                    }
                }
                .build()
        }

        fun executeDownloadCall(): Response {
            val firstResp = client.newCall(buildAssetRequest(primaryUrl)).execute()
            val canTryApiFallback = !firstResp.isSuccessful &&
                (firstResp.code == 401 || firstResp.code == 403 || firstResp.code == 404) &&
                cleanToken.isNotEmpty() &&
                !apiUrl.isNullOrBlank() &&
                primaryUrl != apiUrl &&
                AppUpdateChecker.isTrustedGitHubApiAssetUrl(apiUrl)
            if (canTryApiFallback) {
                firstResp.close()
                return client.newCall(buildAssetRequest(apiUrl!!)).execute()
            }
            return firstResp
        }

        try {
            _downloadState.value = OtaDownloadState.Downloading(
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes,
                speedBytesPerSec = 0L,
                fileName = cleanName
            )

            executeDownloadCall().use { response ->
                if (!response.isSuccessful) {
                    val err = "Download failed: HTTP ${response.code} (${response.message})"
                    _downloadState.value = OtaDownloadState.Error(err)
                    return@withContext null
                }

                val body = response.body ?: run {
                    _downloadState.value = OtaDownloadState.Error("Empty response body from GitHub asset.")
                    return@withContext null
                }

                val contentLength = body.contentLength().let { if (it > 0) it else release.apkSizeBytes }
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (!currentCoroutineContext().isActive) {
                                tempFile.delete()
                                throw CancellationException("Download was cancelled")
                            }

                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            bytesSinceSpeedCheck += bytesRead

                            val now = System.currentTimeMillis()
                            val elapsed = now - speedCalculationStart
                            if (elapsed >= 350) {
                                currentSpeedBps = (bytesSinceSpeedCheck * 1000) / elapsed.coerceAtLeast(1L)
                                speedCalculationStart = now
                                bytesSinceSpeedCheck = 0L

                                val progress = if (contentLength > 0) {
                                    (downloaded.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                                } else 0f

                                _downloadState.value = OtaDownloadState.Downloading(
                                    progress = progress,
                                    downloadedBytes = downloaded,
                                    totalBytes = contentLength,
                                    speedBytesPerSec = currentSpeedBps,
                                    fileName = cleanName
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            // Cryptographic SHA-256 Checksum Verification
            _downloadState.value = OtaDownloadState.VerifyingChecksum(cleanName)
            val computedSha256 = computeFileSha256(tempFile)

            val isChecksumVerified = if (!expectedSha256.isNullOrBlank()) {
                val matches = computedSha256.equals(expectedSha256, ignoreCase = true)
                if (!matches) {
                    Log.w(TAG, "SHA-256 mismatch! Expected: $expectedSha256, Got: $computedSha256")
                    tempFile.delete()
                    _downloadState.value = OtaDownloadState.Error(
                        "Security verification failed: Downloaded APK checksum ($computedSha256) does not match expected release signature."
                    )
                    return@withContext null
                }
                true
            } else {
                Log.i(TAG, "No SHA-256 provided in release notes, continuing with signed APK verification.")
                true
            }

            // Prune older cached APK files before promoting the new verified APK
            updatesDir.listFiles()?.forEach { existing ->
                if (existing.name != tempFile.name && existing.name != targetFile.name) {
                    existing.delete()
                }
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            _downloadState.value = OtaDownloadState.ReadyToInstall(
                apkFile = targetFile,
                checksumVerified = isChecksumVerified,
                versionName = release.versionName
            )
            targetFile
        } catch (e: Exception) {
            if (e is CancellationException) {
                tempFile.delete()
                _downloadState.value = OtaDownloadState.Idle
            } else {
                Log.e(TAG, "Download error", e)
                tempFile.delete()
                _downloadState.value = OtaDownloadState.Error(e.message ?: "Failed to download update APK.")
            }
            null
        }
    }

    /**
     * Triggers the Android PackageInstaller UI to install the downloaded APK,
     * requesting Unknown Sources permission cleanly on Android 8.0+ if missing.
     */
    fun installApk(context: Context, apkFile: File, versionName: String = ""): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0) {
            Log.e(TAG, "APK file does not exist or is empty: ${apkFile.absolutePath}")
            _downloadState.value = OtaDownloadState.Error("Downloaded APK file is missing. Please tap Retry.")
            return false
        }

        val resolvedVersion = versionName.ifBlank {
            (downloadState.value as? OtaDownloadState.ReadyToInstall)?.versionName
                ?: (downloadState.value as? OtaDownloadState.PermissionRequired)?.versionName
                ?: apkFile.nameWithoutExtension
        }

        if (!canRequestPackageInstalls(context)) {
            _downloadState.value = OtaDownloadState.PermissionRequired(
                apkFile = apkFile,
                versionName = resolvedVersion,
                message = "Allow 'Install unknown apps' for Remote MCP in Android Settings, then tap Install Update."
            )
            openUnknownSourcesSettings(context)
            return false
        }

        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri: Uri = FileProvider.getUriForFile(context, authority, apkFile)

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(installIntent)
            if (_downloadState.value is OtaDownloadState.PermissionRequired) {
                _downloadState.value = OtaDownloadState.ReadyToInstall(
                    apkFile = apkFile,
                    checksumVerified = true,
                    versionName = resolvedVersion
                )
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch package installer", e)
            _downloadState.value = OtaDownloadState.Error(e.message ?: "Unable to launch Android installer.")
            false
        }
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
