package com.example.mcp

import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.data.AppStateRegistry
import com.example.service.RemoteControlAccessibilityService
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Play-Policy-compliant unified phone-wide search engine for Remote MCP clients
 * (Claude, ChatGPT Connectors, Cursor, Gemini CLI) and the built-in AI Agent.
 *
 * Searches across:
 * 1. Installed Android apps & APKs (metadata, permissions, components, and archive entries)
 * 2. User-mounted phone storage folders via Android Storage Access Framework (SAF / OpenDocumentTree)
 * 3. Sandboxed VFS workspace projects (/projects, /scratch, /exports, /snapshots)
 * 4. Active device notifications
 * 5. Live Android screen UI hierarchy (when Accessibility is enabled)
 * 6. Device clipboard
 */
class DeviceSearchManager(
    private val context: Context,
    private val workspaceFiles: WorkspaceFileManager
) {
    companion object {
        private const val MAX_SAF_DEPTH = 6
        private const val MAX_SAF_NODES_SCANNED = 900
        private const val MAX_TEXT_READ_BYTES = 192 * 1024
        private const val MAX_CONTENT_SCAN_BYTES = 256 * 1024L
        private val TEXT_MIME_PREFIXES = listOf("text/", "application/json", "application/xml", "application/javascript")
        private val TEXT_EXTS = setOf(
            "txt", "md", "json", "xml", "kt", "java", "js", "ts", "tsx", "py", "html", "css",
            "csv", "log", "yml", "yaml", "toml", "properties", "gradle", "sh", "sql", "ini", "cfg"
        )
    }

    val apkInspector = ApkInspectorEngine(context, workspaceFiles)

    // ==================== STANDARD MCP CONNECTOR SEARCH & FETCH ====================

    /**
     * Standard MCP Connector `search` tool (Claude / ChatGPT Connectors compatible).
     * Returns structured results with fetchable IDs (`apk:`, `saf:`, `vfs:`, `notif:`, `screen:`, `clipboard:`).
     */
    fun mcpConnectorSearch(args: JSONObject): ToolExecutionResult {
        val query = args.optString("query", "").trim()
        if (query.isEmpty()) {
            return ToolExecutionResult(false, "Parameter 'query' is required.")
        }
        val maxResults = args.optInt("max_results", 25).coerceIn(1, 80)
        val unified = buildUnifiedSearchJson(
            query = query,
            namePattern = "",
            scopes = setOf("apks", "storage", "vfs", "notifications", "screen", "clipboard"),
            searchInsideApks = query.contains(".") || query.contains("/") || query.length >= 3,
            searchFileContents = true,
            maxResultsPerScope = (maxResults / 2).coerceIn(8, 25)
        )

        val flatResults = JSONArray()
        fun push(id: String, title: String, snippet: String, source: String) {
            if (flatResults.length() >= maxResults) return
            flatResults.put(
                JSONObject().apply {
                    put("id", id)
                    put("title", title)
                    put("url", "android://phone/$id")
                    put("snippet", snippet)
                    put("source", source)
                }
            )
        }

        unified.optJSONArray("apks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                push(
                    id = obj.optString("id"),
                    title = "${obj.optString("app_name")} (${obj.optString("package_name")})",
                    snippet = "APK v${obj.optString("version_name")} • ${obj.optLong("apk_size_bytes") / 1024} KB • matched=${obj.optJSONArray("matched_by")}",
                    source = "installed_apk"
                )
            }
        }
        unified.optJSONArray("phone_storage")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                push(
                    id = obj.optString("id"),
                    title = "${obj.optString("folder")}/${obj.optString("relative_path")}",
                    snippet = obj.optString("snippet").ifBlank {
                        "${obj.optString("mime_type")} • ${obj.optLong("size_bytes")} bytes"
                    },
                    source = "phone_storage"
                )
            }
        }
        unified.optJSONArray("vfs_files")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val path = obj.optString("path")
                push(
                    id = "vfs:$path",
                    title = path,
                    snippet = obj.optString("snippet").ifBlank { "${obj.optLong("size_bytes")} bytes" },
                    source = "vfs_workspace"
                )
            }
        }
        unified.optJSONArray("notifications")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                push(
                    id = obj.optString("id"),
                    title = "${obj.optString("app_name")}: ${obj.optString("title")}",
                    snippet = obj.optString("text"),
                    source = "notification"
                )
            }
        }
        unified.optJSONArray("screen_nodes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                push(
                    id = obj.optString("id"),
                    title = "Screen UI ${obj.optString("ref_id")}: ${obj.optString("text")}",
                    snippet = "Center [${obj.optInt("x")},${obj.optInt("y")}] • ${obj.optString("view_id")}",
                    source = "live_screen"
                )
            }
        }
        unified.optJSONObject("clipboard")?.let { clip ->
            push(
                id = "clipboard:current",
                title = "Device Clipboard",
                snippet = clip.optString("snippet"),
                source = "clipboard"
            )
        }

        val response = JSONObject().apply {
            put("query", query)
            put("total_results", flatResults.length())
            put("mounted_phone_folders", unified.optInt("mounted_phone_folders"))
            put("mounted_phone_files", AppStateRegistry.config.value.mountedPhoneFiles.size)
            put("results", flatResults)
            if (unified.optInt("mounted_phone_folders") == 0 && AppStateRegistry.config.value.mountedPhoneFiles.isEmpty()) {
                put(
                    "tip",
                    "To search files or APKs inside Downloads (Android 11+ blocks mounting the root Downloads folder), ask the user to tap 'Pick Files / APKs' or 'Mount Subfolder' on the Remote MCP Control Dashboard."
                )
            }
        }
        return ToolExecutionResult(true, response.toString(2))
    }

    /**
     * Standard MCP Connector `fetch` tool: fetches complete contents/metadata for any item ID
     * returned by `search` or `search_phone`.
     */
    fun mcpConnectorFetch(args: JSONObject): ToolExecutionResult {
        val id = args.optString("id", "").trim()
        if (id.isEmpty()) return ToolExecutionResult(false, "Parameter 'id' is required.")

        return when {
            id.startsWith("apk:") -> {
                val pkg = id.removePrefix("apk:")
                apkInspector.inspectApk(JSONObject().put("package_name", pkg))
            }
            id.startsWith("saf:") -> {
                val uri = id.removePrefix("saf:")
                readPhoneFile(JSONObject().put("content_uri", uri))
            }
            id.startsWith("bridge:") -> {
                readPhoneFile(JSONObject().put("content_uri", id))
            }
            id.startsWith("vfs:") -> {
                val path = id.removePrefix("vfs:")
                workspaceFiles.readFile(JSONObject().put("path", path))
            }
            id.startsWith("notif:") -> {
                val key = id.removePrefix("notif:")
                val notif = AppStateRegistry.activeNotifications.value.firstOrNull { it.key == key }
                    ?: return ToolExecutionResult(false, "Notification '$key' is no longer active.")
                val json = JSONObject().apply {
                    put("id", id)
                    put("app_name", notif.appName)
                    put("package_name", notif.packageName)
                    put("title", notif.title)
                    put("text", notif.text)
                    put("posted_at_ms", notif.postTime)
                }
                ToolExecutionResult(true, json.toString(2))
            }
            id.startsWith("screen:") -> {
                val refId = id.removePrefix("screen:")
                val svc = RemoteControlAccessibilityService.instance
                    ?: return ToolExecutionResult(false, "Accessibility Service is not connected.")
                val details = svc.inspectNode(target = refId)
                    ?: return ToolExecutionResult(false, "Screen node '$refId' is no longer visible.")
                ToolExecutionResult(true, com.example.service.AccessibilityNodeInspector.formatInspectionJson(details))
            }
            id == "clipboard:current" -> {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                ToolExecutionResult(true, JSONObject().put("id", id).put("text", text).toString(2))
            }
            else -> ToolExecutionResult(
                false,
                "Unsupported fetch ID '$id'. Expected prefix apk:, saf:, vfs:, notif:, screen:, or clipboard:current."
            )
        }
    }

    // ==================== UNIFIED PHONE SEARCH ====================

    fun searchPhone(args: JSONObject): ToolExecutionResult {
        val query = args.optString("query", "").trim()
        val namePattern = args.optString("name_pattern", "").trim()
        if (query.isEmpty() && namePattern.isEmpty()) {
            return ToolExecutionResult(false, "Provide 'query' and/or 'name_pattern' to search the phone.")
        }
        val scopesRaw = args.optJSONArray("scopes")
        val scopes = if (scopesRaw != null && scopesRaw.length() > 0) {
            buildSet {
                for (i in 0 until scopesRaw.length()) {
                    val s = scopesRaw.optString(i).trim().lowercase()
                    if (s == "all") {
                        addAll(listOf("apks", "storage", "vfs", "notifications", "screen", "clipboard"))
                    } else if (s.isNotEmpty()) {
                        add(s)
                    }
                }
            }
        } else {
            setOf("apks", "storage", "vfs", "notifications", "screen", "clipboard")
        }

        val searchInsideApks = args.optBoolean("search_inside_apks", false)
        val searchFileContents = args.optBoolean("search_file_contents", true)
        val maxPerScope = args.optInt("max_results_per_scope", 25).coerceIn(1, 80)

        val result = buildUnifiedSearchJson(
            query = query,
            namePattern = namePattern,
            scopes = scopes,
            searchInsideApks = searchInsideApks,
            searchFileContents = searchFileContents,
            maxResultsPerScope = maxPerScope
        )
        return ToolExecutionResult(true, result.toString(2))
    }

    private fun buildUnifiedSearchJson(
        query: String,
        namePattern: String,
        scopes: Set<String>,
        searchInsideApks: Boolean,
        searchFileContents: Boolean,
        maxResultsPerScope: Int
    ): JSONObject {
        val mountedFolders = AppStateRegistry.config.value.mountedPhoneFolders
        val payload = JSONObject().apply {
            put("query", query)
            put("name_pattern", namePattern)
            put("scopes", JSONArray(scopes.toList()))
            put("mounted_phone_folders", mountedFolders.size)
        }

        // 1. Installed Apps & APKs
        if ("apks" in scopes) {
            val apkRes = apkInspector.searchInstalledApks(
                query = query,
                entryPattern = namePattern,
                searchInsideArchive = searchInsideApks,
                maxResults = maxResultsPerScope
            )
            payload.put("apks", apkRes.optJSONArray("apks") ?: JSONArray())
            payload.put("visible_installed_apps_total", apkRes.optInt("total_visible_apps"))
        }

        // 2. User-Mounted Phone Storage Folders (SAF)
        if ("storage" in scopes) {
            val safMatches = searchMountedFoldersInternal(
                folderFilter = "",
                query = query,
                namePattern = namePattern,
                searchContents = searchFileContents,
                maxResults = maxResultsPerScope
            )
            payload.put("phone_storage", safMatches.first)
            payload.put("phone_storage_files_scanned", safMatches.second)
        }

        // 3. Sandboxed VFS Workspace Files
        if ("vfs" in scopes) {
            val vfsMatches = JSONArray()
            val vfsArgs = JSONObject().apply {
                if (query.isNotEmpty()) put("query", query)
                if (namePattern.isNotEmpty()) put("name_pattern", namePattern)
                put("max_results", maxResultsPerScope)
            }
            val res = workspaceFiles.searchFiles(vfsArgs)
            if (res.success) {
                runCatching {
                    val obj = JSONObject(res.text)
                    val arr = obj.optJSONArray("matches")
                    if (arr != null) {
                        for (i in 0 until arr.length()) vfsMatches.put(arr.get(i))
                    }
                }
            }
            // Also do filename search if only query was passed so files named after the query appear too
            if (query.isNotEmpty() && namePattern.isEmpty() && vfsMatches.length() < maxResultsPerScope) {
                val nameRes = workspaceFiles.searchFiles(
                    JSONObject().put("name_pattern", "*$query*").put("max_results", maxResultsPerScope)
                )
                if (nameRes.success) {
                    runCatching {
                        val arr = JSONObject(nameRes.text).optJSONArray("matches")
                        val existing = (0 until vfsMatches.length())
                            .mapNotNull { vfsMatches.optJSONObject(it)?.optString("path") }
                            .toMutableSet()
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val p = item.optString("path")
                                if (p.isNotEmpty() && p !in existing && vfsMatches.length() < maxResultsPerScope) {
                                    existing.add(p)
                                    vfsMatches.put(item)
                                }
                            }
                        }
                    }
                }
            }
            payload.put("vfs_files", vfsMatches)
        }

        // 4. Active Notifications
        if ("notifications" in scopes && query.isNotEmpty()) {
            val q = query.lowercase()
            val notifArr = JSONArray()
            AppStateRegistry.activeNotifications.value
                .filter {
                    it.title.lowercase().contains(q) ||
                        it.text.lowercase().contains(q) ||
                        it.appName.lowercase().contains(q) ||
                        it.packageName.lowercase().contains(q)
                }
                .take(maxResultsPerScope)
                .forEach { n ->
                    notifArr.put(
                        JSONObject().apply {
                            put("id", "notif:${n.key}")
                            put("app_name", n.appName)
                            put("package_name", n.packageName)
                            put("title", n.title)
                            put("text", n.text.take(200))
                        }
                    )
                }
            payload.put("notifications", notifArr)
        }

        // 5. Live Screen UI Nodes
        if ("screen" in scopes && query.isNotEmpty()) {
            val screenArr = JSONArray()
            val svc = RemoteControlAccessibilityService.instance
            if (svc != null) {
                svc.findNodes(textQuery = query, viewIdQuery = "").take(maxResultsPerScope).forEach { node ->
                    screenArr.put(
                        JSONObject().apply {
                            put("id", "screen:${node.refId}")
                            put("ref_id", node.refId)
                            put("text", node.text.ifBlank { node.contentDesc })
                            put("view_id", node.viewId)
                            put("x", node.centerX)
                            put("y", node.centerY)
                        }
                    )
                }
            }
            payload.put("screen_nodes", screenArr)
        }

        // 6. Clipboard
        if ("clipboard" in scopes && query.isNotEmpty()) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                if (clipText.isNotBlank() && clipText.lowercase().contains(query.lowercase())) {
                    payload.put(
                        "clipboard",
                        JSONObject().put("id", "clipboard:current").put("snippet", clipText.take(240))
                    )
                }
            }
        }

        return payload
    }

    // ==================== APK SEARCH & INSPECTION ====================

    fun searchApks(args: JSONObject): ToolExecutionResult {
        val query = args.optString("query", "").trim()
        val entryPattern = args.optString("entry_pattern", "").trim()
        val searchInside = args.optBoolean("search_inside_archive", false)
        val maxResults = args.optInt("max_results", 40).coerceIn(1, 100)

        val installedResult = apkInspector.searchInstalledApks(
            query = query,
            entryPattern = entryPattern,
            searchInsideArchive = searchInside,
            maxResults = maxResults
        )

        // Also search for standalone .apk files in mounted phone storage folders and VFS
        val storageApks = searchMountedFoldersInternal(
            folderFilter = "",
            query = query,
            namePattern = "*.apk",
            searchContents = false,
            maxResults = 30
        ).first
        installedResult.put("storage_apk_files", storageApks)

        return ToolExecutionResult(true, installedResult.toString(2))
    }

    fun inspectApk(args: JSONObject): ToolExecutionResult = apkInspector.inspectApk(args)

    // ==================== SAF MOUNTED PHONE FOLDERS ====================

    fun listPhoneFolders(): ToolExecutionResult {
        val cfg = AppStateRegistry.config.value
        val folders = cfg.mountedPhoneFolders
        val files = cfg.mountedPhoneFiles
        val persistedUris = context.contentResolver.persistedUriPermissions.map { it.uri.toString() }.toSet()
        val folderArr = JSONArray()
        folders.forEach { folder ->
            folderArr.put(
                JSONObject().apply {
                    put("display_name", folder.displayName)
                    put("tree_uri", folder.uri)
                    put("has_read_permission", folder.uri in persistedUris)
                    put("added_at_ms", folder.addedAtMs)
                }
            )
        }
        val fileArr = JSONArray()
        val cachedBridgeNames = hashSetOf<String>()
        files.forEach { file ->
            val cachedFile = file.cachedBridgeFileName.takeIf { it.isNotBlank() }
                ?.let { DownloadsBridgeHelper.resolveBridgeFileSafe(context, it) }
            if (cachedFile != null) cachedBridgeNames.add(cachedFile.name)
            fileArr.put(
                JSONObject().apply {
                    put("id", if (file.uri.startsWith("bridge:")) file.uri else "saf:${file.uri}")
                    put("display_name", file.displayName)
                    put("content_uri", file.uri)
                    put("mime_type", file.mimeType)
                    put("size_bytes", cachedFile?.length() ?: file.sizeBytes)
                    put("cached_in_vault", cachedFile != null)
                    put("has_read_permission", (file.uri in persistedUris) || (cachedFile != null))
                }
            )
        }
        val bridgeFiles = DownloadsBridgeHelper.listBridgeFiles(context)
            .filterNot { it.name in cachedBridgeNames }
        val bridgeArr = JSONArray()
        bridgeFiles.forEach { file ->
            bridgeArr.put(
                JSONObject().apply {
                    put("id", "bridge:${file.name}")
                    put("display_name", file.name)
                    put("content_uri", "bridge:${file.name}")
                    put("size_bytes", file.length())
                    put("has_read_permission", true)
                }
            )
        }
        val payload = JSONObject().apply {
            put("mounted_count", folderArr.length())
            put("mounted_files_count", fileArr.length())
            put("shared_bridge_files_count", bridgeArr.length())
            put("safe_downloads_subfolder", "Download/${DownloadsBridgeHelper.SAFE_DOWNLOADS_SUBFOLDER}")
            put("folders", folderArr)
            put("mounted_files", fileArr)
            put("shared_bridge_files", bridgeArr)
            if (folderArr.length() == 0 && fileArr.length() == 0 && bridgeArr.length() == 0) {
                put(
                    "setup_hint",
                    "Tap 'Allow Downloads (1-Tap)' on the Remote MCP Control Dashboard to mount Download/${DownloadsBridgeHelper.SAFE_DOWNLOADS_SUBFOLDER} with zero security warning, tap 'Pick Files / APKs' to select items inside Downloads, or use Android Share -> Remote MCP from any app."
                )
            }
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun searchPhoneStorage(args: JSONObject): ToolExecutionResult {
        val folderFilter = args.optString("folder", "").trim()
        val query = args.optString("query", "").trim()
        val namePattern = args.optString("name_pattern", "").trim()
        val searchContents = args.optBoolean("search_contents", true)
        val maxResults = args.optInt("max_results", 50).coerceIn(1, 150)

        val cfg = AppStateRegistry.config.value
        val (matches, scanned) = searchMountedFoldersInternal(
            folderFilter = folderFilter,
            query = query,
            namePattern = namePattern,
            searchContents = searchContents,
            maxResults = maxResults
        )
        val payload = JSONObject().apply {
            put("query", query)
            put("name_pattern", namePattern)
            put("mounted_folders", cfg.mountedPhoneFolders.size)
            put("mounted_files", cfg.mountedPhoneFiles.size)
            put("files_scanned", scanned)
            put("match_count", matches.length())
            put("matches", matches)
            if (matches.length() == 0 && cfg.mountedPhoneFolders.isEmpty() && cfg.mountedPhoneFiles.isEmpty()) {
                put(
                    "message",
                    "No phone files or subfolders are mounted yet. Android 11+ blocks mounting the root Downloads folder; tap 'Pick Files / APKs' on the Remote MCP Control Dashboard to select files/APKs directly from Downloads, or mount a subfolder."
                )
            }
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun readPhoneFile(args: JSONObject): ToolExecutionResult {
        val uriStr = args.optString("content_uri", "").trim()
        if (uriStr.isEmpty()) return ToolExecutionResult(false, "Parameter 'content_uri' is required.")

        // Support durable files imported via Android Share Sheet ("Share -> Remote MCP")
        if (uriStr.startsWith("bridge:")) {
            val fileName = uriStr.removePrefix("bridge:").trim()
            val bridgeDir = DownloadsBridgeHelper.getSharedBridgeDir(context).canonicalFile
            val target = File(bridgeDir, fileName).canonicalFile
            if (!target.path.startsWith(bridgeDir.path + File.separator) || !target.isFile) {
                return ToolExecutionResult(false, "Shared bridge file '$fileName' not found.")
            }
            if (target.name.lowercase().endsWith(".apk")) {
                return apkInspector.inspectApk(
                    JSONObject()
                        .put("content_uri", Uri.fromFile(target).toString())
                        .put("entry_query", args.optString("entry_query", ""))
                        .put("max_entries", args.optInt("max_entries", 80))
                )
            }
            val maxBytes = args.optInt("max_bytes", MAX_TEXT_READ_BYTES).coerceIn(1024, MAX_TEXT_READ_BYTES)
            val rawBytes = runCatching {
                target.inputStream().use { stream ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (total < maxBytes) {
                        val r = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        total += r
                    }
                    out.toByteArray()
                }
            }.getOrNull() ?: return ToolExecutionResult(false, "Unable to read shared file '${target.name}'.")
            val isBinary = rawBytes.take(512).any { it == 0.toByte() }
            val payload = JSONObject().apply {
                put("id", "bridge:${target.name}")
                put("content_uri", "bridge:${target.name}")
                put("display_name", target.name)
                put("size_bytes", target.length())
                if (isBinary) {
                    put("is_binary", true)
                    put("content", "[Binary file (${rawBytes.size} bytes read). Metadata retrieved cleanly.]")
                } else {
                    put("is_binary", false)
                    put("content", String(rawBytes, Charsets.UTF_8))
                    if (target.length() > rawBytes.size) put("truncated", true)
                }
            }
            return ToolExecutionResult(true, payload.toString(2))
        }

        val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
            ?: return ToolExecutionResult(false, "Invalid content_uri: $uriStr")

        val matchedMounted = AppStateRegistry.config.value.mountedPhoneFiles.firstOrNull {
            it.uri == uriStr || it.displayName == uriStr
        }
        val cachedFallbackFile = matchedMounted?.cachedBridgeFileName
            ?.takeIf { it.isNotBlank() }
            ?.let { DownloadsBridgeHelper.resolveBridgeFileSafe(context, it) }

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        var displayName = matchedMounted?.displayName?.ifBlank { null } ?: uri.lastPathSegment.orEmpty()
        var mimeType = matchedMounted?.mimeType?.ifBlank { null } ?: context.contentResolver.getType(uri).orEmpty()
        var sizeBytes = cachedFallbackFile?.length() ?: matchedMounted?.sizeBytes?.takeIf { it > 0L } ?: -1L

        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    displayName = c.getString(0) ?: displayName
                    mimeType = c.getString(1) ?: mimeType
                    sizeBytes = c.getLong(2)
                }
            }
        }

        // If it's an APK file, inspect its archive contents directly (preferring durable vault copy if present)
        if (displayName.lowercase().endsWith(".apk") || mimeType == "application/vnd.android.package-archive") {
            val apkTargetUri = if (cachedFallbackFile != null && cachedFallbackFile.isFile) {
                Uri.fromFile(cachedFallbackFile).toString()
            } else {
                uriStr
            }
            return apkInspector.inspectApk(
                JSONObject()
                    .put("content_uri", apkTargetUri)
                    .put("entry_query", args.optString("entry_query", ""))
                    .put("max_entries", args.optInt("max_entries", 80))
            )
        }

        val maxBytes = args.optInt("max_bytes", MAX_TEXT_READ_BYTES).coerceIn(1024, MAX_TEXT_READ_BYTES)
        var readSource = "saf_live"
        val liveBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (total < maxBytes) {
                    val r = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    total += r
                }
                out.toByteArray()
            }
        }.getOrNull()

        val rawBytes = liveBytes ?: if (cachedFallbackFile != null && cachedFallbackFile.isFile) {
            readSource = "downloads_vault_cache"
            runCatching {
                cachedFallbackFile.inputStream().use { stream ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0
                    while (total < maxBytes) {
                        val r = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (r <= 0) break
                        out.write(buf, 0, r)
                        total += r
                    }
                    out.toByteArray()
                }
            }.getOrNull()
        } else {
            null
        } ?: return ToolExecutionResult(
            false,
            "Unable to open '$displayName'. Re-pick it from Downloads or Share -> Remote MCP to cache its data in the Downloads Vault."
        )

        val isBinary = rawBytes.take(512).any { it == 0.toByte() }
        val effectiveSize = if (sizeBytes >= 0) sizeBytes else rawBytes.size.toLong()
        val payload = JSONObject().apply {
            put("id", "saf:$uriStr")
            put("content_uri", uriStr)
            put("display_name", displayName)
            put("mime_type", mimeType)
            put("size_bytes", effectiveSize)
            put("source", readSource)
            if (isBinary) {
                put("is_binary", true)
                put("content", "[Binary file (${rawBytes.size} bytes read). Metadata retrieved cleanly.]")
            } else {
                put("is_binary", false)
                put("content", String(rawBytes, Charsets.UTF_8))
                if (effectiveSize > rawBytes.size) put("truncated", true)
            }
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun getSearchSourcesSummary(): ToolExecutionResult {
        val mounted = AppStateRegistry.config.value.mountedPhoneFolders
        val visibleApps = apkInspector.listVisibleInstalledApps()
        val payload = JSONObject().apply {
            put("installed_visible_apks", visibleApps.size)
            put("mounted_phone_folders", mounted.size)
            put("mounted_folder_names", JSONArray(mounted.map { it.displayName }))
            put("active_notifications", AppStateRegistry.activeNotifications.value.size)
            put("accessibility_connected", AppStateRegistry.accessibilityConnected.value)
            put("tools", JSONArray(listOf("search", "fetch", "search_phone", "search_apks", "inspect_apk", "list_phone_folders", "search_phone_storage", "read_phone_file", "search_files")))
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    private fun searchMountedFoldersInternal(
        folderFilter: String,
        query: String,
        namePattern: String,
        searchContents: Boolean,
        maxResults: Int
    ): Pair<JSONArray, Int> {
        val cfg = AppStateRegistry.config.value
        val folders = cfg.mountedPhoneFolders.filter {
            folderFilter.isEmpty() || it.displayName.lowercase().contains(folderFilter.lowercase())
        }
        val mountedFiles = cfg.mountedPhoneFiles
        val matches = JSONArray()
        val seenUris = hashSetOf<String>()
        var scanned = 0

        val qLower = query.lowercase()
        val nameRegex = if (namePattern.isNotEmpty()) {
            val escaped = Regex.escape(namePattern).replace("\\*", ".*").replace("\\?", ".")
            Regex(escaped, RegexOption.IGNORE_CASE)
        } else null

        // 1. Search individual user-picked & cached Downloads Vault files
        val coveredBridgeFiles = hashSetOf<String>()
        if (folderFilter.isEmpty() || "picked".contains(folderFilter.lowercase()) || "downloads".contains(folderFilter.lowercase())) {
            for (file in mountedFiles) {
                if (matches.length() >= maxResults) break
                val cachedLocal = file.cachedBridgeFileName.takeIf { it.isNotBlank() }
                    ?.let { DownloadsBridgeHelper.resolveBridgeFileSafe(context, it) }
                if (cachedLocal != null) coveredBridgeFiles.add(cachedLocal.name)
                val docUri = runCatching { Uri.parse(file.uri) }.getOrNull()
                if (docUri == null && cachedLocal == null) continue
                scanned++
                if (nameRegex != null && !nameRegex.containsMatchIn(file.displayName)) continue

                val effectiveSize = cachedLocal?.length() ?: file.sizeBytes
                val nameHit = qLower.isEmpty() || file.displayName.lowercase().contains(qLower)
                var snippet = ""
                var contentHit = false
                if (!nameHit && searchContents && qLower.isNotEmpty() &&
                    isSearchableTextFile(file.displayName, file.mimeType, effectiveSize.coerceAtLeast(1L))
                ) {
                    snippet = if (cachedLocal != null) {
                        searchLocalFileTextSnippet(cachedLocal, qLower)
                    } else if (docUri != null) {
                        searchDocumentTextSnippet(docUri, qLower)
                    } else {
                        ""
                    }
                    contentHit = snippet.isNotEmpty()
                }
                if (nameHit || contentHit) {
                    seenUris.add(file.uri)
                    val isBridgePrimary = file.uri.startsWith("bridge:")
                    matches.put(
                        JSONObject().apply {
                            put("id", if (isBridgePrimary) file.uri else "saf:${file.uri}")
                            put("folder", if (cachedLocal != null) "Downloads Vault" else "Picked Files")
                            put("name", file.displayName)
                            put("relative_path", file.displayName)
                            put("mime_type", file.mimeType)
                            put("size_bytes", effectiveSize)
                            put("content_uri", file.uri)
                            put("cached_in_vault", cachedLocal != null)
                            if (snippet.isNotEmpty()) put("snippet", snippet)
                        }
                    )
                }
            }
        }

        // 1b. Search any remaining Share-to-Claude downloads_bridge files not already listed above
        if (folderFilter.isEmpty() || "downloads".contains(folderFilter.lowercase()) || "shared".contains(folderFilter.lowercase())) {
            val bridgeFiles = DownloadsBridgeHelper.listBridgeFiles(context)
                .filterNot { it.name in coveredBridgeFiles }
            for (file in bridgeFiles) {
                if (matches.length() >= maxResults || scanned >= MAX_SAF_NODES_SCANNED) break
                val bridgeId = "bridge:${file.name}"
                if (bridgeId in seenUris) continue
                scanned++
                if (nameRegex != null && !nameRegex.containsMatchIn(file.name)) continue
                val nameHit = qLower.isEmpty() || file.name.lowercase().contains(qLower)
                var snippet = ""
                var contentHit = false
                if (!nameHit && searchContents && qLower.isNotEmpty() && isSearchableTextFile(file.name, "", file.length())) {
                    snippet = runCatching {
                        file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                            lines.forEachIndexed { idx, line ->
                                if (line.lowercase().contains(qLower)) {
                                    return@useLines "Line ${idx + 1}: ${line.trim().take(200)}"
                                }
                            }
                            ""
                        }
                    }.getOrDefault("")
                    contentHit = snippet.isNotEmpty()
                }
                if (nameHit || contentHit) {
                    seenUris.add(bridgeId)
                    matches.put(
                        JSONObject().apply {
                            put("id", bridgeId)
                            put("folder", "Downloads (Shared to Claude)")
                            put("name", file.name)
                            put("relative_path", file.name)
                            put("mime_type", "")
                            put("size_bytes", file.length())
                            put("content_uri", bridgeId)
                            if (snippet.isNotEmpty()) put("snippet", snippet)
                        }
                    )
                }
            }
        }

        // 2. Search mounted SAF subfolders via OpenDocumentTree
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        for (folder in folders) {
            if (matches.length() >= maxResults || scanned >= MAX_SAF_NODES_SCANNED) break
            val treeUri = runCatching { Uri.parse(folder.uri) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue

            fun traverse(parentDocId: String, relPrefix: String, depth: Int) {
                if (depth > MAX_SAF_DEPTH || matches.length() >= maxResults || scanned >= MAX_SAF_NODES_SCANNED) return
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                runCatching {
                    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        while (cursor.moveToNext() && matches.length() < maxResults && scanned < MAX_SAF_NODES_SCANNED) {
                            val docId = cursor.getString(0) ?: continue
                            val name = cursor.getString(1) ?: continue
                            val mime = cursor.getString(2).orEmpty()
                            val size = cursor.getLong(3)
                            val relPath = if (relPrefix.isEmpty()) name else "$relPrefix/$name"

                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                traverse(docId, relPath, depth + 1)
                                continue
                            }

                            scanned++
                            if (nameRegex != null && !nameRegex.containsMatchIn(name) && !nameRegex.containsMatchIn(relPath)) {
                                continue
                            }

                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            val docUriStr = docUri.toString()
                            if (docUriStr in seenUris) continue
                            val nameHit = qLower.isEmpty() ||
                                name.lowercase().contains(qLower) ||
                                relPath.lowercase().contains(qLower)

                            var snippet = ""
                            var contentHit = false
                            if (!nameHit && searchContents && qLower.isNotEmpty() && isSearchableTextFile(name, mime, size)) {
                                snippet = searchDocumentTextSnippet(docUri, qLower)
                                contentHit = snippet.isNotEmpty()
                            }

                            if (nameHit || contentHit) {
                                seenUris.add(docUriStr)
                                matches.put(
                                    JSONObject().apply {
                                        put("id", "saf:$docUriStr")
                                        put("folder", folder.displayName)
                                        put("name", name)
                                        put("relative_path", relPath)
                                        put("mime_type", mime)
                                        put("size_bytes", size)
                                        put("content_uri", docUriStr)
                                        if (snippet.isNotEmpty()) put("snippet", snippet)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            traverse(rootDocId, "", 0)
        }

        // 3. Search zero-permission MediaStore.Downloads entries accessible to this app (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            matches.length() < maxResults &&
            (folderFilter.isEmpty() || "downloads".contains(folderFilter.lowercase()))
        ) {
            runCatching {
                val dlProj = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.MIME_TYPE,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.RELATIVE_PATH
                )
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    dlProj,
                    null,
                    null,
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { c ->
                    while (c.moveToNext() && matches.length() < maxResults && scanned < MAX_SAF_NODES_SCANNED) {
                        val id = c.getLong(0)
                        val name = c.getString(1) ?: continue
                        val mime = c.getString(2).orEmpty()
                        val size = c.getLong(3)
                        val rel = (c.getString(4).orEmpty().trimEnd('/') + "/" + name).trimStart('/')
                        val itemUri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        val uriStr = itemUri.toString()
                        if (uriStr in seenUris) continue
                        scanned++

                        if (nameRegex != null && !nameRegex.containsMatchIn(name) && !nameRegex.containsMatchIn(rel)) {
                            continue
                        }
                        val nameHit = qLower.isEmpty() || name.lowercase().contains(qLower) || rel.lowercase().contains(qLower)
                        var snippet = ""
                        var contentHit = false
                        if (!nameHit && searchContents && qLower.isNotEmpty() && isSearchableTextFile(name, mime, size)) {
                            snippet = searchDocumentTextSnippet(itemUri, qLower)
                            contentHit = snippet.isNotEmpty()
                        }
                        if (nameHit || contentHit) {
                            seenUris.add(uriStr)
                            matches.put(
                                JSONObject().apply {
                                    put("id", "saf:$uriStr")
                                    put("folder", "Downloads (App-Accessible)")
                                    put("name", name)
                                    put("relative_path", rel)
                                    put("mime_type", mime)
                                    put("size_bytes", size)
                                    put("content_uri", uriStr)
                                    if (snippet.isNotEmpty()) put("snippet", snippet)
                                }
                            )
                        }
                    }
                }
            }
        }

        return matches to scanned
    }

    private fun isSearchableTextFile(name: String, mime: String, size: Long): Boolean {
        if (size <= 0L || size > MAX_CONTENT_SCAN_BYTES) return false
        if (TEXT_MIME_PREFIXES.any { mime.startsWith(it, ignoreCase = true) }) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in TEXT_EXTS
    }

    private fun searchDocumentTextSnippet(uri: Uri, queryLower: String): String {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.useLines { lines ->
                lines.forEachIndexed { idx, line ->
                    if (line.lowercase().contains(queryLower)) {
                        return@useLines "Line ${idx + 1}: ${line.trim().take(200)}"
                    }
                }
                ""
            } ?: ""
        }.getOrDefault("")
    }

    private fun searchLocalFileTextSnippet(file: File, queryLower: String): String {
        return runCatching {
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { idx, line ->
                    if (line.lowercase().contains(queryLower)) {
                        return@useLines "Line ${idx + 1}: ${line.trim().take(200)}"
                    }
                }
                ""
            }
        }.getOrDefault("")
    }
}
