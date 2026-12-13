package com.example.mcp

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContract
import java.io.File

/**
 * Play-Policy-compliant helper that bridges Android's Downloads section to Claude & MCP clients
 * with ZERO broad storage permissions:
 *
 * 1. Auto-creates `Download/RemoteMCP/` via zero-permission `MediaStore.Downloads` (Android 10+)
 *    so the subfolder is immediately ready to mount without triggering Android 11+'s root Downloads
 *    security block.
 * 2. Provides `EXTRA_INITIAL_URI` URIs so Android's SAF pickers open directly inside
 *    `Download/RemoteMCP` (for 1-tap "USE THIS FOLDER" mounting) or directly inside `Download`
 *    (for zero-warning multi-file / APK picking).
 * 3. Stores files shared via Android's Share Sheet ("Share -> Remote MCP") inside a durable
 *    on-device `downloads_bridge/` directory automatically searchable by Claude.
 */
object DownloadsBridgeHelper {

    const val SAFE_DOWNLOADS_SUBFOLDER = "RemoteMCP"
    private const val BRIDGE_DIR_NAME = "downloads_bridge"
    private const val README_FILE_NAME = "README_CLAUDE_MCP.txt"
    private const val MAX_IMPORT_BYTES = 80L * 1024L * 1024L // 80 MB safety cap for shared APKs/files

    val downloadsRootDocumentUri: Uri = Uri.parse(
        "content://com.android.externalstorage.documents/document/primary%3ADownload"
    )

    val safeDownloadsSubfolderDocumentUri: Uri = Uri.parse(
        "content://com.android.externalstorage.documents/document/primary%3ADownload%2F$SAFE_DOWNLOADS_SUBFOLDER"
    )

    /**
     * Ensures `Download/RemoteMCP/` exists on Android 10+ using zero-permission `MediaStore.Downloads`.
     * Because it is a subfolder inside Downloads (not the restricted root Downloads directory),
     * Android's SAF directory picker lets the user tap "USE THIS FOLDER -> ALLOW" with zero
     * security/privacy warning.
     */
    fun ensureSafeDownloadsSubfolder(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val expectedRelPath = "${Environment.DIRECTORY_DOWNLOADS}/$SAFE_DOWNLOADS_SUBFOLDER/"
            val existing = context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                arrayOf(README_FILE_NAME, "%$SAFE_DOWNLOADS_SUBFOLDER%"),
                null
            )?.use { it.moveToFirst() } ?: false

            if (!existing) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, README_FILE_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, expectedRelPath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val inserted = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (inserted != null) {
                    context.contentResolver.openOutputStream(inserted)?.use { out ->
                        out.write(
                            (
                                "Remote MCP — Claude Downloads Bridge\n" +
                                    "====================================\n" +
                                    "Any APKs, documents, logs, or files placed inside Download/$SAFE_DOWNLOADS_SUBFOLDER " +
                                    "are automatically searchable and readable by Claude and connected MCP clients.\n"
                                ).toByteArray(Charsets.UTF_8)
                        )
                    }
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    context.contentResolver.update(inserted, done, null, null)
                }
            }
            true
        }.getOrDefault(false)
    }

    /** Directory holding files imported via Android Share Sheet ("Share -> Remote MCP"). */
    fun getSharedBridgeDir(context: Context): File {
        return File(context.filesDir, BRIDGE_DIR_NAME).apply { if (!exists()) mkdirs() }
    }

    /**
     * Copies a file shared to Remote MCP via `ACTION_SEND` / `ACTION_SEND_MULTIPLE` into
     * `filesDir/downloads_bridge/` so Claude retains persistent access even after temporary
     * share URI grants expire.
     */
    fun importSharedUriToBridge(context: Context, uri: Uri): File? {
        return runCatching {
            var displayName = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
            var reportedSize = -1L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx).orEmpty()
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        reportedSize = cursor.getLong(sizeIdx)
                    }
                }
            }
            if (reportedSize > MAX_IMPORT_BYTES) return null

            val safeName = displayName
                .replace(Regex("[^A-Za-z0-9._\\- ]"), "_")
                .trim()
                .ifBlank { "shared_${System.currentTimeMillis()}.bin" }
                .take(120)

            val outFile = File(getSharedBridgeDir(context), safeName)
            var totalCopied = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalCopied += read
                        if (totalCopied > MAX_IMPORT_BYTES) {
                            output.flush()
                            outFile.delete()
                            return null
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return null
            outFile
        }.getOrNull()
    }
}

/**
 * Custom SAF multi-document picker that pre-navigates directly into the phone's `Downloads`
 * folder via `DocumentsContract.EXTRA_INITIAL_URI` (API 26+) so users can immediately select
 * any `.apk` or downloaded file with zero security warning.
 */
class OpenDownloadsFilesContract : ActivityResultContract<Array<String>, List<Uri>>() {
    override fun createIntent(context: Context, input: Array<String>): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            if (input.isNotEmpty()) {
                putExtra(Intent.EXTRA_MIME_TYPES, input)
            }
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, DownloadsBridgeHelper.downloadsRootDocumentUri)
            }
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != android.app.Activity.RESULT_OK || intent == null) return emptyList()
        val result = LinkedHashSet<Uri>()
        intent.data?.let { result.add(it) }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { result.add(it) }
            }
        }
        return result.toList()
    }
}

/**
 * Custom SAF directory tree picker that pre-navigates directly into `Download/RemoteMCP`
 * via `DocumentsContract.EXTRA_INITIAL_URI` (API 26+). Because `Download/RemoteMCP` is a
 * subfolder (auto-created via zero-permission MediaStore.Downloads), Android enables
 * "USE THIS FOLDER -> ALLOW" immediately with ZERO security/privacy warning.
 */
class OpenSafeDownloadsFolderContract : ActivityResultContract<Uri?, Uri?>() {
    override fun createIntent(context: Context, input: Uri?): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(
                    DocumentsContract.EXTRA_INITIAL_URI,
                    input ?: DownloadsBridgeHelper.safeDownloadsSubfolderDocumentUri
                )
            }
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
        if (resultCode != android.app.Activity.RESULT_OK) return null
        return intent?.data
    }
}
