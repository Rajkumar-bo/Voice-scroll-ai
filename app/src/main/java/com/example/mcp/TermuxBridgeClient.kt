package com.example.mcp

import android.content.Context
import android.content.Intent
import com.example.data.TermuxBridgeConfig
import com.example.data.TermuxBridgeStatus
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
cat << 'PYEOF' > ~/.remote_mcp_bridge.py
import hmac, json, os, subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("REMOTE_MCP_PORT", "$safePort"))
TOKEN = os.environ.get("REMOTE_MCP_TOKEN", "")

class BridgeHandler(BaseHTTPRequestHandler):
    def _auth_ok(self):
        auth = self.headers.get("Authorization", "")
        expected = "Bearer " + TOKEN
        return bool(TOKEN) and hmac.compare_digest(auth, expected)

    def _send(self, code, payload):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass

    def do_GET(self):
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

print(f"Remote MCP Termux Bridge listening on 127.0.0.1:{PORT}")
ThreadingHTTPServer(("127.0.0.1", PORT), BridgeHandler).serve_forever()
PYEOF
REMOTE_MCP_PORT=$safePort REMOTE_MCP_TOKEN='$safeToken' python3 ~/.remote_mcp_bridge.py
        """.trimIndent()
    }

    suspend fun checkHealth(
        context: Context,
        config: TermuxBridgeConfig
    ): TermuxBridgeStatus = withContext(Dispatchers.IO) {
        val installed = isTermuxInstalled(context)
        val port = config.port.coerceIn(1024, 65535)
        val token = config.authToken.trim()
        val start = System.currentTimeMillis()

        val result = runCatching {
            val url = URL("http://$LOOPBACK_HOST:$port/health")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                val body = readResponseBody(conn, code)
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (code == 200) {
                    val json = JSONObject(body)
                    val home = json.optString("home", "")
                    val storageReady = json.optBoolean("storage_ready", false)
                    TermuxBridgeStatus(
                        isTermuxInstalled = installed,
                        isChecking = false,
                        isConnected = true,
                        latencyMs = latency,
                        termuxHome = home,
                        storageReady = storageReady,
                        statusMessage = if (storageReady) {
                            "Connected to Termux (${latency}ms) • ~/storage/downloads ready"
                        } else {
                            "Connected to Termux (${latency}ms) • Run termux-setup-storage for /sdcard"
                        }
                    )
                } else if (code == 401) {
                    TermuxBridgeStatus(
                        isTermuxInstalled = installed,
                        isChecking = false,
                        isConnected = false,
                        statusMessage = "Token mismatch (HTTP 401). Copy the updated setup command and restart the bridge in Termux."
                    )
                } else {
                    TermuxBridgeStatus(
                        isTermuxInstalled = installed,
                        isChecking = false,
                        isConnected = false,
                        statusMessage = "Termux bridge returned HTTP $code."
                    )
                }
            } finally {
                conn.disconnect()
            }
        }

        result.getOrElse {
            TermuxBridgeStatus(
                isTermuxInstalled = installed,
                isChecking = false,
                isConnected = false,
                statusMessage = if (installed) {
                    "Termux bridge offline on 127.0.0.1:$port. Paste the setup command in Termux, then tap Test Bridge."
                } else {
                    "Termux not detected (or bridge not started on 127.0.0.1:$port). Install Termux (F-Droid/GitHub) and run the setup command."
                }
            )
        }
    }

    suspend fun executeCommand(
        config: TermuxBridgeConfig,
        command: String,
        cwd: String = "",
        timeoutMs: Long = 20_000L,
        readOnlyMode: Boolean = false
    ): ToolExecutionResult = withContext(Dispatchers.IO) {
        val trimmedCmd = command.trim()
        if (trimmedCmd.isEmpty()) {
            return@withContext ToolExecutionResult(false, "Parameter 'command' is required.")
        }
        if (!config.enabled) {
            return@withContext ToolExecutionResult(
                false,
                "Termux Whole-Phone Shell Bridge is turned OFF. Enable the Termux Bridge toggle on the Remote MCP Control Dashboard first."
            )
        }
        if (readOnlyMode && looksLikeMutatingCommand(trimmedCmd)) {
            return@withContext ToolExecutionResult(
                false,
                "Blocked by Read-Only Mode: '$trimmedCmd' may modify files or packages on the phone."
            )
        }

        val port = config.port.coerceIn(1024, 65535)
        val token = config.authToken.trim()
        val timeoutSec = (timeoutMs.coerceIn(1_000L, 60_000L) / 1000L).toInt().coerceIn(1, 60)
        val startMs = System.currentTimeMillis()

        val result = runCatching {
            val url = URL("http://$LOOPBACK_HOST:$port/exec")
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
                val reqJson = JSONObject().apply {
                    put("command", trimmedCmd)
                    if (cwd.isNotBlank()) put("cwd", cwd.trim())
                    put("timeout_sec", timeoutSec)
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(reqJson.toString())
                    writer.flush()
                }
                val code = conn.responseCode
                val body = readResponseBody(conn, code)
                val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

                if (code == 401) {
                    return@runCatching ToolExecutionResult(
                        false,
                        "Termux Bridge authentication failed (HTTP 401). Copy the current setup command from Remote MCP and restart the bridge in Termux."
                    )
                }
                val parsed = runCatching { JSONObject(body) }.getOrNull()
                if (parsed == null) {
                    return@runCatching ToolExecutionResult(
                        false,
                        "Unexpected response from Termux Bridge (HTTP $code): ${body.take(400)}"
                    )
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
                ToolExecutionResult(
                    success = code == 200 && exitCode == 0,
                    text = outPayload.toString(2)
                )
            } finally {
                conn.disconnect()
            }
        }

        result.getOrElse { err ->
            ToolExecutionResult(
                false,
                "Could not reach Termux Bridge on 127.0.0.1:$port (${err.localizedMessage ?: "connection refused"}). " +
                    "Open Termux and run the 1-tap setup command from the Remote MCP Control Dashboard."
            )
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
