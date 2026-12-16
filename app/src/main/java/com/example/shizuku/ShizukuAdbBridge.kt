package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import com.example.BuildConfig
import com.example.service.RemoteControlAccessibilityService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicBoolean

data class ShizukuBridgeState(
    val isShizukuInstalled: Boolean = false,
    val isBinderAlive: Boolean = false,
    val isPermissionGranted: Boolean = false,
    val isServiceBound: Boolean = false,
    val isBusy: Boolean = false,
    val shizukuVersion: Int = -1,
    val privilegedUid: Int = -1,
    val privilegeLabel: String = "Not Authorized",
    val statusMessage: String = "Open Shizuku -> Authorized apps or tap Request Shizuku Permission to unlock ADB-level features.",
    val lastActionOutput: String? = null,
    val lastCheckedAtMs: Long = 0L
) {
    val isReadyForAdb: Boolean
        get() = isBinderAlive && isPermissionGranted
}

data class AdbCommandResult(
    val success: Boolean,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false,
    val durationMs: Long = 0L
) {
    fun formattedOutput(): String = buildString {
        if (stdout.isNotBlank()) append(stdout.trimEnd())
        if (stderr.isNotBlank()) {
            if (isNotEmpty()) append("\n")
            append("[stderr] ").append(stderr.trimEnd())
        }
        if (isEmpty()) {
            append(if (success) "(completed with no output, exit=0)" else "(failed with exit=$exitCode)")
        }
    }
}

/**
 * Manages Shizuku Manager discovery, permission requests (so Remote MCP appears in Shizuku's
 * "Authorized apps" list), privileged UserService binding, and validated ADB-level operations.
 */
object ShizukuAdbBridge {

    private const val TAG = "ShizukuAdbBridge"
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val PERMISSION_REQUEST_CODE = 42091

    private val PACKAGE_REGEX = Regex("^[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+$")
    private val PERMISSION_REGEX = Regex("^[a-zA-Z0-9_.]{3,128}$")
    private val SETTING_KEY_REGEX = Regex("^[a-zA-Z0-9_.-]{1,96}$")
    private val KEYCODE_REGEX = Regex("^[A-Z0-9_]{1,40}$")
    private val ALLOWED_NAMESPACES = setOf("system", "secure", "global")

    private val BLOCKED_SHELL_PATTERNS = listOf(
        Regex("""\brm\s+-[^\s]*r[^\s]*f?\s+/(\s|$|\*)""", RegexOption.IGNORE_CASE),
        Regex("""\bmkfs(\.[a-z0-9]+)?\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdd\b.*\bof=/dev/""", RegexOption.IGNORE_CASE),
        Regex("""\breboot\s+(bootloader|recovery|edl|fastboot)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(fastboot|flash_image|wipe|factory_reset|format\s+/dev)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bsu\s+-c\b""", RegexOption.IGNORE_CASE)
    )

    private val initialized = AtomicBoolean(false)
    @Volatile private var appContext: Context? = null
    @Volatile private var remoteBinder: IBinder? = null
    @Volatile private var pendingBindDeferred: CompletableDeferred<IBinder?>? = null

