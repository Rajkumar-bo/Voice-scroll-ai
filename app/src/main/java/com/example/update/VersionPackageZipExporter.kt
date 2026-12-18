package com.example.update

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Utility to export the current application's APK, build metadata, and SHA-256 manifest
 * into a version release ZIP archive, fulfilling the version bundle requirement.
 */
object VersionPackageZipExporter {

    private const val ZIP_FOLDER_NAME = "version_bundles"
    private const val FILE_PROVIDER_AUTHORITY = "com.example.fileprovider"

    data class ExportedVersionBundle(
        val zipFile: File,
        val sizeBytes: Long,
        val versionName: String,
        val versionCode: Int,
        val sha256Checksum: String,
        val createdTimestampMs: Long
    )

    /**
     * Bundles the active app APK (`sourceDir`) together with a generated `version_manifest.json`
     * and `checksums.sha256` into a distributable ZIP archive in cacheDir/version_bundles/.
     */
    suspend fun createCurrentVersionZip(context: Context): Result<ExportedVersionBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceApkPath = context.applicationInfo.sourceDir
            val sourceApk = File(sourceApkPath)
            if (!sourceApk.exists() || !sourceApk.canRead()) {
                error("Base APK could not be accessed at $sourceApkPath")
            }

            val bundleDir = File(context.cacheDir, ZIP_FOLDER_NAME).apply { mkdirs() }
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val zipFileName = "remote-mcp-v${BuildConfig.VERSION_NAME}_b${BuildConfig.VERSION_CODE}_$timeStamp.zip"
            val targetZip = File(bundleDir, zipFileName)

            // Calculate SHA-256 of the source APK
            val apkSha256 = computeSha256(sourceApk)

            val manifestJson = JSONObject().apply {
                put("appName", "Remote MCP Server & Visualizer")
                put("packageName", context.packageName)
                put("versionName", BuildConfig.VERSION_NAME)
                put("versionCode", BuildConfig.VERSION_CODE)
                put("buildType", BuildConfig.BUILD_TYPE)
                put("exportTimestamp", System.currentTimeMillis())
                put("exportIsoDate", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()))
                put("apkFileName", "base.apk")
                put("apkSizeBytes", sourceApk.length())
                put("apkSha256", apkSha256)
                put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                put("androidSdk", Build.VERSION.SDK_INT)
                put("features", listOf("3D_Spatial_Mirror", "Floating_Holographic_HUD", "3D_Flowchart_Playbooks", "Continuous_OTA_Checker"))
            }.toString(2)

            val checksumsText = "$apkSha256  remote-mcp-v${BuildConfig.VERSION_NAME}.apk\n"

            // Write ZIP archive
            ZipOutputStream(FileOutputStream(targetZip)).use { zos ->
                // Entry 1: The application APK
                val apkEntryName = "remote-mcp-v${BuildConfig.VERSION_NAME}-release.apk"
                zos.putNextEntry(ZipEntry(apkEntryName))
                FileInputStream(sourceApk).use { fis ->
                    fis.copyTo(zos)
                }
                zos.closeEntry()

                // Entry 2: Version manifest JSON
                zos.putNextEntry(ZipEntry("version_manifest.json"))
                zos.write(manifestJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // Entry 3: Checksums file
                zos.putNextEntry(ZipEntry("checksums.sha256"))
                zos.write(checksumsText.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                // Entry 4: Quick-start readme
                val readme = """
                    # Remote MCP Server Version Bundle
                    - Version: ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})
                    - Exported: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}
                    - SHA-256: $apkSha256
                    
                    Install on Android:
                    Extract the APK and install using standard Android package installer, or
                    share directly via FileProvider.
                """.trimIndent()
                zos.putNextEntry(ZipEntry("README.txt"))
                zos.write(readme.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val zipSha256 = computeSha256(targetZip)

            ExportedVersionBundle(
                zipFile = targetZip,
                sizeBytes = targetZip.length(),
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                sha256Checksum = zipSha256,
                createdTimestampMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * Dispatches an Android Share Chooser Intent with the generated ZIP file via FileProvider.
     */
    fun shareVersionZip(context: Context, zipFile: File) {
        val uri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, zipFile)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Remote MCP v${BuildConfig.VERSION_NAME} Version Archive")
            putExtra(Intent.EXTRA_TEXT, "Exported Version Archive (.zip) for Remote MCP v${BuildConfig.VERSION_NAME} with APK, manifest, and SHA-256 verification.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share Version Release ZIP")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file)).use { bis ->
            val buffer = ByteArray(8192)
            var read: Int
            while (bis.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
