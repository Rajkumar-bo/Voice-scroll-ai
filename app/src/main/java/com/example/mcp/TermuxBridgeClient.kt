package com.example.mcp

import android.content.Context
import android.content.Intent
import com.example.data.AppStateRegistry
import com.example.data.TermuxBridgeConfig
import com.example.data.TermuxBridgeStatus
import com.example.data.TermuxLinkState
import com.example.data.TermuxPacketChannel
import com.example.data.TermuxPacketLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Play-Policy-compliant local loopback HTTP client (`127.0.0.1` only) that links Remote MCP
 * to the user's Termux environment for whole-phone shell & `/sdcard/Download` CLI access.
 *
 * Security invariants:
 * - Strictly connects ONLY to `127.0.0.1` (loopback) to eliminate SSRF risk.
 * - Authenticates every request with a per-device random Bearer token stored in DataStore.
 * - Performs zero Dynamic Code Loading (`.dex`/`.jar`/`.so`) inside the app process.
 * - Honors both the explicit Termux Bridge ON/OFF toggle and global Read-Only Mode.
 */
object TermuxBridgeClient {

    const val TERMUX_PACKAGE = "com.termux"
    private const val LOOPBACK_HOST = "127.0.0.1"
    private const val MAX_OUTPUT_CHARS = 64 * 1024

    private val SAFE_TOKEN_REGEX = Regex("[^A-Za-z0-9_\\-]")

    private val MUTATING_COMMAND_TOKENS = listOf(
        "rm ", "rm\t", "mv ", "cp ", "mkdir ", "rmdir ", "touch ", "chmod ", "chown ",
        "dd ", "mkfs", "pkg install", "pkg upgrade", "pkg uninstall", "apt ",
        "pip install", "npm install", "yarn add", "git commit", "git push", "git reset",
        "git clean", "kill ", "pkill ", "tee ", "sed -i", ">", ">>"
    )

    fun isTermuxInstalled(context: Context): Boolean {
        return runCatching {
            val pm = context.packageManager
            pm.getLaunchIntentForPackage(TERMUX_PACKAGE) != null ||
                pm.getPackageInfo(TERMUX_PACKAGE, 0) != null
        }.getOrDefault(false)
    }

