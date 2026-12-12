package com.example.mcp

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.example.vfs.SandboxedVfsService
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Play-Policy-compliant, zero-permission on-device project workspace and file manager for MCP tools.
 * Stores all projects in app-scoped external storage (`Android/data/<pkg>/files/RemoteMCPWorkspace`)
 * with strict canonical path confinement, surgical file patching, multi-file project scaffolding,
 * and zero-permission MediaStore.Downloads ZIP export.
 */
class WorkspaceFileManager(private val context: Context) {

    companion object {
        const val WORKSPACE_DIR_NAME = "RemoteMCPWorkspace"
        private const val MAX_READ_BYTES = 512 * 1024
        private const val MAX_WRITE_BYTES = 2 * 1024 * 1024
        private const val MAX_SEARCH_FILE_BYTES = 1024 * 1024
        private const val MAX_LIST_ENTRIES = 500
        private const val MAX_ZIP_BYTES = 50L * 1024L * 1024L
        private val PROJECT_NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    }

    val vfs: SandboxedVfsService by lazy { SandboxedVfsService.getInstance(context) }

    val workspaceRoot: File
        get() = vfs.projectsHostDir

    fun relativePathOf(file: File): String {
        val targetPath = file.canonicalPath
        for (mount in vfs.mounts) {
            val rootPath = mount.hostDir.canonicalPath
            if (targetPath == rootPath) {
                return if (mount.virtualRoot == SandboxedVfsService.MOUNT_PROJECTS) "" else mount.virtualRoot
            }
            if (targetPath.startsWith(rootPath + File.separator)) {
                val rel = targetPath.removePrefix(rootPath + File.separator).replace(File.separatorChar, '/')
                return if (mount.virtualRoot == SandboxedVfsService.MOUNT_PROJECTS) rel else "${mount.virtualRoot}/$rel"
            }
        }
        return targetPath
    }

    /**
     * Resolves a user/MCP-provided path strictly inside the Sandboxed VFS mounts.
     * Supports `/projects/...`, `/scratch/...`, `/exports/...`, `/snapshots/...`, and bare relative paths.
     */
    fun resolveSafePath(rawPath: String?, requireWrite: Boolean = false): Result<File> {
        return vfs.resolvePath(rawPath, requireWrite).map { it.file }
    }

