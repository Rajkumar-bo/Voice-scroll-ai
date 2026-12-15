package com.example.service

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.GestureMacro
import com.example.data.GestureMacroCodec
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GestureMacroExportFile(
    val fileName: String,
    val contentUri: Uri,
    val jsonContent: String,
    val macroCount: Int
)

/**
 * Zero-permission exporter & importer for portable touch gesture macro JSON files.
 * Supports sharing via Android FileProvider + Share Sheet, saving to user-selected SAF
 * destinations, and importing shared JSON bundles across devices.
 */
object GestureMacroJsonExporter {
    private const val EXPORTS_DIR = "exports"
    private const val MAX_IMPORT_BYTES = 2 * 1024 * 1024 // 2 MB safety bound

    fun buildSuggestedFileName(macros: List<GestureMacro>): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return if (macros.size == 1) {
            val slug = macros.first().name
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(36)
                .ifBlank { "touch_macro" }
            "${slug}_$stamp.json"
        } else {
            "touch_macros_${macros.size}_$stamp.json"
        }
    }

    fun prepareShareableExportFile(
        context: Context,
        macros: List<GestureMacro>
    ): Result<GestureMacroExportFile> = runCatching {
        require(macros.isNotEmpty()) { "No macros selected for export." }
        val json = GestureMacroCodec.encodeShareableExportJson(
            macros = macros,
            appVersion = BuildConfig.VERSION_NAME
        )
        val fileName = buildSuggestedFileName(macros)
        val exportDir = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }
        // Keep cache tidy: remove stale export files older than 24h
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        exportDir.listFiles()?.forEach { old ->
            if (old.isFile && old.lastModified() < cutoff) {
                runCatching { old.delete() }
            }
        }
        val outFile = File(exportDir, fileName)
        outFile.writeText(json, Charsets.UTF_8)
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, outFile)
        GestureMacroExportFile(
            fileName = fileName,
            contentUri = uri,
            jsonContent = json,
            macroCount = macros.size
        )
    }

    fun launchShareSheet(
        context: Context,
        exportFile: GestureMacroExportFile,
        chooserTitle: String
    ): Result<Unit> = runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, exportFile.contentUri)
            putExtra(Intent.EXTRA_SUBJECT, exportFile.fileName)
            putExtra(
                Intent.EXTRA_TEXT,
                "Exported ${exportFile.macroCount} touch gesture macro${if (exportFile.macroCount == 1) "" else "s"} (${exportFile.fileName})"
            )
            clipData = ClipData.newUri(context.contentResolver, exportFile.fileName, exportFile.contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun writeJsonToSafUri(
        context: Context,
        uri: Uri,
        macros: List<GestureMacro>
    ): Result<Int> = runCatching {
        require(macros.isNotEmpty()) { "No macros to export." }
        val json = GestureMacroCodec.encodeShareableExportJson(
            macros = macros,
            appVersion = BuildConfig.VERSION_NAME
        )
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(json.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("Unable to open destination file for writing.")
        macros.size
    }

    fun readMacrosFromSafUri(
        context: Context,
        uri: Uri
    ): Result<List<GestureMacro>> = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (total < MAX_IMPORT_BYTES) {
                val read = input.read(buf, 0, minOf(buf.size, MAX_IMPORT_BYTES - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
            out.toString(Charsets.UTF_8.name())
        } ?: error("Unable to open selected JSON file.")
        val parsed = GestureMacroCodec.decodeShareableImportJson(raw)
        require(parsed.isNotEmpty()) { "No valid touch gesture macros found in the selected JSON file." }
        parsed
    }
}