    fun openTermuxApp(context: Context): Boolean {
        val intent = runCatching {
            context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE)
        }.getOrNull() ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Generates a 1-tap copyable Termux command that ensures Python + storage symlinks exist,
     * installs a minimal loopback-only (`127.0.0.1`) authenticated HTTP bridge script in
     * `~/.remote_mcp_bridge.py`, and starts it with the user's exact device token.
     */
    fun buildTermuxSetupCommand(config: TermuxBridgeConfig): String {
        val safePort = config.port.coerceIn(1024, 65535)
        val safeToken = config.authToken.replace(SAFE_TOKEN_REGEX, "").ifBlank { "tmx_token" }
        return """
[ -d ~/storage ] || termux-setup-storage
command -v python3 >/dev/null 2>&1 || pkg install -y python
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock 2>/dev/null || true
cat << 'PYEOF' > ~/.remote_mcp_bridge.py
import hmac, json, os, socket, subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("REMOTE_MCP_PORT", "$safePort"))
TOKEN = os.environ.get("REMOTE_MCP_TOKEN", "")

class ReusableThreadingHTTPServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True

class BridgeHandler(BaseHTTPRequestHandler):
    def handle(self):
        try:
            peek = self.connection.recv(2, socket.MSG_PEEK)
            if len(peek) == 2 and peek[0] == 0x16 and peek[1] == 0x03:
                # Browser upgraded http://127.0.0.1 to https://; fail fast with TLS protocol_version alert
                self.connection.sendall(b"\x15\x03\x03\x00\x02\x02\x46")
                return
        except Exception:
            return
        try:
            super().handle()
        except (BrokenPipeError, ConnectionResetError):
            pass

    def _auth_ok(self):
        auth = self.headers.get("Authorization", "")
        expected = "Bearer " + TOKEN
        return bool(TOKEN) and hmac.compare_digest(auth, expected)

    def _send(self, code, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass

    def do_GET(self):
        if self.path == "/favicon.ico":
            self.send_response(204)
            self.send_header("Connection", "close")
            self.end_headers()
            return
        if not self._auth_ok():
            return self._send(401, {"ok": False, "error": "Unauthorized"})
        if self.path == "/health":
            home = os.path.expanduser("~")
            dl = os.path.join(home, "storage", "downloads")
            return self._send(200, {
                "ok": True,
                "home": home,
                "cwd": os.getcwd(),
                "storage_ready": os.path.isdir(dl) or os.path.isdir("/sdcard/Download")
            })
        return self._send(404, {"ok": False, "error": "Not found"})

    def do_POST(self):
        if not self._auth_ok():
            return self._send(401, {"ok": False, "error": "Unauthorized"})
        if self.path != "/exec":
            return self._send(404, {"ok": False, "error": "Not found"})
        length = min(int(self.headers.get("Content-Length", "0") or 0), 65536)
        raw = self.rfile.read(length).decode("utf-8", errors="replace")
        try:
            req = json.loads(raw or "{}")
            cmd = str(req.get("command", "")).strip()
            cwd = str(req.get("cwd", "")).strip() or os.path.expanduser("~")
            cwd = os.path.expanduser(cwd)
            if not os.path.isdir(cwd):
                cwd = os.path.expanduser("~")
            timeout = max(1, min(int(req.get("timeout_sec", 20)), 60))
            if not cmd:
                return self._send(400, {"ok": False, "error": "Missing command"})
            proc = subprocess.run(cmd, shell=True, cwd=cwd, capture_output=True, text=True, timeout=timeout)
            return self._send(200, {
                "ok": proc.returncode == 0,
                "exit_code": proc.returncode,
                "cwd": cwd,
                "stdout": (proc.stdout or "")[:65536],
                "stderr": (proc.stderr or "")[:32768]
            })
        except subprocess.TimeoutExpired:
            return self._send(408, {"ok": False, "exit_code": 124, "error": "Command timed out"})
        except Exception as e:
            return self._send(500, {"ok": False, "exit_code": 1, "error": str(e)})

print(f"Remote MCP Termux Bridge listening on http://127.0.0.1:{PORT}")
ReusableThreadingHTTPServer(("127.0.0.1", PORT), BridgeHandler).serve_forever()
PYEOF
(
  trap 'echo "Bridge stopped."; exit 0' INT TERM
  while true; do
    REMOTE_MCP_PORT=$safePort REMOTE_MCP_TOKEN='$safeToken' python3 ~/.remote_mcp_bridge.py
    rc=${'$'}?
    echo "Bridge exited (code=${'$'}rc) — restarting in 2s (Ctrl-C to stop)..."
    sleep 2
  done
)
        """.trimIndent()
    }

    suspend fun checkHealth(
        context: Context,
        config: TermuxBridgeConfig
    ): TermuxBridgeStatus = withContext(Dispatchers.IO) {
        val installed = isTermuxInstalled(context)
        val port = config.port.coerceIn(1024, 65535)
        val token = config.authToken.trim()
        val endpoint = "http://$LOOPBACK_HOST:$port/health"
        val maskedHeaders = "Authorization: Bearer ${maskToken(token)}\nAccept: application/json"
        val start = System.currentTimeMillis()

        var httpCode: Int? = null
        var responseBody = ""
        var connected = false
        var linkState = if (config.enabled) TermuxLinkState.OFFLINE else TermuxLinkState.STANDBY
        var home = ""
        var cwd = ""
        var storageReady = false
        var latencyMs: Long? = null
        var statusMessage = ""
        var errorDetail: String? = null

        val result = runCatching {
            val url = URL(endpoint)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                httpCode = code
                val body = readResponseBody(conn, code)
                responseBody = body
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                latencyMs = latency

                when (code) {
                    200 -> {
                        val json = runCatching { JSONObject(body) }.getOrNull() ?: JSONObject()
                        home = json.optString("home", "")
                        cwd = json.optString("cwd", "")
                        storageReady = json.optBoolean("storage_ready", false)
                        connected = true
                        linkState = if (latency >= 250L) TermuxLinkState.DEGRADED else TermuxLinkState.ONLINE
                        statusMessage = if (storageReady) {
                            "Connected to Termux (${latency}ms) • ~/storage/downloads ready"
                        } else {
                            "Connected to Termux (${latency}ms) • Run termux-setup-storage for /sdcard"
                        }
                    }
                    401 -> {
                        connected = false
                        linkState = TermuxLinkState.AUTH_ERROR
                        statusMessage = "Token mismatch (HTTP 401). Copy the updated setup command and restart the bridge in Termux."
                        errorDetail = "HTTP 401 Unauthorized"
                    }
                    else -> {
                        connected = false
                        linkState = TermuxLinkState.DEGRADED
                        statusMessage = "Termux bridge returned HTTP $code."
                        errorDetail = "HTTP $code"
                    }
                }
            } finally {
                conn.disconnect()
            }
        }

