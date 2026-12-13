package com.example.mcp

import android.content.Context
import android.os.Build
import com.example.data.AppStateRegistry
import com.example.data.TermuxPacketChannel
import com.example.data.TermuxPacketLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sandboxed local shell executor for Remote MCP:
 * - Operates inside [WorkspaceFileManager.workspaceRoot] AND provides safe read-only virtual mounts
 *   for `/downloads` (durable Downloads Vault files) and `/phone` (phone storage summary).
 * - When `target = "termux"` (or `target = "auto"` with Termux Bridge enabled), seamlessly routes
 *   whole-phone commands over loopback `127.0.0.1` to the user's authenticated Termux bridge.
 * - Never invokes `/system/bin/sh -c` or `Runtime.exec(String)` locally, preventing shell injection.
 */
class WorkspaceShellExecutor(
    private val context: Context,
    private val fileManager: WorkspaceFileManager
) {

    companion object {
        private const val MAX_OUTPUT_BYTES = 64 * 1024
        private const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val MAX_TIMEOUT_MS = 60_000L

        val BUILT_IN_COMMANDS: Set<String> = setOf(
            "help", "pwd", "ls", "tree", "cat", "head", "tail", "wc", "stat",
            "mkdir", "touch", "cp", "mv", "rm", "echo", "find", "grep",
            "zip", "unzip", "sha256sum", "du", "df", "uname", "date", "env", "which"
        )

        private val ALLOWLISTED_SYSTEM_BINARIES: Set<String> = setOf(
            "sort", "uniq", "tr", "cut", "diff", "cmp", "sed", "awk",
            "base64", "tar", "gzip", "gunzip", "md5sum", "getprop", "id", "whoami"
        )

        private val BLOCKED_BINARIES: Set<String> = setOf(
            "su", "sudo", "sh", "bash", "ash", "dash", "zsh",
            "dalvikvm", "app_process", "app_process64", "dex2oat",
            "pm", "am", "cmd", "reboot", "insmod", "rmmod", "mount", "umount", "dd", "mkfs"
        )
    }

    private data class CommandResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String = ""
    )

    suspend fun execute(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val rawCommand = args.optString("command", "").trim()
        if (rawCommand.isEmpty()) {
            return@withContext ToolExecutionResult(false, "Parameter 'command' is required (e.g. 'ls -la /downloads', 'tree', 'mkdir -p my-app/src', 'cat README.md').")
        }

        val target = args.optString("target", "workspace").trim().lowercase()
        val timeoutMs = args.optLong("timeout_ms", DEFAULT_TIMEOUT_MS).coerceIn(1_000L, MAX_TIMEOUT_MS)
        val cwdRel = args.optString("cwd", "").trim()
        val appConfig = AppStateRegistry.config.value

        val shouldRouteToTermux = target == "termux" || (
            target == "auto" && appConfig.termuxBridge.enabled && (
                rawCommand.contains("/sdcard") ||
                    rawCommand.contains("/storage/emulated") ||
                    rawCommand.contains("~/") ||
                    rawCommand.startsWith("pkg ") ||
                    rawCommand.startsWith("python") ||
                    rawCommand.startsWith("node ") ||
                    rawCommand.startsWith("git ") ||
                    rawCommand.startsWith("termux-")
                )
            )
        if (shouldRouteToTermux) {
            return@withContext TermuxBridgeClient.executeCommand(
                config = appConfig.termuxBridge,
                command = rawCommand,
                cwd = cwdRel,
                timeoutMs = timeoutMs,
                readOnlyMode = appConfig.readOnlyMode
            )
        }

        val cwdDir = resolveCwdDirectory(cwdRel).getOrElse {
            return@withContext ToolExecutionResult(false, it.localizedMessage ?: "Invalid working directory.")
        }
        if (!cwdDir.exists() || !cwdDir.isDirectory) {
            return@withContext ToolExecutionResult(false, "Working directory does not exist: '${cwdRel.ifBlank { "." }}'")
        }

        val explicitArgs = args.optJSONArray("args")?.let { arr ->
            List(arr.length()) { idx -> arr.optString(idx) }
        }

        val combinedStdout = StringBuilder()
        val combinedStderr = StringBuilder()
        var finalExitCode = 0

        if (explicitArgs != null) {
            val res = runSingleCommand(rawCommand, explicitArgs, cwdDir, timeoutMs)
            finalExitCode = res.exitCode
            combinedStdout.append(res.stdout)
            combinedStderr.append(res.stderr)
        } else {
            val segments = splitChainedSegments(rawCommand)
            if (segments.isEmpty()) {
                return@withContext ToolExecutionResult(false, "No executable command found in input.")
            }
            for ((idx, seg) in segments.withIndex()) {
                val tokens = tokenizeCommandLine(seg.command).getOrElse {
                    return@withContext ToolExecutionResult(false, "Command parse error: ${it.localizedMessage}")
                }
                if (tokens.isEmpty()) continue
                val cmdName = tokens.first()
                val cmdArgs = tokens.drop(1)
                val res = runSingleCommand(cmdName, cmdArgs, cwdDir, timeoutMs)
                finalExitCode = res.exitCode
                if (res.stdout.isNotEmpty()) {
                    if (combinedStdout.isNotEmpty() && !combinedStdout.endsWith("\n")) combinedStdout.append("\n")
                    combinedStdout.append(res.stdout)
                }
                if (res.stderr.isNotEmpty()) {
                    if (combinedStderr.isNotEmpty() && !combinedStderr.endsWith("\n")) combinedStderr.append("\n")
                    combinedStderr.append(res.stderr)
                }
                if (seg.stopOnFailure && finalExitCode != 0) break
                if (idx >= 15) {
                    combinedStderr.append("\nStopped after 16 chained commands.")
                    break
                }
            }
        }

        val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val payload = JSONObject().apply {
            put("exit_code", finalExitCode)
            put("cwd", displayPathOf(cwdDir))
            put("stdout", combinedStdout.toString().take(MAX_OUTPUT_BYTES))
            if (combinedStderr.isNotEmpty()) {
                put("stderr", combinedStderr.toString().take(MAX_OUTPUT_BYTES / 2))
            }
            put("duration_ms", durationMs)
        }
        val payloadText = payload.toString(2)
        val reqText = args.toString(2)
        AppStateRegistry.recordTermuxPacket(
            TermuxPacketLog(
                channel = TermuxPacketChannel.PHONE_SHELL,
                method = "LOCAL SHELL",
                endpoint = "vfs://${displayPathOf(cwdDir)}",
                statusCode = finalExitCode,
                statusLabel = "EXIT $finalExitCode",
                durationMs = durationMs,
                requestBytes = reqText.toByteArray(Charsets.UTF_8).size,
                responseBytes = payloadText.toByteArray(Charsets.UTF_8).size,
                success = finalExitCode == 0,
                summary = rawCommand.take(72),
                requestHeadersPreview = "Target: $target • CWD: ${displayPathOf(cwdDir)}",
                requestPayloadPreview = reqText,
                responsePayloadPreview = payloadText.take(4000),
                errorDetail = if (finalExitCode != 0 && combinedStderr.isNotEmpty()) {
                    combinedStderr.toString().take(200)
                } else null
            )
        )
        ToolExecutionResult(
            success = finalExitCode == 0,
            text = payloadText
        )
    }

    private fun runSingleCommand(
        rawName: String,
        cmdArgs: List<String>,
        cwd: File,
        timeoutMs: Long
    ): CommandResult {
        val name = rawName.trim().substringAfterLast('/')
        if (name in BLOCKED_BINARIES) {
            return CommandResult(
                exitCode = 126,
                stdout = "",
                stderr = "Command '$name' is blocked by the Android Remote MCP sandbox policy."
            )
        }

        return when (name) {
            "help" -> CommandResult(
                0,
                "Remote MCP Shell (workspace + /downloads vault + /phone virtual view; use target='termux' or run_termux_shell for whole-phone Termux CLI).\n" +
                    "Virtual mounts: /downloads (cached Downloads Vault files), /phone (mounted phone folders & files).\n" +
                    "Built-ins: ${BUILT_IN_COMMANDS.sorted().joinToString(", ")}\n" +
                    "Allowlisted system utils: ${ALLOWLISTED_SYSTEM_BINARIES.sorted().joinToString(", ")}"
            )
            "pwd" -> CommandResult(0, displayPathOf(cwd))
            "ls" -> cmdLs(cmdArgs, cwd)
            "tree" -> cmdTree(cmdArgs, cwd)
            "cat" -> cmdCat(cmdArgs, cwd)
            "head" -> cmdHeadTail(cmdArgs, cwd, isHead = true)
            "tail" -> cmdHeadTail(cmdArgs, cwd, isHead = false)
            "wc" -> cmdWc(cmdArgs, cwd)
            "stat" -> cmdStat(cmdArgs, cwd)
            "mkdir" -> cmdMkdir(cmdArgs, cwd)
            "touch" -> cmdTouch(cmdArgs, cwd)
            "cp" -> cmdCp(cmdArgs, cwd)
            "mv" -> cmdMv(cmdArgs, cwd)
            "rm" -> cmdRm(cmdArgs, cwd)
            "echo" -> CommandResult(0, cmdArgs.joinToString(" "))
            "find" -> cmdFind(cmdArgs, cwd)
            "grep" -> cmdGrep(cmdArgs, cwd)
            "zip" -> cmdZip(cmdArgs, cwd)
            "unzip" -> cmdUnzip(cmdArgs, cwd)
            "sha256sum" -> cmdSha256(cmdArgs, cwd)
            "du" -> cmdDu(cmdArgs, cwd)
            "df" -> cmdDf(cwd)
            "uname" -> CommandResult(0, "Linux Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
            "date" -> CommandResult(0, SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date()))
            "env" -> CommandResult(0, "WORKSPACE=${fileManager.workspaceRoot.absolutePath}\nDOWNLOADS_VAULT=/downloads\nPWD=${displayPathOf(cwd)}\nANDROID_SDK=${Build.VERSION.SDK_INT}")
            "which" -> cmdWhich(cmdArgs)
            in ALLOWLISTED_SYSTEM_BINARIES -> runAllowlistedSystemBinary(name, cmdArgs, cwd, timeoutMs)
            else -> CommandResult(
                exitCode = 127,
                stdout = "",
                stderr = "Command '$name' is not available in the built-in shell. Run 'help' or link the Termux Bridge (run_termux_shell) for full whole-phone Linux commands."
            )
        }
    }

    private fun downloadsVaultRoot(): File = DownloadsBridgeHelper.getSharedBridgeDir(context).canonicalFile

    private fun isInsideDownloadsVault(file: File): Boolean {
        val vaultRoot = downloadsVaultRoot()
        val canonical = runCatching { file.canonicalFile }.getOrElse { file }
        return canonical.path == vaultRoot.path || canonical.path.startsWith(vaultRoot.path + File.separator)
    }

    private fun displayPathOf(file: File): String {
        val vaultRoot = downloadsVaultRoot()
        val canonical = runCatching { file.canonicalFile }.getOrElse { file }
        return when {
            canonical.path == vaultRoot.path -> "/downloads"
            canonical.path.startsWith(vaultRoot.path + File.separator) ->
                "/downloads/" + canonical.path.removePrefix(vaultRoot.path + File.separator)
            else -> fileManager.relativePathOf(canonical).ifEmpty { "/" }
        }
    }

    private fun resolveCwdDirectory(cwdRel: String): Result<File> {
        val clean = cwdRel.trim()
        if (clean == "/downloads" || clean == "downloads" || clean == "/phone/downloads") {
            return Result.success(downloadsVaultRoot())
        }
        return fileManager.resolveSafePath(clean)
    }

    private fun resolveDownloadsVirtualPath(rawPath: String): Result<File>? {
        val norm = rawPath.trim().trimEnd('/')
        val vaultRoot = downloadsVaultRoot()
        val rel = when {
            norm == "/downloads" || norm == "/phone/downloads" -> ""
            norm.startsWith("/downloads/") -> norm.removePrefix("/downloads/")
            norm.startsWith("/phone/downloads/") -> norm.removePrefix("/phone/downloads/")
            else -> return null
        }
        if (rel.isEmpty()) return Result.success(vaultRoot)
        return runCatching {
            val candidate = File(vaultRoot, rel).canonicalFile
            if (candidate.path == vaultRoot.path || candidate.path.startsWith(vaultRoot.path + File.separator)) {
                candidate
            } else {
                throw SecurityException("Path escapes /downloads vault boundary: '$rawPath'")
            }
        }
    }

    private fun resolveFromCwd(cwd: File, rawPath: String): Result<File> {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty() || trimmed == ".") return Result.success(cwd)
        resolveDownloadsVirtualPath(trimmed)?.let { return it }
        if (isInsideDownloadsVault(cwd) && !trimmed.startsWith("/")) {
            val vaultRoot = downloadsVaultRoot()
            return runCatching {
                val candidate = File(cwd, trimmed).canonicalFile
                if (candidate.path == vaultRoot.path || candidate.path.startsWith(vaultRoot.path + File.separator)) {
                    candidate
                } else {
                    throw SecurityException("Path escapes /downloads vault boundary: '$rawPath'")
                }
            }
        }
        val combinedRel = if (trimmed.startsWith("/")) {
            trimmed.trimStart('/')
        } else {
            val cwdRel = fileManager.relativePathOf(cwd)
            if (cwdRel.isEmpty()) trimmed else "$cwdRel/$trimmed"
        }
        return fileManager.resolveSafePath(combinedRel)
    }

    private fun cmdLs(args: List<String>, cwd: File): CommandResult {
        val flags = args.filter { it.startsWith("-") }.joinToString("")
        val showAll = 'a' in flags
        val longFmt = 'l' in flags
        val targets = args.filterNot { it.startsWith("-") }.ifEmpty { listOf(".") }
        val out = StringBuilder()

        for (t in targets) {
            val normalizedTarget = t.trim().trimEnd('/')
            if (normalizedTarget == "/phone") {
                val cfg = AppStateRegistry.config.value
                val vaultCount = DownloadsBridgeHelper.listBridgeFiles(context).size
                if (targets.size > 1) out.appendLine("/phone:")
                out.appendLine("downloads/  ($vaultCount cached vault file(s) — run 'ls -la /downloads')")
                cfg.mountedPhoneFolders.forEach { folder ->
                    out.appendLine("saf/${folder.displayName}/  (mounted phone folder — use search_phone_storage)")
                }
                if (cfg.termuxBridge.enabled) {
                    out.appendLine("termux/  (Whole-phone Termux Bridge ENABLED on 127.0.0.1:${cfg.termuxBridge.port} — use run_termux_shell)")
                }
                continue
            }
            val file = resolveFromCwd(cwd, t).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (!file.exists()) return CommandResult(1, "", "ls: cannot access '$t': No such file or directory")
            if (targets.size > 1) out.appendLine("$t:")
            val list = if (file.isDirectory) {
                file.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).orEmpty()
            } else {
                listOf(file)
            }
            for (item in list) {
                if (!showAll && item.name.startsWith(".")) continue
                if (longFmt) {
                    val typeChar = if (item.isDirectory) "d" else "-"
                    val size = if (item.isDirectory) 0L else item.length()
                    val ts = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(item.lastModified()))
                    out.appendLine("$typeChar ${size.toString().padStart(9)} $ts ${item.name}${if (item.isDirectory) "/" else ""}")
                } else {
                    out.appendLine("${item.name}${if (item.isDirectory) "/" else ""}")
                }
            }
        }
        return CommandResult(0, out.toString().trimEnd())
    }

    private fun cmdTree(args: List<String>, cwd: File): CommandResult {
        val targetArg = args.firstOrNull { !it.startsWith("-") } ?: "."
        val root = resolveFromCwd(cwd, targetArg).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
        if (!root.exists()) return CommandResult(1, "", "tree: '$targetArg' not found")
        val out = StringBuilder()
        out.appendLine(fileManager.relativePathOf(root).ifEmpty { "." })
        var count = 0

        fun draw(dir: File, prefix: String, depth: Int) {
            if (depth > 6 || count > 300) return
            val children = dir.listFiles()?.filterNot { it.name.startsWith(".") }
                ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).orEmpty()
            children.forEachIndexed { idx, child ->
                if (count > 300) return
                count++
                val isLast = idx == children.lastIndex
                val branch = if (isLast) "└── " else "├── "
                out.appendLine("$prefix$branch${child.name}${if (child.isDirectory) "/" else ""}")
                if (child.isDirectory) {
                    draw(child, prefix + if (isLast) "    " else "│   ", depth + 1)
                }
            }
        }
        if (root.isDirectory) draw(root, "", 1)
        return CommandResult(0, out.toString().trimEnd())
    }

    private fun cmdCat(args: List<String>, cwd: File): CommandResult {
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.isEmpty()) return CommandResult(1, "", "cat: missing file operand")
        val out = StringBuilder()
        for (p in paths) {
            val file = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (!file.exists() || !file.isFile) return CommandResult(1, "", "cat: $p: No such file")
            if (file.length() > MAX_OUTPUT_BYTES * 2) {
                return CommandResult(1, "", "cat: $p exceeds shell output cap; use head, tail, or read_file.")
            }
            out.append(file.readText(Charsets.UTF_8))
        }
        return CommandResult(0, out.toString())
    }

    private fun cmdHeadTail(args: List<String>, cwd: File, isHead: Boolean): CommandResult {
        var lineCount = 20
        val paths = mutableListOf<String>()
        var i = 0
        while (i < args.size) {
            val a = args[i]
            when {
                a == "-n" && i + 1 < args.size -> {
                    lineCount = args[i + 1].toIntOrNull()?.coerceIn(1, 500) ?: 20
                    i += 2
                }
                a.startsWith("-n") && a.length > 2 -> {
                    lineCount = a.substring(2).toIntOrNull()?.coerceIn(1, 500) ?: 20
                    i++
                }
                a.startsWith("-") && a.drop(1).all { it.isDigit() } -> {
                    lineCount = a.drop(1).toIntOrNull()?.coerceIn(1, 500) ?: 20
                    i++
                }
                else -> {
                    paths.add(a)
                    i++
                }
            }
        }
        val path = paths.firstOrNull() ?: return CommandResult(1, "", "missing file operand")
        val file = resolveFromCwd(cwd, path).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
        if (!file.exists() || !file.isFile) return CommandResult(1, "", "No such file: $path")
        val lines = file.readLines(Charsets.UTF_8)
        val slice = if (isHead) lines.take(lineCount) else lines.takeLast(lineCount)
        return CommandResult(0, slice.joinToString("\n"))
    }

    private fun cmdWc(args: List<String>, cwd: File): CommandResult {
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.isEmpty()) return CommandResult(1, "", "wc: missing file operand")
        val out = StringBuilder()
        for (p in paths) {
            val file = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (!file.exists() || !file.isFile) return CommandResult(1, "", "wc: $p: No such file")
            val text = file.readText(Charsets.UTF_8)
            val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith('\n')) 0 else 1
            val words = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
            out.appendLine("$lines $words ${file.length()} $p")
        }
        return CommandResult(0, out.toString().trimEnd())
    }

    private fun cmdStat(args: List<String>, cwd: File): CommandResult {
        val p = args.firstOrNull { !it.startsWith("-") } ?: "."
        val file = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
        if (!file.exists()) return CommandResult(1, "", "stat: cannot stat '$p': No such file or directory")
        val info = JSONObject().apply {
            put("path", displayPathOf(file))
            put("type", if (file.isDirectory) "directory" else "file")
            put("size_bytes", file.length())
            put("readable", file.canRead())
            put("writable", file.canWrite() && !isInsideDownloadsVault(file))
            put("modified_ms", file.lastModified())
        }
        return CommandResult(0, info.toString(2))
    }

    private fun cmdMkdir(args: List<String>, cwd: File): CommandResult {
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.isEmpty()) return CommandResult(1, "", "mkdir: missing operand")
        for (p in paths) {
            val dir = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (isInsideDownloadsVault(dir)) {
                return CommandResult(1, "", "mkdir: /downloads is a read-only vault mount; write inside workspace or use Termux Bridge.")
            }
            if (!dir.exists() && !dir.mkdirs()) {
                return CommandResult(1, "", "mkdir: cannot create directory '$p'")
            }
        }
        return CommandResult(0, "Created ${paths.joinToString(", ")}")
    }

    private fun cmdTouch(args: List<String>, cwd: File): CommandResult {
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.isEmpty()) return CommandResult(1, "", "touch: missing file operand")
        val now = System.currentTimeMillis()
        for (p in paths) {
            val file = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (isInsideDownloadsVault(file)) {
                return CommandResult(1, "", "touch: /downloads is read-only; copy to workspace or use Termux Bridge.")
            }
            file.parentFile?.mkdirs()
            if (!file.exists()) file.createNewFile()
            file.setLastModified(now)
        }
        return CommandResult(0, "Touched ${paths.joinToString(", ")}")
    }

    private fun cmdCp(args: List<String>, cwd: File): CommandResult {
        val recursive = args.any { it.startsWith("-") && ('r' in it || 'R' in it) }
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.size < 2) return CommandResult(1, "", "cp: requires source and destination")
        val src = resolveFromCwd(cwd, paths[0]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid source") }
        val dstRaw = resolveFromCwd(cwd, paths[1]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid destination") }
        if (!src.exists()) return CommandResult(1, "", "cp: '${paths[0]}' not found")
        if (isInsideDownloadsVault(dstRaw)) {
            return CommandResult(1, "", "cp: /downloads is read-only; copy files from /downloads into workspace instead.")
        }
        val dst = if (dstRaw.exists() && dstRaw.isDirectory) File(dstRaw, src.name) else dstRaw
        if (src.isDirectory) {
            if (!recursive) return CommandResult(1, "", "cp: -r not specified; omitting directory '${paths[0]}'")
            src.copyRecursively(dst, overwrite = true)
        } else {
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
        }
        return CommandResult(0, "Copied ${displayPathOf(src)} -> ${displayPathOf(dst)}")
    }

    private fun cmdMv(args: List<String>, cwd: File): CommandResult {
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.size < 2) return CommandResult(1, "", "mv: requires source and destination")
        val src = resolveFromCwd(cwd, paths[0]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid source") }
        val dstRaw = resolveFromCwd(cwd, paths[1]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid destination") }
        if (!src.exists()) return CommandResult(1, "", "mv: '${paths[0]}' not found")
        if (src == fileManager.workspaceRoot) return CommandResult(1, "", "mv: cannot move workspace root")
        if (isInsideDownloadsVault(src) || isInsideDownloadsVault(dstRaw)) {
            return CommandResult(1, "", "mv: /downloads is read-only; use 'cp' to copy files into workspace.")
        }
        val dst = if (dstRaw.exists() && dstRaw.isDirectory) File(dstRaw, src.name) else dstRaw
        dst.parentFile?.mkdirs()
        if (!src.renameTo(dst)) {
            if (src.isDirectory) src.copyRecursively(dst, overwrite = true) else src.copyTo(dst, overwrite = true)
            src.deleteRecursively()
        }
        return CommandResult(0, "Moved ${paths[0]} -> ${displayPathOf(dst)}")
    }

    private fun cmdRm(args: List<String>, cwd: File): CommandResult {
        val flags = args.filter { it.startsWith("-") }.joinToString("")
        val recursive = 'r' in flags || 'R' in flags
        val force = 'f' in flags
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.isEmpty()) return CommandResult(1, "", "rm: missing operand")
        for (p in paths) {
            val target = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (target == fileManager.workspaceRoot) return CommandResult(1, "", "rm: refusing to remove workspace root")
            if (isInsideDownloadsVault(target)) {
                return CommandResult(1, "", "rm: /downloads is read-only in shell; remove files from the Downloads Vault card.")
            }
            if (!target.exists()) {
                if (force) continue
                return CommandResult(1, "", "rm: cannot remove '$p': No such file or directory")
            }
            if (target.isDirectory && !recursive) {
                return CommandResult(1, "", "rm: cannot remove '$p': Is a directory (use -r)")
            }
            val ok = if (target.isDirectory) target.deleteRecursively() else target.delete()
            if (!ok && !force) return CommandResult(1, "", "rm: failed to remove '$p'")
        }
        return CommandResult(0, "Removed ${paths.joinToString(", ")}")
    }

    private fun cmdFind(args: List<String>, cwd: File): CommandResult {
        var baseArg = "."
        var nameGlob: String? = null
        var typeFilter: String? = null
        var i = 0
        if (args.isNotEmpty() && !args[0].startsWith("-")) {
            baseArg = args[0]
            i = 1
        }
        while (i < args.size) {
            when (args[i]) {
                "-name", "-iname" -> if (i + 1 < args.size) { nameGlob = args[i + 1]; i += 2 } else i++
                "-type" -> if (i + 1 < args.size) { typeFilter = args[i + 1]; i += 2 } else i++
                else -> i++
            }
        }
        val base = resolveFromCwd(cwd, baseArg).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
        if (!base.exists()) return CommandResult(1, "", "find: '$baseArg': No such file or directory")
        val regex = nameGlob?.let {
            Regex("^" + Regex.escape(it).replace("\\*", ".*").replace("\\?", ".") + "$", RegexOption.IGNORE_CASE)
        }
        val results = mutableListOf<String>()
        base.walkTopDown().maxDepth(8).forEach { f ->
            if (results.size >= 300) return@forEach
            val typeOk = when (typeFilter) {
                "f" -> f.isFile
                "d" -> f.isDirectory
                else -> true
            }
            val nameOk = regex == null || regex.matches(f.name)
            if (typeOk && nameOk) {
                results.add(fileManager.relativePathOf(f).ifEmpty { "." })
            }
        }
        return CommandResult(0, results.joinToString("\n"))
    }

    private fun cmdGrep(args: List<String>, cwd: File): CommandResult {
        val flags = args.filter { it.startsWith("-") }.joinToString("")
        val ignoreCase = 'i' in flags
        val positional = args.filterNot { it.startsWith("-") }
        if (positional.isEmpty()) return CommandResult(1, "", "grep: missing search pattern")
        val pattern = positional[0]
        val targetPath = positional.getOrElse(1) { "." }
        val target = resolveFromCwd(cwd, targetPath).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
        if (!target.exists()) return CommandResult(1, "", "grep: $targetPath: No such file or directory")

        val out = StringBuilder()
        var matches = 0
        val files = if (target.isFile) sequenceOf(target) else target.walkTopDown().maxDepth(8).filter { it.isFile }
        for (file in files) {
            if (matches >= 150) break
            if (file.length() > 1024 * 1024) continue
            runCatching {
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEachIndexed { idx, line ->
                        if (matches >= 150) return@forEachIndexed
                        if (line.contains(pattern, ignoreCase = ignoreCase)) {
                            out.appendLine("${fileManager.relativePathOf(file)}:${idx + 1}:${line.take(220)}")
                            matches++
                        }
                    }
                }
            }
        }
        return CommandResult(if (matches > 0) 0 else 1, out.toString().trimEnd())
    }

    private fun cmdZip(args: List<String>, cwd: File): CommandResult {
        val positional = args.filterNot { it.startsWith("-") }
        if (positional.size < 2) return CommandResult(1, "", "zip: usage: zip <archive.zip> <source_path>")
        val zipOutFile = resolveFromCwd(cwd, positional[0]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid archive path") }
        val src = resolveFromCwd(cwd, positional[1]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid source path") }
        if (!src.exists()) return CommandResult(1, "", "zip: '${positional[1]}' not found")
        zipOutFile.parentFile?.mkdirs()

        var count = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipOutFile))).use { zos ->
            fun add(f: File, entryName: String) {
                if (f.isDirectory) {
                    f.listFiles().orEmpty().sortedBy { it.name.lowercase() }.forEach { child ->
                        add(child, "$entryName/${child.name}")
                    }
                } else if (f.isFile && f.canonicalPath != zipOutFile.canonicalPath) {
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(f).use { it.copyTo(zos) }
                    zos.closeEntry()
                    count++
                }
            }
            add(src, src.name)
        }
        return CommandResult(0, "Created ${fileManager.relativePathOf(zipOutFile)} ($count files, ${zipOutFile.length()} bytes)")
    }

    private fun cmdUnzip(args: List<String>, cwd: File): CommandResult {
        val positional = args.filterNot { it.startsWith("-") }
        if (positional.isEmpty()) return CommandResult(1, "", "unzip: usage: unzip <archive.zip> [dest_dir]")
        val zipFile = resolveFromCwd(cwd, positional[0]).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid zip path") }
        if (!zipFile.exists() || !zipFile.isFile) return CommandResult(1, "", "unzip: '${positional[0]}' not found")
        val destDir = resolveFromCwd(cwd, positional.getOrElse(1) { "." }).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid dest dir") }
        destDir.mkdirs()
        val destCanonical = destDir.canonicalPath + File.separator
        var extracted = 0
        var totalBytes = 0L

        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name).canonicalFile
                if (!outFile.path.startsWith(destCanonical) && outFile.path != destDir.canonicalPath) {
                    return CommandResult(1, "", "unzip: blocked zip-slip entry '${entry.name}'")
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
                            if (totalBytes > 50L * 1024L * 1024L) {
                                return CommandResult(1, "", "unzip: archive exceeds 50 MB safety limit")
                            }
                            fos.write(buf, 0, r)
                        }
                    }
                    extracted++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return CommandResult(0, "Extracted $extracted file(s) to ${fileManager.relativePathOf(destDir).ifEmpty { "." }}")
    }

    private fun cmdSha256(args: List<String>, cwd: File): CommandResult {
        val paths = args.filterNot { it.startsWith("-") }
        if (paths.isEmpty()) return CommandResult(1, "", "sha256sum: missing file operand")
        val out = StringBuilder()
        for (p in paths) {
            val file = resolveFromCwd(cwd, p).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
            if (!file.exists() || !file.isFile) return CommandResult(1, "", "sha256sum: $p: No such file")
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(8192)
                while (true) {
                    val r = fis.read(buf)
                    if (r <= 0) break
                    digest.update(buf, 0, r)
                }
            }
            val hex = digest.digest().joinToString("") { "%02x".format(it) }
            out.appendLine("$hex  $p")
        }
        return CommandResult(0, out.toString().trimEnd())
    }

    private fun cmdDu(args: List<String>, cwd: File): CommandResult {
        val targetArg = args.firstOrNull { !it.startsWith("-") } ?: "."
        val target = resolveFromCwd(cwd, targetArg).getOrElse { return CommandResult(1, "", it.localizedMessage ?: "Invalid path") }
        if (!target.exists()) return CommandResult(1, "", "du: '$targetArg' not found")
        var total = 0L
        target.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return CommandResult(0, "${total / 1024}K\t${fileManager.relativePathOf(target).ifEmpty { "." }} ($total bytes)")
    }

    private fun cmdDf(cwd: File): CommandResult {
        val totalMb = cwd.totalSpace / (1024L * 1024L)
        val freeMb = cwd.usableSpace / (1024L * 1024L)
        return CommandResult(0, "Workspace storage: ${freeMb}MB available / ${totalMb}MB total")
    }

    private fun cmdWhich(args: List<String>): CommandResult {
        val target = args.firstOrNull() ?: return CommandResult(1, "", "which: missing command name")
        return when {
            target in BUILT_IN_COMMANDS -> CommandResult(0, "builtin:$target")
            target in ALLOWLISTED_SYSTEM_BINARIES -> {
                val bin = File("/system/bin", target)
                if (bin.exists()) CommandResult(0, bin.absolutePath)
                else CommandResult(1, "", "$target not found on this device")
            }
            else -> CommandResult(1, "", "$target not available in sandboxed shell")
        }
    }

    private fun runAllowlistedSystemBinary(
        binaryName: String,
        cmdArgs: List<String>,
        cwd: File,
        timeoutMs: Long
    ): CommandResult {
        val binFile = File("/system/bin", binaryName)
        if (!binFile.exists() || !binFile.canExecute()) {
            return CommandResult(127, "", "System utility '$binaryName' is not installed on this Android build.")
        }

        // Validate every argument so no path (even flag-embedded) can escape the workspace
        val safeArgs = mutableListOf<String>()
        for (arg in cmdArgs) {
            if (arg.contains('\u0000')) {
                return CommandResult(1, "", "Argument contains illegal null byte.")
            }
            if (arg.contains("..")) {
                return CommandResult(1, "", "Access denied: parent directory traversal ('..') is not allowed in '$arg'.")
            }
            if (arg.startsWith("-")) {
                val eqIdx = arg.indexOf('=')
                if (eqIdx > 0) {
                    val rhs = arg.substring(eqIdx + 1)
                    if (rhs.startsWith("/") || rhs.contains("\\")) {
                        val resolved = resolveFromCwd(cwd, rhs).getOrElse {
                            return CommandResult(1, "", it.localizedMessage ?: "Flag path argument '$arg' denied.")
                        }
                        safeArgs.add("${arg.substring(0, eqIdx + 1)}${resolved.absolutePath}")
                        continue
                    }
                } else if (arg.length > 2 && arg.contains('/')) {
                    return CommandResult(1, "", "Access denied: inline path flag '$arg' is not allowed.")
                }
                safeArgs.add(arg)
                continue
            }
            val looksLikePath = arg.contains('/') || arg.contains('\\')
            if (looksLikePath) {
                val resolved = resolveFromCwd(cwd, arg).getOrElse {
                    return CommandResult(1, "", it.localizedMessage ?: "Path argument '$arg' denied.")
                }
                safeArgs.add(resolved.absolutePath)
            } else {
                safeArgs.add(arg)
            }
        }

        return try {
            val process = ProcessBuilder(listOf(binFile.absolutePath) + safeArgs)
                .directory(cwd)
                .start()

            val stdoutBytes = ByteArrayOutputStream()
            val stderrBytes = ByteArrayOutputStream()
            val outThread = Thread {
                runCatching { copyCapped(process.inputStream, stdoutBytes, MAX_OUTPUT_BYTES) }
            }
            val errThread = Thread {
                runCatching { copyCapped(process.errorStream, stderrBytes, MAX_OUTPUT_BYTES / 2) }
            }
            outThread.start()
            errThread.start()

            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(500)
                errThread.join(500)
                return CommandResult(
                    exitCode = 124,
                    stdout = stdoutBytes.toString(Charsets.UTF_8.name()),
                    stderr = "Command '$binaryName' timed out after ${timeoutMs}ms."
                )
            }
            outThread.join(1000)
            errThread.join(1000)
            CommandResult(
                exitCode = process.exitValue(),
                stdout = stdoutBytes.toString(Charsets.UTF_8.name()).trimEnd(),
                stderr = stderrBytes.toString(Charsets.UTF_8.name()).trimEnd()
            )
        } catch (e: Exception) {
            CommandResult(1, "", "Execution failed: ${e.localizedMessage ?: e.javaClass.simpleName}")
        }
    }

    private fun copyCapped(input: java.io.InputStream, out: ByteArrayOutputStream, maxBytes: Int) {
        val buf = ByteArray(4096)
        var written = 0
        while (true) {
            val r = input.read(buf)
            if (r <= 0) break
            val allow = (maxBytes - written).coerceAtLeast(0)
            if (allow > 0) {
                val toWrite = r.coerceAtMost(allow)
                out.write(buf, 0, toWrite)
                written += toWrite
            }
        }
    }

    private data class CommandSegment(val command: String, val stopOnFailure: Boolean)

    private fun splitChainedSegments(raw: String): List<CommandSegment> {
        val segments = mutableListOf<CommandSegment>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\'' && !inDouble -> { inSingle = !inSingle; current.append(c); i++ }
                c == '"' && !inSingle -> { inDouble = !inDouble; current.append(c); i++ }
                !inSingle && !inDouble && c == '&' && i + 1 < raw.length && raw[i + 1] == '&' -> {
                    val seg = current.toString().trim()
                    if (seg.isNotEmpty()) segments.add(CommandSegment(seg, stopOnFailure = true))
                    current.clear()
                    i += 2
                }
                !inSingle && !inDouble && c == ';' -> {
                    val seg = current.toString().trim()
                    if (seg.isNotEmpty()) segments.add(CommandSegment(seg, stopOnFailure = false))
                    current.clear()
                    i++
                }
                else -> { current.append(c); i++ }
            }
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) segments.add(CommandSegment(tail, stopOnFailure = true))
        return segments
    }

    private fun tokenizeCommandLine(input: String): Result<List<String>> {
        val tokens = mutableListOf<String>()
        val buf = StringBuilder()
        var inSingle = false
        var inDouble = false
        var hasToken = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c == '\\' && !inSingle && i + 1 < input.length -> {
                    buf.append(input[i + 1])
                    hasToken = true
                    i += 2
                }
                c == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    hasToken = true
                    i++
                }
                c == '"' && !inSingle -> {
                    inDouble = !inDouble
                    hasToken = true
                    i++
                }
                c.isWhitespace() && !inSingle && !inDouble -> {
                    if (hasToken) {
                        tokens.add(buf.toString())
                        buf.clear()
                        hasToken = false
                    }
                    i++
                }
                else -> {
                    buf.append(c)
                    hasToken = true
                    i++
                }
            }
        }
        if (inSingle || inDouble) {
            return Result.failure(IllegalArgumentException("Unterminated quote in command."))
        }
        if (hasToken) tokens.add(buf.toString())
        return Result.success(tokens)
    }
}
