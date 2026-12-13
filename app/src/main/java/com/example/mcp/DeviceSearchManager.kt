package com.example.mcp

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.AppStateRegistry
import com.example.service.RemoteControlAccessibilityService
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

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
            put("results", flatResults)
            if (unified.optInt("mounted_phone_folders") == 0) {
                put(
                    "tip",
                    "To also search Downloads, Documents, or external phone folders, ask the user to tap 'Mount Phone Folder' on the Remote MCP Control Dashboard."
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
        val folders = AppStateRegistry.config.value.mountedPhoneFolders
        val persistedUris = context.contentResolver.persistedUriPermissions.map { it.uri.toString() }.toSet()
        val arr = JSONArray()
        folders.forEach { folder ->
            arr.put(
                JSONObject().apply {
                    put("display_name", folder.displayName)
                    put("tree_uri", folder.uri)
                    put("has_read_permission", folder.uri in persistedUris)
                    put("added_at_ms", folder.addedAtMs)
                }
            )
        }
        val payload = JSONObject().apply {
            put("mounted_count", arr.length())
            put("folders", arr)
            if (arr.length() == 0) {
                put(
                    "setup_hint",
                    "No shared phone folders are mounted yet. Open Remote MCP -> Control Dashboard -> Phone & APK Search -> tap 'Mount Phone Folder' to grant read access to Downloads, Documents, or any folder via Android's folder picker."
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

        val mounted = AppStateRegistry.config.value.mountedPhoneFolders
        if (mounted.isEmpty()) {
            return ToolExecutionResult(
                true,
                JSONObject().apply {
                    put("mounted_count", 0)
                    put("matches", JSONArray())
                    put(
                        "message",
                        "No phone folders are mounted yet. Tap 'Mount Phone Folder' on the Remote MCP Control Dashboard to grant access to Downloads, Documents, or any phone folder (zero broad storage permissions required)."
                    )
                }.toString(2)
            )
        }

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
            put("mounted_folders", mounted.size)
            put("files_scanned", scanned)
            put("match_count", matches.length())
            put("matches", matches)
        }
        return ToolExecutionResult(true, payload.toString(2))
    }

    fun readPhoneFile(args: JSONObject): ToolExecutionResult {
        val uriStr = args.optString("content_uri", "").trim()
        if (uriStr.isEmpty()) return ToolExecutionResult(false, "Parameter 'content_uri' is required.")
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
            ?: return ToolExecutionResult(false, "Invalid content_uri: $uriStr")

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        var displayName = uri.lastPathSegment.orEmpty()
        var mimeType = context.contentResolver.getType(uri).orEmpty()
        var sizeBytes = -1L

        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    displayName = c.getString(0) ?: displayName
                    mimeType = c.getString(1) ?: mimeType
                    sizeBytes = c.getLong(2)
                }
            }
        }

        // If it's an APK file, inspect its archive contents directly!
        if (displayName.lowercase().endsWith(".apk") || mimeType == "application/vnd.android.package-archive") {
            return apkInspector.inspectApk(
                JSONObject()
                    .put("content_uri", uriStr)
                    .put("entry_query", args.optString("entry_query", ""))
                    .put("max_entries", args.optInt("max_entries", 80))
            )
        }

        val maxBytes = args.optInt("max_bytes", MAX_TEXT_READ_BYTES).coerceIn(1024, MAX_TEXT_READ_BYTES)
        val rawBytes = runCatching {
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
        }.getOrNull() ?: return ToolExecutionResult(false, "Unable to open '$displayName'. Ensure its folder permission is still active.")

        val isBinary = rawBytes.take(512).any { it == 0.toByte() }
        val payload = JSONObject().apply {
            put("id", "saf:$uriStr")
            put("content_uri", uriStr)
            put("display_name", displayName)
            put("mime_type", mimeType)
            put("size_bytes", if (sizeBytes >= 0) sizeBytes else rawBytes.size)
            if (isBinary) {
                put("is_binary", true)
                put("content", "[Binary file (${rawBytes.size} bytes read). Metadata retrieved cleanly.]")
            } else {
                put("is_binary", false)
                put("content", String(rawBytes, Charsets.UTF_8))
                if (sizeBytes > rawBytes.size) put("truncated", true)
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
        val folders = AppStateRegistry.config.value.mountedPhoneFolders.filter {
            folderFilter.isEmpty() || it.displayName.lowercase().contains(folderFilter.lowercase())
        }
        val matches = JSONArray()
        var scanned = 0
        if (folders.isEmpty()) return matches to 0

        val qLower = query.lowercase()
        val nameRegex = if (namePattern.isNotEmpty()) {
            val escaped = Regex.escape(namePattern).replace("\\*", ".*").replace("\\?", ".")
            Regex(escaped, RegexOption.IGNORE_CASE)
        } else null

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
                                matches.put(
                                    JSONObject().apply {
                                        put("id", "saf:$docUri")
                                        put("folder", folder.displayName)
                                        put("name", name)
                                        put("relative_path", relPath)
                                        put("mime_type", mime)
                                        put("size_bytes", size)
                                        put("content_uri", docUri.toString())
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
}
