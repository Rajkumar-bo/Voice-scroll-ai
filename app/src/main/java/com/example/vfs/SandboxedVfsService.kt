package com.example.vfs

import android.content.Context
import com.example.data.AppStateRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.locks.ReentrantReadWriteLock
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Dedicated Sandboxed Virtual File System (VFS) Service embedded inside the MCP server.
 *
 * Mount table (all backed by zero-permission, Play-Policy-compliant app-scoped storage):
 * - `/projects`  (RW): Persistent project workspace (`Android/data/<pkg>/files/RemoteMCPWorkspace`)
 * - `/scratch`   (RW): Ephemeral scratchpad & build temp area (`cacheDir/vfs_scratch`)
 * - `/exports`   (RW): Local ZIP archive staging area (`filesDir/vfs_exports`)
 * - `/snapshots` (RO): Versioned project checkpoints (`filesDir/vfs_snapshots`)
 *
 * Security invariants:
 * - Strict canonical-path jailing with trailing `File.separator` boundary checks on every mount.
 * - Symlink & null-byte rejection, non-executable file enforcement (`setExecutable(false)`).
 * - Storage quota enforcement (256 MB total, 2 MB per file, 2,500 files per mount).
 * - Atomic temp-file + rename writes guarded by `ReentrantReadWriteLock`.
 * - Zip-Slip and zip-bomb protected snapshot creation & restoration.
 */
class SandboxedVfsService private constructor(private val appContext: Context) {

    companion object {
        const val MOUNT_PROJECTS = "/projects"
        const val MOUNT_SCRATCH = "/scratch"
        const val MOUNT_EXPORTS = "/exports"
        const val MOUNT_SNAPSHOTS = "/snapshots"

        const val DEFAULT_QUOTA_BYTES = 256L * 1024L * 1024L
        const val MAX_SINGLE_FILE_BYTES = 2 * 1024 * 1024
        const val MAX_FILES_PER_MOUNT = 2500
        const val MAX_SNAPSHOT_BYTES = 50L * 1024L * 1024L
        private const val MAX_EVENTS = 40

        @Volatile
        private var instance: SandboxedVfsService? = null

        fun getInstance(context: Context): SandboxedVfsService {
            return instance ?: synchronized(this) {
                instance ?: SandboxedVfsService(context.applicationContext).also {
                    instance = it
                    it.refreshTelemetry()
                }
            }
        }
    }

    data class MountSpec(
        val virtualRoot: String,
        val label: String,
        val description: String,
        val accessMode: VfsAccessMode,
        val hostDir: File
    )

    data class ResolvedVfsPath(
        val mount: MountSpec,
        val file: File,
        val virtualPath: String
    )

    private val rwLock = ReentrantReadWriteLock()
    private val recentEvents = ArrayDeque<VfsActivityEvent>()

    val projectsHostDir: File by lazy {
        val base = appContext.getExternalFilesDir("RemoteMCPWorkspace")
            ?: File(appContext.filesDir, "RemoteMCPWorkspace")
        if (!base.exists()) base.mkdirs()
        base.canonicalFile
    }

    private val scratchHostDir: File by lazy {
        File(appContext.cacheDir, "vfs_scratch").apply { mkdirs() }.canonicalFile
    }

    private val exportsHostDir: File by lazy {
        File(appContext.filesDir, "vfs_exports").apply { mkdirs() }.canonicalFile
    }

    private val snapshotsHostDir: File by lazy {
        File(appContext.filesDir, "vfs_snapshots").apply { mkdirs() }.canonicalFile
    }

    val mounts: List<MountSpec> by lazy {
        listOf(
            MountSpec(
                virtualRoot = MOUNT_PROJECTS,
                label = "Projects",
                description = "Persistent on-device app projects & source trees",
                accessMode = VfsAccessMode.READ_WRITE,
                hostDir = projectsHostDir
            ),
            MountSpec(
                virtualRoot = MOUNT_SCRATCH,
                label = "Scratch",
                description = "Ephemeral staging & temporary files",
                accessMode = VfsAccessMode.READ_WRITE,
                hostDir = scratchHostDir
            ),
            MountSpec(
                virtualRoot = MOUNT_EXPORTS,
                label = "Exports",
                description = "Generated ZIP archives & export artifacts",
                accessMode = VfsAccessMode.READ_WRITE,
                hostDir = exportsHostDir
            ),
            MountSpec(
                virtualRoot = MOUNT_SNAPSHOTS,
                label = "Snapshots",
                description = "Read-only versioned project checkpoints",
                accessMode = VfsAccessMode.READ_ONLY,
                hostDir = snapshotsHostDir
            )
        )
    }

