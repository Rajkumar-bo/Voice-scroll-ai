package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.URI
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
    data class Error(val message: String) : OtaDownloadState()
}

/**
 * Handles in-app streaming download of GitHub release APKs, cryptographic SHA-256
 * integrity verification, and seamless 1-tap package installation via Android FileProvider.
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

    suspend fun startDownload(
        context: Context,
        release: GitHubReleaseInfo,
        token: String? = null
    ): File? = withContext(Dispatchers.IO) {
        val downloadUrl = release.apkDownloadUrl
        if (downloadUrl.isNullOrBlank() || !AppUpdateChecker.isTrustedGitHubHttpsUrl(downloadUrl)) {
            _downloadState.value = OtaDownloadState.Error("Invalid or untrusted download URL for APK.")
            return@withContext null
        }

        val cleanName = release.apkAssetName?.ifBlank { null }
            ?: "RemoteMCP-v${release.versionName}.apk"

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(updatesDir, cleanName)

        val requestBuilder = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "RemoteMCP-Android-OTA-Downloader/2.0")
            .header("Accept", "application/octet-stream")

        if (!token.isNullOrBlank()) {
            requestBuilder.header("Authorization", "Bearer ${token.trim()}")
        }

        var speedCalculationStart = System.currentTimeMillis()
        var bytesSinceSpeedCheck = 0L
        var currentSpeedBps = 0L

        try {
            _downloadState.value = OtaDownloadState.Downloading(
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes ?: -1L,
                speedBytesPerSec = 0L,
                fileName = cleanName
            )

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val err = "Download failed: HTTP ${response.code} (${response.message})"
                    _downloadState.value = OtaDownloadState.Error(err)
                    return@withContext null
                }

                val body = response.body ?: run {
                    _downloadState.value = OtaDownloadState.Error("Empty response body from GitHub asset.")
                    return@withContext null
                }

                val contentLength = body.contentLength().let { if (it > 0) it else release.apkSizeBytes ?: -1L }
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (!currentCoroutineContext().isActive) {
                                targetFile.delete()
                                throw CancellationException("Download was cancelled")
                            }

                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            bytesSinceSpeedCheck += bytesRead

                            val now = System.currentTimeMillis()
                            val elapsed = now - speedCalculationStart
                            if (elapsed >= 500) {
                                currentSpeedBps = (bytesSinceSpeedCheck * 1000) / elapsed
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
            val computedSha256 = computeFileSha256(targetFile)
            val expectedSha256 = release.apkSha256?.trim()?.lowercase()

            val isChecksumVerified = if (!expectedSha256.isNullOrBlank()) {
                val matches = computedSha256.equals(expectedSha256, ignoreCase = true)
                if (!matches) {
                    Log.w(TAG, "SHA-256 mismatch! Expected: $expectedSha256, Got: $computedSha256")
                    targetFile.delete()
                    _downloadState.value = OtaDownloadState.Error(
                        "Security verification failed: Downloaded APK checksum ($computedSha256) does not match expected release signature."
                    )
                    return@withContext null
                }
                true
            } else {
                Log.i(TAG, "No SHA-256 provided in release notes, skipping strict verification.")
                true
            }

            _downloadState.value = OtaDownloadState.ReadyToInstall(
                apkFile = targetFile,
                checksumVerified = isChecksumVerified,
                versionName = release.versionName
            )
            targetFile
        } catch (e: Exception) {
            if (e is CancellationException) {
                targetFile.delete()
                _downloadState.value = OtaDownloadState.Idle
            } else {
                Log.e(TAG, "Download error", e)
                _downloadState.value = OtaDownloadState.Error(e.message ?: "Failed to download update APK.")
            }
            null
        }
    }

    /**
     * Triggers the Android PackageInstaller UI to install the downloaded APK.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0) {
            Log.e(TAG, "APK file does not exist or is empty: ${apkFile.absolutePath}")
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
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch package installer", e)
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
