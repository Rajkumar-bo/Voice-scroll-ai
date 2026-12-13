package com.example.mcp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Read-only APK & Android package search and archive inspector.
 * Uses Play-Policy-compliant PackageManager <queries> visibility plus standard java.util.zip
 * inspection (never loads or executes code from APKs).
 */
class ApkInspectorEngine(
    private val context: Context,
    private val workspaceFiles: WorkspaceFileManager
) {
    companion object {
        private const val MAX_TEXT_ENTRY_BYTES = 192 * 1024L
        private const val MAX_TEXT_PREVIEW_CHARS = 8_000
        private val TEXT_EXTENSIONS = setOf(
            "txt", "json", "xml", "properties", "mf", "sf", "cfg", "ini",
            "yml", "yaml", "md", "html", "htm", "js", "css", "kt", "java", "csv", "proto"
        )
    }

    data class VisibleAppInfo(
        val appName: String,
        val packageName: String,
        val sourceDir: String,
        val splitSourceDirs: List<String>,
        val versionName: String,
        val versionCode: Long,
        val targetSdk: Int,
        val minSdk: Int,
        val apkSizeBytes: Long,
        val isSystemApp: Boolean
    )

    fun listVisibleInstalledApps(): List<VisibleAppInfo> {
        val pm = context.packageManager
        val pkgNames = linkedSetOf<String>()
        pkgNames.add(context.packageName)

        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        runCatching {
            pm.queryIntentActivities(mainIntent, 0).forEach { ri ->
                ri.activityInfo?.packageName?.let { pkgNames.add(it) }
            }
        }

        return pkgNames.mapNotNull { pkg -> loadAppInfo(pm, pkg) }
            .sortedBy { it.appName.lowercase() }
    }

    fun searchInstalledApks(
        query: String = "",
        entryPattern: String = "",
        searchInsideArchive: Boolean = false,
        maxResults: Int = 30
    ): JSONObject {
        val q = query.trim().lowercase()
        val entryQ = entryPattern.trim().lowercase()
        val limit = maxResults.coerceIn(1, 100)
        val allApps = listVisibleInstalledApps()
        val pm = context.packageManager

        val matches = JSONArray()
        for (app in allApps) {
            if (matches.length() >= limit) break
            val reasons = mutableListOf<String>()
            val matchedEntries = mutableListOf<String>()

            if (q.isEmpty() && entryQ.isEmpty()) {
                reasons.add("installed_apk")
            } else {
                if (q.isNotEmpty()) {
                    if (app.appName.lowercase().contains(q)) reasons.add("app_name")
                    if (app.packageName.lowercase().contains(q)) reasons.add("package_name")
                    if (app.sourceDir.lowercase().contains(q)) reasons.add("apk_path")
                }

                // Check permissions / components when query didn't match name/package directly
                if (q.isNotEmpty() && reasons.isEmpty()) {
                    val pkgInfo = getFullPackageInfo(pm, app.packageName)
                    if (pkgInfo != null) {
                        val permHit = pkgInfo.requestedPermissions?.firstOrNull { it.lowercase().contains(q) }
                        if (permHit != null) reasons.add("permission:$permHit")
                        val actHit = pkgInfo.activities?.firstOrNull { it.name.lowercase().contains(q) }
                        if (actHit != null) reasons.add("activity:${actHit.name}")
                        val svcHit = pkgInfo.services?.firstOrNull { it.name.lowercase().contains(q) }
                        if (svcHit != null) reasons.add("service:${svcHit.name}")
                    }
                }

                // Search inside APK archive entry names (and small text assets if searchInsideArchive=true)
                if (searchInsideArchive || entryQ.isNotEmpty()) {
                    val needle = entryQ.ifEmpty { q }
                    if (needle.isNotEmpty() && app.sourceDir.isNotBlank()) {
                        val hits = searchZipFileEntries(
                            apkFile = File(app.sourceDir),
                            entryQuery = needle,
                            contentQuery = if (searchInsideArchive) q else "",
                            maxHits = 8
                        )
                        if (hits.isNotEmpty()) {
                            reasons.add("apk_entries(${hits.size})")
                            matchedEntries.addAll(hits)
                        }
                    }
                }
            }

            if (reasons.isNotEmpty()) {
                matches.put(
                    JSONObject().apply {
                        put("id", "apk:${app.packageName}")
                        put("app_name", app.appName)
                        put("package_name", app.packageName)
                        put("version_name", app.versionName)
                        put("version_code", app.versionCode)
                        put("target_sdk", app.targetSdk)
                        put("min_sdk", app.minSdk)
                        put("apk_size_bytes", app.apkSizeBytes)
                        put("source_dir", app.sourceDir)
                        put("split_apks", app.splitSourceDirs.size)
                        put("matched_by", JSONArray(reasons))
                        if (matchedEntries.isNotEmpty()) {
                            put("matched_entries", JSONArray(matchedEntries))
                        }
                    }
                )
            }
        }

        return JSONObject().apply {
            put("query", query)
            put("entry_pattern", entryPattern)
            put("search_inside_archive", searchInsideArchive)
            put("total_visible_apps", allApps.size)
            put("match_count", matches.length())
            put("apks", matches)
        }
    }

    fun inspectApk(args: JSONObject): ToolExecutionResult {
        val packageOrApp = args.optString("package_name", "").ifBlank { args.optString("app", "") }.trim()
        val filePath = args.optString("file_path", "").trim()
        val contentUri = args.optString("content_uri", "").trim()
        val entryQuery = args.optString("entry_query", "").trim()
        val readEntry = args.optString("read_entry", "").trim()
        val maxEntries = args.optInt("max_entries", 80).coerceIn(1, 300)

        if (contentUri.isNotBlank()) {
            return inspectSafApkUri(contentUri, entryQuery, readEntry, maxEntries)
        }
        if (filePath.isNotBlank()) {
            val resolved = workspaceFiles.resolveSafePath(filePath).getOrElse {
                return ToolExecutionResult(false, it.localizedMessage ?: "Invalid workspace APK path.")
            }
            if (!resolved.exists() || !resolved.isFile) {
                return ToolExecutionResult(false, "APK file not found in workspace: $filePath")
            }
            return inspectLocalApkFile(resolved, entryQuery, readEntry, maxEntries)
        }

        val targetPkg = resolveInstalledPackage(packageOrApp.ifBlank { context.packageName })
            ?: return ToolExecutionResult(
                false,
                "App/APK '$packageOrApp' not found. Call search_apks to list visible installed APKs."
            )

        val pm = context.packageManager
        val appInfo = loadAppInfo(pm, targetPkg)
            ?: return ToolExecutionResult(false, "Unable to read package info for '$targetPkg'.")
        val pkgInfo = getFullPackageInfo(pm, targetPkg)

        val apkFile = File(appInfo.sourceDir)
        val payload = JSONObject().apply {
            put("id", "apk:${appInfo.packageName}")
            put("app_name", appInfo.appName)
            put("package_name", appInfo.packageName)
            put("version_name", appInfo.versionName)
            put("version_code", appInfo.versionCode)
            put("min_sdk", appInfo.minSdk)
            put("target_sdk", appInfo.targetSdk)
            put("apk_size_bytes", appInfo.apkSizeBytes)
            put("source_dir", appInfo.sourceDir)
            put("split_source_dirs", JSONArray(appInfo.splitSourceDirs))
            put("permissions", JSONArray(pkgInfo?.requestedPermissions?.toList().orEmpty().take(100)))
            put("activities", JSONArray(pkgInfo?.activities?.map { it.name }.orEmpty().take(80)))
            put("services", JSONArray(pkgInfo?.services?.map { it.name }.orEmpty().take(50)))
            put("receivers", JSONArray(pkgInfo?.receivers?.map { it.name }.orEmpty().take(50)))
            put("providers", JSONArray(pkgInfo?.providers?.map { it.name }.orEmpty().take(40)))
        }

        if (apkFile.exists() && apkFile.canRead()) {
            appendZipInspection(payload, apkFile, entryQuery, readEntry, maxEntries)
        } else {
            payload.put("archive_note", "APK archive path is not directly readable on this device.")
        }

        return ToolExecutionResult(true, payload.toString(2))
    }

    private fun inspectLocalApkFile(
        apkFile: File,
        entryQuery: String,
        readEntry: String,
        maxEntries: Int
    ): ToolExecutionResult {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES).toLong()
                    )
                )
            } else {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES
                )
            }
        }.getOrNull()

        val payload = JSONObject().apply {
            put("file_name", apkFile.name)
            put("apk_size_bytes", apkFile.length())
            if (archiveInfo != null) {
                put("package_name", archiveInfo.packageName)
                put("version_name", archiveInfo.versionName ?: "")
                put("permissions", JSONArray(archiveInfo.requestedPermissions?.toList().orEmpty().take(100)))
                put("activities", JSONArray(archiveInfo.activities?.map { it.name }.orEmpty().take(80)))
                put("services", JSONArray(archiveInfo.services?.map { it.name }.orEmpty().take(50)))
            }
        }
        appendZipInspection(payload, apkFile, entryQuery, readEntry, maxEntries)
        return ToolExecutionResult(true, payload.toString(2))
    }

    private fun inspectSafApkUri(
        uriStr: String,
        entryQuery: String,
        readEntry: String,
        maxEntries: Int
    ): ToolExecutionResult {
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
            ?: return ToolExecutionResult(false, "Invalid content_uri: $uriStr")
        val stream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: return ToolExecutionResult(false, "Cannot open SAF URI '$uriStr'. Ensure its folder is mounted.")

        return stream.use { input ->
            val payload = inspectZipStream(input, entryQuery, readEntry, maxEntries)
            payload.put("content_uri", uriStr)
            ToolExecutionResult(true, payload.toString(2))
        }
    }

    private fun appendZipInspection(
        payload: JSONObject,
        apkFile: File,
        entryQuery: String,
        readEntry: String,
        maxEntries: Int
    ) {
        val q = entryQuery.trim().lowercase()
        val entriesArr = JSONArray()
        var totalEntries = 0
        var totalUncompressed = 0L
        var extractedContent: String? = null
        val contentMatches = JSONArray()

        runCatching {
            ZipFile(apkFile).use { zip ->
                val enumEntries = zip.entries()
                while (enumEntries.hasMoreElements()) {
                    val entry = enumEntries.nextElement()
                    totalEntries++
                    if (entry.size > 0) totalUncompressed += entry.size
                    val name = entry.name

                    if (readEntry.isNotEmpty() && name.equals(readEntry, ignoreCase = true) && !entry.isDirectory) {
                        val bytes = zip.getInputStream(entry).use { it.readNBytesCompat(MAX_TEXT_ENTRY_BYTES.toInt()) }
                        extractedContent = decodeEntryPreview(name, bytes)
                    }

                    val nameMatch = q.isEmpty() || name.lowercase().contains(q)
                    if (nameMatch && entriesArr.length() < maxEntries) {
                        entriesArr.put(
                            JSONObject().apply {
                                put("name", name)
                                put("size_bytes", entry.size)
                                put("compressed_bytes", entry.compressedSize)
                            }
                        )
                    }

                    // If entry_query provided, also search inside small text/XML/JSON/properties entries
                    if (q.isNotEmpty() && !entry.isDirectory && isReadableTextEntry(name, entry.size) && contentMatches.length() < 25) {
                        runCatching {
                            val text = zip.getInputStream(entry).use {
                                String(it.readNBytesCompat(MAX_TEXT_ENTRY_BYTES.toInt()), Charsets.UTF_8)
                            }
                            val idx = text.lowercase().indexOf(q)
                            if (idx >= 0) {
                                val start = (idx - 50).coerceAtLeast(0)
                                val end = (idx + q.length + 110).coerceAtMost(text.length)
                                contentMatches.put(
                                    JSONObject().apply {
                                        put("entry", name)
                                        put("snippet", text.substring(start, end).replace('\n', ' '))
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }.onFailure { err ->
            payload.put("archive_error", err.localizedMessage ?: "Failed to inspect APK zip")
        }

        payload.put("total_archive_entries", totalEntries)
        payload.put("total_uncompressed_bytes", totalUncompressed)
        payload.put("entries", entriesArr)
        if (contentMatches.length() > 0) {
            payload.put("text_content_matches", contentMatches)
        }
        if (extractedContent != null) {
            payload.put("read_entry_name", readEntry)
            payload.put("read_entry_content", extractedContent)
        }
    }

    private fun inspectZipStream(
        input: InputStream,
        entryQuery: String,
        readEntry: String,
        maxEntries: Int
    ): JSONObject {
        val q = entryQuery.trim().lowercase()
        val entriesArr = JSONArray()
        var totalEntries = 0
        var extractedContent: String? = null

        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                totalEntries++
                val name = entry.name
                if (readEntry.isNotEmpty() && name.equals(readEntry, ignoreCase = true) && !entry.isDirectory) {
                    val bytes = zis.readNBytesCompat(MAX_TEXT_ENTRY_BYTES.toInt())
                    extractedContent = decodeEntryPreview(name, bytes)
                }
                if ((q.isEmpty() || name.lowercase().contains(q)) && entriesArr.length() < maxEntries) {
                    entriesArr.put(
                        JSONObject().apply {
                            put("name", name)
                            put("size_bytes", entry.size)
                        }
                    )
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return JSONObject().apply {
            put("total_archive_entries", totalEntries)
            put("entries", entriesArr)
            if (extractedContent != null) {
                put("read_entry_name", readEntry)
                put("read_entry_content", extractedContent)
            }
        }
    }

    private fun searchZipFileEntries(
        apkFile: File,
        entryQuery: String,
        contentQuery: String,
        maxHits: Int
    ): List<String> {
        if (!apkFile.exists() || !apkFile.canRead()) return emptyList()
        val hits = mutableListOf<String>()
        runCatching {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements() && hits.size < maxHits) {
                    val e = entries.nextElement()
                    val name = e.name
                    if (entryQuery.isNotEmpty() && name.lowercase().contains(entryQuery)) {
                        hits.add(name)
                    } else if (contentQuery.isNotEmpty() && !e.isDirectory && isReadableTextEntry(name, e.size)) {
                        val txt = zip.getInputStream(e).use {
                            String(it.readNBytesCompat(64 * 1024), Charsets.UTF_8)
                        }
                        if (txt.lowercase().contains(contentQuery)) {
                            hits.add("$name [content match]")
                        }
                    }
                }
            }
        }
        return hits
    }

    private fun resolveInstalledPackage(query: String): String? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null
        val apps = listVisibleInstalledApps()
        return apps.firstOrNull { it.packageName.equals(trimmed, ignoreCase = true) }?.packageName
            ?: apps.firstOrNull { it.appName.equals(trimmed, ignoreCase = true) }?.packageName
            ?: apps.firstOrNull {
                it.appName.lowercase().contains(trimmed.lowercase()) ||
                    it.packageName.lowercase().contains(trimmed.lowercase())
            }?.packageName
    }

    private fun loadAppInfo(pm: PackageManager, packageName: String): VisibleAppInfo? {
        return runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            val appInfo = pkgInfo.applicationInfo ?: return null
            val sourceDir = appInfo.sourceDir.orEmpty()
            val apkSize = runCatching { File(sourceDir).length() }.getOrDefault(0L)
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            val minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appInfo.minSdkVersion else 24
            VisibleAppInfo(
                appName = pm.getApplicationLabel(appInfo)?.toString().orEmpty().ifBlank { packageName },
                packageName = packageName,
                sourceDir = sourceDir,
                splitSourceDirs = appInfo.splitSourceDirs?.toList().orEmpty(),
                versionName = pkgInfo.versionName.orEmpty(),
                versionCode = versionCode,
                targetSdk = appInfo.targetSdkVersion,
                minSdk = minSdk,
                apkSizeBytes = apkSize,
                isSystemApp = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            )
        }.getOrNull()
    }

    private fun getFullPackageInfo(pm: PackageManager, packageName: String): PackageInfo? {
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    private fun isReadableTextEntry(name: String, size: Long): Boolean {
        if (size in 1..MAX_TEXT_ENTRY_BYTES) {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext in TEXT_EXTENSIONS && !name.startsWith("res/")) return true
        }
        return false
    }

    private fun decodeEntryPreview(name: String, bytes: ByteArray): String {
        val hasNul = bytes.take(512).any { it == 0.toByte() }
        return if (hasNul) {
            "[Binary APK entry '$name' (${bytes.size} bytes; Android binary XML/DEX/resource cannot be printed as raw UTF-8)]"
        } else {
            String(bytes, Charsets.UTF_8).take(MAX_TEXT_PREVIEW_CHARS)
        }
    }

    private fun InputStream.readNBytesCompat(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val read = read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}