    fun getWorkspaceInfo(): ToolExecutionResult {
        val root = workspaceRoot
        val topEntries = root.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
        val projectsArr = JSONArray()
        var totalFiles = 0
        var totalBytes = 0L

        for (entry in topEntries) {
            if (entry.name.startsWith(".")) continue
            val (count, bytes) = measureTree(entry)
            totalFiles += count
            totalBytes += bytes
            projectsArr.put(
                JSONObject().apply {
                    put("name", entry.name)
                    put("type", if (entry.isDirectory) "directory" else "file")
                    put("path", relativePathOf(entry))
                    put("file_count", count)
                    put("size_bytes", bytes)
                    put("modified_ms", entry.lastModified())
                }
            )
        }

        val payload = JSONObject().apply {
            put("workspace_root", root.absolutePath)
            put("free_space_mb", root.usableSpace / (1024L * 1024L))
            put("used_bytes", totalBytes)
            put("total_files", totalFiles)
            put("entries", projectsArr)
            put("supported_templates", JSONArray(listOf("blank", "web_app", "android_kotlin", "python_cli", "node_express")))
            put("exports_folder", "Downloads/RemoteMCP (via export_project_zip)")
            put("shell_commands", JSONArray(WorkspaceShellExecutor.BUILT_IN_COMMANDS.sorted()))
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun listFiles(args: JSONObject): ToolExecutionResult {
        val path = args.optString("path", "")
        val recursive = args.optBoolean("recursive", false)
        val maxDepth = args.optInt("max_depth", if (recursive) 4 else 1).coerceIn(1, 8)
        val includeHidden = args.optBoolean("include_hidden", false)

        val target = resolveSafePath(path).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        if (!target.exists()) {
            return ToolExecutionResult(false, "Path does not exist: '${path.ifBlank { "." }}'")
        }

        val entries = JSONArray()
        var truncated = false

        fun walk(dir: File, depth: Int) {
            if (entries.length() >= MAX_LIST_ENTRIES) {
                truncated = true
                return
            }
            val children = dir.listFiles()?.sortedWith(
                compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
            ).orEmpty()
            for (child in children) {
                if (!includeHidden && child.name.startsWith(".")) continue
                if (entries.length() >= MAX_LIST_ENTRIES) {
                    truncated = true
                    return
                }
                entries.put(
                    JSONObject().apply {
                        put("path", relativePathOf(child))
                        put("name", child.name)
                        put("type", if (child.isDirectory) "dir" else "file")
                        if (child.isFile) put("size_bytes", child.length())
                        put("modified_ms", child.lastModified())
                    }
                )
                if (child.isDirectory && recursive && depth < maxDepth) {
                    walk(child, depth + 1)
                }
            }
        }

        if (target.isFile) {
            entries.put(
                JSONObject().apply {
                    put("path", relativePathOf(target))
                    put("name", target.name)
                    put("type", "file")
                    put("size_bytes", target.length())
                    put("modified_ms", target.lastModified())
                }
            )
        } else {
            walk(target, 1)
        }

        val result = JSONObject().apply {
            put("base_path", relativePathOf(target).ifEmpty { "." })
            put("count", entries.length())
            put("truncated", truncated)
            put("entries", entries)
        }
        return ToolExecutionResult(true, result.toString(2))
    }

    fun readFile(args: JSONObject): ToolExecutionResult {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'path' is required.")
        }
        val encoding = args.optString("encoding", "utf8").lowercase()
        val target = resolveSafePath(rawPath).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        if (!target.exists() || !target.isFile) {
            return ToolExecutionResult(false, "File not found: '$rawPath'")
        }
        if (target.length() > MAX_READ_BYTES) {
            return ToolExecutionResult(
                false,
                "File '$rawPath' is ${target.length()} bytes (exceeds ${MAX_READ_BYTES / 1024} KB read cap). Use start_line/end_line or run_shell head/tail."
            )
        }

        return if (encoding == "base64") {
            val bytes = target.readBytes()
            val payload = JSONObject().apply {
                put("path", relativePathOf(target))
                put("encoding", "base64")
                put("size_bytes", bytes.size)
                put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
            ToolExecutionResult(true, payload.toString(2))
        } else {
            val allLines = target.readLines(Charsets.UTF_8)
            val totalLines = allLines.size
            val hasRange = args.has("start_line") || args.has("end_line")
            val startLine = args.optInt("start_line", 1).coerceIn(1, totalLines.coerceAtLeast(1))
            val endLine = args.optInt("end_line", totalLines).coerceIn(startLine, totalLines.coerceAtLeast(1))
            val slice = if (totalLines == 0) emptyList() else allLines.subList(startLine - 1, endLine)
            val showLineNumbers = args.optBoolean("line_numbers", false)
            val contentText = if (showLineNumbers) {
                slice.mapIndexed { i, line -> "${startLine + i}: $line" }.joinToString("\n")
            } else {
                slice.joinToString("\n")
            }
            val payload = JSONObject().apply {
                put("path", relativePathOf(target))
                put("size_bytes", target.length())
                put("total_lines", totalLines)
                if (hasRange) {
                    put("start_line", startLine)
                    put("end_line", endLine)
                }
                put("content", contentText)
            }
            ToolExecutionResult(true, payload.toString(2))
        }
    }

    fun writeFile(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'path' is required.")
        }
        if (!args.has("content")) {
            return ToolExecutionResult(false, "Parameter 'content' is required.")
        }
        val content = args.optString("content", "")
        val append = args.optBoolean("append", false)
        val encoding = args.optString("encoding", "utf8").lowercase()
        val createParents = args.optBoolean("create_parents", true)

        val bytes = if (encoding == "base64") {
            runCatching { Base64.decode(content, Base64.DEFAULT) }.getOrElse {
                return ToolExecutionResult(false, "Invalid base64 content: ${it.localizedMessage}")
            }
        } else {
            content.toByteArray(Charsets.UTF_8)
        }

        val resolved = vfs.writeBytesAtomically(
            virtualPath = rawPath,
            bytes = bytes,
            append = append,
            createParents = createParents,
            source = source
        ).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Write failed.")
        }

        val payload = JSONObject().apply {
            put("status", if (append) "appended" else "written")
            put("virtual_path", resolved.virtualPath)
            put("path", relativePathOf(resolved.file))
            put("bytes_written", bytes.size)
            put("file_size_bytes", resolved.file.length())
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun patchFile(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val rawPath = args.optString("path", "").trim()
        val oldText = args.optString("old_text", "")
        val newText = args.optString("new_text", "")
        val replaceAll = args.optBoolean("replace_all", false)

        if (rawPath.isEmpty()) return ToolExecutionResult(false, "Parameter 'path' is required.")
        if (oldText.isEmpty()) return ToolExecutionResult(false, "Parameter 'old_text' must be non-empty.")

        val target = resolveSafePath(rawPath, requireWrite = true).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        if (!target.exists() || !target.isFile) {
            return ToolExecutionResult(false, "File not found: '$rawPath'")
        }
        if (target.length() > MAX_WRITE_BYTES) {
            return ToolExecutionResult(false, "File too large to patch in memory.")
        }

        val original = target.readText(Charsets.UTF_8)
        val occurrences = countOccurrences(original, oldText)
        if (occurrences == 0) {
            return ToolExecutionResult(false, "Target text 'old_text' not found in '$rawPath'. Call read_file first to verify exact text.")
        }
        if (!replaceAll && occurrences > 1) {
            return ToolExecutionResult(
                false,
                "Found $occurrences occurrences of 'old_text' in '$rawPath'. Provide more surrounding context or pass replace_all=true."
            )
        }

        val updated = if (replaceAll) {
            original.replace(oldText, newText)
        } else {
            val idx = original.indexOf(oldText)
            original.substring(0, idx) + newText + original.substring(idx + oldText.length)
        }
        val written = vfs.writeBytesAtomically(
            virtualPath = rawPath,
            bytes = updated.toByteArray(Charsets.UTF_8),
            append = false,
            createParents = false,
            source = source
        ).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Patch failed.")
        }
        vfs.notifyExternalMutation("PATCH", written.virtualPath, source, "${if (replaceAll) occurrences else 1} edit(s)")

        val payload = JSONObject().apply {
            put("status", "patched")
            put("virtual_path", written.virtualPath)
            put("path", relativePathOf(written.file))
            put("replacements", if (replaceAll) occurrences else 1)
            put("file_size_bytes", written.file.length())
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun createDirectory(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isEmpty()) return ToolExecutionResult(false, "Parameter 'path' is required.")
        val resolved = vfs.resolvePath(rawPath, requireWrite = true).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        val target = resolved.file
        if (target.exists() && target.isFile) {
            return ToolExecutionResult(false, "A file already exists at '$rawPath'.")
        }
        val created = target.exists() || target.mkdirs()
        if (!created) {
            return ToolExecutionResult(false, "Failed to create directory '$rawPath'.")
        }
        vfs.notifyExternalMutation("MKDIR", resolved.virtualPath, source, "Created")
        val payload = JSONObject().apply {
            put("status", "created")
            put("virtual_path", resolved.virtualPath)
            put("path", relativePathOf(target))
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun deletePath(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val rawPath = args.optString("path", "").trim()
        val recursive = args.optBoolean("recursive", false)
        if (rawPath.isEmpty() || rawPath == "." || rawPath == "/") {
            return ToolExecutionResult(false, "Refusing to delete workspace root. Specify a file or subdirectory path.")
        }
        val resolved = vfs.resolvePath(rawPath, requireWrite = true).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        val target = resolved.file
        if (target == resolved.mount.hostDir) {
            return ToolExecutionResult(false, "Refusing to delete mount root '${resolved.mount.virtualRoot}'.")
        }
        if (!target.exists()) {
            return ToolExecutionResult(false, "Path does not exist: '$rawPath'")
        }
        if (target.isDirectory && !target.listFiles().isNullOrEmpty() && !recursive) {
            return ToolExecutionResult(false, "Directory '$rawPath' is not empty. Pass recursive=true to delete it.")
        }
        val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
        if (!deleted) {
            return ToolExecutionResult(false, "Failed to delete '$rawPath'.")
        }
        vfs.notifyExternalMutation("DELETE", resolved.virtualPath, source, if (recursive) "Recursive" else "File")
        val payload = JSONObject().apply {
            put("status", "deleted")
            put("virtual_path", resolved.virtualPath)
            put("path", relativePathOf(target))
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun searchFiles(args: JSONObject): ToolExecutionResult {
        val basePath = args.optString("path", "")
        val query = args.optString("query", "").trim()
        val namePattern = args.optString("name_pattern", "").trim()
        val useRegex = args.optBoolean("regex", false)
        val caseSensitive = args.optBoolean("case_sensitive", false)
        val maxResults = args.optInt("max_results", 60).coerceIn(1, 200)

        if (query.isEmpty() && namePattern.isEmpty()) {
            return ToolExecutionResult(false, "Provide 'query' (content search) and/or 'name_pattern' (filename search).")
        }

        val root = resolveSafePath(basePath).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        if (!root.exists()) {
            return ToolExecutionResult(false, "Search path does not exist: '${basePath.ifBlank { "." }}'")
        }

        val contentRegex = if (query.isNotEmpty() && useRegex) {
            runCatching {
                val opts = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                Regex(query, opts)
            }.getOrElse {
                return ToolExecutionResult(false, "Invalid regex '$query': ${it.localizedMessage}")
            }
        } else null

        val nameRegex = if (namePattern.isNotEmpty()) {
            val regexStr = Regex.escape(namePattern).replace("\\*", ".*").replace("\\?", ".")
            Regex(regexStr, RegexOption.IGNORE_CASE)
        } else null

        val matches = JSONArray()
        var filesScanned = 0

        fun visit(file: File) {
            if (matches.length() >= maxResults) return
            if (file.isDirectory) {
                file.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { visit(it) }
                return
            }
            val rel = relativePathOf(file)
            if (nameRegex != null && !nameRegex.containsMatchIn(file.name) && !nameRegex.containsMatchIn(rel)) {
                return
            }
            filesScanned++
            if (query.isEmpty()) {
                matches.put(
                    JSONObject().apply {
                        put("path", rel)
                        put("size_bytes", file.length())
                    }
                )
                return
            }
            if (file.length() > MAX_SEARCH_FILE_BYTES || looksBinary(file)) return

            runCatching {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEachIndexed { idx, line ->
                        if (matches.length() >= maxResults) return@forEachIndexed
                        val hit = if (contentRegex != null) {
                            contentRegex.containsMatchIn(line)
                        } else {
                            line.contains(query, ignoreCase = !caseSensitive)
                        }
                        if (hit) {
                            matches.put(
                                JSONObject().apply {
                                    put("path", rel)
                                    put("line", idx + 1)
                                    put("snippet", line.trim().take(240))
                                }
                            )
                        }
                    }
                }
            }
        }

        visit(root)
        val payload = JSONObject().apply {
            put("base_path", relativePathOf(root).ifEmpty { "." })
            put("files_scanned", filesScanned)
            put("match_count", matches.length())
            put("matches", matches)
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun scaffoldProject(args: JSONObject): ToolExecutionResult {
        val rawName = args.optString("project_name", "").trim()
        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "-").trim('-', '.')
        if (safeName.isEmpty() || !PROJECT_NAME_REGEX.matches(safeName)) {
            return ToolExecutionResult(
                false,
                "Provide a valid 'project_name' (letters, numbers, hyphens, underscores, e.g. 'todo-app')."
            )
        }
        val template = args.optString("template", "blank").trim().lowercase()
        val projectDir = resolveSafePath(safeName).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid project path.")
        }
        if (!projectDir.exists() && !projectDir.mkdirs()) {
            return ToolExecutionResult(false, "Unable to create project directory '$safeName'.")
        }

        val filesToWrite = linkedMapOf<String, String>()
        filesToWrite.putAll(buildTemplateFiles(safeName, template))

        // Support optional custom files as JSONArray [{path, content}] or JSONObject {path: content}
        args.optJSONArray("files")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rel = obj.optString("path", "").trim()
                if (rel.isNotEmpty()) {
                    filesToWrite[rel] = obj.optString("content", "")
                }
            }
        }
        args.optJSONObject("files")?.let { mapObj ->
            val keys = mapObj.keys()
            while (keys.hasNext()) {
                val rel = keys.next().trim()
                if (rel.isNotEmpty()) {
                    filesToWrite[rel] = mapObj.optString(rel, "")
                }
            }
        }

        val projectPrefix = projectDir.canonicalPath + File.separator
        val createdPaths = JSONArray()
        for ((relPath, content) in filesToWrite) {
            val fullRel = "$safeName/${relPath.trimStart('/')}"
            val target = resolveSafePath(fullRel).getOrElse {
                return ToolExecutionResult(false, "Invalid file path '$relPath': ${it.localizedMessage}")
            }
            if (!target.canonicalPath.startsWith(projectPrefix)) {
                return ToolExecutionResult(false, "Access denied: file path '$relPath' escapes project '$safeName'.")
            }
            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)
            createdPaths.put(relativePathOf(target))
        }

        val payload = JSONObject().apply {
            put("status", "scaffolded")
            put("project_name", safeName)
            put("virtual_path", "${SandboxedVfsService.MOUNT_PROJECTS}/$safeName")
            put("project_path", relativePathOf(projectDir))
            put("template", template)
            put("files_created", createdPaths.length())
            put("files", createdPaths)
            put("tip", "Use write_file / patch_file / vfs_batch_write to expand the project, vfs_snapshot to checkpoint it, run_shell to inspect it, and export_project_zip to save a ZIP into Downloads/RemoteMCP.")
        }
        vfs.notifyExternalMutation("SCAFFOLD", "${SandboxedVfsService.MOUNT_PROJECTS}/$safeName", "MCP Client", "${createdPaths.length()} files ($template)")
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun vfsStatus(): ToolExecutionResult {
        vfs.refreshTelemetry()
        return ToolExecutionResult(true, vfs.formatStatusJson().toString(2))
    }

    fun vfsMoveOrCopy(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val src = args.optString("source", "").trim()
        val dst = args.optString("destination", "").trim()
        if (src.isEmpty() || dst.isEmpty()) {
            return ToolExecutionResult(false, "Parameters 'source' and 'destination' virtual paths are required.")
        }
        val mode = args.optString("mode", "move")
        val overwrite = args.optBoolean("overwrite", false)
        return vfs.moveOrCopy(src, dst, mode, overwrite, source).fold(
            onSuccess = { ToolExecutionResult(true, it.toString(2)) },
            onFailure = { ToolExecutionResult(false, it.localizedMessage ?: "VFS move/copy failed.") }
        )
    }

    fun vfsSnapshot(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val action = args.optString("action", "list").trim().lowercase()
        return when (action) {
            "list" -> {
                val state = vfs.refreshTelemetry()
                val arr = JSONArray()
                state.snapshots.forEach { s ->
                    arr.put(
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
                ToolExecutionResult(true, JSONObject().put("count", arr.length()).put("snapshots", arr).toString(2))
            }
            "create" -> {
                val path = args.optString("path", SandboxedVfsService.MOUNT_PROJECTS)
                val label = args.optString("label", "")
                vfs.createSnapshot(path, label, source).fold(
                    onSuccess = { s ->
                        val obj = JSONObject().apply {
                            put("status", "snapshot_created")
                            put("snapshot_id", s.snapshotId)
                            put("label", s.label)
                            put("source_virtual_path", s.sourceVirtualPath)
                            put("file_count", s.fileCount)
                            put("size_bytes", s.sizeBytes)
                            put("sha256", s.sha256)
                        }
                        ToolExecutionResult(true, obj.toString(2))
                    },
                    onFailure = { ToolExecutionResult(false, it.localizedMessage ?: "Failed to create snapshot.") }
                )
            }
            "restore" -> {
                val snapId = args.optString("snapshot_id", "").trim()
                val targetPath = args.optString("target_path", "").ifBlank { null }
                vfs.restoreSnapshot(snapId, targetPath, source).fold(
                    onSuccess = { ToolExecutionResult(true, it.toString(2)) },
                    onFailure = { ToolExecutionResult(false, it.localizedMessage ?: "Failed to restore snapshot.") }
                )
            }
            "delete" -> {
                val snapId = args.optString("snapshot_id", "").trim()
                vfs.deleteSnapshot(snapId, source).fold(
                    onSuccess = { ToolExecutionResult(true, JSONObject().put("deleted", it).put("snapshot_id", snapId).toString(2)) },
                    onFailure = { ToolExecutionResult(false, it.localizedMessage ?: "Failed to delete snapshot.") }
                )
            }
            else -> ToolExecutionResult(false, "Unknown action '$action'. Use list, create, restore, or delete.")
        }
    }

    fun vfsBatchWrite(args: JSONObject, source: String = "MCP Client"): ToolExecutionResult {
        val basePath = args.optString("base_path", SandboxedVfsService.MOUNT_PROJECTS).ifBlank { SandboxedVfsService.MOUNT_PROJECTS }
        val filesList = mutableListOf<Pair<String, String>>()
        args.optJSONArray("files")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rel = obj.optString("path", "").trim()
                if (rel.isNotEmpty()) {
                    filesList.add(rel to obj.optString("content", ""))
                }
            }
        }
        return vfs.batchWrite(filesList, basePath, source).fold(
            onSuccess = { ToolExecutionResult(true, it.toString(2)) },
            onFailure = { ToolExecutionResult(false, it.localizedMessage ?: "Batch write failed.") }
        )
    }

    fun exportProjectZip(args: JSONObject): ToolExecutionResult {
        val rawPath = args.optString("path", "").trim()
        val saveToDownloads = args.optBoolean("save_to_downloads", true)
        val source = resolveSafePath(rawPath).getOrElse {
            return ToolExecutionResult(false, it.localizedMessage ?: "Invalid path.")
        }
        if (!source.exists()) {
            return ToolExecutionResult(false, "Path to export does not exist: '${rawPath.ifBlank { "." }}'")
        }

        val baseName = args.optString("archive_name", "")
            .trim()
            .ifBlank { if (source == workspaceRoot) "remote-mcp-workspace" else source.name }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .removeSuffix(".zip")
            .ifBlank { "project" }
        val zipFileName = "$baseName.zip"

        val tempZip = File(context.cacheDir, "export_${System.currentTimeMillis()}_$zipFileName")
        var filesArchived = 0
        var totalRawBytes = 0L

        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                fun addFile(file: File, entryPrefix: String) {
                    if (file.isDirectory) {
                        val children = file.listFiles().orEmpty()
                        if (children.isEmpty() && entryPrefix.isNotEmpty()) {
                            zos.putNextEntry(ZipEntry("$entryPrefix/"))
                            zos.closeEntry()
                        } else {
                            children.sortedBy { it.name.lowercase() }.forEach { child ->
                                val nextPrefix = if (entryPrefix.isEmpty()) child.name else "$entryPrefix/${child.name}"
                                addFile(child, nextPrefix)
                            }
                        }
                    } else if (file.isFile) {
                        totalRawBytes += file.length()
                        if (totalRawBytes > MAX_ZIP_BYTES) {
                            throw IllegalStateException("Project exceeds 50 MB export archive limit.")
                        }
                        zos.putNextEntry(ZipEntry(entryPrefix.ifEmpty { file.name }))
                        FileInputStream(file).use { it.copyTo(zos) }
                        zos.closeEntry()
                        filesArchived++
                    }
                }
                addFile(source, if (source == workspaceRoot) "" else source.name)
            }

            val zipSize = tempZip.length()
            if (saveToDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, zipFileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/RemoteMCP")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return ToolExecutionResult(false, "Failed to create Downloads entry for '$zipFileName'.")
                resolver.openOutputStream(uri)?.use { out: OutputStream ->
                    FileInputStream(tempZip).use { it.copyTo(out) }
                } ?: return ToolExecutionResult(false, "Failed to open output stream for '$zipFileName'.")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                val payload = JSONObject().apply {
                    put("status", "exported")
                    put("zip_name", zipFileName)
                    put("files_archived", filesArchived)
                    put("size_bytes", zipSize)
                    put("saved_location", "Downloads/RemoteMCP/$zipFileName")
                    put("content_uri", uri.toString())
                }
                return ToolExecutionResult(true, payload.toString(2))
            } else {
                val exportsDir = File(workspaceRoot, "_exports").apply { mkdirs() }
                val dest = File(exportsDir, zipFileName)
                tempZip.copyTo(dest, overwrite = true)
                val payload = JSONObject().apply {
                    put("status", "exported")
                    put("zip_name", zipFileName)
                    put("files_archived", filesArchived)
                    put("size_bytes", zipSize)
                    put("saved_location", relativePathOf(dest))
                    put("absolute_path", dest.absolutePath)
                }
                return ToolExecutionResult(true, payload.toString(2))
            }
        } catch (e: Exception) {
            return ToolExecutionResult(false, "Export failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        } finally {
            runCatching { tempZip.delete() }
        }
    }

    private fun buildTemplateFiles(projectName: String, template: String): Map<String, String> = when (template) {
        "web_app" -> linkedMapOf(
            "README.md" to "# $projectName\n\nWeb app project created on-device via Remote MCP.\n",
            "index.html" to """<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>$projectName</title>
  <link rel="stylesheet" href="styles.css" />
</head>
<body>
  <main class="container">
    <h1>$projectName</h1>
    <p id="status">Ready on Android Remote MCP.</p>
    <button id="actionBtn">Tap Me</button>
  </main>
  <script src="app.js"></script>
</body>
</html>
""",
            "styles.css" to """body { font-family: system-ui, sans-serif; margin: 0; padding: 2rem; background: #0f172a; color: #e2e8f0; }
.container { max-width: 640px; margin: 0 auto; background: #1e293b; padding: 1.5rem; border-radius: 16px; }
button { background: #38bdf8; color: #0f172a; border: 0; padding: 0.75rem 1.25rem; border-radius: 10px; font-weight: 700; cursor: pointer; }
""",
            "app.js" to """let clicks = 0;
document.getElementById('actionBtn').addEventListener('click', () => {
  clicks += 1;
  document.getElementById('status').textContent = `Clicked ${'$'}{clicks} time(s).`;
});
"""
        )

        "android_kotlin" -> {
            val pkgSegment = projectName.lowercase().replace(Regex("[^a-z0-9]"), "").ifEmpty { "myapp" }
            linkedMapOf(
                "README.md" to "# $projectName\n\nAndroid Kotlin Compose project scaffolded via Remote MCP.\n",
                "settings.gradle.kts" to """rootProject.name = "$projectName"
include(":app")
""",
                "app/build.gradle.kts" to """plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.$pkgSegment"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.$pkgSegment"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    buildFeatures { compose = true }
}
""",
                "app/src/main/java/com/example/$pkgSegment/MainActivity.kt" to """package com.example.$pkgSegment

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface {
                    Text("Hello from $projectName!")
                }
            }
        }
    }
}
"""
            )
        }

        "python_cli" -> linkedMapOf(
            "README.md" to "# $projectName\n\nPython CLI project scaffolded via Remote MCP.\n",
            "requirements.txt" to "",
            "main.py" to """#!/usr/bin/env python3
import argparse

def main():
    parser = argparse.ArgumentParser(description="$projectName CLI")
    parser.add_argument("--name", default="World", help="Name to greet")
    args = parser.parse_args()
    print(f"Hello, {args.name} from $projectName!")

if __name__ == "__main__":
    main()
"""
        )

        "node_express" -> linkedMapOf(
            "README.md" to "# $projectName\n\nNode.js Express project scaffolded via Remote MCP.\n",
            "package.json" to """{
  "name": "$projectName",
  "version": "1.0.0",
  "type": "module",
  "scripts": {
    "start": "node src/index.js"
  },
  "dependencies": {
    "express": "^4.21.0"
  }
}
""",
            "src/index.js" to """import express from 'express';

const app = express();
const PORT = process.env.PORT || 3000;

app.get('/health', (_req, res) => {
  res.json({ status: 'ok', app: '$projectName' });
});

app.listen(PORT, () => {
  console.log('$projectName listening on port', PORT);
});
"""
        )

        else -> linkedMapOf(
            "README.md" to "# $projectName\n\nProject workspace initialized via Remote MCP.\n"
        )
    }

    private fun measureTree(file: File): Pair<Int, Long> {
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

    private fun countOccurrences(haystack: String, needle: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            val found = haystack.indexOf(needle, idx)
            if (found < 0) break
            count++
            idx = found + needle.length
        }
        return count
    }

    private fun looksBinary(file: File): Boolean {
        return runCatching {
            FileInputStream(file).use { fis ->
                val buf = ByteArray(1024)
                val read = fis.read(buf)
                if (read <= 0) return false
                for (i in 0 until read) {
                    if (buf[i].toInt() == 0) return true
                }
                false
            }
        }.getOrDefault(true)
    }
}
