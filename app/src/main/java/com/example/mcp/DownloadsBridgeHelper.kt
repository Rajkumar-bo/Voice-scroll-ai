package com.example.mcp

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.result.contract.ActivityResultContract
import com.example.data.DeviceDownloadEntry
import com.example.data.DeviceDownloadSource
import com.example.data.MountedPhoneFile
import com.example.data.MountedPhoneFolder
import java.io.File
import java.util.Locale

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

    /** Directory holding durably cached Downloads & Share-to-Claude files. */
    fun getSharedBridgeDir(context: Context): File {
        return File(context.filesDir, BRIDGE_DIR_NAME).apply { if (!exists()) mkdirs() }
    }

    /** Resolves a filename inside downloads_bridge/ while blocking path traversal outside the vault. */
    fun resolveBridgeFileSafe(context: Context, fileName: String): File? {
        val clean = fileName.trim()
        if (clean.isEmpty() || clean.contains('/') || clean.contains('\\')) return null
        return runCatching {
            val baseDir = getSharedBridgeDir(context).canonicalFile
            val candidate = File(baseDir, clean).canonicalFile
            if (candidate.path.startsWith(baseDir.path + File.separator) && candidate.isFile) {
                candidate
            } else {
                null
            }
        }.getOrNull()
    }

    private data class FileSortSnapshot(
        val file: File,
        val lastModifiedMs: Long,
        val normalizedName: String,
        val rawName: String,
        val pathKey: String
    )

    private val BRIDGE_FILE_SNAPSHOT_COMPARATOR = Comparator<FileSortSnapshot> { a, b ->
        val modCmp = java.lang.Long.compare(b.lastModifiedMs, a.lastModifiedMs)
        if (modCmp != 0) return@Comparator modCmp
        val normNameCmp = a.normalizedName.compareTo(b.normalizedName)
        if (normNameCmp != 0) return@Comparator normNameCmp
        val rawNameCmp = a.rawName.compareTo(b.rawName)
        if (rawNameCmp != 0) return@Comparator rawNameCmp
        a.pathKey.compareTo(b.pathKey)
    }

    private val DEVICE_DOWNLOAD_COMPARATOR = Comparator<DeviceDownloadEntry> { a, b ->
        val aMod = if (a.lastModifiedMs > 0L) a.lastModifiedMs else 0L
        val bMod = if (b.lastModifiedMs > 0L) b.lastModifiedMs else 0L
        val modCmp = java.lang.Long.compare(bMod, aMod)
        if (modCmp != 0) return@Comparator modCmp
        val normCmp = a.displayName.trim().lowercase(Locale.ROOT)
            .compareTo(b.displayName.trim().lowercase(Locale.ROOT))
        if (normCmp != 0) return@Comparator normCmp
        val nameCmp = a.displayName.compareTo(b.displayName)
        if (nameCmp != 0) return@Comparator nameCmp
        val pathCmp = a.relativePath.lowercase(Locale.ROOT)
            .compareTo(b.relativePath.lowercase(Locale.ROOT))
        if (pathCmp != 0) return@Comparator pathCmp
        val uriCmp = a.uri.compareTo(b.uri)
        if (uriCmp != 0) return@Comparator uriCmp
        a.id.compareTo(b.id)
    }

    private fun snapshotAndSortFilesNewestFirst(rawFiles: Array<File>?): List<File> {
        val snapshot = rawFiles
            ?.toList()
            .orEmpty()
            .mapNotNull { file ->
                val isRegularFile = runCatching { file.isFile }.getOrDefault(false)
                if (!isRegularFile) return@mapNotNull null
                val modifiedMs = runCatching { file.lastModified() }
                    .getOrDefault(0L)
                    .let { if (it > 0L) it else 0L }
                val rawName = runCatching { file.name }.getOrDefault("")
                val pathKey = runCatching { file.absolutePath }.getOrElse { file.path.orEmpty() }
                FileSortSnapshot(
                    file = file,
                    lastModifiedMs = modifiedMs,
                    normalizedName = rawName.trim().lowercase(Locale.ROOT),
                    rawName = rawName,
                    pathKey = pathKey
                )
            }
            .toList()
        if (snapshot.size <= 1) return snapshot.map { it.file }
        val sorted = try {
            snapshot.sortedWith(BRIDGE_FILE_SNAPSHOT_COMPARATOR)
        } catch (_: IllegalArgumentException) {
            snapshot
        }
        return sorted.map { it.file }
    }

    /** Lists all durably cached files currently held in the Downloads Vault, newest first. */
    fun listBridgeFiles(context: Context): List<File> {
        val rawFiles = runCatching { getSharedBridgeDir(context).listFiles() }.getOrNull()
        return snapshotAndSortFilesNewestFirst(rawFiles)
    }

    /** Safely removes a cached file from downloads_bridge/ if it exists inside the vault boundary. */
    fun deleteBridgeFile(context: Context, fileName: String): Boolean {
        val target = resolveBridgeFileSafe(context, fileName) ?: return false
        return runCatching { target.delete() }.getOrDefault(false)
    }

    /**
     * Copies a picked or shared Downloads file into `filesDir/downloads_bridge/` so Claude and the
     * dashboard retain durable access to the actual file data even if Android expires temporary
     * provider URI permissions.
     */
    fun importSharedUriToBridge(context: Context, uri: Uri, preferredName: String? = null): File? {
        return runCatching {
            var displayName = preferredName?.trim().orEmpty()
            if (displayName.isEmpty()) {
                displayName = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
            }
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
                        val queried = cursor.getString(nameIdx).orEmpty().trim()
                        if (queried.isNotEmpty()) displayName = queried
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        reportedSize = cursor.getLong(sizeIdx)
                    }
                }
            }
            if (reportedSize > MAX_IMPORT_BYTES) return null

            val safeName = displayName
                .replace(Regex("[^A-Za-z0-9._\\- ]"), "_")
                .replace("..", "_")
                .trim(' ', '.')
                .ifBlank { "download_${System.currentTimeMillis()}.bin" }
                .take(120)

            val baseDir = getSharedBridgeDir(context).canonicalFile
            val outFile = File(baseDir, safeName).canonicalFile
            if (!outFile.path.startsWith(baseDir.path + File.separator)) return null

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

    fun resolveMimeType(fileName: String, rawMime: String): String {
        val cleaned = rawMime.trim()
        if (cleaned.isNotEmpty() && !cleaned.equals("application/octet-stream", ignoreCase = true)) {
            return cleaned
        }
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "json" -> "application/json"
            "md" -> "text/markdown"
            "log", "txt", "kt", "java", "py", "sh", "yml", "yaml", "toml", "gradle", "ini", "cfg", "properties" -> "text/plain"
            "csv" -> "text/csv"
            "zip" -> "application/zip"
            "pdf" -> "application/pdf"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "application/octet-stream"
        }
    }

    /**
     * Scans and merges real device Downloads entries from:
     * 1. Durably cached Downloads Vault & explicitly picked SAF files (`mountedFiles` + `downloads_bridge/`)
     * 2. Children inside user-mounted SAF Downloads subfolders (`mountedFolders`)
     * 3. Zero-permission `MediaStore.Downloads` entries (Android 10+)
     * 4. Pre-Q / readable public Downloads fallback
     *
     * Deduplicates overlapping URIs or `(name, size)` pairs and sorts newest-first.
     */
    fun scanDeviceDownloads(
        context: Context,
        mountedFolders: List<MountedPhoneFolder>,
        mountedFiles: List<MountedPhoneFile>
    ): List<DeviceDownloadEntry> {
        val results = mutableListOf<DeviceDownloadEntry>()
        val seenUris = HashSet<String>()
        val seenSignatures = HashSet<String>()

        fun addUnique(entry: DeviceDownloadEntry) {
            if (entry.displayName.isBlank() || entry.uri.isBlank()) return
            if (!seenUris.add(entry.uri)) return
            val sig = if (entry.sizeBytes > 0L) {
                "${entry.displayName.lowercase()}|${entry.sizeBytes}"
            } else {
                "${entry.displayName.lowercase()}|${entry.relativePath.lowercase()}"
            }
            if (!seenSignatures.add(sig)) return
            results.add(entry)
        }

        // 1. Held/Picked files & Downloads Vault cache (always preserved & live-queried)
        val coveredBridgeNames = HashSet<String>()
        for (file in mountedFiles) {
            val cachedFile = file.cachedBridgeFileName.takeIf { it.isNotBlank() }
                ?.let { resolveBridgeFileSafe(context, it) }
            if (cachedFile != null) coveredBridgeNames.add(cachedFile.name)

            var liveName = file.displayName
            var liveSize = cachedFile?.length() ?: file.sizeBytes
            var liveMime = file.mimeType
            var liveModified = cachedFile?.lastModified() ?: file.lastModifiedMs.takeIf { it > 0L } ?: file.addedAtMs

            val docUri = runCatching { Uri.parse(file.uri) }.getOrNull()
            if (docUri != null && !file.uri.startsWith("bridge:")) {
                runCatching {
                    liveMime = context.contentResolver.getType(docUri).orEmpty().ifBlank { liveMime }
                    context.contentResolver.query(
                        docUri,
                        arrayOf(
                            OpenableColumns.DISPLAY_NAME,
                            OpenableColumns.SIZE,
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED
                        ),
                        null,
                        null,
                        null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            val mIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                            if (nIdx >= 0 && !c.isNull(nIdx)) {
                                c.getString(nIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let { liveName = it }
                            }
                            if (sIdx >= 0 && !c.isNull(sIdx)) {
                                val queriedSize = c.getLong(sIdx)
                                if (queriedSize > 0L || liveSize <= 0L) liveSize = queriedSize.coerceAtLeast(0L)
                            }
                            if (mIdx >= 0 && !c.isNull(mIdx)) {
                                val queriedMod = c.getLong(mIdx)
                                if (queriedMod > 0L) liveModified = queriedMod
                            }
                        }
                    }
                }
            }

            val finalSource = if (cachedFile != null || file.uri.startsWith("bridge:")) {
                DeviceDownloadSource.VAULT_CACHED
            } else {
                DeviceDownloadSource.SAF_PICKED
            }
            val relPath = file.relativePath.ifBlank {
                if (finalSource == DeviceDownloadSource.VAULT_CACHED) "Downloads Vault" else "Download"
            }

            addUnique(
                DeviceDownloadEntry(
                    id = if (file.uri.startsWith("bridge:")) file.uri else "saf:${file.uri}",
                    uri = file.uri,
                    displayName = liveName,
                    relativePath = relPath,
                    mimeType = resolveMimeType(liveName, liveMime),
                    sizeBytes = liveSize.coerceAtLeast(0L),
                    lastModifiedMs = liveModified.coerceAtLeast(0L),
                    source = finalSource,
                    cachedBridgeFileName = cachedFile?.name ?: file.cachedBridgeFileName,
                    canRemove = true
                )
            )
        }

        // Remaining durably cached files in downloads_bridge/
        listBridgeFiles(context)
            .filterNot { it.name in coveredBridgeNames }
            .forEach { f ->
                val uriStr = "bridge:${f.name}"
                addUnique(
                    DeviceDownloadEntry(
                        id = uriStr,
                        uri = uriStr,
                        displayName = f.name,
                        relativePath = "Downloads Vault",
                        mimeType = resolveMimeType(f.name, ""),
                        sizeBytes = f.length().coerceAtLeast(0L),
                        lastModifiedMs = f.lastModified().coerceAtLeast(0L),
                        source = DeviceDownloadSource.VAULT_CACHED,
                        cachedBridgeFileName = f.name,
                        canRemove = true
                    )
                )
            }

        // 2. Children inside mounted SAF Downloads subfolders (OpenDocumentTree)
        val docProj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        var safTotal = 0
        for (folder in mountedFolders) {
            if (safTotal >= 150) break
            val treeUri = runCatching { Uri.parse(folder.uri) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue

            fun walk(parentDocId: String, relPrefix: String, depth: Int) {
                if (depth > 3 || safTotal >= 150) return
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                runCatching {
                    context.contentResolver.query(childrenUri, docProj, null, null, null)?.use { c ->
                        while (c.moveToNext() && safTotal < 150) {
                            val docId = c.getString(0) ?: continue
                            val name = c.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                            val rawMime = c.getString(2).orEmpty()
                            val size = if (!c.isNull(3)) c.getLong(3).coerceAtLeast(0L) else 0L
                            val lastMod = if (!c.isNull(4)) c.getLong(4).coerceAtLeast(0L) else 0L

                            if (rawMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                val nextPrefix = if (relPrefix.isEmpty()) name else "$relPrefix/$name"
                                walk(docId, nextPrefix, depth + 1)
                                continue
                            }

                            safTotal++
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                            val folderPath = if (relPrefix.isEmpty()) {
                                folder.displayName
                            } else {
                                "${folder.displayName}/$relPrefix"
                            }
                            addUnique(
                                DeviceDownloadEntry(
                                    id = "saf:$docUri",
                                    uri = docUri,
                                    displayName = name,
                                    relativePath = folderPath,
                                    mimeType = resolveMimeType(name, rawMime),
                                    sizeBytes = size,
                                    lastModifiedMs = lastMod,
                                    source = DeviceDownloadSource.SAF_FOLDER,
                                    canRemove = false
                                )
                            )
                        }
                    }
                }
            }
            walk(rootDocId, "", 0)
        }

        // 3. Zero-permission MediaStore.Downloads (Android 10+ / API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val dlProj = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.MIME_TYPE,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.DATE_MODIFIED,
                    MediaStore.Downloads.RELATIVE_PATH
                )
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    dlProj,
                    null,
                    null,
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { c ->
                    var count = 0
                    while (c.moveToNext() && count < 120) {
                        val id = c.getLong(0)
                        val name = c.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        val rawMime = c.getString(2).orEmpty()
                        val size = if (!c.isNull(3)) c.getLong(3).coerceAtLeast(0L) else 0L
                        val modSeconds = if (!c.isNull(4)) c.getLong(4).coerceAtLeast(0L) else 0L
                        val relPath = c.getString(5).orEmpty().trim('/').ifBlank { Environment.DIRECTORY_DOWNLOADS }
                        val itemUri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id).toString()
                        count++
                        addUnique(
                            DeviceDownloadEntry(
                                id = "dl:$id",
                                uri = itemUri,
                                displayName = name,
                                relativePath = relPath,
                                mimeType = resolveMimeType(name, rawMime),
                                sizeBytes = size,
                                lastModifiedMs = modSeconds * 1000L,
                                source = DeviceDownloadSource.DOWNLOADS_DIR,
                                canRemove = false
                            )
                        )
                    }
                }
            }
        } else {
            // Pre-Q direct readable Downloads fallback
            runCatching {
                @Suppress("DEPRECATION")
                val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (dlDir.exists() && dlDir.canRead()) {
                    snapshotAndSortFilesNewestFirst(runCatching { dlDir.listFiles() }.getOrNull())
                        .take(120)
                        .forEach { f ->
                            val uriStr = Uri.fromFile(f).toString()
                            addUnique(
                                DeviceDownloadEntry(
                                    id = "dl:${f.name}",
                                    uri = uriStr,
                                    displayName = f.name,
                                    relativePath = Environment.DIRECTORY_DOWNLOADS,
                                    mimeType = resolveMimeType(f.name, ""),
                                    sizeBytes = f.length().coerceAtLeast(0L),
                                    lastModifiedMs = f.lastModified().coerceAtLeast(0L),
                                    source = DeviceDownloadSource.DOWNLOADS_DIR,
                                    canRemove = false
                                )
                            )
                        }
                }
            }
        }

        val snapshot = results.toList()
        if (snapshot.size <= 1) return snapshot
        return try {
            snapshot.sortedWith(DEVICE_DOWNLOAD_COMPARATOR)
        } catch (_: IllegalArgumentException) {
            snapshot
        }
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