        if (result.isFailure) {
            val err = result.exceptionOrNull()
            val errMsg = err?.localizedMessage?.takeIf { it.isNotBlank() } ?: "Connection refused"
            latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            connected = false
            linkState = if (config.enabled) TermuxLinkState.OFFLINE else TermuxLinkState.STANDBY
            errorDetail = errMsg
            statusMessage = if (installed) {
                "Termux bridge offline on http://127.0.0.1:$port (stopped or killed under low RAM/HyperOS). Re-run the setup command with termux-wake-lock, then tap Test Bridge."
            } else {
                "Termux not detected (or bridge not started on http://127.0.0.1:$port). Install Termux (F-Droid/GitHub) and run the setup command."
            }
        }

        val probeDuration = latencyMs ?: (System.currentTimeMillis() - start).coerceAtLeast(1L)
        AppStateRegistry.recordTermuxPacket(
            TermuxPacketLog(
                channel = TermuxPacketChannel.TERMUX_HEALTH,
                method = "GET /health",
                endpoint = endpoint,
                statusCode = httpCode,
                statusLabel = when {
                    httpCode == 200 -> "200 OK"
                    httpCode == 401 -> "401 AUTH"
                    httpCode != null -> "HTTP $httpCode"
                    else -> "OFFLINE"
                },
                durationMs = probeDuration,
                requestBytes = maskedHeaders.toByteArray(Charsets.UTF_8).size,
                responseBytes = responseBody.toByteArray(Charsets.UTF_8).size,
                success = connected,
                summary = if (connected) {
                    "Heartbeat OK (${probeDuration}ms) • storage=${if (storageReady) "ready" else "pending"}"
                } else {
                    errorDetail ?: statusMessage.take(72)
                },
                requestHeadersPreview = maskedHeaders,
                requestPayloadPreview = "(GET heartbeat — no body)",
                responsePayloadPreview = responseBody.ifBlank { errorDetail ?: statusMessage }.take(4000),
                errorDetail = errorDetail
            )
        )