    /**
     * Resolves any virtual path (e.g. `/projects/app/index.html`, `/scratch/tmp.txt`,
     * or bare relative path `app/index.html` which defaults to `/projects`) into a jailed host [File].
     */
    fun resolvePath(rawPath: String?, requireWrite: Boolean = false): Result<ResolvedVfsPath> {
        val raw = rawPath.orEmpty().trim()
        if (raw.contains('\u0000')) {
            return Result.failure(IllegalArgumentException("Virtual path contains illegal null byte."))
        }
        val normalizedSlashes = raw.replace('\\', '/')
        val (mount, subPath) = selectMountAndSubpath(normalizedSlashes)

        if (requireWrite && mount.accessMode != VfsAccessMode.READ_WRITE) {
            return Result.failure(
                SecurityException("Mount '${mount.virtualRoot}' is read-only. Use vfs_snapshot for checkpoint management.")
            )
        }

        val rootCanonical = mount.hostDir.canonicalFile
        val rootPrefix = rootCanonical.path + File.separator
        val candidate = if (subPath.isEmpty() || subPath == ".") {
            rootCanonical
        } else {
            File(rootCanonical, subPath)
        }

        val canonical = runCatching { candidate.canonicalFile }.getOrElse {
            return Result.failure(IllegalArgumentException("Invalid VFS path '$raw': ${it.localizedMessage}"))
        }

        if (canonical.path != rootCanonical.path && !canonical.path.startsWith(rootPrefix)) {
            return Result.failure(
                SecurityException("VFS sandbox violation: path '$raw' resolves outside '${mount.virtualRoot}'.")
            )
        }

        val relInsideMount = if (canonical.path == rootCanonical.path) {
            ""
        } else {
            canonical.path.removePrefix(rootPrefix).replace(File.separatorChar, '/')
        }
        val vPath = if (relInsideMount.isEmpty()) mount.virtualRoot else "${mount.virtualRoot}/$relInsideMount"
        return Result.success(ResolvedVfsPath(mount, canonical, vPath))
    }