    private val _state = MutableStateFlow(ShizukuBridgeState())
    val state: StateFlow<ShizukuBridgeState> = _state.asStateFlow()

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        Log.i(TAG, "Shizuku binder received")
        appContext?.let { refreshStatus(it, autoBindIfAuthorized = true) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        Log.w(TAG, "Shizuku binder died")
        remoteBinder = null
        pendingBindDeferred?.complete(null)
        pendingBindDeferred = null
        appContext?.let { refreshStatus(it, autoBindIfAuthorized = false) }
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == PERMISSION_REQUEST_CODE) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            Log.i(TAG, "Shizuku permission result: granted=$granted")
            appContext?.let { ctx ->
                refreshStatus(ctx, autoBindIfAuthorized = granted)
                if (!granted) {
                    _state.update {
                        it.copy(
                            statusMessage = "Shizuku permission denied. You can enable Remote MCP anytime inside Shizuku -> Authorized apps."
                        )
                    }
                }
            }
        }
    }

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            Log.i(TAG, "ShizukuAdbUserService connected: $name")
            remoteBinder = service
            pendingBindDeferred?.complete(service)
            pendingBindDeferred = null
            if (service != null) {
                val ping = pingRemoteBinder(service)
                _state.update {
                    it.copy(
                        isServiceBound = true,
                        privilegedUid = ping?.first ?: 2000,
                        privilegeLabel = ping?.third ?: "ADB Shell (uid=2000)",
                        statusMessage = "Shizuku authorized & ADB service live (${ping?.third ?: "uid=2000"}).",
                        lastCheckedAtMs = System.currentTimeMillis()
                    )
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            Log.w(TAG, "ShizukuAdbUserService disconnected")
            remoteBinder = null
            _state.update {
                it.copy(
                    isServiceBound = false,
                    lastCheckedAtMs = System.currentTimeMillis()
                )
            }
        }
    }

    fun initialize(context: Context) {
        appContext = context.applicationContext
        if (initialized.compareAndSet(false, true)) {
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
            }.onFailure { err ->
                Log.w(TAG, "Failed to register Shizuku listeners: ${err.localizedMessage}")
            }
        }
        runCatching {
            rikka.shizuku.ShizukuProvider.requestBinderForNonProviderProcess(context.applicationContext)
        }.onFailure { err ->
            Log.w(TAG, "ShizukuProvider requestBinderForNonProviderProcess failed: ${err.localizedMessage}")
        }
        refreshStatus(context.applicationContext, autoBindIfAuthorized = true)
    }

    fun isShizukuInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun refreshStatus(context: Context, autoBindIfAuthorized: Boolean = true): ShizukuBridgeState {
        appContext = context.applicationContext
        val installed = isShizukuInstalled(context)
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val version = if (binderAlive) runCatching { Shizuku.getVersion() }.getOrDefault(-1) else -1
        val granted = if (binderAlive) {
            runCatching {
                if (Shizuku.isPreV11()) false
                else Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            false
        }

        val currentBinder = remoteBinder?.takeIf { it.isBinderAlive }
        if (currentBinder == null) {
            remoteBinder = null
        }
        val uid = if (binderAlive && granted) {
            val pingUid = currentBinder?.let { pingRemoteBinder(it)?.first }
            pingUid ?: runCatching { Shizuku.getUid() }.getOrDefault(-1)
        } else {
            -1
        }
        val privLabel = when {
            !granted -> "Not Authorized"
            uid == 0 -> "Root (uid=0)"
            uid == 2000 -> "ADB Shell (uid=2000)"
            uid > 0 -> "Privileged (uid=$uid)"
            else -> "Authorized (Ready)"
        }

        val message = when {
            !installed -> "Shizuku app is not installed. Install Shizuku to authorize ADB-level features without a PC."
            !binderAlive -> "Shizuku is installed, but its wireless ADB service is not running yet. Start Shizuku first."
            !granted -> "Shizuku is running (v$version). Tap 'Authorize via Shizuku' or enable Remote MCP in Shizuku -> Authorized apps."
            currentBinder != null -> "Shizuku authorized & ADB UserService active ($privLabel)."
            else -> "Shizuku authorized ($privLabel). Binding privileged ADB UserService..."
        }

        val next = _state.value.copy(
            isShizukuInstalled = installed,
            isBinderAlive = binderAlive,
            isPermissionGranted = granted,
            isServiceBound = currentBinder != null,
            shizukuVersion = version,
            privilegedUid = uid,
            privilegeLabel = privLabel,
            statusMessage = message,
            lastCheckedAtMs = System.currentTimeMillis()
        )
        _state.value = next

        if (autoBindIfAuthorized && binderAlive && granted && currentBinder == null) {
            bindUserServiceInternal()
        }
        return next
    }

    fun testRebind(context: Context): String {
        appContext = context.applicationContext
        remoteBinder = null
        val st = refreshStatus(context, autoBindIfAuthorized = false)
        if (!st.isBinderAlive) {
            return "Shizuku binder is dead or not running. Start Shizuku service first."
        }
        if (!st.isPermissionGranted) {
            return "Shizuku permission not granted. Authorize Remote MCP in Shizuku -> Authorized apps."
        }
        val deferred = bindUserServiceInternal()
        return "Re-binding Shizuku UserService IPC... check live status."
    }

    fun requestPermission(context: Context): String {
        appContext = context.applicationContext
        val status = refreshStatus(context, autoBindIfAuthorized = true)
        if (!status.isShizukuInstalled) {
            return "Shizuku is not installed on this device. Install Shizuku from Play Store or GitHub first."
        }
        if (!status.isBinderAlive) {
            openShizukuManager(context)
            return "Opening Shizuku — start the Shizuku Wireless Debugging service first, then return here."
        }
        if (status.isPermissionGranted) {
            bindUserServiceInternal()
            return "Already authorized in Shizuku (${status.privilegeLabel})."
        }
        return runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                openShizukuManager(context)
                "Permission was previously denied. Enable Remote MCP inside Shizuku -> Authorized apps."
            } else {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
                "Shizuku authorization dialog requested."
            }
        }.getOrElse { err ->
            "Unable to request Shizuku permission: ${err.localizedMessage ?: err.javaClass.simpleName}"
        }
    }

    fun openShizukuManager(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(launchIntent)
                true
            }.getOrDefault(false)
        }
        val playIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://shizuku.rikka.app/download/")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(playIntent)
            true
        }.getOrDefault(false)
    }

    private fun buildUserServiceArgs(): Shizuku.UserServiceArgs {
        return Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShizukuAdbUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shizuku_adb")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private fun bindUserServiceInternal(): CompletableDeferred<IBinder?> {
        remoteBinder?.takeIf { it.isBinderAlive }?.let { existing ->
            return CompletableDeferred(existing)
        }
        val deferred = CompletableDeferred<IBinder?>()
        pendingBindDeferred = deferred
        runCatching {
            Shizuku.bindUserService(buildUserServiceArgs(), userServiceConnection)
        }.onFailure { err ->
            Log.w(TAG, "bindUserService failed: ${err.localizedMessage}")
            deferred.complete(null)
            pendingBindDeferred = null
        }
        return deferred
    }

    private suspend fun ensureServiceBinder(): IBinder? {
        val ctx = appContext ?: return null
        val st = refreshStatus(ctx, autoBindIfAuthorized = false)
        if (!st.isBinderAlive || !st.isPermissionGranted) return null
        remoteBinder?.takeIf { it.isBinderAlive }?.let { return it }
        val deferred = bindUserServiceInternal()
        return withTimeoutOrNull(4_500L) { deferred.await() }
    }

    private fun pingRemoteBinder(binder: IBinder): Triple<Int, Int, String>? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(ShizukuAdbUserService.INTERFACE_DESCRIPTOR)
            binder.transact(ShizukuAdbUserService.TRANSACTION_PING, data, reply, 0)
            reply.readException()
            val uid = reply.readInt()
            val pid = reply.readInt()
            val label = reply.readString().orEmpty()
            Triple(uid, pid, label)
        } catch (e: Exception) {
            Log.w(TAG, "pingRemoteBinder failed: ${e.localizedMessage}")
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    suspend fun execArgv(argv: List<String>, timeoutMs: Long = 10_000L): AdbCommandResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val binder = ensureServiceBinder()
                ?: return@withContext AdbCommandResult(
                    success = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = "Shizuku is not authorized or running. Authorize Remote MCP in Shizuku -> Authorized apps first.",
                    durationMs = System.currentTimeMillis() - start
                )
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(ShizukuAdbUserService.INTERFACE_DESCRIPTOR)
                data.writeStringArray(argv.toTypedArray())
                data.writeLong(timeoutMs.coerceIn(1_000L, 30_000L))
                binder.transact(ShizukuAdbUserService.TRANSACTION_EXEC_ARGV, data, reply, 0)
                reply.readException()
                val exitCode = reply.readInt()
                val stdout = reply.readString().orEmpty()
                val stderr = reply.readString().orEmpty()
                val timedOut = reply.readInt() == 1
                AdbCommandResult(
                    success = exitCode == 0 && !timedOut,
                    exitCode = exitCode,
                    stdout = stdout,
                    stderr = stderr,
                    timedOut = timedOut,
                    durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                )
            } catch (e: Exception) {
                remoteBinder = null
                AdbCommandResult(
                    success = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = "Shizuku IPC error: ${e.localizedMessage ?: e.javaClass.simpleName}",
                    durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                )
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

    suspend fun execValidatedShell(command: String, timeoutMs: Long = 12_000L): AdbCommandResult =
        withContext(Dispatchers.IO) {
            val trimmed = command.trim()
            if (trimmed.isEmpty()) {
                return@withContext AdbCommandResult(false, -1, "", "Command cannot be empty.")
            }
            if (trimmed.length > 1000) {
                return@withContext AdbCommandResult(false, -1, "", "Command exceeds 1000 character safety limit.")
            }
            if (BLOCKED_SHELL_PATTERNS.any { it.containsMatchIn(trimmed) }) {
                return@withContext AdbCommandResult(
                    false,
                    -1,
                    "",
                    "Blocked destructive shell command by Remote MCP safety policy."
                )
            }
            val start = System.currentTimeMillis()
            val binder = ensureServiceBinder()
                ?: return@withContext AdbCommandResult(
                    success = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = "Shizuku is not authorized or running. Authorize Remote MCP in Shizuku -> Authorized apps first.",
                    durationMs = System.currentTimeMillis() - start
                )
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(ShizukuAdbUserService.INTERFACE_DESCRIPTOR)
                data.writeString(trimmed)
                data.writeLong(timeoutMs.coerceIn(1_000L, 30_000L))
                binder.transact(ShizukuAdbUserService.TRANSACTION_EXEC_SHELL, data, reply, 0)
                reply.readException()
                val exitCode = reply.readInt()
                val stdout = reply.readString().orEmpty()
                val stderr = reply.readString().orEmpty()
                val timedOut = reply.readInt() == 1
                AdbCommandResult(
                    success = exitCode == 0 && !timedOut,
                    exitCode = exitCode,
                    stdout = stdout,
                    stderr = stderr,
                    timedOut = timedOut,
                    durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                )
            } catch (e: Exception) {
                remoteBinder = null
                AdbCommandResult(
                    success = false,
                    exitCode = -1,
                    stdout = "",
                    stderr = "Shizuku shell IPC error: ${e.localizedMessage ?: e.javaClass.simpleName}",
                    durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                )
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

    // ==================== HIGH-LEVEL SAFE ADB-LEVEL OPERATIONS ====================

    suspend fun injectInputTap(x: Int, y: Int): AdbCommandResult {
        val sx = x.coerceIn(0, 10000)
        val sy = y.coerceIn(0, 10000)
        return execArgv(listOf("input", "tap", sx.toString(), sy.toString()))
    }

    suspend fun injectInputSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 300): AdbCommandResult {
        return execArgv(
            listOf(
                "input",
                "swipe",
                x1.coerceIn(0, 10000).toString(),
                y1.coerceIn(0, 10000).toString(),
                x2.coerceIn(0, 10000).toString(),
                y2.coerceIn(0, 10000).toString(),
                durationMs.coerceIn(50, 5000).toString()
            )
        )
    }

    suspend fun injectInputText(rawText: String): AdbCommandResult {
        val clean = rawText.take(300)
        if (clean.isEmpty()) return AdbCommandResult(false, -1, "", "Text cannot be empty.")
        // Android's `input text` treats `%s` as space and passes argv directly without shell parsing
        val encoded = clean.replace(" ", "%s")
        return execArgv(listOf("input", "text", encoded))
    }

    suspend fun injectKeyEvent(rawKey: String, longPress: Boolean = false): AdbCommandResult {
        val clean = rawKey.trim().uppercase()
        if (!KEYCODE_REGEX.matches(clean)) {
            return AdbCommandResult(false, -1, "", "Invalid keycode '$rawKey'. Example: KEYCODE_HOME, KEYCODE_BACK, KEYCODE_ENTER, or 66.")
        }
        val argv = buildList {
            add("input")
            add("keyevent")
            if (longPress) add("--longpress")
            add(clean)
        }
        return execArgv(argv)
    }

    suspend fun listPackages(filter: String = "third_party", query: String = ""): AdbCommandResult {
        val argv = mutableListOf("pm", "list", "packages")
        when (filter.lowercase()) {
            "third_party", "user" -> argv.add("-3")
            "system" -> argv.add("-s")
            "enabled" -> argv.add("-e")
            "disabled" -> argv.add("-d")
            else -> Unit
        }
        val res = execArgv(argv)
        if (!res.success || query.isBlank()) return res
        val filtered = res.stdout.lines().filter { it.contains(query, ignoreCase = true) }.joinToString("\n")
        return res.copy(stdout = filtered)
    }

    suspend fun grantOrRevokePermission(packageName: String, permission: String, grant: Boolean): AdbCommandResult {
        val pkg = packageName.trim()
        val perm = permission.trim()
        if (!PACKAGE_REGEX.matches(pkg)) {
            return AdbCommandResult(false, -1, "", "Invalid Android package name: $packageName")
        }
        if (!PERMISSION_REGEX.matches(perm)) {
            return AdbCommandResult(false, -1, "", "Invalid Android permission name: $permission")
        }
        val verb = if (grant) "grant" else "revoke"
        return execArgv(listOf("pm", verb, pkg, perm))
    }

    suspend fun forceStopPackage(packageName: String): AdbCommandResult {
        val pkg = packageName.trim()
        if (!PACKAGE_REGEX.matches(pkg)) {
            return AdbCommandResult(false, -1, "", "Invalid Android package name: $packageName")
        }
        return execArgv(listOf("am", "force-stop", pkg))
    }

    suspend fun getSetting(namespace: String, key: String): AdbCommandResult {
        val ns = namespace.trim().lowercase()
        val k = key.trim()
        if (ns !in ALLOWED_NAMESPACES) {
            return AdbCommandResult(false, -1, "", "Namespace must be one of: system, secure, global.")
        }
        if (!SETTING_KEY_REGEX.matches(k)) {
            return AdbCommandResult(false, -1, "", "Invalid setting key: $key")
        }
        return execArgv(listOf("settings", "get", ns, k))
    }

    suspend fun putSetting(namespace: String, key: String, value: String): AdbCommandResult {
        val ns = namespace.trim().lowercase()
        val k = key.trim()
        if (ns !in ALLOWED_NAMESPACES) {
            return AdbCommandResult(false, -1, "", "Namespace must be one of: system, secure, global.")
        }
        if (!SETTING_KEY_REGEX.matches(k)) {
            return AdbCommandResult(false, -1, "", "Invalid setting key: $key")
        }
        if (value.length > 512 || value.contains('\u0000')) {
            return AdbCommandResult(false, -1, "", "Invalid setting value.")
        }
        return execArgv(listOf("settings", "put", ns, k, value))
    }

    suspend fun inspectSystem(target: String, filter: String = ""): AdbCommandResult {
        val argv = when (target.trim().lowercase()) {
            "top_activity", "activity" -> listOf("dumpsys", "activity", "activities")
            "battery" -> listOf("dumpsys", "battery")
            "meminfo" -> listOf("dumpsys", "meminfo")
            "displays", "window" -> listOf("dumpsys", "window", "displays")
            "logcat" -> listOf("logcat", "-d", "-t", "80")
            "props", "getprop" -> listOf("getprop")
            "processes", "ps" -> listOf("ps", "-A")
            "accessibility" -> listOf("settings", "get", "secure", "enabled_accessibility_services")
            "whitelist", "battery_whitelist" -> listOf("dumpsys", "deviceidle", "whitelist")
            else -> return AdbCommandResult(
                false,
                -1,
                "",
                "Unknown inspect target '$target'. Use: top_activity, battery, meminfo, displays, logcat, props, processes, accessibility, whitelist."
            )
        }
        val res = execArgv(argv, timeoutMs = 12_000L)
        if (!res.success) return res
        val filtered = if (filter.isNotBlank()) {
            res.stdout.lines().filter { it.contains(filter, ignoreCase = true) }.take(120).joinToString("\n")
        } else {
            res.stdout.lines().take(120).joinToString("\n")
        }
        return res.copy(stdout = filtered)
    }

    /**
     * One-tap ADB-level self-boost using Shizuku:
     * 1. Adds Remote MCP to Android's Doze / Battery Optimization whitelist
     * 2. Enables RemoteControlAccessibilityService persistently in Settings.Secure
     * 3. Grants POST_NOTIFICATIONS & WRITE_SECURE_SETTINGS to Remote MCP
     */
    suspend fun boostRemoteMcpWithShizuku(context: Context): String {
        _state.update { it.copy(isBusy = true) }
        return try {
            val pkg = context.packageName
            val a11yComponent = ComponentName(context, RemoteControlAccessibilityService::class.java).flattenToString()
            val lines = mutableListOf<String>()

            // 1. Battery Doze Whitelist
            val wl = execArgv(listOf("dumpsys", "deviceidle", "whitelist", "+$pkg"))
            lines += if (wl.success) "✓ Battery Doze whitelist granted" else "• Battery whitelist: ${wl.formattedOutput().take(80)}"

            // 2. Grant WRITE_SECURE_SETTINGS + POST_NOTIFICATIONS
            val grantSecure = execArgv(listOf("pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"))
            lines += if (grantSecure.success) "✓ WRITE_SECURE_SETTINGS granted" else "• WRITE_SECURE_SETTINGS: ${grantSecure.stderr.take(60).ifBlank { "skipped" }}"

            val grantNotif = execArgv(listOf("pm", "grant", pkg, "android.permission.POST_NOTIFICATIONS"))
            lines += if (grantNotif.success) "✓ POST_NOTIFICATIONS granted" else "• POST_NOTIFICATIONS: already granted or API < 33"

            // 3. Persist Accessibility Service without clobbering existing enabled services
            val currentA11y = getSetting("secure", "enabled_accessibility_services")
            val existingServices = currentA11y.stdout.trim()
                .takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                ?.split(':')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val merged = (existingServices + a11yComponent).distinct().joinToString(":")
            val setA11y = putSetting("secure", "enabled_accessibility_services", merged)
            val enableFlag = putSetting("secure", "accessibility_enabled", "1")
            lines += if (setA11y.success && enableFlag.success) {
                "✓ Accessibility Service enabled via ADB"
            } else {
                "• Accessibility enable: ${(setA11y.stderr + " " + enableFlag.stderr).trim().take(80)}"
            }

            val summary = lines.joinToString("\n")
            _state.update { it.copy(isBusy = false, lastActionOutput = summary) }
            summary
        } catch (e: Exception) {
            val err = "Shizuku boost failed: ${e.localizedMessage ?: e.javaClass.simpleName}"
            _state.update { it.copy(isBusy = false, lastActionOutput = err) }
            err
        }
    }

    fun setBusy(busy: Boolean) {
        _state.update { it.copy(isBusy = busy) }
    }

    fun recordActionOutput(output: String) {
        _state.update { it.copy(isBusy = false, lastActionOutput = output) }
    }

    fun clearLastActionOutput() {
        _state.update { it.copy(lastActionOutput = null) }
    }
}