        AppStateRegistry.recordTermuxHealthProbe(
            installed = installed,
            connected = connected,
            linkState = linkState,
            latencyMs = if (connected) probeDuration else null,
            httpCode = httpCode,
            home = home,
            cwd = cwd,
            storageReady = storageReady,
            statusMessage = statusMessage
        )
    }

    suspend fun executeCommand(
        config: TermuxBridgeConfig,
        command: String,
        cwd: String = "",
        timeoutMs: Long = 20_000L,
        readOnlyMode: Boolean = false
    ): ToolExecutionResult = withContext(Dispatchers.IO) {
        val trimmedCmd = command.trim()
        val port = config.port.coerceIn(1024, 65535)
        val endpoint = "http://$LOOPBACK_HOST:$port/exec"
        val token = config.authToken.trim()
        val maskedHeaders = "Authorization: Bearer ${maskToken(token)}\nContent-Type: application/json; charset=utf-8"

        if (trimmedCmd.isEmpty()) {
            return@withContext ToolExecutionResult(false, "Parameter 'command' is required.")
        }
        if (!config.enabled) {
            val msg = "Termux Whole-Phone Shell Bridge is turned OFF. Enable the Termux Bridge toggle on the Remote MCP Control Dashboard first."
            AppStateRegistry.recordTermuxPacket(
                TermuxPacketLog(
                    channel = TermuxPacketChannel.TERMUX_EXEC,
                    method = "POST /exec",
                    endpoint = endpoint,
                    statusCode = null,
                    statusLabel = "BRIDGE OFF",
                    durationMs = 1L,
                    requestBytes = trimmedCmd.toByteArray(Charsets.UTF_8).size,
                    responseBytes = 0,
                    success = false,
                    summary = trimmedCmd.take(72),
                    requestHeadersPreview = maskedHeaders,
                    requestPayloadPreview = trimmedCmd,
                    responsePayloadPreview = msg,
                    errorDetail = "Bridge toggle disabled"
                )
            )
            return@withContext ToolExecutionResult(false, msg)
        }
        if (readOnlyMode && looksLikeMutatingCommand(trimmedCmd)) {
            val msg = "Blocked by Read-Only Mode: '$trimmedCmd' may modify files or packages on the phone."
            AppStateRegistry.recordTermuxPacket(
                TermuxPacketLog(
                    channel = TermuxPacketChannel.TERMUX_EXEC,
                    method = "POST /exec",
                    endpoint = endpoint,
                    statusCode = 403,
                    statusLabel = "READ-ONLY",
                    durationMs = 1L,
                    requestBytes = trimmedCmd.toByteArray(Charsets.UTF_8).size,
                    responseBytes = 0,
                    success = false,
                    summary = trimmedCmd.take(72),
                    requestHeadersPreview = maskedHeaders,
                    requestPayloadPreview = trimmedCmd,
                    responsePayloadPreview = msg,
                    errorDetail = "Blocked by Read-Only Mode"
                )
            )
            return@withContext ToolExecutionResult(false, msg)
        }

        val timeoutSec = (timeoutMs.coerceIn(1_000L, 60_000L) / 1000L).toInt().coerceIn(1, 60)
        val reqJson = JSONObject().apply {
            put("command", trimmedCmd)
            if (cwd.isNotBlank()) put("cwd", cwd.trim())
            put("timeout_sec", timeoutSec)
        }
        val reqWireBody = reqJson.toString()
        val reqBytes = reqWireBody.toByteArray(Charsets.UTF_8).size
        val startMs = System.currentTimeMillis()

        val result = runCatching {
            val url = URL(endpoint)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 3000
                readTimeout = (timeoutSec * 1000) + 4000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(reqWireBody)
                    writer.flush()
                }
                val code = conn.responseCode
                val body = readResponseBody(conn, code)
                val respBytes = body.toByteArray(Charsets.UTF_8).size
                val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

                if (code == 401) {
                    val authMsg = "Termux Bridge authentication failed (HTTP 401). Copy the current setup command from Remote MCP and restart the bridge in Termux."
                    AppStateRegistry.recordTermuxPacket(
                        TermuxPacketLog(
                            channel = TermuxPacketChannel.TERMUX_EXEC,
                            method = "POST /exec",
                            endpoint = endpoint,
                            statusCode = 401,
                            statusLabel = "401 AUTH",
                            durationMs = duration,
                            requestBytes = reqBytes,
                            responseBytes = respBytes,
                            success = false,
                            summary = trimmedCmd.take(72),
                            requestHeadersPreview = maskedHeaders,
                            requestPayloadPreview = reqJson.toString(2),
                            responsePayloadPreview = body.ifBlank { authMsg }.take(4000),
                            errorDetail = "HTTP 401 Unauthorized"
                        )
                    )
                    return@runCatching ToolExecutionResult(false, authMsg)
                }

                val parsed = runCatching { JSONObject(body) }.getOrNull()
                if (parsed == null) {
                    val badMsg = "Unexpected response from Termux Bridge (HTTP $code): ${body.take(400)}"
                    AppStateRegistry.recordTermuxPacket(
                        TermuxPacketLog(
                            channel = TermuxPacketChannel.TERMUX_EXEC,
                            method = "POST /exec",
                            endpoint = endpoint,
                            statusCode = code,
                            statusLabel = "HTTP $code",
                            durationMs = duration,
                            requestBytes = reqBytes,
                            responseBytes = respBytes,
                            success = false,
                            summary = trimmedCmd.take(72),
                            requestHeadersPreview = maskedHeaders,
                            requestPayloadPreview = reqJson.toString(2),
                            responsePayloadPreview = body.take(4000),
                            errorDetail = "Invalid JSON response"
                        )
                    )
                    return@runCatching ToolExecutionResult(false, badMsg)
                }

                val exitCode = parsed.optInt("exit_code", if (code == 200) 0 else 1)
                val stdout = parsed.optString("stdout", "").take(MAX_OUTPUT_CHARS)
                val stderr = parsed.optString("stderr", parsed.optString("error", "")).take(MAX_OUTPUT_CHARS / 2)
                val outPayload = JSONObject().apply {
                    put("target", "termux_whole_phone")
                    put("exit_code", exitCode)
                    put("cwd", parsed.optString("cwd", cwd.ifBlank { "~" }))
                    put("stdout", stdout)
                    if (stderr.isNotBlank()) put("stderr", stderr)
                    put("duration_ms", duration)
                }
                val succeeded = code == 200 && exitCode == 0
                AppStateRegistry.recordTermuxPacket(
                    TermuxPacketLog(
                        channel = TermuxPacketChannel.TERMUX_EXEC,
                        method = "POST /exec",
                        endpoint = endpoint,
                        statusCode = code,
                        statusLabel = if (code == 200) "200 • EXIT $exitCode" else "HTTP $code",
                        durationMs = duration,
                        requestBytes = reqBytes,
                        responseBytes = respBytes,
                        success = succeeded,
                        summary = trimmedCmd.take(72),
                        requestHeadersPreview = maskedHeaders,
                        requestPayloadPreview = reqJson.toString(2),
                        responsePayloadPreview = body.take(4000),
                        errorDetail = if (!succeeded && stderr.isNotBlank()) stderr.take(200) else null
                    )
                )
                ToolExecutionResult(
                    success = succeeded,
                    text = outPayload.toString(2)
                )
            } finally {
                conn.disconnect()
            }
        }

        result.getOrElse { err ->
            val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val errMsg = err.localizedMessage ?: "connection refused"
            AppStateRegistry.recordTermuxPacket(
                TermuxPacketLog(
                    channel = TermuxPacketChannel.TERMUX_EXEC,
                    method = "POST /exec",
                    endpoint = endpoint,
                    statusCode = null,
                    statusLabel = "CONN ERR",
                    durationMs = duration,
                    requestBytes = reqBytes,
                    responseBytes = 0,
                    success = false,
                    summary = trimmedCmd.take(72),
                    requestHeadersPreview = maskedHeaders,
                    requestPayloadPreview = reqJson.toString(2),
                    responsePayloadPreview = errMsg,
                    errorDetail = errMsg
                )
            )
            AppStateRegistry.updateTermuxBridgeStatus {
                it.copy(
                    isConnected = false,
                    linkState = TermuxLinkState.OFFLINE,
                    statusMessage = "Connection lost on 127.0.0.1:$port ($errMsg)."
                )
            }
            ToolExecutionResult(
                false,
                "Could not reach Termux Bridge on http://127.0.0.1:$port ($errMsg). " +
                    "If HyperOS stopped Termux under tight RAM, open Termux (disable Battery Saver / enable Autostart), re-run the watchdog setup command with termux-wake-lock, and verify plain http:// (not https://)."
            )
        }
    }

    private fun maskToken(token: String): String {
        val clean = token.trim()
        return when {
            clean.isEmpty() -> "(empty)"
            clean.length <= 8 -> "••••••••"
            else -> "${clean.take(4)}••••${clean.takeLast(4)}"
        }
    }

    fun looksLikeMutatingCommand(command: String): Boolean {
        val lower = " ${command.lowercase()} "
        return MUTATING_COMMAND_TOKENS.any { token ->
            lower.contains(token)
        }
    }

    private fun readResponseBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(4096)
            var total = 0
            while (total < MAX_OUTPUT_CHARS) {
                val read = reader.read(buf, 0, minOf(buf.size, MAX_OUTPUT_CHARS - total))
                if (read <= 0) break
                sb.append(buf, 0, read)
                total += read
            }
            sb.toString()
        }
    }
}