    private fun selectMountAndSubpath(normalized: String): Pair<MountSpec, String> {
        val trimmed = normalized.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "/") {
            return mounts.first() to ""
        }
        val withLeadingSlash = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        for (mount in mounts) {
            if (withLeadingSlash == mount.virtualRoot) {
                return mount to ""
            }
            if (withLeadingSlash.startsWith(mount.virtualRoot + "/")) {
                return mount to withLeadingSlash.removePrefix(mount.virtualRoot + "/")
            }
        }
        // Bare relative paths default seamlessly into /projects for full backward compatibility
        return mounts.first() to trimmed.trimStart('/')
    }

    fun listDirectory(virtualPath: String = MOUNT_PROJECTS, includeHidden: Boolean = false): Result<List<VfsEntry>> =
        rwLock.read {
            val resolved = resolvePath(virtualPath, requireWrite = false).getOrElse { return Result.failure(it) }
            val dir = resolved.file
            if (!dir.exists()) return Result.failure(IllegalArgumentException("Path does not exist: ${resolved.virtualPath}"))
            val children = if (dir.isDirectory) {
                dir.listFiles()
                    ?.filter { includeHidden || !it.name.startsWith(".") }
                    ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
                    .orEmpty()
            } else {
                listOf(dir)
            }
            val list = children.map { child ->
                val rel = child.canonicalPath
                    .removePrefix(resolved.mount.hostDir.canonicalPath)
                    .trimStart(File.separatorChar)
                    .replace(File.separatorChar, '/')
                val vp = if (rel.isEmpty()) resolved.mount.virtualRoot else "${resolved.mount.virtualRoot}/$rel"
                VfsEntry(
                    virtualPath = vp,
                    name = child.name,
                    isDirectory = child.isDirectory,
                    sizeBytes = if (child.isFile) child.length() else 0L,
                    modifiedMs = child.lastModified(),
                    mountRoot = resolved.mount.virtualRoot
                )
            }
            Result.success(list)
        }

    fun readFileText(virtualPath: String, maxBytes: Int = 512 * 1024): Result<String> = rwLock.read {
        val resolved = resolvePath(virtualPath, requireWrite = false).getOrElse { return Result.failure(it) }
        val file = resolved.file
        if (!file.exists() || !file.isFile) {
            return Result.failure(IllegalArgumentException("File not found: ${resolved.virtualPath}"))
        }
        if (file.length() > maxBytes) {
            return Result.failure(IllegalArgumentException("File exceeds ${maxBytes / 1024} KB preview limit."))
        }
        Result.success(file.readText(Charsets.UTF_8))
    }

    fun writeBytesAtomically(
        virtualPath: String,
        bytes: ByteArray,
        append: Boolean = false,
        createParents: Boolean = true,
        source: String = "VFS"
    ): Result<ResolvedVfsPath> = rwLock.write {
        val resolved = resolvePath(virtualPath, requireWrite = true).getOrElse { return Result.failure(it) }
        val target = resolved.file
        if (target == resolved.mount.hostDir) {
            return Result.failure(IllegalArgumentException("Cannot overwrite mount root '${resolved.mount.virtualRoot}'."))
        }
        if (target.isDirectory) {
            return Result.failure(IllegalArgumentException("Path '${resolved.virtualPath}' is a directory."))
        }
        if (bytes.size > MAX_SINGLE_FILE_BYTES) {
            return Result.failure(IllegalArgumentException("File payload exceeds ${MAX_SINGLE_FILE_BYTES / (1024 * 1024)} MB limit."))
        }

        val deltaBytes = if (append) bytes.size.toLong() else (bytes.size.toLong() - if (target.exists()) target.length() else 0L)
        checkQuotaLocked(resolved.mount, deltaBytes = deltaBytes.coerceAtLeast(0L), addingNewFile = !target.exists())
            ?.let { return Result.failure(IllegalStateException(it)) }

        val parent = target.parentFile
        if (parent != null && !parent.exists()) {
            if (!createParents) {
                return Result.failure(IllegalArgumentException("Parent directory missing and create_parents=false."))
            }
            if (!parent.mkdirs()) {
                return Result.failure(IllegalStateException("Failed to create parent directories for '${resolved.virtualPath}'."))
            }
        }

        if (append && target.exists()) {
            FileOutputStream(target, true).use { fos ->
                fos.write(bytes)
                fos.flush()
            }
        } else {
            val tmp = File(parent ?: resolved.mount.hostDir, ".vfs_tmp_${UUID.randomUUID().toString().take(8)}")
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.fd.sync()
                }
                tmp.setExecutable(false, false)
                if (target.exists() && !target.delete()) {
                    // Fallback overwrite if rename over existing fails on FAT/FUSE storage
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                } else if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            } finally {
                if (tmp.exists()) runCatching { tmp.delete() }
            }
        }
        target.setExecutable(false, false)

        recordEventLocked("WRITE", resolved.virtualPath, source, true, "${bytes.size} bytes")
        refreshTelemetryLocked()
        Result.success(resolved)
    }

    fun batchWrite(
        files: List<Pair<String, String>>,
        baseDirVirtualPath: String = MOUNT_PROJECTS,
        source: String = "MCP Agent"
    ): Result<JSONObject> = rwLock.write {
        if (files.isEmpty()) {
            return Result.failure(IllegalArgumentException("Provide at least one {path, content} entry in 'files'."))
        }
        if (files.size > 100) {
            return Result.failure(IllegalArgumentException("Batch write is capped at 100 files per call."))
        }

        val baseResolved = resolvePath(baseDirVirtualPath, requireWrite = true).getOrElse { return Result.failure(it) }
        val resolvedEntries = mutableListOf<Triple<ResolvedVfsPath, ByteArray, String>>()
        var totalDeltaBytes = 0L
        var newFilesCount = 0

        // Pre-flight validate every path and total quota before touching disk
        for ((relPath, content) in files) {
            val combined = if (relPath.trim().startsWith("/")) {
                relPath.trim()
            } else {
                "${baseResolved.virtualPath.trimEnd('/')}/${relPath.trim().trimStart('/')}"
            }
            val r = resolvePath(combined, requireWrite = true).getOrElse { return Result.failure(it) }
            if (r.file == r.mount.hostDir || r.file.isDirectory) {
                return Result.failure(IllegalArgumentException("Invalid file target in batch: '${r.virtualPath}'"))
            }
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_SINGLE_FILE_BYTES) {
                return Result.failure(IllegalArgumentException("File '${r.virtualPath}' exceeds 2 MB limit."))
            }
            if (!r.file.exists()) newFilesCount++
            totalDeltaBytes += bytes.size
            resolvedEntries.add(Triple(r, bytes, relPath))
        }

        checkQuotaLocked(baseResolved.mount, deltaBytes = totalDeltaBytes, addingNewFile = newFilesCount > 0, extraFileCount = newFilesCount)
            ?.let { return Result.failure(IllegalStateException(it)) }

        val writtenPaths = JSONArray()
        for ((res, bytes, _) in resolvedEntries) {
            res.file.parentFile?.mkdirs()
            val tmp = File(res.file.parentFile ?: res.mount.hostDir, ".vfs_batch_${UUID.randomUUID().toString().take(8)}")
            try {
                FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.fd.sync()
                }
                tmp.setExecutable(false, false)
                if (res.file.exists()) res.file.delete()
                if (!tmp.renameTo(res.file)) {
                    tmp.copyTo(res.file, overwrite = true)
                    tmp.delete()
                }
                res.file.setExecutable(false, false)
                writtenPaths.put(res.virtualPath)
            } finally {
                if (tmp.exists()) runCatching { tmp.delete() }
            }
        }

        recordEventLocked("BATCH_WRITE", baseResolved.virtualPath, source, true, "${writtenPaths.length()} files ($totalDeltaBytes bytes)")
        refreshTelemetryLocked()

        Result.success(
            JSONObject().apply {
                put("status", "batch_written")
                put("base_path", baseResolved.virtualPath)
                put("files_written", writtenPaths.length())
                put("total_bytes", totalDeltaBytes)
                put("paths", writtenPaths)
            }
        )
    }

    fun moveOrCopy(
        sourceVirtualPath: String,
        destVirtualPath: String,
        mode: String = "move",
        overwrite: Boolean = false,
        source: String = "MCP Agent"
    ): Result<JSONObject> = rwLock.write {
        val isCopy = mode.equals("copy", ignoreCase = true)
        val src = resolvePath(sourceVirtualPath, requireWrite = !isCopy).getOrElse { return Result.failure(it) }
        val dst = resolvePath(destVirtualPath, requireWrite = true).getOrElse { return Result.failure(it) }

        if (!src.file.exists()) {
            return Result.failure(IllegalArgumentException("Source does not exist: ${src.virtualPath}"))
        }
        if (src.file == src.mount.hostDir) {
            return Result.failure(IllegalArgumentException("Cannot move or copy mount root '${src.virtualPath}'."))
        }
        val finalDstFile = if (dst.file.exists() && dst.file.isDirectory) {
            File(dst.file, src.file.name).canonicalFile
        } else {
            dst.file
        }
        val dstPrefix = dst.mount.hostDir.canonicalPath + File.separator
        if (!finalDstFile.path.startsWith(dstPrefix)) {
            return Result.failure(SecurityException("Destination resolves outside '${dst.mount.virtualRoot}'."))
        }
        if (finalDstFile.exists() && !overwrite) {
            return Result.failure(IllegalArgumentException("Destination already exists: ${dst.virtualPath}. Pass overwrite=true to replace."))
        }

        if (isCopy) {
            val (count, size) = measureTree(src.file)
            checkQuotaLocked(dst.mount, deltaBytes = size, addingNewFile = true, extraFileCount = count)
                ?.let { return Result.failure(IllegalStateException(it)) }
            finalDstFile.parentFile?.mkdirs()
            if (src.file.isDirectory) {
                src.file.copyRecursively(finalDstFile, overwrite = true)
            } else {
                src.file.copyTo(finalDstFile, overwrite = true)
            }
        } else {
            finalDstFile.parentFile?.mkdirs()
            if (finalDstFile.exists()) finalDstFile.deleteRecursively()
            if (!src.file.renameTo(finalDstFile)) {
                if (src.file.isDirectory) src.file.copyRecursively(finalDstFile, overwrite = true)
                else src.file.copyTo(finalDstFile, overwrite = true)
                src.file.deleteRecursively()
            }
        }

        val finalRel = finalDstFile.canonicalPath
            .removePrefix(dst.mount.hostDir.canonicalPath)
            .trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
        val finalVPath = "${dst.mount.virtualRoot}/$finalRel"
        val op = if (isCopy) "COPY" else "MOVE"
        recordEventLocked(op, "${src.virtualPath} -> $finalVPath", source, true, "OK")
        refreshTelemetryLocked()

        Result.success(
            JSONObject().apply {
                put("status", if (isCopy) "copied" else "moved")
                put("source", src.virtualPath)
                put("destination", finalVPath)
            }
        )
    }

    fun createSnapshot(
        sourceVirtualPath: String,
        label: String = "",
        source: String = "MCP Agent"
    ): Result<VfsSnapshotRecord> = rwLock.write {
        val resolved = resolvePath(sourceVirtualPath, requireWrite = false).getOrElse { return Result.failure(it) }
        if (resolved.mount.virtualRoot == MOUNT_SNAPSHOTS) {
            return Result.failure(IllegalArgumentException("Cannot snapshot the /snapshots mount itself."))
        }
        if (!resolved.file.exists()) {
            return Result.failure(IllegalArgumentException("Path not found: ${resolved.virtualPath}"))
        }

        val snapId = "snap_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val safeLabel = label.trim().ifBlank { resolved.file.name.ifBlank { "workspace" } }.take(48)
        val zipFile = File(snapshotsHostDir, "$snapId.zip")
        val metaFile = File(snapshotsHostDir, "$snapId.meta.json")

        var fileCount = 0
        var rawBytes = 0L
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                fun add(f: File, entryName: String) {
                    if (f.isDirectory) {
                        val children = f.listFiles().orEmpty()
                        if (children.isEmpty() && entryName.isNotEmpty()) {
                            zos.putNextEntry(ZipEntry("$entryName/"))
                            zos.closeEntry()
                        } else {
                            children.sortedBy { it.name.lowercase() }.forEach { child ->
                                val next = if (entryName.isEmpty()) child.name else "$entryName/${child.name}"
                                add(child, next)
                            }
                        }
                    } else if (f.isFile) {
                        rawBytes += f.length()
                        if (rawBytes > MAX_SNAPSHOT_BYTES) {
                            throw IllegalStateException("Snapshot exceeds 50 MB safety cap.")
                        }
                        zos.putNextEntry(ZipEntry(entryName.ifEmpty { f.name }))
                        FileInputStream(f).use { it.copyTo(zos) }
                        zos.closeEntry()
                        fileCount++
                    }
                }
                add(resolved.file, "")
            }

            val sha = computeSha256(zipFile)
            val record = VfsSnapshotRecord(
                snapshotId = snapId,
                label = safeLabel,
                sourceVirtualPath = resolved.virtualPath,
                fileCount = fileCount,
                sizeBytes = zipFile.length(),
                sha256 = sha,
                createdAtMs = System.currentTimeMillis()
            )
            val metaJson = JSONObject().apply {
                put("snapshot_id", record.snapshotId)
                put("label", record.label)
                put("source_virtual_path", record.sourceVirtualPath)
                put("file_count", record.fileCount)
                put("size_bytes", record.sizeBytes)
                put("sha256", record.sha256)
                put("created_at_ms", record.createdAtMs)
            }
            metaFile.writeText(metaJson.toString(2), Charsets.UTF_8)

            recordEventLocked("SNAPSHOT", resolved.virtualPath, source, true, "$snapId ($fileCount files)")
            refreshTelemetryLocked()
            Result.success(record)
        } catch (e: Exception) {
            runCatching { zipFile.delete() }
            runCatching { metaFile.delete() }
            Result.failure(e)
        }
    }

    fun restoreSnapshot(
        snapshotId: String,
        targetVirtualPath: String? = null,
        source: String = "MCP Agent"
    ): Result<JSONObject> = rwLock.write {
        val cleanId = snapshotId.trim().replace(Regex("[^A-Za-z0-9_-]"), "")
        if (cleanId.isEmpty()) return Result.failure(IllegalArgumentException("Provide a valid 'snapshot_id'."))
        val zipFile = File(snapshotsHostDir, "$cleanId.zip")
        val metaFile = File(snapshotsHostDir, "$cleanId.meta.json")
        if (!zipFile.exists()) return Result.failure(IllegalArgumentException("Snapshot '$cleanId' not found."))

        val defaultTarget = runCatching {
            JSONObject(metaFile.readText(Charsets.UTF_8)).optString("source_virtual_path", MOUNT_PROJECTS)
        }.getOrDefault(MOUNT_PROJECTS)

        val destPath = targetVirtualPath?.takeIf { it.isNotBlank() } ?: defaultTarget
        val resolvedDest = resolvePath(destPath, requireWrite = true).getOrElse { return Result.failure(it) }
        resolvedDest.file.mkdirs()

        val destCanonical = resolvedDest.file.canonicalPath
        val destPrefix = destCanonical + File.separator
        var restoredFiles = 0
        var totalBytes = 0L

        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(resolvedDest.file, entry.name).canonicalFile
                if (outFile.path != destCanonical && !outFile.path.startsWith(destPrefix)) {
                    return Result.failure(SecurityException("Blocked Zip-Slip path '${entry.name}' in snapshot."))
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val r = zis.read(buf)
                            if (r <= 0) break
                            totalBytes += r
                            if (totalBytes > MAX_SNAPSHOT_BYTES) {
                                return Result.failure(IllegalStateException("Restored snapshot exceeded 50 MB cap."))
                            }
                            fos.write(buf, 0, r)
                        }
                    }
                    outFile.setExecutable(false, false)
                    restoredFiles++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        recordEventLocked("RESTORE", resolvedDest.virtualPath, source, true, "$cleanId ($restoredFiles files)")
        refreshTelemetryLocked()

        Result.success(
            JSONObject().apply {
                put("status", "restored")
                put("snapshot_id", cleanId)
                put("target_path", resolvedDest.virtualPath)
                put("files_restored", restoredFiles)
                put("bytes_restored", totalBytes)
            }
        )
    }

    fun deleteSnapshot(snapshotId: String, source: String = "MCP Agent"): Result<Boolean> = rwLock.write {
        val cleanId = snapshotId.trim().replace(Regex("[^A-Za-z0-9_-]"), "")
        val zipFile = File(snapshotsHostDir, "$cleanId.zip")
        val metaFile = File(snapshotsHostDir, "$cleanId.meta.json")
        if (!zipFile.exists() && !metaFile.exists()) {
            return Result.failure(IllegalArgumentException("Snapshot '$cleanId' not found."))
        }
        val deleted = zipFile.delete() or metaFile.delete()
        recordEventLocked("DELETE_SNAPSHOT", "$MOUNT_SNAPSHOTS/$cleanId", source, deleted, if (deleted) "Removed" else "Failed")
        refreshTelemetryLocked()
        Result.success(deleted)
    }

    fun clearScratch(source: String = "User"): Int = rwLock.write {
        var count = 0
        scratchHostDir.listFiles()?.forEach { child ->
            if (child.deleteRecursively()) count++
        }
        recordEventLocked("CLEAR_SCRATCH", MOUNT_SCRATCH, source, true, "Cleared $count item(s)")
        refreshTelemetryLocked()
        count
    }

    fun notifyExternalMutation(operation: String, virtualPath: String, source: String, detail: String = "OK") {
        rwLock.write {
            recordEventLocked(operation, virtualPath, source, true, detail)
            refreshTelemetryLocked()
        }
    }

    fun refreshTelemetry(): VfsTelemetryState = rwLock.write {
        refreshTelemetryLocked()
    }

    fun formatStatusJson(): JSONObject {
        val state = AppStateRegistry.vfsState.value.let { if (it.initialized) it else refreshTelemetry() }
        return rwLock.read {
            JSONObject().apply {
            put("service", "sandboxed-vfs")
            put("quota_bytes", state.quotaBytes)
            put("used_bytes", state.usedBytes)
            put("quota_percent", ((state.usedBytes * 100.0) / state.quotaBytes.coerceAtLeast(1L)).let { "%.2f".format(it).toDouble() })
            put("total_files", state.totalFiles)
            put("total_projects", state.totalProjects)
            put("mounts", JSONArray().apply {
                state.mounts.forEach { m ->
                    put(
                        JSONObject().apply {
                            put("virtual_root", m.virtualRoot)
                            put("label", m.label)
                            put("description", m.description)
                            put("access_mode", m.accessMode.label)
                            put("file_count", m.fileCount)
                            put("used_bytes", m.usedBytes)
                        }
                    )
                }
            })
            put("snapshots", JSONArray().apply {
                state.snapshots.forEach { s ->
                    put(
                        JSONObject().apply {
                            put("snapshot_id", s.snapshotId)
                            put("label", s.label)
                            put("source_virtual_path", s.sourceVirtualPath)
                            put("file_count", s.fileCount)
                            put("size_bytes", s.sizeBytes)
                            put("sha256", s.sha256)
                            put("created_at_ms", s.createdAtMs)
                        }
                    )
                }
            })
            put("recent_events", JSONArray().apply {
                state.recentEvents.take(15).forEach { ev ->
                    put(
                        JSONObject().apply {
                            put("operation", ev.operation)
                            put("virtual_path", ev.virtualPath)
                            put("source", ev.source)
                            put("success", ev.success)
                            put("detail", ev.detail)
                            put("timestamp_ms", ev.timestampMs)
                        }
                    )
                }
                })
            }
        }
    }

    private fun refreshTelemetryLocked(): VfsTelemetryState {
        var totalUsed = 0L
        var totalFiles = 0
        val mountInfos = mounts.map { spec ->
            val (count, bytes) = measureTree(spec.hostDir)
            totalUsed += bytes
            totalFiles += count
            VfsMountInfo(
                virtualRoot = spec.virtualRoot,
                label = spec.label,
                description = spec.description,
                accessMode = spec.accessMode,
                hostPath = spec.hostDir.absolutePath,
                fileCount = count,
                usedBytes = bytes
            )
        }
        val projectCount = projectsHostDir.listFiles()?.count { it.isDirectory && !it.name.startsWith(".") } ?: 0
        val snapshots = loadSnapshotsLocked()
        val state = VfsTelemetryState(
            initialized = true,
            quotaBytes = DEFAULT_QUOTA_BYTES,
            usedBytes = totalUsed,
            totalFiles = totalFiles,
            totalProjects = projectCount,
            mounts = mountInfos,
            snapshots = snapshots,
            recentEvents = recentEvents.toList()
        )
        AppStateRegistry.updateVfsState(state)
        return state
    }

    private fun loadSnapshotsLocked(): List<VfsSnapshotRecord> {
        return snapshotsHostDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".meta.json") }
            ?.mapNotNull { meta ->
                runCatching {
                    val obj = JSONObject(meta.readText(Charsets.UTF_8))
                    VfsSnapshotRecord(
                        snapshotId = obj.getString("snapshot_id"),
                        label = obj.optString("label", "Snapshot"),
                        sourceVirtualPath = obj.optString("source_virtual_path", MOUNT_PROJECTS),
                        fileCount = obj.optInt("file_count", 0),
                        sizeBytes = obj.optLong("size_bytes", 0L),
                        sha256 = obj.optString("sha256", ""),
                        createdAtMs = obj.optLong("created_at_ms", meta.lastModified())
                    )
                }.getOrNull()
            }
            ?.sortedByDescending { it.createdAtMs }
            .orEmpty()
    }

    private fun checkQuotaLocked(
        mount: MountSpec,
        deltaBytes: Long,
        addingNewFile: Boolean,
        extraFileCount: Int = 1
    ): String? {
        val (mountFiles, _) = measureTree(mount.hostDir)
        if (addingNewFile && mountFiles + extraFileCount > MAX_FILES_PER_MOUNT) {
            return "VFS file limit reached for ${mount.virtualRoot} (max $MAX_FILES_PER_MOUNT files)."
        }
        val totalUsed = mounts.sumOf { measureTree(it.hostDir).second }
        if (totalUsed + deltaBytes > DEFAULT_QUOTA_BYTES) {
            val quotaMb = DEFAULT_QUOTA_BYTES / (1024L * 1024L)
            return "VFS storage quota exceeded (${quotaMb} MB max). Delete old files or clear /scratch."
        }
        return null
    }

    private fun recordEventLocked(operation: String, virtualPath: String, source: String, success: Boolean, detail: String) {
        recentEvents.addFirst(
            VfsActivityEvent(
                operation = operation,
                virtualPath = virtualPath,
                source = source,
                success = success,
                detail = detail
            )
        )
        while (recentEvents.size > MAX_EVENTS) {
            recentEvents.removeLast()
        }
    }

    private fun measureTree(file: File): Pair<Int, Long> {
        if (!file.exists()) return 0 to 0L
        if (file.isFile) return 1 to file.length()
        var count = 0
        var bytes = 0L
        file.walkTopDown().maxDepth(10).forEach { f ->
            if (f.isFile) {
                count++
                bytes += f.length()
            }
        }
        return count to bytes
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(8192)
            while (true) {
                val r = fis.read(buf)
                if (r <= 0) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
